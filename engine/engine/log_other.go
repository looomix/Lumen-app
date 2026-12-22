//go:build !android

package engine

import "log"

// platformLog uses the standard logger on desktop/CI so live_test can observe it directly.
func platformLog(line string) {
	log.Print(line)
}
