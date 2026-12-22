package engine

import (
	"context"
	"crypto/tls"
	"encoding/json"
	"fmt"
	"net"
	"sort"
	"strconv"
	"strings"
	"time"

	"github.com/quic-go/quic-go"
)

// MASQUE gateway pool.
//
// These are not chosen by the registration API but are Cloudflare edge anycast addresses:
// Different ports on one IP, or different IPs in a subnet, land on different edge colos and paths.
// Measured from Shenzhen (2026-12): 198.2:1701 175ms, 199.2:8095 184ms,
// while the common 198.x:443 ranged 197-281ms; port and gateway differences are real.
//
// Ordered by historical success rate then latency; per-user probe results override this order.
var (
	h3Ports = []int{443, 8443, 500, 1701, 4500, 4443, 8095}
	// The first six are Cloudflare's standard HTTPS ports; 8095 is the documented MASQUE fallback
	// destination port and is tried last.
	h2Ports = []int{443, 8443, 2053, 2096, 2087, 2083, 8095}

	// H3 default pool: 4 IPv4 + 4 IPv6 anycast gateways x 7 UDP ports = 56 combinations.
	// These are the long-standing MASQUE gateways used by the official client and usque.
	ingressV4 = []string{"162.159.198.2", "162.159.198.1", "162.159.199.2", "162.159.199.1"}
	// IPv6 gateways are only added when the device has a global IPv6 egress; otherwise each would just time out.
	ingressV6 = []string{"2606:4700:103::1", "2606:4700:103::2", "2606:4700:104::1", "2606:4700:104::2"}

	// H2 expanded pool: 24 IPv4 + 24 IPv6 = 48 ingress hosts x 7 TCP ports = 336 combinations.
	// The first four hosts are the same known-good gateways as H3. The remaining 20 IPv4
	// gateways come from the public Aether verified-gateway list (TCP handshake confirmed),
	// and their IPv6 counterparts use the WARP 2606:4700:103::/48 embedding of the IPv4 suffix.
	// The pool is only expanded when IPv6 is available: 48 x 7 = 336, otherwise 24 x 7 = 168.
	h2IngressV4 = []string{
		"162.159.198.2", "162.159.198.1", "162.159.199.2", "162.159.199.1",
		"162.159.198.183", "162.159.198.206", "162.159.198.226", "162.159.198.125",
		"162.159.198.72", "162.159.198.89", "162.159.198.198", "162.159.198.131",
		"162.159.198.245", "162.159.198.114", "162.159.198.31", "162.159.198.60",
		"162.159.198.4", "162.159.198.65", "162.159.198.33", "162.159.198.86",
		"162.159.198.244", "162.159.198.123", "162.159.198.233", "162.159.198.69",
	}
	h2IngressV6 = []string{
		"2606:4700:103::1", "2606:4700:103::2", "2606:4700:104::1", "2606:4700:104::2",
		"2606:4700:103::a29f:c6b7", "2606:4700:103::a29f:c6ce", "2606:4700:103::a29f:c6e2", "2606:4700:103::a29f:c67d",
		"2606:4700:103::a29f:c648", "2606:4700:103::a29f:c659", "2606:4700:103::a29f:c6c6", "2606:4700:103::a29f:c683",
		"2606:4700:103::a29f:c6f5", "2606:4700:103::a29f:c672", "2606:4700:103::a29f:c61f", "2606:4700:103::a29f:c63c",
		"2606:4700:103::a29f:c604", "2606:4700:103::a29f:c641", "2606:4700:103::a29f:c621", "2606:4700:103::a29f:c656",
		"2606:4700:103::a29f:c6f4", "2606:4700:103::a29f:c67b", "2606:4700:103::a29f:c6e9", "2606:4700:103::a29f:c645",
	}

	// SNI candidates. The first is what the official client uses; the other three come from the Warp-Masque endpoint list
	// and rotate only after a handshake failure on the same gateway, so a working combination is not broken upfront.
	sniCandidates = []string{
		connectSNI,
		"www.cloudflareaccess.com",
		"speed.cloudflare.com",
		"zt-masque.cloudflareclient.com",
	}

	// Maximum candidates per session. H3 stays at the default 8 gateways (4 v4 + 4 v6) x 7 ports = 56.
	// H2 is fully expanded to 48 gateways (24 v4 + 24 v6) x 7 ports = 336.
	maxH3Candidates = 8 * 7  // 56 candidates: 8 gateways x 7 UDP ports
	maxH2Candidates = 48 * 7 // 336 candidates: 48 gateways x 7 TCP ports
)

