package engine

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"sync"
	"time"

	"github.com/looomix/lumen/desktop/internal/winsys"
)

const (
	StateDisconnected = "disconnected"
	StateConnecting   = "connecting"
	StateConnected    = "connected"
	StateError        = "error"

	scanCacheTTL = 6 * time.Hour
)

// Engine owns all runtime state of the background daemon.
type Engine struct {
	home    string
	coreDir string
	logs    *LogBuffer
	opMu    sync.Mutex

	mu          sync.Mutex
	settings    Settings
	scanCache   map[string]*ScanResult
	scanState   ScanProgress
	scanCancel  context.CancelFunc
	state       string
	message     string
	activeProto string
	endpoint    string
	epNode      string
	epCity      string
	epCountry   string
	exit        ExitInfo
	latencyMS   float64
	lossPct     float64
	connectedAt time.Time
	upBytes     int64
	downBytes   int64
	upBPS       float64
	downBPS     float64
	lastUp      int64
	lastDown    int64
	lastTick    time.Time

	procMu sync.Mutex
	proc   *mihomoProc

	proxyMu      sync.Mutex
	proxyApplied bool
	proxySaved   winsys.ProxyState

	monitorStop chan struct{}
	stopping    bool
}

// New creates the engine for the given data directory.
func New(home string) *Engine {
	e := &Engine{
		home:      home,
		coreDir:   CoreDir(home),
		logs:      newLogBuffer(500),
		settings:  defaultSettings(),
		scanCache: map[string]*ScanResult{},
		scanState: ScanProgress{Message: "Idle"},
		state:     StateDisconnected,
		message:   "Ready",
	}
	e.loadSettings()
	e.loadScanCache()
	e.logs.Infof("Lumen engine %s started (home: %s)", Version, home)
	return e
}

func (e *Engine) Home() string { return e.home }

func (e *Engine) loadSettings() {
	data, err := os.ReadFile(filepath.Join(e.home, "config.json"))
	if err != nil {
		return
	}
	var st Settings
	if json.Unmarshal(data, &st) == nil {
		st.normalize()
		e.settings = st
	}
}

func (e *Engine) saveSettingsLocked() {
	data, err := json.MarshalIndent(e.settings, "", "  ")
	if err == nil {
		_ = os.WriteFile(filepath.Join(e.home, "config.json"), data, 0o600)
	}
}

func (e *Engine) loadScanCache() {
	data, err := os.ReadFile(filepath.Join(e.home, "scan-cache.json"))
	if err != nil {
		return
	}
	var m map[string]*ScanResult
	if json.Unmarshal(data, &m) == nil {
		for k, v := range m {
			if v != nil && time.Since(v.ScannedAt) < scanCacheTTL {
				e.scanCache[k] = v
			}
		}
	}
}

func (e *Engine) saveScanCacheLocked() {
	data, err := json.MarshalIndent(e.scanCache, "", "  ")
	if err == nil {
		_ = os.WriteFile(filepath.Join(e.home, "scan-cache.json"), data, 0o600)
	}
}

// Settings returns a copy of the current settings.
func (e *Engine) Settings() Settings {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.settings
}

// UpdateSettings validates, stores and persists new settings.
func (e *Engine) UpdateSettings(next Settings) Settings {
	e.mu.Lock()
	next.normalize()
	changedMode := next.Mode != e.settings.Mode
	e.settings = next
	e.saveSettingsLocked()
	e.mu.Unlock()
	if changedMode {
		e.logs.Infof("Tunnel mode set to %s", next.Mode)
	}
	return next
}

func (e *Engine) setScanProgress(fn func(p *ScanProgress)) {
	e.mu.Lock()
	fn(&e.scanState)
	e.mu.Unlock()
}

func (e *Engine) setState(state, msg string) {
	e.mu.Lock()
	e.state = state
	e.message = msg
	e.mu.Unlock()
}

