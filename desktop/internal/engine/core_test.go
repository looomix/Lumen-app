package engine

import (
	"crypto/sha256"
	"encoding/hex"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func TestSettingsValidate(t *testing.T) {
	st := defaultSettings()
	if err := st.Validate(); err != nil {
		t.Fatalf("default settings must be valid: %v", err)
	}
	cases := []struct {
		name string
		mut  func(*Settings)
		want string
	}{
		{"protocol", func(s *Settings) { s.Protocol = "bogus" }, "unsupported protocol"},
		{"mode", func(s *Settings) { s.Mode = "bogus" }, "unsupported mode"},
		{"dns-empty", func(s *Settings) { s.DNS = " " }, "dns must"},
		{"dns-hostname", func(s *Settings) { s.DNS = "example.com" }, "dns must"},
		{"mtu-low", func(s *Settings) { s.MTU = 1199 }, "mtu must"},
		{"mtu-high", func(s *Settings) { s.MTU = 1501 }, "mtu must"},
		{"port-low", func(s *Settings) { s.MixedPort = 80 }, "mixed_port"},
		{"port-same", func(s *Settings) { s.MixedPort, s.APIPort = 7897, 7897 }, "must differ"},
		{"sample-low", func(s *Settings) { s.SamplePerSubnet = 0 }, "sample_per_subnet"},
		{"sample-high", func(s *Settings) { s.SamplePerSubnet = 17 }, "sample_per_subnet"},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			s := defaultSettings()
			c.mut(&s)
			err := s.Validate()
			if err == nil || !strings.Contains(err.Error(), c.want) {
				t.Fatalf("Validate() error = %v, want substring %q", err, c.want)
			}
		})
	}
}

func TestPendingFields(t *testing.T) {
	a := defaultSettings()
	a.SchemaVersion = 1
	b := a
	if got := pendingFields(a, b); len(got) != 0 {
		t.Fatalf("expected no pending fields, got %v", got)
	}
	b.Protocol = "wg"
	b.MTU = 1400
	b.DNS = "1.0.0.1"
	got := strings.Join(pendingFields(a, b), ",")
	if got != "protocol,dns,mtu" {
		t.Fatalf("pendingFields = %q", got)
	}
}

func TestRedactSecrets(t *testing.T) {
	in := `private_key="abc" token=deadbeef password: hunter2 Authorization: Bearer eyJhbGciOiAiSFMyNTYiQQ ` +
		`-----BEGIN PRIVATE KEY-----` + "\nsecretmaterial\n" + `-----END PRIVATE KEY----- ` +
		`{"token":"json-secret","nested":"ok"}`
	out := Redact(in)
	for _, leaked := range []string{"abc", "deadbeef", "hunter2", "eyJhbGciOiJIUzI1NiJ9", "secretmaterial", "json-secret"} {
		if strings.Contains(out, leaked) {
			t.Fatalf("secret %q leaked in %q", leaked, out)
		}
	}
	if !strings.Contains(out, `"nested":"ok"`) {
		t.Fatalf("non-secret content was removed: %q", out)
	}
}

func TestAtomicStoreBackupRecovery(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "settings.json")
	good := Settings{Mode: ModeTUN, Protocol: "wg", DNS: "1.1.1.1", MTU: 1280, MixedPort: 7897, APIPort: 7898, SamplePerSubnet: 3}
	good.normalize()
	if err := writeJSONAtomic(path, good); err != nil {
		t.Fatalf("first write: %v", err)
	}
	good.MTU = 1300
	if err := writeJSONAtomic(path, good); err != nil {
		t.Fatalf("second write: %v", err)
	}
	if _, err := os.Stat(path + ".bak"); err != nil {
		t.Fatalf("backup was not created: %v", err)
	}
	if err := os.WriteFile(path, []byte("{broken"), 0o600); err != nil {
		t.Fatal(err)
	}
	var out Settings
	if recovered, err := readJSONWithBackup(path, &out); err != nil || !recovered {
		t.Fatalf("recover from backup failed: recovered=%v err=%v", recovered, err)
	}
	if out.MTU != 1280 {
		t.Fatalf("expected backup MTU 1280, got %d", out.MTU)
	}
	matches, _ := filepath.Glob(path + ".corrupt-*")
	if len(matches) == 0 {
		t.Fatalf("corrupt primary was not quarantined")
	}
}

