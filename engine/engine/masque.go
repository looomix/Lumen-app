package engine

import (
	"context"
	"crypto/tls"
	"errors"
	"fmt"
	"net"
	"net/http"
	"os"
	"sync"
	"sync/atomic"
	"time"

	connectip "github.com/Diniboy1123/connect-ip-go"
	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
	"github.com/yosida95/uritemplate/v3"
	"golang.org/x/net/http2"
	"golang.org/x/sys/unix"
)

// connectTemplate is the CONNECT-IP request URI template; Cloudflare accepts only this value.
var connectTemplate = uritemplate.MustNew(connectURI)

// connectHost is the CONNECT URI hostname and the SNI required by the H2 gateway.
var connectHost = mustHost(connectURI)

func mustHost(raw string) string {
	for i := 0; i < len(raw)-2; i++ {
		if raw[i] == '/' && raw[i+1] == '/' && raw[i+2] == '/' {
			rest := raw[i+3:]
			for j := 0; j < len(rest); j++ {
				if rest[j] == '/' || rest[j] == ':' {
					return rest[:j]
				}
			}
			return rest
		}
	}
	return raw
}

// masqueTunnel represents an established CONNECT-IP channel.
type masqueTunnel struct {
	ip      *connectip.Conn
	closeMu sync.Once
	cleanup []func()
}

func (t *masqueTunnel) close() {
	t.closeMu.Do(func() {
		if t.ip != nil {
			_ = t.ip.Close()
		}
		for _, fn := range t.cleanup {
			fn()
		}
	})
}

// tcpFdPool hands out one fresh protected, unconnected TCP socket per dial.
//
// A connected socket cannot be reused for another destination, and dup'ing the same fd
// shares its connection state. Kotlin therefore pre-creates a pool of VpnService.protect()ed
// sockets and the engine consumes a new one for every TCP candidate.
type tcpFdPool struct {
	fds  []int
	next atomic.Int32
}

func newTCPFdPool(fds []int) *tcpFdPool {
	if fds == nil {
		return nil
	}
	clean := make([]int, 0, len(fds))
	for _, fd := range fds {
		if fd >= 0 {
			clean = append(clean, fd)
		}
	}
	return &tcpFdPool{fds: clean}
}

// take returns the next protected fd. A nil pool means no protected sockets are configured
// (desktop/test path), so -1 lets the caller fall back to net.Dialer. An exhausted pool is
// an error rather than an unprotected dial, which would be captured by our own TUN.
func (p *tcpFdPool) take() (int, error) {
	if p == nil {
		return -1, nil
	}
	i := int(p.next.Add(1)) - 1
	if i >= len(p.fds) {
		return -1, errors.New("protected TCP socket pool exhausted")
	}
	return p.fds[i], nil
}

// dialMasque dials according to the protocol.
//
// udpFd / tcpFd are transport sockets already protected by Kotlin (-1 means absent):
// On Android the VpnService TUN captures all traffic, so the tunnel sockets must first
// be protected onto the physical network; otherwise handshake packets are swallowed by our own TUN.
// When an fd is passed the engine only dups and never owns it; otherwise it creates its own socket (desktop tests).
//
// The TCP fd is an unconnected protected socket; the engine connects it to the concrete gateway here:
// The previous version pre-connected to 198.2:443 in Kotlin, so H2 could only use that gateway/port.
func dialMasque(ctx context.Context, tlsCfg *tls.Config, a attempt, sni string, udpFd, tcpFd int) (*masqueTunnel, error) {
	if a.useH2 {
		tcp, ok := a.addr().(*net.TCPAddr)
		if !ok || tcp == nil {
			return nil, errors.New("H2 requires a TCP endpoint")
		}
		return dialH2(ctx, tlsCfg, tcp, sni, tcpFd)
	}
	udp, ok := a.addr().(*net.UDPAddr)
	if !ok || udp == nil {
		return nil, errors.New("H3 requires a UDP endpoint")
	}
	return dialH3(ctx, tlsCfg, udp, sni, udpFd)
}