// Status returns the full snapshot for the UI.
func (e *Engine) Status() Status {
	e.mu.Lock()
	defer e.mu.Unlock()
	s := Status{
		Version:        Version,
		State:          e.state,
		Message:        e.message,
		Protocol:       e.settings.Protocol,
		ActiveProtocol: e.activeProto,
		Endpoint:       e.endpoint,
		Node:           e.epNode,
		NodeCity:       e.epCity,
		NodeCountry:    e.epCountry,
		Exit:           e.exit,
		LatencyMS:      e.latencyMS,
		LossPct:        e.lossPct,
		UpBytes:        e.upBytes,
		DownBytes:      e.downBytes,
		UpBPS:          e.upBPS,
		DownBPS:        e.downBPS,
		Mode:           e.settings.Mode,
		SystemProxy:    e.proxyApplied,
		Elevated:       winsys.IsElevated(),
		Settings:       e.settings,
		Scan:           e.scanState,
		ScanProtocols:  map[string]ScanSummary{},
		Logs:           e.logs.Tail(120),
		ReleasesURL:    ReleasesURL,
		ContactMail:    ContactMail,
		ProtocolOrder:  Protocols,
		LastScan:       map[string]time.Time{},
		Cores: CoreInfo{
			Warpscout: fileExists(e.warpscoutPath()),
			Mihomo:    fileExists(e.mihomoPath()),
		},
	}
	if !e.connectedAt.IsZero() {
		s.SessionSeconds = int64(time.Since(e.connectedAt).Seconds())
		s.ConnectedAt = e.connectedAt.Format(time.RFC3339)
	}
	if acct, err := e.loadAccount(); err == nil {
		s.AccountReady = true
		s.MasqueReady = acct.validMasque()
	}
	for k, v := range e.scanCache {
		best := ""
		if v.Best != nil {
			best = *v.Best
		}
		s.ScanProtocols[k] = ScanSummary{
			Working:   v.WorkingCount,
			Torn:      len(v.Torn),
			Best:      best,
			ScannedAt: v.ScannedAt,
		}
		s.LastScan[k] = v.ScannedAt
	}
	return s
}

// Endpoints returns cached scan results for a protocol.
func (e *Engine) Endpoints(proto string) *ScanResult {
	e.mu.Lock()
	defer e.mu.Unlock()
	if proto == ProtoAuto {
		// Prefer the first protocol in the auto chain that has results.
		for _, p := range autoChain {
			if r := e.scanCache[p]; r != nil {
				return r
			}
		}
		return nil
	}
	return e.scanCache[proto]
}

// ConnectAsync starts a connection attempt in the background.
func (e *Engine) ConnectAsync(proto string) error {
	e.mu.Lock()
	if e.state == StateConnecting || e.state == StateConnected {
		e.mu.Unlock()
		return errors.New("already connected or connecting")
	}
	e.state = StateConnecting
	e.message = "Preparing engine..."
	e.mu.Unlock()
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Minute)
		defer cancel()
		e.doConnect(ctx, proto)
	}()
	return nil
}

// DisconnectAsync tears the session down in the background.
func (e *Engine) DisconnectAsync() {
	go e.doDisconnect("Disconnected by user", StateDisconnected)
}

func (e *Engine) doDisconnect(msg, state string) {
	e.cancelScan()
	e.opMu.Lock()
	defer e.opMu.Unlock()
	e.stopMonitor()
	e.stopMihomo()
	e.clearSystemProxy()
	e.mu.Lock()
	e.state = state
	if msg != "" {
		e.message = msg
	}
	e.activeProto = ""
	e.endpoint = ""
	e.epNode, e.epCity, e.epCountry = "", "", ""
	e.exit = ExitInfo{}
	e.latencyMS = 0
	e.lossPct = 0
	e.connectedAt = time.Time{}
	e.upBytes, e.downBytes = 0, 0
	e.upBPS, e.downBPS = 0, 0
	e.lastUp, e.lastDown = 0, 0
	e.mu.Unlock()
}