// endpoint is one candidate in the plan: protocol + IP + port + SNI for that attempt.
type attempt struct {
	useH2 bool
	ip    string
	port  int
	sni   string
}

func (a attempt) addr() net.Addr {
	ip := net.ParseIP(a.ip)
	if ip == nil {
		return nil
	}
	if a.useH2 {
		return &net.TCPAddr{IP: ip, Port: a.port}
	}
	return &net.UDPAddr{IP: ip, Port: a.port}
}

func (a attempt) label() string {
	proto := "h3"
	if a.useH2 {
		proto = "h2"
	}
	return proto + " " + a.key()
}

// key is "IP:port" (IPv6 in brackets) used for reporting and persistence.
func (a attempt) key() string {
	return net.JoinHostPort(a.ip, strconv.Itoa(a.port))
}

func (a attempt) cacheKey() string {
	proto := "h3"
	if a.useH2 {
		proto = "h2"
	}
	return proto + "|" + a.ip + "|" + strconv.Itoa(a.port)
}

// v6Available reports whether the device has a usable global IPv6 egress.
// Address enumeration only, no packets: a v6 address does not guarantee Cloudflare reachability, but is worth trying.
func v6Available() bool {
	ifaces, err := net.Interfaces()
	if err != nil {
		return false
	}
	for _, itf := range ifaces {
		if itf.Flags&net.FlagUp == 0 || itf.Flags&net.FlagLoopback != 0 {
			continue
		}
		addrs, err := itf.Addrs()
		if err != nil {
			continue
		}
		for _, ad := range addrs {
			ipn, ok := ad.(*net.IPNet)
			if !ok {
				continue
			}
			ip := ipn.IP
			if ip.To4() != nil || ip.IsLinkLocalUnicast() || ip.IsLoopback() {
				continue
			}
			if ip.IsGlobalUnicast() {
				return true
			}
		}
	}
	return false
}

// candidateAttempts builds the full candidate set (unsorted, unfiltered).
func candidateAttempts(mode string) []attempt {
	return candidateAttemptsFor(mode, v6Available())
}

// candidateAttemptsFor is the deterministic pool builder; v6 is injected so pure tests can
// verify both the IPv4-only and dual-stack matrix sizes.
func candidateAttemptsFor(mode string, withV6 bool) []attempt {
	withH3 := mode == "h3" || mode == "auto"
	withH2 := mode == "h2" || mode == "auto"

	var out []attempt
	if withH3 {
		hosts := append([]string{}, ingressV4...)
		if withV6 {
			hosts = append(hosts, ingressV6...)
		}
		for _, ip := range hosts {
			for _, port := range h3Ports {
				out = append(out, attempt{ip: ip, port: port, sni: sniCandidates[0]})
				if len(out) >= maxH3Candidates {
					break
				}
			}
			if len(out) >= maxH3Candidates {
				break
			}
		}
	}
	if withH2 {
		hosts := append([]string{}, h2IngressV4...)
		if withV6 {
			hosts = append(hosts, h2IngressV6...)
		}
		n := 0
		for _, ip := range hosts {
			for _, port := range h2Ports {
				out = append(out, attempt{useH2: true, ip: ip, port: port, sni: connectHost})
				n++
				if n >= maxH2Candidates {
					break
				}
			}
			if n >= maxH2Candidates {
				break
			}
		}
	}
	return out
}

