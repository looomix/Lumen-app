package engine

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"

	"github.com/looomix/lumen/desktop/internal/winsys"
)

const (
	StateDisconnected = "disconnected"
	StateConnecting   = "connecting"
	StateConnected    = "connected"
	StateError        = "error"

	scanCacheTTL      = 6 * time.Hour
	maxScanCacheItems = 32
	connectTimeout    = 8 * time.Minute
)

type scanCacheFile struct {
	Version int                    `json:"version"`
	Entries map[string]*ScanResult `json:"entries"`
}

type proxyBackup struct {
	InstanceID string            `json:"instance_id"`
	Port       int               `json:"port"`
	State      winsys.ProxyState `json:"state"`
}

// Engine owns all runtime state of the background daemon.
type Engine struct {
	home       string
	coreDir    string
	instanceID string
	logs       *LogBuffer
	opMu       sync.Mutex

	mu              sync.Mutex
	settings        Settings
	activeSettings  Settings
	elevated        bool
	accountReady    bool
	masqueReady     bool
	mihomoVer       string
	netKey          string
	scanCache       map[string]*ScanResult
	scanState       ScanProgress
	scanCancel      context.CancelFunc
	scanGen         uint64
	registerRunning bool
	registerCancel  context.CancelFunc
	state           string
	message         string
	activeProto     string
	endpoint        string
	epNode          string
	epCity          string
	epCountry       string
	exit            ExitInfo
	latencyMS       float64
	lossPct         float64
	connectedAt     time.Time
	upBytes         int64
	downBytes       int64
	upBPS           float64
	downBPS         float64
	lastUp          int64
	lastDown        int64
	lastTick        time.Time

	procMu sync.Mutex
	proc   *mihomoProc

	proxyMu      sync.Mutex
	proxyApplied bool
	proxySaved   winsys.ProxyState
	proxyPort    int

	monitorStop      chan struct{}
	connectCancel    context.CancelFunc
	connectGen       uint64
	disconnecting    bool
	stopping         bool
	scanWG           sync.WaitGroup
	secretMu         sync.Mutex
	controllerSecret string
}

// New creates the engine for the given data directory.
func New(home string) *Engine {
	e := &Engine{
		home:       home,
		coreDir:    CoreDir(home),
		instanceID: randomHex(12),
		logs:       newLogBuffer(500),
		settings:   defaultSettings(),
		scanCache:  map[string]*ScanResult{},
		scanState:  ScanProgress{Message: "Idle"},
		state:      StateDisconnected,
		message:    "Ready",
		elevated:   winsys.IsElevated(),
		netKey:     networkKey(),
	}
	_ = ensureDir(home)
	e.loadSettings()
	e.loadScanCache()
	e.loadControllerSecret()
	e.refreshAccountCache()
	e.cleanupStaleRuntimeFiles()
	e.recoverStaleProxy()
	e.logs.Infof("Lumen engine %s started (home: %s)", Version, home)
	return e
}

func randomHex(n int) string {
	buf := make([]byte, n)
	if _, err := rand.Read(buf); err != nil {
		return fmt.Sprintf("%x", time.Now().UnixNano())
	}
	return hex.EncodeToString(buf)
}

func (e *Engine) Home() string       { return e.home }
func (e *Engine) InstanceID() string { return e.instanceID }

func (e *Engine) loadSettings() {
	var st Settings
	recovered, err := readJSONWithBackup(filepath.Join(e.home, "config.json"), &st)
	if err != nil {
		if !errors.Is(err, os.ErrNotExist) {
			e.logs.Warnf("Config could not be loaded, using defaults: %v", err)
		}
		return
	}
	st.normalize()
	if err := st.Validate(); err != nil {
		e.logs.Warnf("Ignoring invalid saved config: %v", err)
		st = defaultSettings()
	}
	e.settings = st
	if recovered {
		e.logs.Warnf("Recovered config from backup")
	}
}

func (e *Engine) saveSettingsLocked() {
	if err := writeJSONAtomic(filepath.Join(e.home, "config.json"), e.settings); err != nil {
		e.logs.Errorf("Save config failed: %v", err)
	}
}

func (e *Engine) scanKeyFor(netKey, proto string) string {
	return netKey + "|" + proto
}

