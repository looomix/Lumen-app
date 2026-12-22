package engine

// WireGuard channel: runs wireguard-go directly inside this engine.
//
// Why libwg-go (wireguard-android's .so) is no longer linked separately:
// Two Go runtimes in one process are officially unsupported; their SIGSEGV handlers overwrite each other
// and the second-loaded runtime always hits signal 11 (reproduced on device: crash within 30ms in wgTurnOn).
// Now the whole app has a single liblumenengine runtime and all three channels share one process.

import (
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"golang.org/x/sys/unix"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun"
)

const (
	wgDialBudget = 7 * time.Second // budget from Up to first handshake completion; on timeout Kotlin supplies a new socket
	wgStatEvery  = 1 * time.Second // stats interval
	wgHandshake  = 25              // persistent keepalive, seconds
)

type wgProfile struct {
	PrivateKey    string `json:"privateKey"`
	PeerPublicKey string `json:"peerPublicKey"`
	Endpoint      string `json:"endpoint"`
}

func parseWgProfile(raw string) (*wgProfile, error) {
	if strings.TrimSpace(raw) == "" {
		return nil, errors.New("WireGuard profile is empty (no WARP account registered yet)")
	}
	var p wgProfile
	if err := json.Unmarshal([]byte(raw), &p); err != nil {
		return nil, errors.New("failed to parse WireGuard profile: " + err.Error())
	}
	if _, err := keyToHex(p.PrivateKey); err != nil {
		return nil, errors.New("invalid private key: " + err.Error())
	}
	if _, err := keyToHex(p.PeerPublicKey); err != nil {
		return nil, errors.New("invalid peer public key: " + err.Error())
	}
	return &p, nil
}

// keyToHex converts a WireGuard base64 key to the 64-char hex uapi expects.
func keyToHex(b64 string) (string, error) {
	raw, err := base64.StdEncoding.DecodeString(strings.TrimSpace(b64))
	if err != nil {
		return "", err
	}
	if len(raw) != 32 {
		return "", fmt.Errorf("length %d, expected 32 bytes", len(raw))
	}
	return hex.EncodeToString(raw), nil
}

// resolveEndpoint normalises "host:port" to a usable ip:port.
// The endpoint returned by registration is often a hostname (engage.cloudflareclient.com:2408),
// while wireguard-go's uapi only accepts IPs, so resolve it once here.
func resolveEndpoint(raw string) (string, error) {
	if raw == "" {
		return "", errors.New("endpoint is empty")
	}
	if !strings.Contains(raw, ":") {
		raw += ":2408"
	}
	host, port, err := net.SplitHostPort(raw)
	if err != nil {
		return "", err
	}
	if ip := net.ParseIP(host); ip != nil {
		return ip.String() + ":" + port, nil
	}
	ips, err := net.LookupIP(host)
	if err != nil || len(ips) == 0 {
		return "", fmt.Errorf("failed to resolve endpoint %s", host)
	}
	for _, ip := range ips {
		if v4 := ip.To4(); v4 != nil {
			return v4.String() + ":" + port, nil
		}
	}
	return ips[0].String() + ":" + port, nil
}

type wgSession struct {
	dev      *device.Device
	bind     conn.Bind
	endpoint string
	up       atomic.Int64
	down     atomic.Int64

	startOnce sync.Once
	startErr  error
	stopOnce  sync.Once
	quit      chan struct{}
	stopped   chan struct{}
}

// protectBind creates the underlying UDP socket early so Kotlin can call VpnService.protect()
// before the handshake. wireguard-go normally opens the port inside Up() and
// immediately sends the first handshake packet, leaving Android no chance to protect it,
// so unprotected handshake packets are swallowed by our TUN (tx spikes, rx barely moves).
type protectBind struct {
	inner conn.Bind

	mu      sync.Mutex
	pre     bool // socket already created by preOpen
	adopted bool // handed over to wireguard-go
	fns     []conn.ReceiveFunc
	port    uint16
}

func (b *protectBind) preOpen() error {
	fns, port, err := b.inner.Open(0)
	if err != nil {
		return err
	}
	b.mu.Lock()
	b.pre, b.adopted = true, false
	b.fns, b.port = fns, port
	b.mu.Unlock()
	return nil
}

func (b *protectBind) Open(uport uint16) ([]conn.ReceiveFunc, uint16, error) {
	b.mu.Lock()
	if b.pre && !b.adopted {
		b.adopted = true
		fns, port := b.fns, b.port
		b.mu.Unlock()
		return fns, port, nil
	}
	b.mu.Unlock()
	return b.inner.Open(uport)
}