// dupFd duplicates an fd for the engine's exclusive use. Java's ParcelFileDescriptor still owns the original,
// and the engine only touches its copy, so neither closes the other's fd (fdsan aborts on cross-owner closes).
func dupFd(fd int, name string) (*os.File, error) {
	d, err := unix.Dup(fd)
	if err != nil {
		return nil, err
	}
	return os.NewFile(uintptr(d), name), nil
}

// tuneUDP enlarges the UDP socket send/receive buffers.
//
// On high-latency links (200ms+) the default buffer is only tens of KB and a burst drops packets in the kernel;
// Cubic then treats those drops as congestion and shrinks the window, making throughput degrade.
func tuneUDP(pc net.PacketConn) {
	u, ok := pc.(*net.UDPConn)
	if !ok {
		return
	}
	const buf = 4 << 20
	_ = u.SetReadBuffer(buf)
	_ = u.SetWriteBuffer(buf)
}

// udpPacketConn returns the UDP socket for this dial. External fds are re-duped each time,
// so one failure cannot break the socket needed for later attempts.
func udpPacketConn(fd int) (net.PacketConn, func(), error) {
	if fd < 0 {
		// Let the kernel pick a random local port to avoid a fixed source-port fingerprint and conflicts
		c, err := net.ListenUDP("udp", &net.UDPAddr{IP: net.IPv4zero, Port: 0})
		if err != nil {
			return nil, nil, fmt.Errorf("udp listen: %v", err)
		}
		tuneUDP(c)
		return c, func() { _ = c.Close() }, nil
	}
	// Must dup first: wrapping the Java fd in os.File and closing it
	// would close ParcelFileDescriptor's fd and bionic fdsan would abort the process.
	f, err := dupFd(fd, "lumen-udp")
	if err != nil {
		return nil, nil, fmt.Errorf("dup udp fd %d: %v", fd, err)
	}
	pc, err := net.FilePacketConn(f)
	_ = f.Close() // FilePacketConn dups again internally; this closes only our copy
	if err != nil {
		return nil, nil, fmt.Errorf("attach udp fd %d: %v", fd, err)
	}
	tuneUDP(pc)
	return pc, func() { _ = pc.Close() }, nil
}

func h3Config() *quic.Config {
	return &quic.Config{
		EnableDatagrams: true,
		KeepAlivePeriod: 15 * time.Second,
		// Enlarge the Initial packet and stream/connection receive windows: defaults at 200ms RTT cap
		// single-stream throughput at about 20Mbps, worse with TCP inside the tunnel.
		InitialPacketSize:              1350,
		InitialStreamReceiveWindow:     2 << 20,
		MaxStreamReceiveWindow:         8 << 20,
		InitialConnectionReceiveWindow: 8 << 20,
		MaxConnectionReceiveWindow:     16 << 20,
		HandshakeIdleTimeout:           5 * time.Second,
		MaxIdleTimeout:                 30 * time.Second,
		// BBR: see bbr_sender.go in third_party/quic-go. Stock quic-go only has Cubic,
		// which keeps shrinking the window under random loss on international links.
		CongestionControl: "bbr",
	}
}

