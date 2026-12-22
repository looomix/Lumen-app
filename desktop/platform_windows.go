//go:build windows

package main

import (
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"
	"unsafe"

	"github.com/looomix/lumen/desktop/internal/winsys"
)

func startEngineProcess(clientExe, home, daemonArg string) error {
	cmd := exec.Command(clientExe, daemonArg, "-home", home)
	cmd.Dir = home
	winsys.HideWindow(cmd)
	cmd.SysProcAttr.CreationFlags |= 0x00000008 // DETACHED_PROCESS
	if err := cmd.Start(); err != nil {
		return err
	}
	_ = cmd.Process.Release()
	return nil
}

func openAppWindow(home, uiURL string) error {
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
		if err := launchBrowser(browser,
			"--app="+uiURL,
			"--user-data-dir="+profileDir,
			"--window-size=1240,820",
			"--no-first-run",
			"--no-default-browser-check",
			"--disable-extensions",
			"--disable-background-mode",
			"--disable-features=msEdgeSidebarV2,msEdgeWallet,msEdgeSplitScreen",
		); err != nil {
			continue
		}
		return nil
	}
	// Fallback: hand the URL to the default browser.
	if err := launchBrowser("rundll32", "url.dll,FileProtocolHandler", uiURL); err != nil {
		return err
	}
	return nil
}

func showError(msg string) {
	user32 := syscall.NewLazyDLL("user32.dll")
	proc := user32.NewProc("MessageBoxW")
	title, _ := syscall.UTF16PtrFromString("Lumen")
	text, _ := syscall.UTF16PtrFromString(strings.ReplaceAll(msg, "\n", "\r\n"))
	proc.Call(0, uintptr(unsafe.Pointer(text)), uintptr(unsafe.Pointer(title)), 0x10)
}