func (e *Engine) loadScanCache() {
	path := filepath.Join(e.home, "scan-cache.json")
	var file scanCacheFile
	recovered, err := readJSONWithBackup(path, &file)
	if err != nil {
		if !errors.Is(err, os.ErrNotExist) {
			e.logs.Warnf("Scan cache could not be loaded: %v", err)
		}
		return
	}
	now := time.Now()
	if file.Entries == nil {
		// Legacy v1.6 format: flat map[protocol]ScanResult.
		raw, rerr := os.ReadFile(path)
		if rerr != nil {
			return
		}
		legacy := map[string]*ScanResult{}
		if jsonErr := jsonUnmarshal(raw, &legacy); jsonErr != nil {
			return
		}
		file.Entries = map[string]*ScanResult{}
		for proto, res := range legacy {
			file.Entries[e.scanKeyFor(e.netKey, proto)] = res
		}
	}
	for k, v := range file.Entries {
		if v == nil || !cacheEntryFresh(v, now) {
			delete(file.Entries, k)
			continue
		}
		e.scanCache[k] = v
	}
	e.pruneScanCacheLocked()
	if recovered {
		e.logs.Warnf("Recovered scan cache from backup")
	}
}

func cacheEntryFresh(v *ScanResult, now time.Time) bool {
	if v == nil || v.ScannedAt.IsZero() {
		return false
	}
	if v.ScannedAt.After(now.Add(5 * time.Minute)) {
		return false
	}
	return now.Sub(v.ScannedAt) < scanCacheTTL
}

func (e *Engine) pruneScanCacheLocked() {
	if len(e.scanCache) <= maxScanCacheItems {
		return
	}
	type pair struct {
		key string
		at  time.Time
	}
	items := make([]pair, 0, len(e.scanCache))
	for k, v := range e.scanCache {
		items = append(items, pair{k, v.ScannedAt})
	}
	sort.Slice(items, func(i, j int) bool { return items[i].at.Before(items[j].at) })
	for len(e.scanCache) > maxScanCacheItems && len(items) > 0 {
		delete(e.scanCache, items[0].key)
		items = items[1:]
	}
}

func (e *Engine) saveScanCacheLocked() {
	file := scanCacheFile{Version: 2, Entries: e.scanCache}
	if err := writeJSONAtomic(filepath.Join(e.home, "scan-cache.json"), file); err != nil {
		e.logs.Errorf("Save scan cache failed: %v", err)
	}
}

// Settings returns a copy of the current settings.
func (e *Engine) Settings() Settings {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.settings
}

// UpdateSettings validates, stores and persists new settings.
func (e *Engine) UpdateSettings(next Settings) (Settings, error) {
	if err := next.Validate(); err != nil {
		return Settings{}, err
	}
	e.mu.Lock()
	if e.state == StateConnecting || e.disconnecting {
		e.mu.Unlock()
		return Settings{}, errors.New("settings are locked while connecting or disconnecting")
	}
	next.normalize()
	changedMode := next.Mode != e.settings.Mode
	e.settings = next
	e.saveSettingsLocked()
	e.mu.Unlock()
	if changedMode {
		e.logs.Infof("Tunnel mode set to %s", next.Mode)
	}
	return next, nil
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

func jsonUnmarshal(raw []byte, v any) error {
	return json.Unmarshal(raw, v)
}

// Status returns the full snapshot for the UI.
func (e *Engine) Status() Status {
	e.mu.Lock()
	pending := []string(nil)
	if e.state == StateConnected || e.state == StateConnecting {
		pending = pendingFields(e.activeSettings, e.settings)
	}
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
		Elevated:       e.elevated,
		AccountReady:   e.accountReady,
		MasqueReady:    e.masqueReady,
		Settings:       e.settings,
		Scan:           e.scanState,
		ScanProtocols:  map[string]ScanSummary{},
		ReleasesURL:    ReleasesURL,
		ContactMail:    ContactMail,
		ProtocolOrder:  Protocols,
		LastScan:       map[string]time.Time{},
		Registering:    e.registerRunning,
		PendingFields:  pending,
		PendingRestart: len(pending) > 0,
		Cores: CoreInfo{
			Warpscout: fileExists(e.warpscoutPath()),
			Mihomo:    fileExists(e.mihomoPath()),
			MihomoVer: e.mihomoVer,
		},
	}
	if e.activeSettings.SchemaVersion != 0 {
		s.ActiveMode = e.activeSettings.Mode
	}
	if !e.connectedAt.IsZero() {
		s.SessionSeconds = int64(time.Since(e.connectedAt).Seconds())
		s.ConnectedAt = e.connectedAt.Format(time.RFC3339)
	}
	for k, v := range e.scanCache {
		proto := ""
		if idx := strings.LastIndexByte(k, '|'); idx >= 0 {
			proto = k[idx+1:]
			if k[:idx] != e.netKey {
				continue
			}
		} else {
			proto = k
		}
		if v == nil {
			continue
		}
		best := ""
		if v.Best != nil {
			best = *v.Best
		}
		s.ScanProtocols[proto] = ScanSummary{
			Working:   v.WorkingCount,
			Torn:      len(v.Torn),
			Best:      best,
			ScannedAt: v.ScannedAt,
		}
		s.LastScan[proto] = v.ScannedAt
	}
	e.mu.Unlock()
	e.proxyMu.Lock()
	s.SystemProxy = e.proxyApplied
	e.proxyMu.Unlock()
	return s
}

