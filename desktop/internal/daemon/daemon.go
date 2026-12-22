// Package daemon contains the background engine worker. The desktop client
// binary can re-launch itself with --engine-daemon to run this worker as an
// independent background process, so no separate engine executable is shipped.
// The worker owns the tunnel, exposes a token-protected JSON API on 127.0.0.1
// and serves the web interface. The UI never touches the network stack directly.
package daemon

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"log"
	"net"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"syscall"
	"time"

	"github.com/looomix/lumen/desktop/internal/engine"
	"github.com/looomix/lumen/desktop/internal/winsys"
)

type engineInfo struct {
	Port       int    `json:"port"`
	Token      string `json:"token"`
	PID        int    `json:"pid"`
	InstanceID string `json:"instance_id"`
	Version    string `json:"version"`
	StartedAt  string `json:"started_at"`
	Home       string `json:"home"`
}

// Main runs the hidden background worker until it receives a quit request or a
// termination signal.
func Main() {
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
	lockPath := filepath.Join(home, "lumen-engine.lock")
	releaseLock, acquired, err := winsys.AcquireSingleInstance(lockPath)
	if err != nil {
		log.Fatalf("single-instance lock: %v", err)
	}
	if !acquired {
		if existing, err := readInfo(infoPath); err == nil && existing.Port > 0 {
			fmt.Printf("Lumen background worker already running on port %d (pid %d)\n", existing.Port, existing.PID)
		} else {
			fmt.Println("Lumen background worker is already running")
		}
		return
	}
	defer releaseLock()

	// We own the lock, so any existing engine.json is stale.
	_ = os.Remove(infoPath)
	_ = os.Remove(infoPath + ".bak")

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
		Port:       actualPort,
		Token:      token,
		PID:        os.Getpid(),
		InstanceID: eng.InstanceID(),
		Version:    engine.Version,
		StartedAt:  time.Now().Format(time.RFC3339),
		Home:       home,
	}
	if err := writeInfo(infoPath, info); err != nil {
		_ = ln.Close()
		log.Fatalf("write engine.json: %v", err)
	}
	defer removeInfoIfOwned(infoPath, info.InstanceID)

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
		ReadTimeout:       30 * time.Second,
		WriteTimeout:      30 * time.Second,
		IdleTimeout:       60 * time.Second,
		MaxHeaderBytes:    64 << 10,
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
		go func() { _ = eng.ConnectAsync("") }()
	}

	fmt.Printf("Lumen background worker %s listening on http://%s (pid %d)\n", engine.Version, srv.Addr(), os.Getpid())
	if err := httpSrv.Serve(ln); err != nil && !errors.Is(err, http.ErrServerClosed) {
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
	data = append(data, '\n')
	tmp := path + ".tmp"
	f, err := os.OpenFile(tmp, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
	if err != nil {
		return err
	}
	if _, err := f.Write(data); err != nil {
		_ = f.Close()
		_ = os.Remove(tmp)
		return err
	}
	if err := f.Sync(); err != nil {
		_ = f.Close()
		_ = os.Remove(tmp)
		return err
	}
	if err := f.Close(); err != nil {
		_ = os.Remove(tmp)
		return err
	}
	if err := os.Rename(tmp, path); err != nil {
		_ = os.Remove(tmp)
		return err
	}
	return nil
}

func removeInfoIfOwned(path, instanceID string) {
	info, err := readInfo(path)
	if err != nil || info.InstanceID != instanceID {
		return
	}
	_ = os.Remove(path)
}