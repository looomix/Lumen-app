// Command lumen-engine is the background daemon. It owns the tunnel, exposes a
// local JSON API on 127.0.0.1 and serves the web interface used by the desktop
// launcher. The UI never touches the network stack directly.
package main

import (
	"bytes"
	"context"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"flag"
	"fmt"
	"log"
	"net"
	"net/http"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"syscall"
	"time"

	"github.com/looomix/lumen/desktop/internal/engine"
	"github.com/looomix/lumen/desktop/internal/winsys"
)

type engineInfo struct {
	Port      int    `json:"port"`
	Token     string `json:"token"`
	PID       int    `json:"pid"`
	Version   string `json:"version"`
	StartedAt string `json:"started_at"`
	Home      string `json:"home"`
}

func main() {
	homeFlag := flag.String("home", "", "data directory (default: next to the executable)")
	portFlag := flag.Int("port", 0, "listen port on 127.0.0.1 (0 picks a free port)")
	tokenFlag := flag.String("token", "", "API token (default: random)")
	versionFlag := flag.Bool("version", false, "print version and exit")
	flag.Parse()

	if *versionFlag {
		fmt.Println(engine.Version)
		return
	}

	home := *homeFlag
	if home == "" {
		home = engine.ResolveHome()
	}
	if err := os.MkdirAll(home, 0o755); err != nil {
		log.Fatalf("cannot create home directory: %v", err)
	}

	infoPath := filepath.Join(home, "engine.json")
	if existing, err := readInfo(infoPath); err == nil && existing.PID != os.Getpid() && pidAlive(existing.PID) && healthOK(existing.Port) {
		// Another engine instance is already running for this data directory.
		fmt.Printf("lumen-engine already running on port %d (pid %d)\n", existing.Port, existing.PID)
		return
	}

	token := *tokenFlag
	if token == "" {
		token = randomToken()
	}
	port := *portFlag
	ln, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", port))
	if err != nil {
		log.Fatalf("listen: %v", err)
	}
	actualPort := ln.Addr().(*net.TCPAddr).Port

	eng := engine.New(home)
	info := engineInfo{
		Port:      actualPort,
		Token:     token,
		PID:       os.Getpid(),
		Version:   engine.Version,
		StartedAt: time.Now().Format(time.RFC3339),
		Home:      home,
	}
	if err := writeInfo(infoPath, info); err != nil {
		log.Fatalf("write engine.json: %v", err)
	}
	defer os.Remove(infoPath)

	stop := make(chan struct{})
	srv := engine.NewServer(eng, token, actualPort, func() {
		select {
		case <-stop:
		default:
			close(stop)
		}
	})
	httpSrv := &http.Server{
		Handler:           srv.Handler(),
		ReadHeaderTimeout: 10 * time.Second,
	}

	go func() {
		sig := make(chan os.Signal, 1)
		signal.Notify(sig, os.Interrupt, syscall.SIGTERM)
		select {
		case <-sig:
		case <-stop:
		}
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_ = httpSrv.Shutdown(ctx)
	}()

	if eng.Settings().AutoConnect {
		go eng.ConnectAsync("")
	}

	fmt.Printf("lumen-engine %s listening on http://%s (pid %d)\n", engine.Version, srv.Addr(), os.Getpid())
	if err := httpSrv.Serve(ln); err != nil && err != http.ErrServerClosed {
		log.Printf("http server stopped: %v", err)
	}
	eng.Shutdown()
}

func randomToken() string {
	b := make([]byte, 24)
	if _, err := rand.Read(b); err != nil {
		return fmt.Sprintf("%d", time.Now().UnixNano())
	}
	return hex.EncodeToString(b)
}

func readInfo(path string) (engineInfo, error) {
	var info engineInfo
	data, err := os.ReadFile(path)
	if err != nil {
		return info, err
	}
	err = json.Unmarshal(data, &info)
	return info, err
}

func writeInfo(path string, info engineInfo) error {
	data, err := json.MarshalIndent(info, "", "  ")
	if err != nil {
		return err
	}
	return os.WriteFile(path, data, 0o600)
}

func healthOK(port int) bool {
	client := &http.Client{Timeout: 1200 * time.Millisecond}
	resp, err := client.Get(fmt.Sprintf("http://127.0.0.1:%d/api/health", port))
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	return resp.StatusCode == http.StatusOK
}

func pidAlive(pid int) bool {
	if pid <= 0 {
		return false
	}
	cmd := exec.Command("tasklist", "/FI", fmt.Sprintf("PID eq %d", pid), "/NH")
	winsys.HideWindow(cmd)
	out, err := cmd.Output()
	if err != nil {
		return false
	}
	return bytes.Contains(out, []byte(fmt.Sprintf("%d", pid)))
}