// Endpoints returns cached scan results for a protocol on the current network.
func (e *Engine) Endpoints(proto string) *ScanResult {
	e.mu.Lock()
	defer e.mu.Unlock()
	if proto == ProtoAuto {
		for _, p := range autoChain {
			if r := e.scanCache[e.scanKeyFor(e.netKey, p)]; r != nil {
				return r
			}
		}
		return nil
	}
	return e.scanCache[e.scanKeyFor(e.netKey, proto)]
}

func (e *Engine) refreshNetKey() string {
	key := networkKey()
	e.mu.Lock()
	e.netKey = key
	e.mu.Unlock()
	return key
}

// ConnectAsync starts a connection attempt in the background.
func (e *Engine) ConnectAsync(proto string) error {
	e.mu.Lock()
	if e.disconnecting {
		e.mu.Unlock()
		return errors.New("disconnecting in progress")
	}
	if e.state == StateConnecting || e.state == StateConnected {
		e.mu.Unlock()
		return errors.New("already connected or connecting")
	}
	if e.registerRunning {
		e.mu.Unlock()
		return errors.New("registration is running")
	}
	e.connectGen++
	gen := e.connectGen
	baseCtx, cancel := context.WithCancel(context.Background())
	e.connectCancel = cancel
	scanCancel := e.scanCancel
	e.scanCancel = nil
	e.state = StateConnecting
	e.message = "Preparing engine..."
	e.mu.Unlock()
	if scanCancel != nil {
		scanCancel()
	}
	e.refreshNetKey()
	go func() {
		ctx, cancelTimeout := context.WithTimeout(baseCtx, connectTimeout)
		defer cancelTimeout()
		e.doConnect(ctx, proto, gen)
		e.mu.Lock()
		if e.connectGen == gen {
			e.connectCancel = nil
		}
		e.mu.Unlock()
	}()
	return nil
}

// DisconnectAsync tears the session down in the background and preempts any connect attempt.
func (e *Engine) DisconnectAsync() {
	e.mu.Lock()
	if e.disconnecting {
		e.mu.Unlock()
		return
	}
	e.disconnecting = true
	e.connectGen++
	cancel := e.connectCancel
	e.connectCancel = nil
	scanCancel := e.scanCancel
	e.scanCancel = nil
	if e.state == StateConnecting || e.state == StateConnected {
		e.message = "Disconnecting..."
	}
	e.mu.Unlock()
	if cancel != nil {
		cancel()
	}
	if scanCancel != nil {
		scanCancel()
	}
	go e.doDisconnect("Disconnected by user", StateDisconnected)
}

func (e *Engine) doDisconnect(msg, state string) {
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
	e.disconnecting = false
	e.RegisteringResetLocked()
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
	e.activeSettings = Settings{}
	e.mu.Unlock()
}

// RegisteringResetLocked cancels an in-flight registration; caller must hold e.mu.
func (e *Engine) RegisteringResetLocked() {
	if e.registerCancel != nil {
		e.registerCancel()
		e.registerCancel = nil
	}
	e.registerRunning = false
}

func (e *Engine) isCurrent(gen uint64) bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.connectGen == gen && !e.disconnecting
}

func (e *Engine) isElevatedCached() bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.elevated
}