// Close: device.Up() calls Close then Open on the bind. The pre-opened socket must not really close here,
// otherwise the ipv4/ipv6 handles are zeroed and the next Send fails with EAFNOSUPPORT.
func (b *protectBind) Close() error {
	b.mu.Lock()
	if b.pre && !b.adopted {
		b.mu.Unlock()
		return nil
	}
	b.mu.Unlock()
	return b.inner.Close()
}
func (b *protectBind) SetMark(mark uint32) error { return b.inner.SetMark(mark) }
func (b *protectBind) BatchSize() int            { return b.inner.BatchSize() }

func (b *protectBind) Send(bufs [][]byte, ep conn.Endpoint) error {
	return b.inner.Send(bufs, ep)
}

func (b *protectBind) ParseEndpoint(s string) (conn.Endpoint, error) {
	return b.inner.ParseEndpoint(s)
}

func (b *protectBind) PeekLookAtSocketFd4() (int, error) {
	if p, ok := b.inner.(conn.PeekLookAtSocketFd); ok {
		return p.PeekLookAtSocketFd4()
	}
	return 0, errors.New("PeekLookAtSocketFd4 is not supported")
}

func (b *protectBind) PeekLookAtSocketFd6() (int, error) {
	if p, ok := b.inner.(conn.PeekLookAtSocketFd); ok {
		return p.PeekLookAtSocketFd6()
	}
	return 0, errors.New("PeekLookAtSocketFd6 is not supported")
}

var (
	wgMu   sync.Mutex
	wgCur  *wgSession
	wgLogs = &device.Logger{
		Verbosef: func(string, ...any) {},
		Errorf: func(format string, args ...any) {
			logln("wg: "+format, args...)
		},
	}
)

// startWireGuard establishes and supervises a WireGuard channel.
// fd is the TUN created by Android VpnService; override is the endpoint to use (empty means the profile one).
func startWireGuard(fd, mtu int, profileJSON, override string) error {
	prof, err := parseWgProfile(profileJSON)
	if err != nil {
		return err
	}
	endpoint := override
	if endpoint == "" {
		endpoint = prof.Endpoint
	}
	addr, err := resolveEndpoint(endpoint)
	if err != nil {
		return err
	}
	if mtu <= 0 {
		mtu = defaultMTU
	}

	// Dup the fd before handing it to wireguard-go: tunnel lifetime must not close the system-owned TUN.
	dupFd, err := unix.Dup(fd)
	if err != nil {
		return errors.New("dup tun fd: " + err.Error())
	}
	tunDev, tunName, err := tun.CreateUnmonitoredTUNFromFD(dupFd)
	if err != nil {
		_ = unix.Close(dupFd)
		return errors.New("failed to adopt TUN: " + err.Error())
	}

	// Keep the bind handle: Android must call VpnService.protect() on wireguard's own UDP socket,
	// otherwise its handshake packets loop back through our TUN (tx jumps to tens of MB instantly).
	bindInst := &protectBind{inner: conn.NewDefaultBind()}
	dev := device.NewDevice(tunDev, bindInst, wgLogs)

	privHex, _ := keyToHex(prof.PrivateKey)
	pubHex, _ := keyToHex(prof.PeerPublicKey)
	cfg := strings.Join([]string{
		"private_key=" + privHex,
		"listen_port=0",
		"public_key=" + pubHex,
		"endpoint=" + addr,
		"allowed_ip=0.0.0.0/0",
		"allowed_ip=::/0",
		"persistent_keepalive_interval=" + strconv.Itoa(wgHandshake),
		"",
	}, "\n")
	if err := dev.IpcSet(cfg); err != nil {
		dev.Close()
		return errors.New("failed to apply WireGuard config: " + err.Error())
	}
	// Create the UDP socket first (not Up yet, sends nothing) so Kotlin can protect it.
	if err := bindInst.preOpen(); err != nil {
		dev.Close()
		return errors.New("failed to bind WireGuard socket: " + err.Error())
	}

	s := &wgSession{dev: dev, bind: bindInst, endpoint: addr, quit: make(chan struct{}), stopped: make(chan struct{})}
	wgMu.Lock()
	prev := wgCur
	wgCur = s
	wgMu.Unlock()
	if prev != nil {
		prev.stop()
	}

	setPhase(phaseConnecting, "wg "+addr)
	logln("engine start: mode=wg endpoint=%s tun=%s mtu=%d", addr, tunName, mtu)
	// Kotlin calls wgStartIO() after protecting; if nobody does, start by itself after 3 seconds.
	go func() {
		select {
		case <-time.After(3 * time.Second):
			_ = s.startIO()
		case <-s.quit:
		}
	}()
	return nil
}

