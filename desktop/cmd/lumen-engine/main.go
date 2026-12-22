// Command lumen-engine is an optional development entry point for the hidden
// background worker. Release builds embed the same worker in the Lumen client
// binary, so users only receive the desktop client executable.
package main

import "github.com/looomix/lumen/desktop/internal/daemon"

func main() {
	daemon.Main()
}