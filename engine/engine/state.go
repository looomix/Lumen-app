package engine

import (
	"encoding/json"
	"fmt"
	"strings"
	"sync"
	"time"
)

// phase is the connection stage exposed by the engine. Kotlin polls it via nativeState()
// without any JNI callback, avoiding thread/reference management pitfalls.
type phase int

const (
	phaseIdle phase = iota
	phaseConnecting
	phaseConnected
	phaseError
)

func (p phase) text() string {
	switch p {
	case phaseConnecting:
		return "connecting"
	case phaseConnected:
		return "connected"
	case phaseError:
		return "error"
	default:
		return "idle"
	}
}

// logRingCap is the engine log ring size: Kotlin polls every 300ms and 120 lines cover one dial.
const logRingCap = 120

var (
	stateMu  sync.Mutex
	curPhase = phaseIdle
	curInfo  = ""
	logRing  []string
)

// setPhase records the stage and optional detail (peer address, error reason).
func setPhase(p phase, info string) {
	stateMu.Lock()
	curPhase, curInfo = p, info
	stateMu.Unlock()
}

// statusJSON outputs {"phase":"connected","code":2,"info":"h3 162.159.198.1:443"}.
// Older versions returned a "phase|info" string and Kotlin compared strings;
// JSON adds an integer code so callers no longer depend on wording.
func statusJSON() string {
	stateMu.Lock()
	p, info := curPhase, curInfo
	stateMu.Unlock()

	out, _ := json.Marshal(struct {
		Phase string `json:"phase"`
		Code  int    `json:"code"`
		Info  string `json:"info"`
	}{Phase: p.text(), Code: int(p), Info: info})
	return string(out)
}

// logln writes to the ring buffer (for Kotlin) and to logcat (tag LumenGo).
func logln(format string, args ...any) {
	line := time.Now().Format("15:04:05") + " " + fmt.Sprintf(format, args...)

	stateMu.Lock()
	logRing = append(logRing, line)
	if len(logRing) > logRingCap {
		logRing = logRing[len(logRing)-logRingCap:]
	}
	stateMu.Unlock()

	platformLog(line)
}

// drainLogs drains and clears the buffer so Kotlin never sees stale logs.
// Uses a Builder once instead of repeated += allocations.
func drainLogs() string {
	stateMu.Lock()
	if len(logRing) == 0 {
		stateMu.Unlock()
		return ""
	}
	var b strings.Builder
	b.Grow(len(logRing) * 48)
	for _, l := range logRing {
		b.WriteString(l)
		b.WriteByte('\n')
	}
	logRing = nil
	stateMu.Unlock()
	return b.String()
}

// Status returns JSON: phase is idle / connecting / connected / error and code is the integer enum.
func Status() string { return statusJSON() }

// Logs drains and returns lines collected since the previous call.
func Logs() string { return drainLogs() }