func (e *Engine) failGen(gen uint64, msg string) {
	if !e.isCurrent(gen) {
		return
	}
	e.logs.Errorf("%s", msg)
	e.stopMonitor()
	e.stopMihomo()
	e.clearSystemProxy()
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.connectGen != gen || e.disconnecting {
		return
	}
	e.state = StateError
	e.message = msg
	e.activeProto = ""
	e.activeSettings = Settings{}
	e.exit = ExitInfo{}
	e.connectedAt = time.Time{}
}

func (e *Engine) waitScanDone(ctx context.Context, timeout time.Duration) bool {
	done := make(chan struct{})
	go func() {
		e.scanWG.Wait()
		close(done)
	}()
	select {
	case <-done:
		return true
	case <-ctx.Done():
		return false
	case <-time.After(timeout):
		return false
	}
}

func portBindable(port int) bool {
	l, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", port))
	if err != nil {
		return false
	}
	_ = l.Close()
	return true
}

func ensureFreePorts(st Settings) (Settings, bool) {
	if st.MixedPort != st.APIPort && portBindable(st.MixedPort) && portBindable(st.APIPort) {
		return st, false
	}
	for p := st.MixedPort + 1; p <= st.MixedPort+100 && p <= 65535; p++ {
		if p == st.APIPort || !portBindable(p) {
			continue
		}
		for q := st.APIPort + 1; q <= st.APIPort+100 && q <= 65535; q++ {
			if q == p || !portBindable(q) {
				continue
			}
			st.MixedPort = p
			st.APIPort = q
			return st, true
		}
	}
	return st, false
}

func (e *Engine) persistSettings(next Settings) {
	e.mu.Lock()
	e.settings = next
	e.saveSettingsLocked()
	e.mu.Unlock()
}

