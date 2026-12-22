//go:build !windows

package winsys

import (
	"errors"
	"fmt"
	"net"
	"os"
	"os/exec"
	"path/filepath"
	"sync"
	"syscall"
)

// ProxyState mirrors the Windows proxy snapshot for tests and non-Windows builds.
type ProxyState struct {
	Enable      bool   `json:"enable"`
	Server      string `json:"server"`
	Override    string `json:"override"`
	HasServer   bool   `json:"has_server"`
	HasOverride bool   `json:"has_override"`
}

var (
	proxyMu   sync.Mutex
	proxyMock = ProxyState{HasServer: true, HasOverride: true}
)

func ReadProxy() ProxyState {
	proxyMu.Lock()
	defer proxyMu.Unlock()
	return proxyMock
}

func ProxyPointsTo(host string, port int) bool {
	st := ReadProxy()
	return st.Enable && st.Server == fmt.Sprintf("%s:%d", host, port)
}

func ApplyProxy(host string, port int, override string) error {
	proxyMu.Lock()
	defer proxyMu.Unlock()
	proxyMock.Enable = true
	proxyMock.Server = fmt.Sprintf("%s:%d", host, port)
	proxyMock.HasServer = true
	if override != "" {
		proxyMock.Override = override
		proxyMock.HasOverride = true
	}
	return nil
}

func RestoreProxy(st ProxyState) error {
	proxyMu.Lock()
	defer proxyMu.Unlock()
	proxyMock = st
	return nil
}

// IsElevated reports whether the process can configure a TUN device. On Unix
// this requires root (or equivalent capabilities), which is checked via euid.
func IsElevated() bool { return os.Geteuid() == 0 }

func HideWindow(cmd *exec.Cmd) {}

func FreePort() (int, error) {
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, err
	}
	defer l.Close()
	return l.Addr().(*net.TCPAddr).Port, nil
}

func RequestStop(pid int) error {
	p, err := os.FindProcess(pid)
	if err != nil {
		return err
	}
	return p.Signal(syscall.SIGTERM)
}

func AssignToJob(pid int) (func(), error) {
	return func() {}, nil
}

func AcquireSingleInstance(lockPath string) (func(), bool, error) {
	if err := os.MkdirAll(filepath.Dir(lockPath), 0o755); err != nil {
		return nil, false, err
	}
	f, err := os.OpenFile(lockPath, os.O_CREATE|os.O_RDWR, 0o600)
	if err != nil {
		return nil, false, err
	}
	if err := syscall.Flock(int(f.Fd()), syscall.LOCK_EX|syscall.LOCK_NB); err != nil {
		_ = f.Close()
		if errors.Is(err, syscall.EWOULDBLOCK) || errors.Is(err, syscall.EAGAIN) {
			return func() {}, false, nil
		}
		return nil, false, err
	}
	return func() {
		_ = syscall.Flock(int(f.Fd()), syscall.LOCK_UN)
		_ = f.Close()
	}, true, nil
}

// ProcessAlive reports whether a process with pid is still running.
func ProcessAlive(pid int) bool {
	if pid <= 0 {
		return false
	}
	err := syscall.Kill(pid, 0)
	return err == nil || errors.Is(err, syscall.EPERM)
}