func (e *Engine) doConnect(ctx context.Context, protoOverride string) {
	e.opMu.Lock()
	defer e.opMu.Unlock()

	st := e.Settings()
	proto := protoOverride
	if proto == "" {
		proto = st.Protocol
	}
	if st.Mode == ModeTUN && !winsys.IsElevated() {
		e.fail("TUN mode needs administrator privileges. Restart Lumen as administrator, or switch to System proxy mode.")
		return
	}
	if err := e.ensureCores(ctx); err != nil {
		e.fail(err.Error())
		return
	}
	if !fileExists(e.accountPath()) {
		if err := e.registerAccount(ctx); err != nil {
			e.fail(err.Error())
			return
		}
	}
	acct, err := e.loadAccount()
	if err != nil {
		if rerr := e.registerAccount(ctx); rerr != nil {
			e.fail(rerr.Error())
			return
		}
		acct, err = e.loadAccount()
		if err != nil {
			e.fail(err.Error())
			return
		}
	}

	chain := []string{proto}
	if proto == ProtoAuto {
		chain = append([]string(nil), autoChain...)
	}

	var lastErr error
	for _, p := range chain {
		if ctx.Err() != nil {
			e.fail("Connection cancelled")
			return
		}
		// Skip protocols that the account cannot drive.
		if (p == ProtoMASQUEH3 || p == ProtoMASQUEH2) && !acct.validMasque() {
			lastErr = errors.New("no MASQUE device in account")
			e.logs.Warnf("%s skipped: %v", p, lastErr)
			continue
		}
		e.setStatusText(fmt.Sprintf("Scanning %s endpoints...", p))
		res, err := e.getOrScan(ctx, p, false)
		if err != nil || res == nil || res.WorkingCount == 0 {
			if err != nil {
				lastErr = err
			} else {
				lastErr = fmt.Errorf("no working %s endpoint found", p)
			}
			e.logs.Warnf("%s: %v", p, lastErr)
			continue
		}
		cands := rankedCandidates(res)
		if len(cands) == 0 {
			lastErr = fmt.Errorf("no usable %s endpoint after filtering", p)
			continue
		}
		for i, ep := range cands {
			if i >= 3 {
				break
			}
			e.setStatusText(fmt.Sprintf("Connecting via %s %s...", p, ep.Endpoint))
			if ok := e.tryConnect(ctx, p, ep, acct, e.Settings()); ok {
				return
			}
			lastErr = fmt.Errorf("%s %s failed to pass traffic", p, ep.Endpoint)
		}
	}
	if lastErr == nil {
		lastErr = errors.New("connection failed")
	}
	e.fail("Connection failed: " + lastErr.Error())
}

func rankedCandidates(res *ScanResult) []Endpoint {
	seen := map[string]bool{}
	var out []Endpoint
	add := func(list []Endpoint) {
		for _, ep := range list {
			if ep.Endpoint == "" || seen[ep.Endpoint] || ep.Torn {
				continue
			}
			seen[ep.Endpoint] = true
			out = append(out, ep)
		}
	}
	add(res.Picks)
	add(res.Working)
	sort.SliceStable(out, func(i, j int) bool {
		return epScore(out[i]) < epScore(out[j])
	})
	return out
}

func epScore(ep Endpoint) float64 {
	loss := 0.0
	if ep.LossPct != nil {
		loss = *ep.LossPct
	}
	ping := 9999.0
	if ep.TunPingMS != nil {
		ping = *ep.TunPingMS
	} else if ep.PingMS != nil {
		ping = *ep.PingMS
	}
	return loss*1000 + ping
}

// tryConnect renders a config, starts mihomo and verifies real traffic.
func (e *Engine) tryConnect(ctx context.Context, proto string, ep Endpoint, acct *account, st Settings) bool {
	cfg, err := renderMihomoConfig(proto, ep.Endpoint, acct, st)
	if err != nil {
		e.logs.Errorf("Render config failed for %s: %v", proto, err)
		return false
	}
	if err := e.startMihomo(cfg); err != nil {
		e.logs.Errorf("Start core failed: %v", err)
		return false
	}
	if err := e.waitMihomoReady(ctx, 12*time.Second); err != nil {
		e.logs.Warnf("Core did not become ready: %v", err)
		e.stopMihomo()
		return false
	}
	name := proxyDisplayName(proto)
	delay, err := e.mihomoDelay(ctx, name, 6000)
	if err != nil {
		e.logs.Warnf("Latency probe failed on %s: %v", proto, err)
		e.stopMihomo()
		return false
	}
	exit, err := fetchTrace(st.MixedPort, 12*time.Second)
	if err != nil {
		e.logs.Warnf("Traffic probe failed on %s: %v", proto, err)
		e.stopMihomo()
		return false
	}
	if st.Mode == ModeSystemProxy {
		if err := e.applySystemProxy(st.MixedPort); err != nil {
			e.logs.Warnf("Could not set the system proxy: %v", err)
		}
	}
	loss := 0.0
	if ep.LossPct != nil {
		loss = *ep.LossPct
	}
	e.mu.Lock()
	e.state = StateConnected
	e.message = "Connected"
	e.activeProto = proto
	e.endpoint = ep.Endpoint
	e.epNode = deref(ep.Node)
	e.epCity = deref(ep.NodeCity)
	e.epCountry = deref(ep.NodeCountry)
	e.exit = exit
	e.latencyMS = float64(delay)
	e.lossPct = loss
	e.connectedAt = time.Now()
	e.upBytes, e.downBytes = 0, 0
	e.lastUp, e.lastDown = 0, 0
	e.lastTick = time.Now()
	e.mu.Unlock()
	e.logs.Infof("Connected via %s %s (exit %s %s, %d ms)", proto, ep.Endpoint, exit.IP, exit.Country, delay)
	e.startMonitor()
	return true
}

