package engine

import (
	"runtime"
	"time"
)

// Version is the desktop client and background worker version.
const Version = "1.6.4"

// App metadata shown inside the UI (never referenced from README.md).
const (
	ReleasesURL = "https://github.com/looomix/Lumen-app/releases"
	ContactMail = "wu011111@gmail.com"
)

// Protocol identifiers shared with the warpscout scan engine.
const (
	ProtoAuto       = "auto"
	ProtoMASQUEH3   = "masque"
	ProtoMASQUEH2   = "masque-h2"
	ProtoWG         = "wg"
	ProtoAWG        = "awg"
	ProtoDirect     = "direct"
	ModeSystemProxy = "system-proxy"
	ModeTUN         = "tun"
)

// Protocols lists the selectable tunnel protocols in display order.
var Protocols = []string{ProtoAuto, ProtoMASQUEH3, ProtoMASQUEH2, ProtoWG, ProtoAWG}

// autoChain is the fallback order used by "auto": MASQUE over QUIC first,
// then MASQUE over TCP, then plain WireGuard, then obfuscated AmneziaWG.
var autoChain = []string{ProtoMASQUEH3, ProtoMASQUEH2, ProtoWG, ProtoAWG}

// Settings is the persisted user configuration (config.json).
type Settings struct {
	SchemaVersion   int    `json:"schema_version"`
	Protocol        string `json:"protocol"`
	Mode            string `json:"mode"`
	DNS             string `json:"dns"`
	MTU             int    `json:"mtu"`
	MixedPort       int    `json:"mixed_port"`
	APIPort         int    `json:"api_port"`
	IPv6            bool   `json:"ipv6"`
	AutoConnect     bool   `json:"auto_connect"`
	SamplePerSubnet int    `json:"sample_per_subnet"`
}

func defaultMode() string {
	// Linux uses the TUN routing core because there is no portable system proxy.
	if runtime.GOOS == "linux" {
		return ModeTUN
	}
	return ModeSystemProxy
}

func defaultSettings() Settings {
	return Settings{
		SchemaVersion:   1,
		Protocol:        ProtoAuto,
		Mode:            defaultMode(),
		DNS:             "1.1.1.1",
		MTU:             1280,
		MixedPort:       7897,
		APIPort:         9097,
		IPv6:            true,
		AutoConnect:     false,
		SamplePerSubnet: 3,
	}
}

func (s *Settings) normalize() {
	s.SchemaVersion = 1
	okProto := false
	for _, p := range Protocols {
		if s.Protocol == p {
			okProto = true
			break
		}
	}
	if !okProto {
		s.Protocol = ProtoAuto
	}
	if runtime.GOOS == "linux" {
		s.Mode = ModeTUN
	} else if s.Mode != ModeSystemProxy && s.Mode != ModeTUN {
		s.Mode = ModeSystemProxy
	}
	if s.DNS == "" {
		s.DNS = "1.1.1.1"
	}
	if s.MTU < 1200 || s.MTU > 1500 {
		s.MTU = 1280
	}
	if s.MixedPort < 1024 || s.MixedPort > 65535 {
		s.MixedPort = 7897
	}
	if s.APIPort < 1024 || s.APIPort > 65535 || s.APIPort == s.MixedPort {
		s.APIPort = 9097
	}
	if s.SamplePerSubnet < 1 || s.SamplePerSubnet > 16 {
		s.SamplePerSubnet = 3
	}
}

// account mirrors the warpscout-account.json written by the scan engine.
type account struct {
	ID            string         `json:"id"`
	Token         string         `json:"token"`
	PrivateKey    string         `json:"private_key"`
	PeerPublicKey string         `json:"peer_public_key"`
	IPv4          string         `json:"ipv4,omitempty"`
	IPv6          string         `json:"ipv6,omitempty"`
	Masque        *masqueAccount `json:"masque,omitempty"`
	Outer         *account       `json:"outer,omitempty"`
}

type masqueAccount struct {
	ID            string `json:"id"`
	Token         string `json:"token"`
	PrivateKey    string `json:"private_key"`
	PeerPublicKey string `json:"peer_public_key"`
	IPv4          string `json:"ipv4"`
	IPv6          string `json:"ipv6"`
}

func (a *account) valid() bool {
	return a != nil && a.PrivateKey != "" && a.PeerPublicKey != ""
}

func (a *account) validMasque() bool {
	return a != nil && a.Masque != nil && a.Masque.PrivateKey != "" && a.Masque.PeerPublicKey != ""
}