func dialH3(ctx context.Context, parent *tls.Config, ep *net.UDPAddr, sni string, udpFd int) (*masqueTunnel, error) {
	pc, closePC, err := udpPacketConn(udpFd)
	if err != nil {
		return nil, err
	}
	tlsCfg := parent.Clone()
	if sni != "" {
		tlsCfg.ServerName = sni
	}
	// ConnectionIDLength must be set explicitly, otherwise the backend occasionally closes with PROTOCOL_VIOLATION
	qtr := &quic.Transport{Conn: pc, ConnectionIDLength: 20}
	qcfg := h3Config()

	conn, err := qtr.Dial(ctx, ep, tlsCfg, qcfg)
	if err != nil {
		closePC()
		return nil, fmt.Errorf("quic dial %s: %v", ep, err)
	}

	tr := &http3.Transport{
		EnableDatagrams: true,
		AdditionalSettings: map[uint64]uint64{
			// SETTINGS_H3_DATAGRAM_00, the deprecated ID the official client still sends
			0x276: 1,
		},
		DisableCompression: true,
	}

	ipConn, rsp, err := connectip.Dial(ctx, tr.NewClientConn(conn), connectTemplate, "cf-connect-ip",
		http.Header{"User-Agent": []string{""}}, true)
	if err != nil {
		_ = tr.Close()
		_ = conn.CloseWithError(0, "connect-ip dial failed")
		closePC()
		return nil, fmt.Errorf("connect-ip(h3): %v", err)
	}
	if rsp.StatusCode != http.StatusOK {
		_ = ipConn.Close()
		_ = tr.Close()
		_ = conn.CloseWithError(0, "bad status")
		closePC()
		return nil, fmt.Errorf("connect-ip(h3) HTTP %s", rsp.Status)
	}

	return &masqueTunnel{
		ip: ipConn,
		cleanup: []func(){
			func() { _ = tr.Close() },
			func() { _ = conn.CloseWithError(0, "closed") },
			closePC,
		},
	}, nil
}

func dialH2(ctx context.Context, parent *tls.Config, ep *net.TCPAddr, sni string, tcpFd int) (*masqueTunnel, error) {
	cfg := parent.Clone()
	cfg.NextProtos = []string{"h2"}
	// The H2 gateway only accepts the CONNECT target hostname as SNI (measured: consumer-masque.* is reset),
	// while the certificate is still verified by public-key pinning, independent of hostname. Rotation uses candidate SNIs.
	if sni == "" {
		sni = connectHost
	}
	cfg.ServerName = sni

	var raw net.Conn
	var err error
	if tcpFd >= 0 {
		raw, err = connectTCPFd(ctx, tcpFd, ep, dialBudget)
		if err != nil {
			return nil, fmt.Errorf("connect tcp fd %d -> %s: %v", tcpFd, ep, err)
		}
	} else {
		d := &net.Dialer{Timeout: 8 * time.Second}
		raw, err = d.DialContext(ctx, "tcp", ep.String())
		if err != nil {
			return nil, fmt.Errorf("tcp dial %s: %v", ep, err)
		}
	}

	tc := tls.Client(raw, cfg)
	if err := tc.HandshakeContext(ctx); err != nil {
		_ = raw.Close()
		return nil, fmt.Errorf("tls handshake: %v", err)
	}

	var (
		connMu   sync.Mutex
		liveConn net.Conn = tc
	)
	tr := &http2.Transport{
		DialTLSContext: func(ctx context.Context, _, _ string, _ *tls.Config) (net.Conn, error) {
			connMu.Lock()
			defer connMu.Unlock()
			if liveConn == nil {
				return nil, errors.New("H2 connection closed")
			}
			return liveConn, nil
		},
	}

	client := &http.Client{Transport: tr}
	headers := http.Header{
		"User-Agent":       []string{""},
		"cf-connect-proto": []string{"cf-connect-ip"},
		"pq-enabled":       []string{"false"},
	}

	ipConn, rsp, err := connectip.DialH2(ctx, client, connectTemplate, headers)
	if err != nil {
		_ = tc.Close()
		return nil, fmt.Errorf("connect-ip(h2): %v", err)
	}
	if rsp.StatusCode != http.StatusOK {
		_ = ipConn.Close()
		_ = tc.Close()
		return nil, fmt.Errorf("connect-ip(h2) HTTP %s", rsp.Status)
	}

	return &masqueTunnel{
		ip: ipConn,
		cleanup: []func(){
			func() {
				connMu.Lock()
				liveConn = nil
				connMu.Unlock()
				_ = tc.Close()
			},
		},
	}, nil
}

