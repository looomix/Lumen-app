//go:build !windows

package main

import (
	"fmt"
	"os"
	"os/exec"
)

func startEngineProcess(engineExe, home string) error {
	cmd := exec.Command(engineExe, "-home", home)
	cmd.Dir = home
	if err := cmd.Start(); err != nil {
		return err
	}
	_ = cmd.Process.Release()
	return nil
}

func openAppWindow(home, uiURL string) error {
	return exec.Command("xdg-open", uiURL).Start()
}

func showError(msg string) {
	fmt.Fprintln(os.Stderr, msg)
}
