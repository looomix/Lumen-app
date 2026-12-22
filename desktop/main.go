// Command Lumen is the single desktop client executable. On first launch it
// re-launches itself in a hidden background-worker mode, then opens the local
// web interface in an application window. All networking, scanning and routing
// live in that independent worker process behind a localhost JSON API, while
// users only see and distribute one client binary.
package main

import (
	"bytes"
	"encoding/json"
	"flag"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"time"

	"github.com/looomix/lumen/desktop/internal/daemon"
	"github.com/looomix/lumen/desktop/internal/engine"
)

const daemonFlag = "--engine-daemon"

type engineInfo struct {
	Port       int    `json:"port"`
	Token      string `json:"token"`
	PID        int    `json:"pid"`
	InstanceID string `json:"instance_id"`
}

func main() {
	if len(os.Args) > 1 && os.Args[1] == daemonFlag {
		os.Args = append(os.Args[:1], os.Args[2:]...)
		daemon.Main()
		return
	}

	stopFlag := flag.Bool("stop", false, "stop the running background worker and exit")
	versionFlag := flag.Bool("version", false, "print version and exit")
	flag.Parse()

	if *versionFlag {
		fmt.Println(engine.Version)
		return
	}

	home := engine.ResolveHome()
	infoPath := filepath.Join(home, "engine.json")

	if *stopFlag {
		if info, err := readInfo(infoPath); err == nil && info.Port > 0 && info.Token != "" {
			postWithToken(fmt.Sprintf("http://127.0.0.1:%d/api/quit", info.Port), info.Token)
		}
		return
	}

	info, err := ensureEngine(home, infoPath)
	if err != nil {
		showError(fmt.Sprintf("Lumen background service could not be started.\n\n%v\n\nData folder: %s", err, home))
		return
	}
	code, err := createBootstrap(info)
	if err != nil {
		showError(fmt.Sprintf("Could not start a secure UI session.\n\n%v", err))
		return
	}
	uiURL := fmt.Sprintf("http://127.0.0.1:%d/#bootstrap=%s", info.Port, url.QueryEscape(code))
	if err := openAppWindow(home, uiURL); err != nil {
		showError(fmt.Sprintf("Could not open the Lumen window.\n\n%v\n\nOpen this address in a browser instead:\n%s", err, uiURL))
	}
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

func healthOK(port int, instanceID string) bool {
	client := &http.Client{Timeout: 1200 * time.Millisecond}
	resp, err := client.Get(fmt.Sprintf("http://127.0.0.1:%d/api/health", port))
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return false
	}
	if instanceID == "" {
		return false
	}
	var h struct {
		OK         bool   `json:"ok"`
		InstanceID string `json:"instance_id"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 16*1024)).Decode(&h); err != nil {
		return false
	}
	return h.OK && h.InstanceID == instanceID
}

func ensureEngine(home, infoPath string) (engineInfo, error) {
	if info, err := readInfo(infoPath); err == nil && info.Port > 0 && info.Token != "" && healthOK(info.Port, info.InstanceID) {
		return info, nil
	}
	clientExe, err := os.Executable()
	if err != nil || clientExe == "" {
		return engineInfo{}, fmt.Errorf("cannot locate the Lumen client executable")
	}
	if err := startEngineProcess(clientExe, home, daemonFlag); err != nil {
		return engineInfo{}, fmt.Errorf("start background worker: %w", err)
	}

	deadline := time.Now().Add(15 * time.Second)
	for time.Now().Before(deadline) {
		if info, err := readInfo(infoPath); err == nil && info.Port > 0 && info.Token != "" && healthOK(info.Port, info.InstanceID) {
			return info, nil
		}
		time.Sleep(250 * time.Millisecond)
	}
	return engineInfo{}, fmt.Errorf("timed out waiting for the background worker to answer")
}

func createBootstrap(info engineInfo) (string, error) {
	client := &http.Client{Timeout: 3 * time.Second}
	req, err := http.NewRequest(http.MethodPost, fmt.Sprintf("http://127.0.0.1:%d/api/bootstrap", info.Port), bytes.NewReader([]byte("{}")))
	if err != nil {
		return "", err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("X-Lumen-Token", info.Token)
	resp, err := client.Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("bootstrap HTTP %d", resp.StatusCode)
	}
	var out struct {
		Code string `json:"code"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 16*1024)).Decode(&out); err != nil {
		return "", err
	}
	if out.Code == "" {
		return "", fmt.Errorf("empty bootstrap code")
	}
	return out.Code, nil
}

func postWithToken(target, token string) {
	client := &http.Client{Timeout: 3 * time.Second}
	req, err := http.NewRequest(http.MethodPost, target, bytes.NewReader([]byte("{}")))
	if err != nil {
		return
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("X-Lumen-Token", token)
	resp, err := client.Do(req)
	if err == nil {
		resp.Body.Close()
	}
}

func launchBrowser(exe string, args ...string) error {
	cmd := exec.Command(exe, args...)
	if err := cmd.Start(); err != nil {
		return err
	}
	_ = cmd.Process.Release()
	return nil
}