func deref(s *string) string {
	if s == nil {
		return ""
	}
	return *s
}

func (e *Engine) setStatusText(msg string) {
	e.mu.Lock()
	e.message = msg
	e.mu.Unlock()
}

func (e *Engine) fail(msg string) {
	e.logs.Errorf("%s", msg)
	e.stopMonitor()
	e.stopMihomo()
	e.clearSystemProxy()
	e.mu.Lock()
	e.state = StateError
	e.message = msg
	e.activeProto = ""
	e.connectedAt = time.Time{}
	e.mu.Unlock()
}

// getOrScan returns a fresh-enough cached scan or runs a new scan.
func (e *Engine) getOrScan(ctx context.Context, proto string, force bool) (*ScanResult, error) {
	e.mu.Lock()
	if !force {
		if r := e.scanCache[proto]; r != nil && time.Since(r.ScannedAt) < scanCacheTTL && r.WorkingCount > 0 {
			e.mu.Unlock()
			return r, nil
		}
	}
	e.mu.Unlock()
	res, err := e.runScan(ctx, proto)
	if err != nil {
		return nil, err
	}
	e.mu.Lock()
	e.scanCache[proto] = res
	e.saveScanCacheLocked()
	e.mu.Unlock()
	return res, nil
}

func (e *Engine) runScan(ctx context.Context, proto string) (*ScanResult, error) {
	e.setScanProgress(func(p *ScanProgress) {
		*p = ScanProgress{Running: true, Proto: proto, Message: fmt.Sprintf("Scanning %s...", proto)}
	})
	defer func() {
		e.setScanProgress(func(p *ScanProgress) {
			p.Running = false
			p.Proto = proto
		})
	}()
	return e.scanProto(ctx, proto)
}

// ScanAsync starts a manual scan in the background.
func (e *Engine) ScanAsync(proto string, force bool) error {
	e.mu.Lock()
	if e.scanState.Running {
		e.mu.Unlock()
		return errors.New("a scan is already running")
	}
	if e.state == StateConnecting {
		e.mu.Unlock()
		return errors.New("cannot scan while connecting")
	}
	if proto == "" {
		proto = e.settings.Protocol
	}
	e.scanState = ScanProgress{Running: true, Proto: proto, Message: "Starting scan..."}
	e.mu.Unlock()

	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 15*time.Minute)
		e.mu.Lock()
		e.scanCancel = cancel
		e.mu.Unlock()
		defer cancel()
		e.opMu.Lock()
		if err := e.ensureCores(ctx); err != nil {
			e.opMu.Unlock()
			e.logs.Errorf("%v", err)
			e.setScanProgress(func(p *ScanProgress) { p.Running = false; p.Message = err.Error() })
			return
		}
		if !fileExists(e.accountPath()) {
			if err := e.registerAccount(ctx); err != nil {
				e.opMu.Unlock()
				e.logs.Errorf("%v", err)
				e.setScanProgress(func(p *ScanProgress) { p.Running = false; p.Message = err.Error() })
				return
			}
		}
		e.opMu.Unlock()
		chain := []string{proto}
		if proto == ProtoAuto {
			chain = append([]string(nil), autoChain...)
		}
		for _, p := range chain {
			res, err := e.runScan(ctx, p)
			if err != nil {
				e.logs.Warnf("%s scan: %v", p, err)
				continue
			}
			e.mu.Lock()
			e.scanCache[p] = res
			e.saveScanCacheLocked()
			e.mu.Unlock()
			if proto == ProtoAuto && res.WorkingCount > 0 {
				break
			}
		}
		e.setScanProgress(func(p *ScanProgress) { p.Running = false; p.Message = "Scan finished" })
	}()
	return nil
}

func (e *Engine) cancelScan() {
	e.mu.Lock()
	cancel := e.scanCancel
	e.scanCancel = nil
	e.mu.Unlock()
	if cancel != nil {
		cancel()
	}
}