func TestLogBufferRedactsAndPages(t *testing.T) {
	b := newLogBuffer(10)
	b.Add("INFO", "token=supersecret connected")
	first := b.Tail(10)
	if len(first) != 1 || strings.Contains(first[0].Msg, "supersecret") || first[0].ID != 1 {
		t.Fatalf("unexpected first log: %+v", first)
	}
	b.Add("WARN", "second")
	got, cursor := b.Since(1, 10)
	if len(got) != 1 || got[0].Msg != "second" || cursor != 2 {
		t.Fatalf("Since(1) = %+v cursor=%d", got, cursor)
	}
	got, cursor = b.Since(0, 1)
	if len(got) != 1 || got[0].ID != 2 || cursor != 2 {
		t.Fatalf("Since(0,1) = %+v cursor=%d", got, cursor)
	}
}

func TestLogBufferDedupWindow(t *testing.T) {
	b := newLogBuffer(10)
	b.Add("INFO", "same")
	b.Add("INFO", "same")
	b.Add("INFO", "same")
	if len(b.Tail(10)) != 1 {
		t.Fatalf("repeated lines inside window should collapse")
	}
	// Force the window to expire to check the summary suffix.
	b.mu.Lock()
	b.windowStart = time.Now().Add(-6 * time.Second)
	b.mu.Unlock()
	b.Add("INFO", "same")
	lines := b.Tail(10)
	if len(lines) != 2 || !strings.Contains(lines[1].Msg, "repeated 3 times") {
		t.Fatalf("expected repeated summary, got %+v", lines)
	}
}

func TestBundledCoreEntry(t *testing.T) {
	dir := t.TempDir()
	dst := filepath.Join(dir, "warpscout")
	payload := []byte("pinned-bundled-core")
	if err := os.WriteFile(dst, payload, 0o755); err != nil {
		t.Fatal(err)
	}
	sum := sha256.Sum256(payload)
	spec := coreSpec{
		Key: "warpscout", Version: "1.0.0", ArchiveSHA: "archive",
		ExeName: "warpscout", ExeSize: int64(len(payload)), ExeSHA: hex.EncodeToString(sum[:]),
		Dst: dst, MaxExeSize: 1 << 20,
	}
	e := &Engine{coreDir: dir, logs: newLogBuffer(10)}
	entry, ok := e.bundledCoreEntry(spec)
	if !ok || entry.ExeSHA != spec.ExeSHA || entry.ExeSize != spec.ExeSize {
		t.Fatalf("bundled core was not accepted: ok=%v entry=%+v", ok, entry)
	}
	if err := os.WriteFile(dst, []byte("tampered"), 0o755); err != nil {
		t.Fatal(err)
	}
	if _, ok := e.bundledCoreEntry(spec); ok {
		t.Fatalf("tampered bundled core must be rejected")
	}
}

func TestRenderMihomoConfigSetsProxyServerNameserver(t *testing.T) {
	acct := &account{PrivateKey: "priv", PeerPublicKey: "pub", IPv4: "172.16.0.2/32"}
	st := Settings{Mode: ModeSystemProxy, DNS: "1.1.1.1", MTU: 1280, MixedPort: 7897, APIPort: 9097}
	cfg, err := renderMihomoConfig(ProtoWG, "162.159.192.1:2408", acct, st, "secret")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(cfg, "  proxy-server-nameserver:\n    - 1.1.1.1\n") {
		t.Fatalf("config missing proxy-server-nameserver:\n%s", cfg)
	}
	st.DNS = "   "
	cfg, err = renderMihomoConfig(ProtoWG, "162.159.192.1:2408", acct, st, "secret")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(cfg, "  proxy-server-nameserver:\n    - 1.1.1.1\n") {
		t.Fatalf("blank DNS did not fall back to proxy-server-nameserver:\n%s", cfg)
	}
}
