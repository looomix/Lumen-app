//go:build linux

package main

import (
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"syscall"
)

func startEngineProcess(clientExe, home, daemonArg string) error {
	cmd := exec.Command(clientExe, daemonArg, "-home", home)
	cmd.Dir = home
	cmd.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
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
	candidates = append(candidates,
		"google-chrome", "google-chrome-stable", "chromium", "chromium-browser",
		"microsoft-edge", "microsoft-edge-stable", "brave-browser",
	)
	profileDir := filepath.Join(home, "ui-profile")
	_ = os.MkdirAll(profileDir, 0o755)

	for _, browser := range candidates {
		path, err := exec.LookPath(browser)
		if err != nil {
			continue
		}
		cmd := exec.Command(path,
			"--app="+uiURL,
			"--user-data-dir="+profileDir,
			"--window-size=1240,820",
			"--no-first-run",
			"--no-default-browser-check",
			"--disable-extensions",
			"--disable-background-mode",
		)
		cmd.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
		if err := cmd.Start(); err != nil {
			continue
		}
		_ = cmd.Process.Release()
		return nil
	}
	if err := exec.Command("xdg-open", uiURL).Start(); err != nil {
		return fmt.Errorf("no Chromium-based browser found and xdg-open failed: %w", err)
	}
	return nil
}

func showError(msg string) {
	fmt.Fprintln(os.Stderr, msg)
}