// connectTCPFd performs a non-blocking connect on a protected but unconnected socket.
//
// This lets H2 switch to any gateway/port while the socket stays protected by VpnService.protect():
// protection must happen before connect and is done by Kotlin; the engine chooses the destination.
func isIPv6Socket(fd int) bool {
	if sa, err := unix.Getsockname(fd); err == nil {
		_, ok := sa.(*unix.SockaddrInet6)
		return ok
	}
	return false
}

func connectTCPFd(ctx context.Context, fd int, ep *net.TCPAddr, budget time.Duration) (net.Conn, error) {
	if d, ok := ctx.Deadline(); ok {
		if left := time.Until(d); left < budget {
			budget = left
		}
	}
	if budget <= 0 {
		return nil, context.DeadlineExceeded
	}

	d, err := unix.Dup(fd)
	if err != nil {
		return nil, err
	}
	if err := unix.SetNonblock(d, true); err != nil {
		_ = unix.Close(d)
		return nil, err
	}

	var sa unix.Sockaddr
	ip4 := ep.IP.To4()
	ip16 := ep.IP.To16()
	// Java sockets on Android are created as dual-stack AF_INET6 sockets, while a plain
	// SockaddrInet4 connect on an AF_INET6 socket fails with EINVAL. Match the address
	// family to the socket and use an IPv4-mapped address for IPv4 destinations.
	if isIPv6Socket(d) {
		if ip4 != nil {
			s := &unix.SockaddrInet6{Port: ep.Port}
			s.Addr[10] = 0xff
			s.Addr[11] = 0xff
			copy(s.Addr[12:], ip4)
			sa = s
		} else if ip16 != nil {
			s := &unix.SockaddrInet6{Port: ep.Port}
			copy(s.Addr[:], ip16)
			sa = s
		}
	} else {
		if ip4 != nil {
			s := &unix.SockaddrInet4{Port: ep.Port}
			copy(s.Addr[:], ip4)
			sa = s
		} else if ip16 != nil {
			s := &unix.SockaddrInet6{Port: ep.Port}
			copy(s.Addr[:], ip16)
			sa = s
		}
	}
	if sa == nil {
		_ = unix.Close(d)
		return nil, errors.New("invalid TCP destination address")
	}

	err = unix.Connect(d, sa)
	if err != nil && !errors.Is(err, unix.EINPROGRESS) && !errors.Is(err, unix.EALREADY) && !errors.Is(err, unix.EINTR) {
		_ = unix.Close(d)
		return nil, err
	}

	deadline := time.Now().Add(budget)
	for {
		if err := ctx.Err(); err != nil {
			_ = unix.Close(d)
			return nil, err
		}
		fds := []unix.PollFd{{Fd: int32(d), Events: unix.POLLOUT}}
		_, perr := unix.Poll(fds, 50)
		if perr != nil && !errors.Is(perr, unix.EINTR) {
			_ = unix.Close(d)
			return nil, perr
		}
		if fds[0].Revents&(unix.POLLOUT|unix.POLLERR|unix.POLLHUP) != 0 {
			soErr, gerr := unix.GetsockoptInt(d, unix.SOL_SOCKET, unix.SO_ERROR)
			if gerr != nil {
				_ = unix.Close(d)
				return nil, gerr
			}
			if soErr != 0 {
				_ = unix.Close(d)
				return nil, fmt.Errorf("tcp connect: %v", unix.Errno(soErr))
			}
			break
		}
		if time.Now().After(deadline) {
			_ = unix.Close(d)
			return nil, errors.New("tcp connect timeout")
		}
	}

	f := os.NewFile(uintptr(d), "lumen-tcp")
	c, ferr := net.FileConn(f)
	_ = f.Close() // FileConn dups again internally
	if ferr != nil {
		return nil, ferr
	}
	return c, nil
}