func (e *Engine) doConnect(ctx context.Context, protoOverride string, gen uint64) {
	e.opMu.Lock()
	defer e.opMu.Unlock()
	if !e.isCurrent(gen) {
		return
	}
	// Recover the network key and tear down any previous core/proxy while holding opMu,
	// so health-triggered reconnects cannot race with a user disconnect.
	e.refreshNetKey()
	e.clearSystemProxy()
	e.stopMihomo()
	if !e.waitScanDone(ctx, 2*time.Second) {
		e.logs.Warnf("Previous scan is still winding down; continuing")
	}
	st := e.Settings()
	if adjusted, changed := ensureFreePorts(st); changed {
		e.logs.Warnf("Port %d/%d is in use, switching to %d/%d", st.MixedPort, st.APIPort, adjusted.MixedPort, adjusted.APIPort)
		st = adjusted
		e.persistSettings(st)
	}
	proto := protoOverride
	if proto == "" {
		proto = st.Protocol
	}
	if st.Mode == ModeTUN && !e.isElevatedCached() {
		e.failGen(gen, "TUN mode needs administrator/root privileges. Restart Lumen as administrator (or with sudo on Linux) to enable TUN mode.")
		return
	}
	if err := e.ensureCores(ctx); err != nil {
		if ctx.Err() == nil {
			e.failGen(gen, err.Error())
		}
		return
	}
	if ctx.Err() != nil || !e.isCurrent(gen) {
		return
	}
	if !fileExists(e.accountPath()) {
		if err := e.registerAccount(ctx); err != nil {
			if ctx.Err() == nil {
				e.failGen(gen, err.Error())
			}
			return
		}
		e.refreshAccountCache()
	}
	acct, err := e.loadAccount()
	if err != nil {
		if rerr := e.registerAccount(ctx); rerr != nil {
			if ctx.Err() == nil {
				e.failGen(gen, rerr.Error())
			}
			return
		}
		e.refreshAccountCache()
		acct, err = e.loadAccount()
		if err != nil {
			if ctx.Err() == nil {
				e.failGen(gen, err.Error())
			}
			return
		}
	}

	chain := []string{proto}
	if proto == ProtoAuto {
		chain = append([]string(nil), autoChain...)
	}

	var lastErr error
	for _, p := range chain {
		if ctx.Err() != nil || !e.isCurrent(gen) {
			return
		}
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
			if ctx.Err() != nil || !e.isCurrent(gen) {
				return
			}
			e.setStatusText(fmt.Sprintf("Connecting via %s %s...", p, ep.Endpoint))
			if ok := e.tryConnect(ctx, gen, p, ep, acct, st); ok {
				return
			}
			lastErr = fmt.Errorf("%s %s failed to pass traffic", p, ep.Endpoint)
		}
	}
	if ctx.Err() != nil || !e.isCurrent(gen) {
		return
	}
	if lastErr == nil {
		lastErr = errors.New("connection failed")
	}
	e.failGen(gen, "Connection failed: "+lastErr.Error())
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
func (e *Engine) tryConnect(ctx context.Context, gen uint64, proto string, ep Endpoint, acct *account, st Settings) bool {
	if ctx.Err() != nil || !e.isCurrent(gen) {
		return false
	}
	e.secretMu.Lock()
	secret := e.controllerSecret
	e.secretMu.Unlock()
	cfg, err := renderMihomoConfig(proto, ep.Endpoint, acct, st, secret)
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
	if ver := e.mihomoVersion(); ver != "" {
		e.mu.Lock()
		e.mihomoVer = ver
		e.mu.Unlock()
	}
	name := proxyDisplayName(proto)
	delay, err := e.mihomoDelay(ctx, name, 6000)
	if err != nil {
		e.logs.Warnf("Latency probe failed on %s: %v", proto, err)
		e.stopMihomo()
		return false
	}
	exit, err := fetchTraceCtx(ctx, st.MixedPort, 12*time.Second)
	if err != nil {
		e.logs.Warnf("Traffic probe failed on %s: %v", proto, err)
		e.stopMihomo()
		return false
	}
	if ctx.Err() != nil || !e.isCurrent(gen) {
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
	if e.connectGen != gen || e.disconnecting {
		e.mu.Unlock()
		e.stopMihomo()
		e.clearSystemProxy()
		return false
	}
	e.state = StateConnected
	e.message = "Connected"
	e.activeProto = proto
	e.activeSettings = st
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
	e.startMonitor(gen)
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

// recoverTunnel performs one bounded self-heal attempt with a short backoff.
func (e *Engine) recoverTunnel(oldGen uint64, reason string) {
	e.mu.Lock()
	if e.connectGen != oldGen || e.state != StateConnected || e.disconnecting || e.stopping {
		e.mu.Unlock()
		return
	}
	e.connectGen++
	gen := e.connectGen
	baseCtx, cancel := context.WithCancel(context.Background())
	e.connectCancel = cancel
	e.state = StateConnecting
	e.message = "Tunnel degraded — reconnecting..."
	e.mu.Unlock()
	e.logs.Warnf("Tunnel health check failed, reconnecting: %s", reason)
	go func() {
		ctx, cancelTimeout := context.WithTimeout(baseCtx, connectTimeout)
		defer cancelTimeout()
		select {
		case <-ctx.Done():
			return
		case <-time.After(2 * time.Second):
		}
		if !e.isCurrent(gen) {
			return
		}
		e.doConnect(ctx, "", gen)
		e.mu.Lock()
		if e.connectGen == gen {
			e.connectCancel = nil
		}
		e.mu.Unlock()
	}()
}

// getOrScan returns a fresh-enough cached scan for the current network or runs a new scan.
func (e *Engine) getOrScan(ctx context.Context, proto string, force bool) (*ScanResult, error) {
	e.mu.Lock()
	key := e.scanKeyFor(e.netKey, proto)
	if !force {
		if r := e.scanCache[key]; cacheEntryFresh(r, time.Now()) && r.WorkingCount > 0 {
			e.mu.Unlock()
			return r, nil
		}
	}
	e.mu.Unlock()
	res, err := e.runScan(ctx, proto)
	if err != nil {
		return nil, err
	}
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	e.mu.Lock()
	e.scanCache[key] = res
	e.pruneScanCacheLocked()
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
			if p.Proto == proto {
				p.Running = false
			}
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
	if e.state == StateConnecting || e.disconnecting {
		e.mu.Unlock()
		return errors.New("cannot scan while connecting or disconnecting")
	}
	if e.registerRunning {
		e.mu.Unlock()
		return errors.New("registration is running")
	}
	if proto == "" {
		proto = e.settings.Protocol
	}
	if !containsString(Protocols, proto) {
		e.mu.Unlock()
		return fmt.Errorf("unsupported protocol %q", proto)
	}
	e.scanGen++
	gen := e.scanGen
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Minute)
	e.scanCancel = cancel
	e.scanState = ScanProgress{Running: true, Proto: proto, Message: "Starting scan..."}
	e.scanWG.Add(1)
	netKey := e.netKey
	e.mu.Unlock()

	go func() {
		defer e.scanWG.Done()
		defer cancel()
		defer func() {
			e.mu.Lock()
			if e.scanGen == gen {
				e.scanCancel = nil
				e.scanState.Running = false
				if e.scanState.Message == "" {
					e.scanState.Message = "Scan finished"
				}
			}
			e.mu.Unlock()
		}()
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
			e.refreshAccountCache()
		}
		e.opMu.Unlock()
		chain := []string{proto}
		if proto == ProtoAuto {
			chain = append([]string(nil), autoChain...)
		}
		for _, p := range chain {
			if ctx.Err() != nil {
				return
			}
			res, err := e.runScan(ctx, p)
			if err != nil {
				e.logs.Warnf("%s scan: %v", p, err)
				continue
			}
			if ctx.Err() != nil {
				return
			}
			e.mu.Lock()
			if e.scanGen != gen {
				e.mu.Unlock()
				return
			}
			e.scanCache[e.scanKeyFor(netKey, p)] = res
			e.pruneScanCacheLocked()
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
	if e.registerRunning {
		e.mu.Unlock()
		return errors.New("registration is already running")
	}
	if e.state == StateConnecting || e.state == StateConnected || e.disconnecting || e.scanState.Running {
		e.mu.Unlock()
		return errors.New("cannot register while another connection or scan is active")
	}
	e.registerRunning = true
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Minute)
	e.registerCancel = cancel
	e.mu.Unlock()
	go func() {
		defer cancel()
		defer func() {
			e.mu.Lock()
			e.registerRunning = false
			e.registerCancel = nil
			e.mu.Unlock()
		}()
		e.opMu.Lock()
		defer e.opMu.Unlock()
		if err := e.ensureCores(ctx); err != nil {
			e.logs.Errorf("%v", err)
			return
		}
		if err := e.registerAccount(ctx); err != nil {
			e.logs.Errorf("%v", err)
			return
		}
		e.refreshAccountCache()
		e.mu.Lock()
		// A new account invalidates scans keyed to the old session.
		e.scanCache = map[string]*ScanResult{}
		e.saveScanCacheLocked()
		e.mu.Unlock()
	}()
	return nil
}

func (e *Engine) refreshAccountCache() {
	acct, err := e.loadAccount()
	e.mu.Lock()
	defer e.mu.Unlock()
	if err != nil {
		e.accountReady = false
		e.masqueReady = false
		return
	}
	e.accountReady = acct.valid()
	e.masqueReady = acct.validMasque()
}

func (e *Engine) startMonitor(gen uint64) {
	stop := make(chan struct{})
	e.mu.Lock()
	if e.monitorStop != nil {
		close(e.monitorStop)
	}
	e.monitorStop = stop
	e.mu.Unlock()
	go e.monitorLoop(stop, gen)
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

func (e *Engine) monitorLoop(stop <-chan struct{}, gen uint64) {
	ticker := time.NewTicker(time.Second)
	defer ticker.Stop()
	tick := 0
	healthFails := 0
	for {
		select {
		case <-stop:
			return
		case <-ticker.C:
			tick++
			e.mu.Lock()
			ok := e.connectGen == gen && e.state == StateConnected && !e.disconnecting && !e.stopping
			proto := e.activeProto
			mixedPort := e.activeSettings.MixedPort
			e.mu.Unlock()
			if !ok {
				return
			}
			e.sampleTraffic()
			if tick%30 == 0 {
				ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
				if delay, err := e.mihomoDelay(ctx, proxyDisplayName(proto), 5000); err == nil {
					e.mu.Lock()
					if e.connectGen == gen {
						e.latencyMS = float64(delay)
					}
					e.mu.Unlock()
				}
				cancel()
			}
			if tick%60 == 0 {
				ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
				exit, err := fetchTraceCtx(ctx, mixedPort, 12*time.Second)
				cancel()
				if err == nil {
					healthFails = 0
					e.mu.Lock()
					if e.connectGen == gen {
						e.exit = exit
					}
					e.mu.Unlock()
				} else {
					healthFails++
					e.logs.Warnf("Health probe failed (%d/3): %v", healthFails, err)
					if healthFails >= 3 {
						e.stopMonitor()
						go e.recoverTunnel(gen, err.Error())
						return
					}
				}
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
	gen := e.connectGen
	disconnecting := e.disconnecting
	e.mu.Unlock()
	if stopping || disconnecting || state != StateConnected {
		return
	}
	reason := "routing core exited unexpectedly"
	if err := proc.ExitErr(); err != nil {
		reason += ": " + err.Error()
	}
	go e.recoverTunnel(gen, reason)
}

func (e *Engine) proxyJournalPath() string {
	return filepath.Join(e.home, "proxy-backup.json")
}

func (e *Engine) applySystemProxy(port int) error {
	e.proxyMu.Lock()
	defer e.proxyMu.Unlock()
	if !e.proxyApplied {
		saved := winsys.ReadProxy()
		journal := proxyBackup{InstanceID: e.instanceID, Port: port, State: saved}
		if err := writeJSONAtomic(e.proxyJournalPath(), journal); err != nil {
			return fmt.Errorf("write proxy journal: %w", err)
		}
		e.proxySaved = saved
		e.proxyPort = port
	}
	override := "<local>;localhost;127.*;10.*;172.16.*;172.17.*;172.18.*;172.19.*;172.2*;172.30.*;172.31.*;192.168.*"
	if err := winsys.ApplyProxy("127.0.0.1", port, override); err != nil {
		return err
	}
	e.proxyApplied = true
	e.proxyPort = port
	e.logs.Infof("System proxy set to 127.0.0.1:%d", port)
	return nil
}

func (e *Engine) clearSystemProxy() {
	e.proxyMu.Lock()
	defer e.proxyMu.Unlock()
	if !e.proxyApplied {
		return
	}
	port := e.proxyPort
	if winsys.ProxyPointsTo("127.0.0.1", port) {
		if err := winsys.RestoreProxy(e.proxySaved); err != nil {
			e.logs.Warnf("Restore system proxy failed (journal kept for next start): %v", err)
			e.proxyApplied = false
			return
		}
		e.logs.Infof("System proxy restored")
		_ = os.Remove(e.proxyJournalPath())
	} else {
		e.logs.Infof("System proxy was changed by another program; leaving it untouched")
		_ = os.Remove(e.proxyJournalPath())
	}
	e.proxyApplied = false
}

func (e *Engine) cleanupStaleRuntimeFiles() {
	// Never leave a generated config containing private keys behind after a crash.
	_ = os.Remove(filepath.Join(e.home, "mihomo", "config.yaml"))
}

func (e *Engine) recoverStaleProxy() {
	path := e.proxyJournalPath()
	var journal proxyBackup
	if _, err := readJSONWithBackup(path, &journal); err != nil {
		if !errors.Is(err, os.ErrNotExist) {
			e.logs.Warnf("Proxy recovery journal unreadable: %v", err)
		}
		return
	}
	if journal.Port <= 0 || !winsys.ProxyPointsTo("127.0.0.1", journal.Port) {
		_ = os.Remove(path)
		_ = os.Remove(path + ".bak")
		return
	}
	if err := winsys.RestoreProxy(journal.State); err != nil {
		e.logs.Warnf("Recovered proxy restore failed: %v", err)
		return
	}
	_ = os.Remove(path)
	_ = os.Remove(path + ".bak")
	e.logs.Infof("Restored system proxy left behind by a previous run")
}

func (e *Engine) loadControllerSecret() {
	path := filepath.Join(e.home, "mihomo", "controller.secret")
	if raw, err := os.ReadFile(path); err == nil {
		if s := strings.TrimSpace(string(raw)); len(s) >= 24 {
			e.controllerSecret = s
			return
		}
	}
	secret := randomHex(24)
	if err := writeFileAtomic(path, []byte(secret+"\n"), 0o600); err != nil {
		e.logs.Warnf("Could not persist controller secret: %v", err)
	}
	e.controllerSecret = secret
}

// Shutdown stops the tunnel and restores host state.
func (e *Engine) Shutdown() {
	e.mu.Lock()
	e.stopping = true
	e.disconnecting = true
	e.connectGen++
	cancel := e.connectCancel
	e.connectCancel = nil
	scanCancel := e.scanCancel
	e.scanCancel = nil
	regCancel := e.registerCancel
	e.registerCancel = nil
	e.mu.Unlock()
	if cancel != nil {
		cancel()
	}
	if scanCancel != nil {
		scanCancel()
	}
	if regCancel != nil {
		regCancel()
	}
	e.doDisconnect("Engine stopped", StateDisconnected)
}
