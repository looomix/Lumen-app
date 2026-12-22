//go:build windows

// Package winsys contains small platform helpers: registry/WinINet proxy access,
// elevation checks, hidden process spawning, Job Objects and single-instance locks.
// It uses only the Go standard library so the desktop build has no external dependencies.
package winsys

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/binary"
	"encoding/hex"
	"errors"
	"fmt"
	"net"
	"os/exec"
	"strconv"
	"strings"
	"syscall"
	"time"
	"unsafe"
)

var (
	advapi32                  = syscall.NewLazyDLL("advapi32.dll")
	procRegOpenKeyExW         = advapi32.NewProc("RegOpenKeyExW")
	procRegQueryValueExW      = advapi32.NewProc("RegQueryValueExW")
	procRegSetValueExW        = advapi32.NewProc("RegSetValueExW")
	procRegDeleteValueW       = advapi32.NewProc("RegDeleteValueW")
	procRegCloseKey           = advapi32.NewProc("RegCloseKey")
	wininet                   = syscall.NewLazyDLL("wininet.dll")
	procInternetSetOptionW    = wininet.NewProc("InternetSetOptionW")
	kernel32                  = syscall.NewLazyDLL("kernel32.dll")
	procCreateMutexW          = kernel32.NewProc("CreateMutexW")
	procCreateJobObjectW      = kernel32.NewProc("CreateJobObjectW")
	procSetInformationJobObj  = kernel32.NewProc("SetInformationJobObject")
	procAssignProcessToJobObj = kernel32.NewProc("AssignProcessToJobObject")
	procOpenProcess           = kernel32.NewProc("OpenProcess")
	procCloseHandle           = kernel32.NewProc("CloseHandle")
)

const (
	hkeyCurrentUser = syscall.HKEY_CURRENT_USER
	keySetValue     = 0x0002
	keyQueryValue   = 0x0001
	regSZ           = 1
	regDWORD        = 4

	internetOptionRefresh         = 37
	internetOptionSettingsChanged = 39

	processSetQuota        = 0x0100
	processTerminate       = 0x0001
	processQueryLimitedInf = 0x1000
	jobObjectExtendedInfo  = 9
	jobLimitKillOnClose    = 0x00002000
)

// ProxyState is a snapshot of the per-user WinINET proxy configuration.
type ProxyState struct {
	Enable      bool   `json:"enable"`
	Server      string `json:"server"`
	Override    string `json:"override"`
	HasServer   bool   `json:"has_server"`
	HasOverride bool   `json:"has_override"`
}

const inetSettingsKey = `Software\Microsoft\Windows\CurrentVersion\Internet Settings`

func openInetKey(access uint32) (syscall.Handle, error) {
	path, err := syscall.UTF16PtrFromString(inetSettingsKey)
	if err != nil {
		return 0, err
	}
	var key syscall.Handle
	r, _, _ := procRegOpenKeyExW.Call(uintptr(hkeyCurrentUser), uintptr(unsafe.Pointer(path)), 0, uintptr(access), uintptr(unsafe.Pointer(&key)))
	if r != 0 {
		return 0, fmt.Errorf("RegOpenKeyExW failed: %d", r)
	}
	return key, nil
}

func queryValue(key syscall.Handle, name string) ([]byte, uint32, bool, error) {
	n, err := syscall.UTF16PtrFromString(name)
	if err != nil {
		return nil, 0, false, err
	}
	var typ uint32
	var size uint32
	r, _, _ := procRegQueryValueExW.Call(uintptr(key), uintptr(unsafe.Pointer(n)), 0, uintptr(unsafe.Pointer(&typ)), 0, uintptr(unsafe.Pointer(&size)))
	if r != 0 {
		return nil, 0, false, fmt.Errorf("RegQueryValueExW(size) %s: %d", name, r)
	}
	if size == 0 {
		return nil, typ, true, nil
	}
	buf := make([]byte, size)
	r, _, _ = procRegQueryValueExW.Call(uintptr(key), uintptr(unsafe.Pointer(n)), 0, uintptr(unsafe.Pointer(&typ)), uintptr(unsafe.Pointer(&buf[0])), uintptr(unsafe.Pointer(&size)))
	if r != 0 {
		return nil, 0, false, fmt.Errorf("RegQueryValueExW(data) %s: %d", name, r)
	}
	return buf[:size], typ, true, nil
}

func setValue(key syscall.Handle, name string, typ uint32, data []byte) error {
	n, err := syscall.UTF16PtrFromString(name)
	if err != nil {
		return err
	}
	var ptr uintptr
	if len(data) > 0 {
		ptr = uintptr(unsafe.Pointer(&data[0]))
	}
	r, _, _ := procRegSetValueExW.Call(uintptr(key), uintptr(unsafe.Pointer(n)), 0, uintptr(typ), ptr, uintptr(len(data)))
	if r != 0 {
		return fmt.Errorf("RegSetValueExW %s: %d", name, r)
	}
	return nil
}

