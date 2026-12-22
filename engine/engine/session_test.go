//go:build linux

package engine

import (
	"encoding/json"
	"os"
	"testing"
	"time"

	"golang.org/x/sys/unix"
)

// phase extracts phase from the JSON status so tests do not depend on its exact string encoding.
func testPhase() string {
	var s struct {
		Phase string `json:"phase"`
	}
	_ = json.Unmarshal([]byte(Status()), &s)
	return s.Phase
}

/*
TestLiveLifecycle verifies that start -> connect -> stop does not hang.
The TUN is faked with a unix socketpair: reads block and writes are discarded,
exactly the "tunnel connected but idle" case where stop is most likely to deadlock.
*/
func TestLiveLifecycle(t *testing.T) {
	if os.Getenv("LUMEN_LIVE") != "1" {
		t.Skip("set LUMEN_LIVE=1 to run real-network tests")
	}
	prof := liveProfile(t)
	raw := prof.marshal()

	fds, err := unix.Socketpair(unix.AF_UNIX, unix.SOCK_DGRAM, 0)
	if err != nil {
		t.Fatalf("socketpair: %v", err)
	}
	defer unix.Close(fds[1])

	if err := Start(fds[0], 1280, "h3", raw, "", -1, nil, ""); err != nil {
		t.Fatalf("Start: %v", err)
	}

	deadline := time.Now().Add(20 * time.Second)
	for time.Now().Before(deadline) && testPhase() != "connected" {
		time.Sleep(200 * time.Millisecond)
	}
	if testPhase() != "connected" {
		Stop()
		t.Fatalf("not connected within 20 seconds, last status: %s", Status())
	}
	t.Logf("connected: %s", Status())

	// Idle for 2 seconds to ensure both pump goroutines are blocked and waiting normally
	time.Sleep(2 * time.Second)
	if testPhase() != "connected" {
		t.Errorf("unexpected status after idle: %s", Status())
	}

	done := make(chan struct{})
	go func() { Stop(); close(done) }()
	select {
	case <-done:
		t.Logf("Stop returned within 3 seconds, status=%s", Status())
	case <-time.After(3 * time.Second):
		t.Fatalf("Stop hung for more than 3 seconds (pump deadlock)")
	}
}
