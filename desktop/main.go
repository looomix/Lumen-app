// Command Lumen is the desktop front-end launcher. It is intentionally thin:
// it makes sure the background engine (lumen-engine.exe) is running, then opens
// the local web interface in an application window. All networking, scanning
// and routing live in the engine process behind a localhost JSON API.
package main

import (
	"bytes"
	"encoding/json"
	"flag"
	"fmt"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"
	"time"
	"unsafe"

	"github.com/looomix/lumen/desktop/internal/engine"
	"github.com/looomix/lumen/desktop/internal/winsys"
)

type engineInfo struct {
	Port  int    `json:"port"`
	Token string `json:"token"`
	PID   int    `json:"pid"`
}

func main() {
	stopFlag := flag.Bool("stop", false, "stop the running engine and exit")
	versionFlag := flag.Bool("version", false, "print version and exit")
	flag.Parse()

	if *versionFlag {
		fmt.Println(engine.Version)
		return
	}

	home := engine.ResolveHome()
	infoPath := filepath.Join(home, "engine.json")

	if *stopFlag {
		if info, err := readInfo(infoPath); err == nil {
			post(fmt.Sprintf("http://127.0.0.1:%d/api/quit?token=%s", info.Port, info.Token))
		}
		return
	}

	info, err := ensureEngine(home, infoPath)
	if err != nil {
		showError(fmt.Sprintf("Lumen engine could not be started.\n\n%v\n\nData folder: %s", err, home))
		return
	}

	url := fmt.Sprintf("http://127.0.0.1:%d/?token=%s", info.Port, info.Token)
	if err := openAppWindow(home, url); err != nil {
		showError(fmt.Sprintf("Could not open the Lumen window.\n\n%v\n\nOpen this address in a browser instead:\n%s", err, url))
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

func healthOK(port int) bool {
	client := &http.Client{Timeout: 1200 * time.Millisecond}
	resp, err := client.Get(fmt.Sprintf("http://127.0.0.1:%d/api/health", port))
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	return resp.StatusCode == http.StatusOK
}

func ensureEngine(home, infoPath string) (engineInfo, error) {
	if info, err := readInfo(infoPath); err == nil && info.Port > 0 && info.Token != "" && healthOK(info.Port) {
		return info, nil
	}
	engineExe := os.Getenv("LUMEN_ENGINE")
	if engineExe == "" {
		if exe, err := os.Executable(); err == nil {
			engineExe = filepath.Join(filepath.Dir(exe), "lumen-engine.exe")
		}
	}
	if engineExe == "" {
		return engineInfo{}, fmt.Errorf("lumen-engine.exe not found")
	}
	if _, err := os.Stat(engineExe); err != nil {
		return engineInfo{}, fmt.Errorf("lumen-engine.exe not found next to Lumen.exe")
	}
	cmd := exec.Command(engineExe, "-home", home)
	cmd.Dir = home
	winsys.HideWindow(cmd)
	cmd.SysProcAttr.CreationFlags |= 0x00000008 // DETACHED_PROCESS
	if err := cmd.Start(); err != nil {
		return engineInfo{}, fmt.Errorf("start engine: %w", err)
	}
	_ = cmd.Process.Release()

	deadline := time.Now().Add(15 * time.Second)
	for time.Now().Before(deadline) {
		if info, err := readInfo(infoPath); err == nil && info.Port > 0 && info.Token != "" && healthOK(info.Port) {
			return info, nil
		}
		time.Sleep(250 * time.Millisecond)
	}
	return engineInfo{}, fmt.Errorf("timed out waiting for the engine to answer")
}

func openAppWindow(home, url string) error {
	candidates := []string{}
	if v := os.Getenv("LUMEN_UI_BROWSER"); v != "" {
		candidates = append(candidates, v)
	}
	for _, base := range []string{os.Getenv("ProgramFiles(x86)"), os.Getenv("ProgramFiles"), os.Getenv("LOCALAPPDATA")} {
		if base == "" {
			continue
		}
		candidates = append(candidates,
			filepath.Join(base, "Microsoft", "Edge", "Application", "msedge.exe"),
			filepath.Join(base, "Google", "Chrome", "Application", "chrome.exe"),
		)
	}
	profileDir := filepath.Join(home, "ui-profile")
	_ = os.MkdirAll(profileDir, 0o755)

	for _, browser := range candidates {
		if browser == "" {
			continue
		}
		if _, err := os.Stat(browser); err != nil {
			continue
		}
		cmd := exec.Command(browser,
			"--app="+url,
			"--user-data-dir="+profileDir,
			"--window-size=1240,820",
			"--no-first-run",
			"--no-default-browser-check",
			"--disable-extensions",
			"--disable-background-mode",
			"--disable-features=msEdgeSidebarV2,msEdgeWallet,msEdgeSplitScreen",
		)
		cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: false}
		if err := cmd.Start(); err != nil {
			continue
		}
		_ = cmd.Wait()
		return nil
	}
	// Fallback: hand the URL to the default browser.
	cmd := exec.Command("rundll32", "url.dll,FileProtocolHandler", url)
	if err := cmd.Start(); err != nil {
		return fmt.Errorf("no Chromium browser found and the default handler failed: %w", err)
	}
	_ = cmd.Wait()
	return nil
}

func post(url string) {
	client := &http.Client{Timeout: 3 * time.Second}
	resp, err := client.Post(url, "application/json", bytes.NewReader([]byte("{}")))
	if err == nil {
		resp.Body.Close()
	}
}

func showError(msg string) {
	// Use the Windows message box so errors are visible in a GUI build.
	user32 := syscall.NewLazyDLL("user32.dll")
	proc := user32.NewProc("MessageBoxW")
	title, _ := syscall.UTF16PtrFromString("Lumen")
	text, _ := syscall.UTF16PtrFromString(strings.ReplaceAll(msg, "\n", "\r\n"))
	proc.Call(0, uintptr(unsafe.Pointer(text)), uintptr(unsafe.Pointer(title)), 0x10)
}