func deleteValue(key syscall.Handle, name string) error {
	n, err := syscall.UTF16PtrFromString(name)
	if err != nil {
		return err
	}
	r, _, _ := procRegDeleteValueW.Call(uintptr(key), uintptr(unsafe.Pointer(n)))
	if r != 0 && r != 2 { // 2 = ERROR_FILE_NOT_FOUND
		return fmt.Errorf("RegDeleteValueW %s: %d", name, r)
	}
	return nil
}

func utf16Bytes(s string) []byte {
	u, _ := syscall.UTF16FromString(s)
	out := make([]byte, len(u)*2)
	for i, v := range u {
		binary.LittleEndian.PutUint16(out[i*2:], v)
	}
	return out
}

func decodeSZ(b []byte) string {
	u := make([]uint16, 0, len(b)/2)
	for i := 0; i+1 < len(b); i += 2 {
		v := binary.LittleEndian.Uint16(b[i:])
		if v == 0 {
			break
		}
		u = append(u, v)
	}
	return syscall.UTF16ToString(u)
}

// ReadProxy reads the current user's WinINET proxy settings.
func ReadProxy() ProxyState {
	var st ProxyState
	key, err := openInetKey(keyQueryValue)
	if err != nil {
		return st
	}
	defer procRegCloseKey.Call(uintptr(key))
	if b, _, ok, err := queryValue(key, "ProxyEnable"); err == nil && ok && len(b) >= 4 {
		st.Enable = binary.LittleEndian.Uint32(b) != 0
	}
	if b, _, ok, err := queryValue(key, "ProxyServer"); err == nil && ok {
		st.Server = decodeSZ(b)
		st.HasServer = true
	}
	if b, _, ok, err := queryValue(key, "ProxyOverride"); err == nil && ok {
		st.Override = decodeSZ(b)
		st.HasOverride = true
	}
	return st
}

// ProxyPointsTo reports whether the current system proxy is enabled and points at host:port.
func ProxyPointsTo(host string, port int) bool {
	st := ReadProxy()
	return st.Enable && strings.EqualFold(strings.TrimSpace(st.Server), fmt.Sprintf("%s:%d", host, port))
}

// ApplyProxy points the user's system proxy at host:port.
func ApplyProxy(host string, port int, override string) error {
	key, err := openInetKey(keySetValue | keyQueryValue)
	if err != nil {
		return err
	}
	defer procRegCloseKey.Call(uintptr(key))
	if err := setValue(key, "ProxyEnable", regDWORD, []byte{1, 0, 0, 0}); err != nil {
		return err
	}
	if err := setValue(key, "ProxyServer", regSZ, utf16Bytes(fmt.Sprintf("%s:%d", host, port))); err != nil {
		return err
	}
	if override != "" {
		if err := setValue(key, "ProxyOverride", regSZ, utf16Bytes(override)); err != nil {
			return err
		}
	}
	notifyInet()
	return nil
}

// RestoreProxy writes a previously captured ProxyState back and reports every failure.
func RestoreProxy(st ProxyState) error {
	key, err := openInetKey(keySetValue | keyQueryValue)
	if err != nil {
		return err
	}
	defer procRegCloseKey.Call(uintptr(key))
	var errs []error
	enable := []byte{0, 0, 0, 0}
	if st.Enable {
		enable = []byte{1, 0, 0, 0}
	}
	if err := setValue(key, "ProxyEnable", regDWORD, enable); err != nil {
		errs = append(errs, err)
	}
	if st.HasServer && st.Server != "" {
		if err := setValue(key, "ProxyServer", regSZ, utf16Bytes(st.Server)); err != nil {
			errs = append(errs, err)
		}
	} else if err := deleteValue(key, "ProxyServer"); err != nil {
		errs = append(errs, err)
	}
	if st.HasOverride && st.Override != "" {
		if err := setValue(key, "ProxyOverride", regSZ, utf16Bytes(st.Override)); err != nil {
			errs = append(errs, err)
		}
	} else if err := deleteValue(key, "ProxyOverride"); err != nil {
		errs = append(errs, err)
	}
	notifyInet()
	return errors.Join(errs...)
}

func notifyInet() {
	procInternetSetOptionW.Call(0, uintptr(internetOptionSettingsChanged), 0, 0)
	procInternetSetOptionW.Call(0, uintptr(internetOptionRefresh), 0, 0)
}

// IsElevated reports whether the current process runs with administrator rights.
func IsElevated() bool {
	cmd := exec.Command("whoami", "/groups")
	HideWindow(cmd)
	out, err := cmd.Output()
	if err != nil {
		return false
	}
	text := strings.ToUpper(string(out))
	// S-1-16-12288 is the High Mandatory Level integrity SID.
	return bytes.Contains([]byte(text), []byte("S-1-16-12288"))
}