// parseEndpoint parses "IP:port" or a bare IP (default port 443).
func parseEndpoint(raw string) (ip string, port int, ok bool) {
	raw = strings.TrimSpace(raw)
	if raw == "" {
		return "", 0, false
	}
	// IPv6 must be written as [addr]:port. Bare IPv6 has too many colons and "::1:443" can be read
	// either as an address or as address+port; both readings are valid, so rejecting is safer than guessing.
	// The internal key() uses net.JoinHostPort, always bracketed.
	if strings.HasPrefix(raw, "[") {
		h, p, err := net.SplitHostPort(raw)
		if err != nil {
			return "", 0, false
		}
		pi, perr := strconv.Atoi(p)
		if perr != nil || net.ParseIP(h) == nil {
			return "", 0, false
		}
		return h, pi, true
	}
	if strings.Count(raw, ":") > 1 {
		return "", 0, false
	}
	if h, p, err := net.SplitHostPort(raw); err == nil {
		pi, perr := strconv.Atoi(p)
		if perr != nil || net.ParseIP(h) == nil {
			return "", 0, false
		}
		return h, pi, true
	}
	if net.ParseIP(raw) == nil {
		return "", 0, false
	}
	return raw, 443, true
}

// rankEntry is one probe/history record: lower latency ranks first.
type rankEntry struct {
	Proto string `json:"proto"`
	IP    string `json:"ip"`
	Port  int    `json:"port"`
	Ms    int    `json:"ms"`
}

// parseRank parses the ranking cache passed when the session starts.
// Accepts a JSON array or "proto|ip|port|ms" lines; malformed entries are dropped.
func parseRank(raw string) []rankEntry {
	raw = strings.TrimSpace(raw)
	if raw == "" {
		return nil
	}
	var list []rankEntry
	if strings.HasPrefix(raw, "[") {
		if err := json.Unmarshal([]byte(raw), &list); err == nil {
			return list
		}
		return nil
	}
	for _, line := range strings.Split(raw, "\n") {
		parts := strings.Split(strings.TrimSpace(line), "|")
		if len(parts) < 4 {
			continue
		}
		ms, err := strconv.Atoi(parts[3])
		if err != nil {
			continue
		}
		port, err := strconv.Atoi(parts[2])
		if err != nil {
			continue
		}
		list = append(list, rankEntry{Proto: parts[0], IP: parts[1], Port: port, Ms: ms})
	}
	return list
}

// buildPlan builds the dial order for this session.
//
// Priority: user-selected gateway > last good gateway > probe ranking > default pool order.
// Gateways blacklisted by repeated failures go last (not removed: if everything fails we still retry them).
func buildPlan(mode, override, lastGood, rank string, strikes map[string]int) []attempt {
	all := candidateAttempts(mode)
	if len(all) == 0 {
		return nil
	}

	var ordered []attempt

	add := func(a attempt, seen map[string]bool) {
		if a.ip == "" {
			return
		}
		if seen[a.cacheKey()] {
			return
		}
		seen[a.cacheKey()] = true
		ordered = append(ordered, a)
	}

	seen := map[string]bool{}
	withH3 := mode == "h3" || mode == "auto"
	withH2 := mode == "h2" || mode == "auto"

	// 1. Explicitly selected by the user (for example when rotating gateways)
	if override != "" {
		if ip, port, ok := parseEndpoint(override); ok {
			if withH3 {
				add(attempt{ip: ip, port: port, sni: sniCandidates[0]}, seen)
			}
			if withH2 {
				add(attempt{useH2: true, ip: ip, port: port, sni: connectHost}, seen)
			}
		}
	}
	// 2. Last good gateway
	if lastGood != "" {
		if ip, port, ok := parseEndpoint(lastGood); ok {
			if withH3 && portIn(port, h3Ports) {
				add(attempt{ip: ip, port: port, sni: sniCandidates[0]}, seen)
			}
			if withH2 && portIn(port, h2Ports) {
				add(attempt{useH2: true, ip: ip, port: port, sni: connectHost}, seen)
			}
		}
	}
	// 3. Probe results (ascending latency)
	for _, r := range parseRank(rank) {
		if net.ParseIP(r.IP) == nil || r.Port < 1 || r.Port > 65535 {
			continue
		}
		proto := strings.ToLower(strings.TrimSpace(r.Proto))
		if proto != "h3" && proto != "h2" {
			continue
		}
		useH2 := proto == "h2"
		if useH2 && !withH2 || !useH2 && !withH3 {
			continue
		}
		add(attempt{useH2: useH2, ip: r.IP, port: r.Port, sni: sniFor(useH2)}, seen)
	}
	// 4. Default pool
	for _, a := range all {
		add(a, seen)
	}

	// 5. Blacklisted gateways move to the tail: still tried as a last resort, but never preferred.
	var good, bad []attempt
	for _, a := range ordered {
		if strikes[a.cacheKey()] >= 2 {
			bad = append(bad, a)
		} else {
			good = append(good, a)
		}
	}
	return append(good, bad...)
}

