package engine

import (
	"fmt"
	"sync"
	"time"
)

// LogBuffer keeps the most recent engine log lines in memory.
type LogBuffer struct {
	mu    sync.Mutex
	lines []LogLine
	max   int
}

func newLogBuffer(max int) *LogBuffer {
	if max <= 0 {
		max = 400
	}
	return &LogBuffer{max: max}
}

func (l *LogBuffer) Add(level, msg string) {
	l.mu.Lock()
	defer l.mu.Unlock()
	l.lines = append(l.lines, LogLine{
		Time:  time.Now().Format("15:04:05"),
		Level: level,
		Msg:   msg,
	})
	if len(l.lines) > l.max {
		l.lines = append([]LogLine(nil), l.lines[len(l.lines)-l.max:]...)
	}
}

func (l *LogBuffer) Infof(format string, args ...any) {
	l.Add("INFO", fmt.Sprintf(format, args...))
}

func (l *LogBuffer) Warnf(format string, args ...any) {
	l.Add("WARN", fmt.Sprintf(format, args...))
}

func (l *LogBuffer) Errorf(format string, args ...any) {
	l.Add("ERROR", fmt.Sprintf(format, args...))
}

func (l *LogBuffer) Tail(n int) []LogLine {
	l.mu.Lock()
	defer l.mu.Unlock()
	if n <= 0 || n > len(l.lines) {
		n = len(l.lines)
	}
	out := make([]LogLine, n)
	copy(out, l.lines[len(l.lines)-n:])
	return out
}