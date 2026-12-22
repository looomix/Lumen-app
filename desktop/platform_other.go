//go:build !windows && !linux

package main

import (
	"fmt"
	"os"
	"os/exec"
)

func startEngineProcess(clientExe, home, daemonArg string) error {
	cmd := exec.Command(clientExe, daemonArg, "-home", home)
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