func portIn(p int, pool []int) bool {
	for _, x := range pool {
		if x == p {
			return true
		}
	}
	return false
}

func sniFor(useH2 bool) string {
	if useH2 {
		return connectHost
	}
	return sniCandidates[0]
}

// probeResult is the outcome of one gateway probe.
type probeResult struct {
	Proto     string `json:"proto"`
	IP        string `json:"ip"`
	Port      int    `json:"port"`
	LatencyMs int    `json:"latency_ms"`
	OK        bool   `json:"ok"`
	MTU       int    `json:"mtu,omitempty"`
}

// Probe runs a lightweight handshake latency test on candidates before connecting and returns ranking JSON.
//
// It only performs a QUIC/TLS handshake, not a CONNECT-IP channel: success means the IP:port
// is alive on this network; latency is used for ranking. Per-probe budget 700ms, total budget from the caller.
// One protected UDP socket is reused sequentially so concurrent reads on one fd cannot steal
// replies from another probe goroutine.
func Probe(profileJSON string, udpFd int, tcpFds []int, budgetMs int, mode string) (string, error) {
	pool := newTCPFdPool(tcpFds)
	prof, err := parseProfile(profileJSON)
	if err != nil {
		return "", err
	}
	tlsCfg, err := prof.newTLSConfig()
	if err != nil {
		return "", err
	}
	if budgetMs <= 0 {
		budgetMs = 3000
	}

	cands := candidateAttempts(mode)
	// Only probe a small prefix: probing gathers evidence for ranking, it is not an exhaustive scan.
	// But H2 must be included: probing only H3 would leave UDP-blocked, TCP-only networks
	// with a ranking lacking H2 and throw away the most usable gateways.
	const maxProbe = 8
	hasH3, hasH2 := false, false
	for _, a := range cands {
		if a.useH2 {
			hasH2 = true
		} else {
			hasH3 = true
		}
	}
	h3Cap, h2Cap := 6, 2
	if !hasH3 {
		h3Cap, h2Cap = 0, maxProbe
	} else if !hasH2 {
		h3Cap, h2Cap = maxProbe, 0
	}
	var probeH3, probeH2 []attempt
	for _, a := range cands {
		if len(probeH3)+len(probeH2) >= maxProbe {
			break
		}
		if a.useH2 {
			if len(probeH2) < h2Cap {
				probeH2 = append(probeH2, a)
			}
		} else if len(probeH3) < h3Cap {
			probeH3 = append(probeH3, a)
		}
	}
	sampled := make([]attempt, 0, maxProbe)
	for i := 0; i < len(probeH3) || i < len(probeH2); i++ {
		if i < len(probeH3) {
			sampled = append(sampled, probeH3[i])
		}
		if i < len(probeH2) {
			sampled = append(sampled, probeH2[i])
		}
	}
	cands = sampled

	deadline := time.Now().Add(time.Duration(budgetMs) * time.Millisecond)
	var results []probeResult
	var mtu int
	for _, a := range cands {
		remain := time.Until(deadline)
		if remain <= 0 {
			break
		}
		one := 700 * time.Millisecond
		if remain < one {
			one = remain
		}
		start := time.Now()
		ok, probedMTU := probeOne(tlsCfg, a, udpFd, pool, one)
		elapsed := int(time.Since(start).Milliseconds())
		if ok && mtu == 0 {
			mtu = probedMTU
		}
		results = append(results, probeResult{
			Proto: protoName(a), IP: a.ip, Port: a.port,
			LatencyMs: elapsed, OK: ok, MTU: probedMTU,
		})
	}

	sort.Slice(results, func(i, j int) bool {
		if results[i].OK != results[j].OK {
			return results[i].OK
		}
		return results[i].LatencyMs < results[j].LatencyMs
	})

	// Formats working results as the ranking string Start accepts; failed ones stay in the JSON for the UI.
	var lines []string
	for _, r := range results {
		if r.OK {
			lines = append(lines, fmt.Sprintf("%s|%s|%d|%d", r.Proto, r.IP, r.Port, r.LatencyMs))
		}
	}
	payload := map[string]any{
		"mtu":       mtu,
		"rank":      strings.Join(lines, "\n"),
		"results":   results,
		"probed_at": time.Now().Unix(),
	}
	b, err := json.Marshal(payload)
	if err != nil {
		return "", err
	}
	return string(b), nil
}

