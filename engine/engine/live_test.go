//go:build linux

package engine

import (
	"context"
	"encoding/binary"
	"net"
	"os"
	"sync"
	"testing"
	"time"
)

/*
live_test.go contains tests that need a real network and are skipped by default:

	LUMEN_LIVE=1 go test ./engine -run TestLiveTunnel -v -timeout 120s
	LUMEN_LIVE=1 LUMEN_SCAN=1 go test ./engine -run TestLiveScan -v -timeout 180s

They verify not just a successful handshake but a working data plane: handshake OK with no data
is the most common failure mode; trusting CONNECT 200 alone would misreport connected.
The criterion is sending a TCP SYN to 1.1.1.1:443 inside the tunnel and receiving a SYN-ACK.

The first run registers a new device and logs the profile; set LUMEN_PROFILE=<json> to reuse one.
*/

func liveProfile(t *testing.T) *Profile {
	t.Helper()
	if raw := os.Getenv("LUMEN_PROFILE"); raw != "" {
		p, err := parseProfile(raw)
		if err != nil {
			t.Fatalf("failed to parse profile: %v", err)
		}
		return p
	}
	raw, err := Register()
	if err != nil {
		t.Fatalf("registration failed: %v", err)
	}
	t.Logf("new profile (save and reuse): %s", raw)
	p, err := parseProfile(raw)
	if err != nil {
		t.Fatalf("failed to parse profile: %v", err)
	}
	return p
}

func TestLiveTunnel(t *testing.T) {
	if os.Getenv("LUMEN_LIVE") != "1" {
		t.Skip("set LUMEN_LIVE=1 to run real-network tests")
	}
	prof := liveProfile(t)
	tlsCfg, err := prof.newTLSConfig()
	if err != nil {
		t.Fatalf("TLS config failed: %v", err)
	}
	src := net.ParseIP(stripPrefix(prof.AddrV4))
	if src == nil {
		t.Fatalf("profile has no IPv4 address")
	}

	cases := []struct {
		name string
		a    attempt
	}{
		{"H3/UDP443", attempt{ip: ingressV4[0], port: 443, sni: connectSNI}},
		{"H2/TCP443", attempt{useH2: true, ip: ingressV4[0], port: 443, sni: connectHost}},
	}

	for _, c := range cases {
		ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
		tn, err := dialMasque(ctx, tlsCfg, c.a, c.a.sni, -1, -1)
		if err != nil {
			cancel()
			t.Errorf("%s failed to connect: %v", c.name, err)
			continue
		}

		ok := probeDataPlane(t, tn, src)
		cancel()
		tn.close()
		if !ok {
			t.Errorf("%s data plane does not work", c.name)
			continue
		}
		t.Logf("%s connected and data plane works", c.name)
	}
}

// TestLiveScan probes candidate gateways one by one to confirm the built-in pool instead of guessing.
func TestLiveScan(t *testing.T) {
	if os.Getenv("LUMEN_SCAN") != "1" {
		t.Skip("set LUMEN_SCAN=1 to run the gateway scan")
	}
	prof := liveProfile(t)
	tlsCfg, err := prof.newTLSConfig()
	if err != nil {
		t.Fatalf("TLS config failed: %v", err)
	}

	ips := []string{"162.159.198.1", "162.159.198.2", "162.159.199.1", "162.159.199.2"}
	for _, ip := range ips {
		for _, useH2 := range []bool{false, true} {
			a := attempt{useH2: useH2, ip: ip, port: 443, sni: sniFor(useH2)}
			ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
			tn, err := dialMasque(ctx, tlsCfg, a, a.sni, -1, -1)
			cancel()
			if err != nil {
				t.Logf("%-16s %s failed: %v", ip, protoName(a), err)
				continue
			}
			t.Logf("%-16s %s connected", ip, protoName(a))
			tn.close()
		}
	}
}

// probeDataPlane sends a TCP SYN inside the tunnel; a SYN-ACK proves the bidirectional data plane works.
func probeDataPlane(t *testing.T, tn *masqueTunnel, src net.IP) bool {
	t.Helper()

	recv := make(chan []byte, 16)
	var once sync.Once
	stop := make(chan struct{})
	go func() {
		for {
			pkt, err := tn.ip.ReadPacketZeroCopy(true)
			if err != nil {
				once.Do(func() { close(recv) })
				return
			}
			if len(pkt) >= 20 && pkt[0]>>4 == 4 && pkt[9] == 6 {
				dup := make([]byte, len(pkt))
				copy(dup, pkt)
				select {
				case recv <- dup:
				default:
				}
			}
			select {
			case <-stop:
				return
			default:
			}
		}
	}()
	defer close(stop)

	syn := tcpSynPacket(src, net.IPv4(1, 1, 1, 1), 443)
	if _, err := tn.ip.WritePacketBuffer(syn, 0, len(syn)); err != nil {
		t.Logf("failed to send SYN: %v", err)
		return false
	}

	select {
	case pkt, ok := <-recv:
		if !ok {
			t.Logf("read side closed")
			return false
		}
		// TCP flags at byte offset 12; 0x12 = SYN+ACK
		if len(pkt) >= 33 && pkt[20+13]&0x12 == 0x12 {
			t.Logf("received SYN-ACK from %d.%d.%d.%d", pkt[12], pkt[13], pkt[14], pkt[15])
			return true
		}
		t.Logf("unexpected packet proto=%d len=%d", pkt[9], len(pkt))
		return false
	case <-time.After(8 * time.Second):
		t.Logf("no SYN-ACK within 8 seconds")
		return false
	}
}

func stripPrefix(addr string) string {
	for i := 0; i < len(addr); i++ {
		if addr[i] == '/' {
			return addr[:i]
		}
	}
	return addr
}

func tcpSynPacket(src, dst net.IP, dport uint16) []byte {
	pkt := make([]byte, 40)
	pkt[0] = 0x45
	binary.BigEndian.PutUint16(pkt[2:], uint16(len(pkt)))
	pkt[8] = 64
	pkt[9] = 6 // TCP
	copy(pkt[12:16], src.To4())
	copy(pkt[16:20], dst.To4())
	binary.BigEndian.PutUint16(pkt[10:], checksum(pkt[:20]))

	tcp := pkt[20:]
	binary.BigEndian.PutUint16(tcp[0:], 40404)
	binary.BigEndian.PutUint16(tcp[2:], dport)
	binary.BigEndian.PutUint32(tcp[4:], 12345)
	tcp[12] = 0x50 // data offset 5
	tcp[13] = 0x02 // SYN
	binary.BigEndian.PutUint16(tcp[14:], 64240)
	binary.BigEndian.PutUint16(tcp[16:], 0)

	pseudo := make([]byte, 12)
	copy(pseudo[0:4], src.To4())
	copy(pseudo[4:8], dst.To4())
	pseudo[9] = 6
	binary.BigEndian.PutUint16(pseudo[10:], uint16(len(tcp)))
	binary.BigEndian.PutUint16(tcp[16:], checksum(append(pseudo, tcp...)))
	return pkt
}

func checksum(b []byte) uint16 {
	var sum uint32
	for i := 0; i+1 < len(b); i += 2 {
		sum += uint32(binary.BigEndian.Uint16(b[i:]))
	}
	if len(b)%2 == 1 {
		sum += uint32(b[len(b)-1]) << 8
	}
	for sum>>16 != 0 {
		sum = (sum & 0xffff) + (sum >> 16)
	}
	return ^uint16(sum)
}
