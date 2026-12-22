package engine

import (
	"fmt"
	"sync"
	"time"
)

// LogBuffer keeps the most recent engine log lines in memory.
type LogBuffer struct {
	mu          sync.Mutex
	lines       []LogLine
	max         int
	nextID      int64
	lastKey     string
	windowStart time.Time
	suppressed  int
}

func newLogBuffer(max int) *LogBuffer {
	if max <= 0 {
		max = 400
	}
	return &LogBuffer{max: max}
}

func (l *LogBuffer) Add(level, msg string) {
	msg = Redact(msg)
	l.mu.Lock()
	defer l.mu.Unlock()
	now := time.Now()
	key := level + "\x00" + msg
	if key == l.lastKey && now.Sub(l.windowStart) < 5*time.Second {
		l.suppressed++
		return
	}
	if key == l.lastKey && l.suppressed > 0 {
		msg = fmt.Sprintf("%s (repeated %d times)", msg, l.suppressed+1)
	}
	l.lastKey = key
	l.windowStart = now
	l.suppressed = 0
	l.nextID++
	l.lines = append(l.lines, LogLine{
		ID:    l.nextID,
		Time:  now.Format("15:04:05"),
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

// Since returns log lines with ID greater than after (or the tail when after is 0).
func (l *LogBuffer) Since(after int64, limit int) ([]LogLine, int64) {
	l.mu.Lock()
	defer l.mu.Unlock()
	if limit <= 0 || limit > 500 {
		limit = 200
	}
	var out []LogLine
	if after <= 0 {
		start := len(l.lines) - limit
		if start < 0 {
			start = 0
		}
		out = append(out, l.lines[start:]...)
	} else {
		for _, line := range l.lines {
			if line.ID > after {
				out = append(out, line)
				if len(out) >= limit {
					break
				}
			}
		}
	}
	cursor := after
	if len(l.lines) > 0 {
		if last := l.lines[len(l.lines)-1].ID; last > cursor {
			cursor = last
		}
	}
	return out, cursor
}