func protoName(a attempt) string {
	if a.useH2 {
		return "h2"
	}
	return "h3"
}

// probeOne performs a full handshake to one gateway (the part before CONNECT-IP).
// When quic-go Dial returns, 1-RTT keys are ready, so a successful handshake means the gateway is usable.
//
// Try MTU sizes one by one with separate budgets; otherwise once the first uses the whole ctx the next two
// fail immediately on the expired ctx and 1350/1280 are never tested.
func probeOne(tlsCfg *tls.Config, a attempt, udpFd int, pool *tcpFdPool, budget time.Duration) (bool, int) {
	if a.useH2 {
		tcpFd, ferr := pool.take()
		if ferr != nil || tcpFd < 0 {
			return false, 0
		}
		ctx, cancel := context.WithTimeout(context.Background(), budget)
		defer cancel()
		if probeTCP(ctx, tlsCfg, a, tcpFd, budget) {
			// TCP is not bound by UDP path MTU; 1360 is enough for the TUN.
			return true, 1360
		}
		return false, 0
	}
	// First probe path MTU with a 1400-byte Initial: a successful handshake means the path carries 1400-byte UDP.
	// Budget split 50/30/20 across the three sizes: the first is most likely to succeed and needs a full RTT.
	sizes := []int{1400, 1350, 1280}
	shares := []float64{0.5, 0.3, 0.2}
	for i, size := range sizes {
		per := time.Duration(float64(budget) * shares[i])
		if per < 120*time.Millisecond {
			per = 120 * time.Millisecond
		}
		ctx, cancel := context.WithTimeout(context.Background(), per)
		ok := probeAt(ctx, tlsCfg, a, udpFd, size)
		cancel()
		if ok {
			return true, size - 40 // subtract UDP/IP/QUIC headers to get the inner MTU for the TUN
		}
	}
	return false, 0
}

func probeAt(ctx context.Context, tlsCfg *tls.Config, a attempt, udpFd int, packetSize int) bool {
	pc, closePC, err := udpPacketConn(udpFd)
	if err != nil {
		return false
	}
	defer closePC()
	tuneUDP(pc)

	qtr := &quic.Transport{Conn: pc, ConnectionIDLength: 20}
	defer qtr.Close()
	// Do not hard-code the handshake timeout to 300ms: cross-border RTT is often 300ms+,
	// which would fail probes even though real dials succeed, turning the ranking into noise.
	hsTimeout := 700 * time.Millisecond
	if d, ok := ctx.Deadline(); ok {
		hsTimeout = time.Until(d)
	}
	if hsTimeout <= 0 {
		return false
	}
	cfg := &quic.Config{
		HandshakeIdleTimeout: hsTimeout,
		InitialPacketSize:    uint16(packetSize),
		KeepAlivePeriod:      0,
	}
	conn, err := qtr.Dial(ctx, a.addr(), tlsCfg, cfg)
	if err != nil {
		return false
	}
	_ = conn.CloseWithError(0, "probe")
	return true
}

func probeTCP(ctx context.Context, tlsCfg *tls.Config, a attempt, tcpFd int, budget time.Duration) bool {
	if tcpFd <= 0 {
		return false
	}
	// Must reuse the VpnService.protect()-ed TCP fd: once the TUN is up (reconnect case),
	// a fresh socket from net.Dialer would be captured by our own TUN and probing would always fail.
	tcpAddr, ok := a.addr().(*net.TCPAddr)
	if !ok {
		return false
	}
	raw, err := connectTCPFd(ctx, tcpFd, tcpAddr, budget)
	if err != nil {
		return false
	}
	defer raw.Close()
	cfg := tlsCfg.Clone()
	cfg.NextProtos = []string{"h2"}
	if a.sni != "" {
		cfg.ServerName = a.sni
	}
	tc := tls.Client(raw, cfg)
	if err := tc.HandshakeContext(ctx); err != nil {
		return false
	}
	return true
}