// Endpoint is one scanned WARP entry point.
type Endpoint struct {
	Endpoint    string   `json:"endpoint"`
	IP          string   `json:"ip"`
	Port        int      `json:"port"`
	SeenAs      *string  `json:"seen_as"`
	Node        *string  `json:"node"`
	NodeCity    *string  `json:"node_city"`
	NodeCountry *string  `json:"node_country"`
	PingMS      *float64 `json:"ping_ms"`
	TunPingMS   *float64 `json:"tun_ping_ms"`
	LossPct     *float64 `json:"loss_pct"`
	SpeedMbps   *float64 `json:"speed_mbps"`
	Measured    bool     `json:"measured"`
	Torn        bool     `json:"torn"`
}

// ScanResult is the cached outcome of one protocol scan.
type ScanResult struct {
	Proto        string     `json:"proto"`
	Total        int        `json:"total"`
	WorkingCount int        `json:"working_count"`
	Best         *string    `json:"best"`
	Picks        []Endpoint `json:"picks"`
	Working      []Endpoint `json:"working"`
	Torn         []Endpoint `json:"torn"`
	ScannedAt    time.Time  `json:"scanned_at"`
}

// ScanProgress reports a scan that is currently running.
type ScanProgress struct {
	Running bool   `json:"running"`
	Proto   string `json:"proto"`
	Phase   string `json:"phase"`
	Done    int    `json:"done"`
	Total   int    `json:"total"`
	Message string `json:"message"`
}

// ExitInfo is the public egress observed through the active tunnel.
type ExitInfo struct {
	IP      string `json:"ip"`
	Country string `json:"country"`
	Colo    string `json:"colo"`
}

// LogLine is one engine log record.
type LogLine struct {
	ID    int64  `json:"id"`
	Time  string `json:"time"`
	Level string `json:"level"`
	Msg   string `json:"msg"`
}

// CoreInfo reports availability of the sidecar binaries.
type CoreInfo struct {
	Warpscout bool   `json:"warpscout"`
	Mihomo    bool   `json:"mihomo"`
	MihomoVer string `json:"mihomo_version"`
}

// Status is the full snapshot served by GET /api/status.
type Status struct {
	Version        string                 `json:"version"`
	State          string                 `json:"state"`
	Message        string                 `json:"message"`
	Protocol       string                 `json:"protocol"`
	ActiveProtocol string                 `json:"active_protocol"`
	Endpoint       string                 `json:"endpoint"`
	Node           string                 `json:"node"`
	NodeCity       string                 `json:"node_city"`
	NodeCountry    string                 `json:"node_country"`
	Exit           ExitInfo               `json:"exit"`
	LatencyMS      float64                `json:"latency_ms"`
	LossPct        float64                `json:"loss_pct"`
	SessionSeconds int64                  `json:"session_seconds"`
	UpBytes        int64                  `json:"up_bytes"`
	DownBytes      int64                  `json:"down_bytes"`
	UpBPS          float64                `json:"up_bps"`
	DownBPS        float64                `json:"down_bps"`
	Mode           string                 `json:"mode"`
	ActiveMode     string                 `json:"active_mode"`
	PendingRestart bool                   `json:"pending_restart"`
	PendingFields  []string               `json:"pending_fields"`
	Registering    bool                   `json:"registering"`
	SystemProxy    bool                   `json:"system_proxy"`
	Elevated       bool                   `json:"elevated"`
	AccountReady   bool                   `json:"account_ready"`
	MasqueReady    bool                   `json:"masque_ready"`
	Settings       Settings               `json:"settings"`
	Scan           ScanProgress           `json:"scan"`
	ScanProtocols  map[string]ScanSummary `json:"scan_summary"`
	Logs           []LogLine              `json:"logs,omitempty"`
	Cores          CoreInfo               `json:"cores"`
	ReleasesURL    string                 `json:"releases_url"`
	ContactMail    string                 `json:"contact_mail"`
	ConnectedAt    string                 `json:"connected_at"`
	LastScan       map[string]time.Time   `json:"last_scan"`
	ProtocolOrder  []string               `json:"protocols"`
}

// ScanSummary is a compact per-protocol cache indicator for the UI.
type ScanSummary struct {
	Working   int       `json:"working"`
	Torn      int       `json:"torn"`
	Best      string    `json:"best"`
	ScannedAt time.Time `json:"scanned_at"`
}