// RegisterAsync registers a fresh WARP account in the background.
func (e *Engine) RegisterAsync() error {
	e.mu.Lock()
	if e.state == StateConnecting {
		e.mu.Unlock()
		return errors.New("cannot register while connecting")
	}
	e.mu.Unlock()
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 3*time.Minute)
		defer cancel()
		if err := e.ensureCores(ctx); err != nil {
			e.logs.Errorf("%v", err)
			return
		}
		if err := e.registerAccount(ctx); err != nil {
			e.logs.Errorf("%v", err)
		}
	}()
	return nil
}

func (e *Engine) startMonitor() {
	stop := make(chan struct{})
	e.mu.Lock()
	if e.monitorStop != nil {
		close(e.monitorStop)
	}
	e.monitorStop = stop
	e.mu.Unlock()
	go e.monitorLoop(stop)
}

func (e *Engine) stopMonitor() {
	e.mu.Lock()
	stop := e.monitorStop
	e.monitorStop = nil
	e.mu.Unlock()
	if stop != nil {
		select {
		case <-stop:
		default:
			close(stop)
		}
	}
}

func (e *Engine) monitorLoop(stop <-chan struct{}) {
	ticker := time.NewTicker(time.Second)
	defer ticker.Stop()
	tick := 0
	for {
		select {
		case <-stop:
			return
		case <-ticker.C:
			tick++
			e.sampleTraffic()
			if tick%8 == 0 {
				e.sampleLatencyAndExit(stop)
			}
		}
	}
}

func (e *Engine) sampleTraffic() {
	up, down, err := e.mihomoTraffic()
	if err != nil {
		return
	}
	now := time.Now()
	e.mu.Lock()
	if !e.lastTick.IsZero() && now.After(e.lastTick) {
		dt := now.Sub(e.lastTick).Seconds()
		du := float64(up - e.lastUp)
		dd := float64(down - e.lastDown)
		if du < 0 {
			du = 0
		}
		if dd < 0 {
			dd = 0
		}
		e.upBPS = du / dt
		e.downBPS = dd / dt
	}
	e.upBytes = up
	e.downBytes = down
	e.lastUp = up
	e.lastDown = down
	e.lastTick = now
	e.mu.Unlock()
}

func (e *Engine) sampleLatencyAndExit(stop <-chan struct{}) {
	st := e.Settings()
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	name := proxyDisplayName(e.currentProto())
	if delay, err := e.mihomoDelay(ctx, name, 5000); err == nil {
		e.mu.Lock()
		e.latencyMS = float64(delay)
		e.mu.Unlock()
	}
	if exit, err := fetchTrace(st.MixedPort, 10*time.Second); err == nil {
		e.mu.Lock()
		e.exit = exit
		e.mu.Unlock()
	}
	select {
	case <-stop:
		return
	default:
	}
}

func (e *Engine) currentProto() string {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.activeProto
}

func (e *Engine) onMihomoExit(proc *mihomoProc) {
	e.procMu.Lock()
	current := e.proc
	e.procMu.Unlock()
	if current != proc {
		return
	}
	e.mu.Lock()
	state := e.state
	stopping := e.stopping
	e.mu.Unlock()
	if stopping || state != StateConnected {
		return
	}
	if err := proc.ExitErr(); err != nil {
		e.fail("Routing core exited unexpectedly: " + err.Error())
	} else {
		e.fail("Routing core exited unexpectedly")
	}
}

func (e *Engine) applySystemProxy(port int) error {
	e.proxyMu.Lock()
	defer e.proxyMu.Unlock()
	if !e.proxyApplied {
		e.proxySaved = winsys.ReadProxy()
	}
	override := "<local>;localhost;127.*;10.*;172.16.*;172.17.*;172.18.*;172.19.*;172.2*;172.30.*;172.31.*;192.168.*"
	if err := winsys.ApplyProxy("127.0.0.1", port, override); err != nil {
		return err
	}
	e.proxyApplied = true
	e.logs.Infof("System proxy set to 127.0.0.1:%d", port)
	return nil
}

func (e *Engine) clearSystemProxy() {
	e.proxyMu.Lock()
	defer e.proxyMu.Unlock()
	if !e.proxyApplied {
		return
	}
	if err := winsys.RestoreProxy(e.proxySaved); err != nil {
		e.logs.Warnf("Restore system proxy: %v", err)
	} else {
		e.logs.Infof("System proxy restored")
	}
	e.proxyApplied = false
}

// Shutdown stops the tunnel and restores host state.
func (e *Engine) Shutdown() {
	e.mu.Lock()
	e.stopping = true
	e.mu.Unlock()
	e.doDisconnect("Engine stopped", StateDisconnected)
}