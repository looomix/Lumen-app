//go:build windows

// Package winsys contains small Windows-only helpers: registry access, WinINet
// notifications, elevation checks and hidden process spawning. It uses only the
// Go standard library so the desktop build has no external dependencies.
package winsys

import (
	"bytes"
	"encoding/binary"
	"fmt"
	"net"
	"os/exec"
	"strings"
	"syscall"
	"unsafe"
)

var (
	advapi32               = syscall.NewLazyDLL("advapi32.dll")
	procRegOpenKeyExW      = advapi32.NewProc("RegOpenKeyExW")
	procRegQueryValueExW   = advapi32.NewProc("RegQueryValueExW")
	procRegSetValueExW     = advapi32.NewProc("RegSetValueExW")
	procRegDeleteValueW    = advapi32.NewProc("RegDeleteValueW")
	procRegCloseKey        = advapi32.NewProc("RegCloseKey")
	wininet                = syscall.NewLazyDLL("wininet.dll")
	procInternetSetOptionW = wininet.NewProc("InternetSetOptionW")
)

const (
	hkeyCurrentUser = syscall.HKEY_CURRENT_USER
	keySetValue     = 0x0002
	keyQueryValue   = 0x0001
	regSZ           = 1
	regDWORD        = 4

	internetOptionRefresh         = 37
	internetOptionSettingsChanged = 39
)

// ProxyState is a snapshot of the per-user WinINET proxy configuration.
type ProxyState struct {
	Enable   bool
	Server   string
	Override string
	HasServer   bool
	HasOverride bool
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
	if r != 0 {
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

// RestoreProxy writes a previously captured ProxyState back.
func RestoreProxy(st ProxyState) error {
	key, err := openInetKey(keySetValue | keyQueryValue)
	if err != nil {
		return err
	}
	defer procRegCloseKey.Call(uintptr(key))
	if st.Enable {
		_ = setValue(key, "ProxyEnable", regDWORD, []byte{1, 0, 0, 0})
	} else {
		_ = setValue(key, "ProxyEnable", regDWORD, []byte{0, 0, 0, 0})
	}
	if st.HasServer && st.Server != "" {
		_ = setValue(key, "ProxyServer", regSZ, utf16Bytes(st.Server))
	} else {
		_ = deleteValue(key, "ProxyServer")
	}
	if st.HasOverride && st.Override != "" {
		_ = setValue(key, "ProxyOverride", regSZ, utf16Bytes(st.Override))
	} else {
		_ = deleteValue(key, "ProxyOverride")
	}
	notifyInet()
	return nil
}

func notifyInet() {
	procInternetSetOptionW.Call(0, uintptr(internetOptionSettingsChanged), 0, 0)
	procInternetSetOptionW.Call(0, uintptr(internetOptionRefresh), 0, 0)
}

// IsElevated reports whether the current process runs with administrator rights.
func IsElevated() bool {
	cmd := exec.Command("whoami", "/groups")
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: 0x08000000}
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