// HideWindow configures cmd so it never shows a console window.
func HideWindow(cmd *exec.Cmd) {
	if cmd.SysProcAttr == nil {
		cmd.SysProcAttr = &syscall.SysProcAttr{}
	}
	cmd.SysProcAttr.HideWindow = true
	cmd.SysProcAttr.CreationFlags |= 0x08000000 // CREATE_NO_WINDOW
}

// FreePort asks the OS for an unused TCP port on loopback.
func FreePort() (int, error) {
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, err
	}
	defer l.Close()
	return l.Addr().(*net.TCPAddr).Port, nil
}

// RequestStop asks a process to close normally; the caller falls back to Kill after a timeout.
func RequestStop(pid int) error {
	ctx, cancel := context.WithTimeout(context.Background(), 1500*time.Millisecond)
	defer cancel()
	cmd := exec.CommandContext(ctx, "taskkill", "/PID", strconv.Itoa(pid))
	HideWindow(cmd)
	return cmd.Run()
}

type jobBasicLimit struct {
	PerProcessUserTimeLimit int64
	PerJobUserTimeLimit     int64
	LimitFlags              uint32
	MinimumWorkingSetSize   uintptr
	MaximumWorkingSetSize   uintptr
	ActiveProcessLimit      uint32
	Affinity                uintptr
	PriorityClass           uint32
	SchedulingClass         uint32
}

type jobIOCounters struct {
	ReadOperationCount  uint64
	WriteOperationCount uint64
	OtherOperationCount uint64
	ReadTransferCount   uint64
	WriteTransferCount  uint64
	OtherTransferCount  uint64
}

type jobExtendedLimit struct {
	BasicLimitInformation jobBasicLimit
	IoInfo                jobIOCounters
	ProcessMemoryLimit    uintptr
	JobMemoryLimit        uintptr
	PeakProcessMemoryUsed uintptr
	PeakJobMemoryUsed     uintptr
}

// AssignToJob binds a child process to a Job Object that kills it when the
// engine exits. The returned release function must be called after the child exits.
func AssignToJob(pid int) (func(), error) {
	job, _, err := procCreateJobObjectW.Call(0, 0)
	if job == 0 {
		return nil, fmt.Errorf("CreateJobObjectW: %v", err)
	}
	var info jobExtendedLimit
	info.BasicLimitInformation.LimitFlags = jobLimitKillOnClose
	ok, _, setErr := procSetInformationJobObj.Call(job, jobObjectExtendedInfo, uintptr(unsafe.Pointer(&info)), unsafe.Sizeof(info))
	if ok == 0 {
		procCloseHandle.Call(job)
		return nil, fmt.Errorf("SetInformationJobObject: %v", setErr)
	}
	handle, _, openErr := procOpenProcess.Call(processSetQuota|processTerminate|processQueryLimitedInf, 0, uintptr(uint32(pid)))
	if handle == 0 {
		procCloseHandle.Call(job)
		return nil, fmt.Errorf("OpenProcess: %v", openErr)
	}
	assigned, _, assignErr := procAssignProcessToJobObj.Call(job, handle)
	procCloseHandle.Call(handle)
	if assigned == 0 {
		procCloseHandle.Call(job)
		return nil, fmt.Errorf("AssignProcessToJobObject: %v", assignErr)
	}
	return func() { procCloseHandle.Call(job) }, nil
}

// AcquireSingleInstance takes a named mutex derived from lockPath.
func AcquireSingleInstance(lockPath string) (func(), bool, error) {
	sum := sha256.Sum256([]byte(strings.ToLower(strings.ReplaceAll(lockPath, "/", `\`))))
	name, err := syscall.UTF16PtrFromString(`Local\LumenEngine-` + hex.EncodeToString(sum[:16]))
	if err != nil {
		return nil, false, err
	}
	handle, _, lastErr := procCreateMutexW.Call(0, 0, uintptr(unsafe.Pointer(name)))
	if handle == 0 {
		return nil, false, fmt.Errorf("CreateMutexW: %v", lastErr)
	}
	if errors.Is(lastErr, syscall.ERROR_ALREADY_EXISTS) {
		procCloseHandle.Call(handle)
		return func() {}, false, nil
	}
	return func() { procCloseHandle.Call(handle) }, true, nil
}

// ProcessAlive reports whether a process with pid is still running.
func ProcessAlive(pid int) bool {
	if pid <= 0 {
		return false
	}
	handle, _, _ := procOpenProcess.Call(processQueryLimitedInf, 0, uintptr(uint32(pid)))
	if handle == 0 {
		return false
	}
	procCloseHandle.Call(handle)
	return true
}