// startIO brings the device up: wireguard-go sends handshakes only after Up.
func (s *wgSession) startIO() error {
	s.startOnce.Do(func() {
		if err := s.dev.Up(); err != nil {
			s.startErr = err
			setPhase(phaseError, "cannot start WireGuard: "+err.Error())
			logln("session failed: wg up: %v", err)
			return
		}
		go s.run()
	})
	return s.startErr
}

func (s *wgSession) run() {
	defer close(s.stopped)

	// Only a completed handshake counts as connected: wireguard-go does not notify us, so poll uapi last_handshake_time.
	deadline := time.Now().Add(wgDialBudget)
	connected := false
	for time.Now().Before(deadline) {
		if hs, ok := s.handshakeUnix(); ok && hs > 0 {
			connected = true
			break
		}
		select {
		case <-s.quit:
			return
		case <-time.After(250 * time.Millisecond):
		}
	}
	if !connected {
		s.dev.Close()
		setPhase(phaseError, "wg handshake timed out "+s.endpoint)
		logln("session failed: wg handshake timeout %s", s.endpoint)
		return
	}

	setPhase(phaseConnected, "wg "+s.endpoint)
	logln("connected wg %s", s.endpoint)

	ticker := time.NewTicker(wgStatEvery)
	defer ticker.Stop()
	for {
		select {
		case <-s.quit:
			return
		case <-ticker.C:
			s.refreshStats()
		}
	}
}

func (s *wgSession) refreshStats() {
	raw, err := s.dev.IpcGet()
	if err != nil {
		return
	}
	var tx, rx int64
	for _, line := range strings.Split(raw, "\n") {
		if v, ok := strings.CutPrefix(line, "tx_bytes="); ok {
			n, _ := strconv.ParseInt(v, 10, 64)
			if n > tx {
				tx = n
			}
		}
		if v, ok := strings.CutPrefix(line, "rx_bytes="); ok {
			n, _ := strconv.ParseInt(v, 10, 64)
			if n > rx {
				rx = n
			}
		}
	}
	s.up.Store(tx)
	s.down.Store(rx)
}

func (s *wgSession) handshakeUnix() (int64, bool) {
	raw, err := s.dev.IpcGet()
	if err != nil {
		return 0, false
	}
	for _, line := range strings.Split(raw, "\n") {
		if v, ok := strings.CutPrefix(line, "last_handshake_time_sec="); ok {
			n, err := strconv.ParseInt(v, 10, 64)
			if err == nil && n > 0 {
				return n, true
			}
		}
	}
	return 0, false
}

func (s *wgSession) stop() {
	s.stopOnce.Do(func() {
		close(s.quit)
		s.dev.Close()
	})
}

// stopWireGuard closes the current WireGuard session (idempotent).
func stopWireGuard() {
	wgMu.Lock()
	s := wgCur
	wgCur = nil
	wgMu.Unlock()
	if s != nil {
		s.stop()
	}
}

// wgSocketFds returns wireguard's two UDP socket fds (IPv4/IPv6)
// so Kotlin can call VpnService.protect(). Returns 0 when unavailable.
func wgSocketFds() (int, int) {
	wgMu.Lock()
	s := wgCur
	wgMu.Unlock()
	if s == nil || s.bind == nil {
		return 0, 0
	}
	peek, ok := s.bind.(conn.PeekLookAtSocketFd)
	if !ok {
		return 0, 0
	}
	fd4, err4 := peek.PeekLookAtSocketFd4()
	fd6, err6 := peek.PeekLookAtSocketFd6()
	if err4 != nil {
		fd4 = 0
	}
	if err6 != nil {
		fd6 = 0
	}
	return fd4, fd6
}

// WgFds is exported to JNI.
func WgFds() (int, int) { return wgSocketFds() }

// WgStartIO is exported to JNI: Kotlin calls it after VpnService.protect() to start handshaking.
func WgStartIO() error {
	wgMu.Lock()
	s := wgCur
	wgMu.Unlock()
	if s == nil {
		return errors.New("no WireGuard session")
	}
	return s.startIO()
}

// wgStats returns cumulative sent/received bytes for the current WireGuard session.
func wgStats() (int64, int64, bool) {
	wgMu.Lock()
	s := wgCur
	wgMu.Unlock()
	if s == nil {
		return 0, 0, false
	}
	s.refreshStats()
	return s.up.Load(), s.down.Load(), true
}
