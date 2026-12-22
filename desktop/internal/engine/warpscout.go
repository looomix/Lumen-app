package engine

import (
	"archive/tar"
	"archive/zip"
	"bufio"
	"bytes"
	"compress/gzip"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path"
	"path/filepath"
	"strings"
	"time"

	"github.com/looomix/lumen/desktop/internal/winsys"
)

const maxExecutableLen = 160 << 20

type coreSpec struct {
	Key         string
	DisplayName string
	Version     string
	URL         string
	ArchiveSize int64
	ArchiveSHA  string
	ArchiveKind string
	ExeName     string
	ExeSize     int64
	ExeSHA      string
	Dst         string
	MaxExeSize  int64
}

type coreManifestEntry struct {
	Version    string `json:"version"`
	ArchiveSHA string `json:"archive_sha256"`
	ExeSHA     string `json:"exe_sha256"`
	ExeSize    int64  `json:"exe_size"`
}

type coreManifest struct {
	Version int                          `json:"version"`
	Cores   map[string]coreManifestEntry `json:"cores"`
}

func (e *Engine) warpscoutPath() string {
	return filepath.Join(e.coreDir, warpscoutBinaryName)
}

func (e *Engine) mihomoPath() string {
	return filepath.Join(e.coreDir, mihomoBinaryName)
}

func (e *Engine) accountPath() string {
	return filepath.Join(e.home, "account.json")
}

func (e *Engine) coreManifestPath() string {
	return filepath.Join(e.coreDir, "manifest.json")
}

func (e *Engine) coreSpecs() []coreSpec {
	return platformCoreSpecs(e)
}

func (e *Engine) loadCoreManifest() coreManifest {
	m := coreManifest{Version: 1, Cores: map[string]coreManifestEntry{}}
	if _, err := readJSONWithBackup(e.coreManifestPath(), &m); err != nil || m.Cores == nil {
		m.Cores = map[string]coreManifestEntry{}
	}
	return m
}

func (e *Engine) saveCoreManifest(m coreManifest) {
	if err := writeJSONAtomic(e.coreManifestPath(), m); err != nil {
		e.logs.Warnf("Save core manifest failed: %v", err)
	}
}

func verifyFileSHA(path string) (string, int64, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", 0, err
	}
	defer f.Close()
	h := sha256.New()
	n, err := io.Copy(h, f)
	if err != nil {
		return "", 0, err
	}
	return hex.EncodeToString(h.Sum(nil)), n, nil
}

func coreInstallValid(spec coreSpec, entry coreManifestEntry) bool {
	if entry.Version != spec.Version || entry.ArchiveSHA != spec.ArchiveSHA || entry.ExeSize <= 0 {
		return false
	}
	st, err := os.Stat(spec.Dst)
	if err != nil || st.IsDir() || st.Size() != entry.ExeSize {
		return false
	}
	sum, size, err := verifyFileSHA(spec.Dst)
	return err == nil && size == entry.ExeSize && sum == entry.ExeSHA
}

// ensureCores makes sure both sidecar binaries exist and match their pinned
// official release metadata. Hash mismatches or partial downloads are rejected.
func (e *Engine) ensureCores(ctx context.Context) error {
	if err := ensureDir(e.coreDir); err != nil {
		return err
	}
	manifest := e.loadCoreManifest()
	changed := false
	for _, spec := range e.coreSpecs() {
		entry := manifest.Cores[spec.Key]
		if coreInstallValid(spec, entry) {
			continue
		}
		if newEntry, ok := e.bundledCoreEntry(spec); ok {
			manifest.Cores[spec.Key] = newEntry
			changed = true
			e.logs.Infof("%s verified from bundled cores (sha256 %s...)", spec.DisplayName, newEntry.ExeSHA[:12])
			continue
		}
		e.logs.Infof("Verifying and installing %s v%s...", spec.DisplayName, spec.Version)
		newEntry, err := downloadZipExe(ctx, spec)
		if err != nil {
			return fmt.Errorf("%s is missing or corrupt and download failed: %w", spec.DisplayName, err)
		}
		manifest.Cores[spec.Key] = newEntry
		changed = true
		e.logs.Infof("%s ready (sha256 %s...)", spec.DisplayName, newEntry.ExeSHA[:12])
	}
	if changed {
		e.saveCoreManifest(manifest)
	}
	return nil
}

// bundledCoreEntry accepts a sidecar binary already shipped with the client or
// placed next to the executable, provided it exactly matches the pinned build.
// This lets the packaged desktop client work offline without downloading cores.
func (e *Engine) bundledCoreEntry(spec coreSpec) (coreManifestEntry, bool) {
	if spec.ExeSize <= 0 || spec.ExeSHA == "" {
		return coreManifestEntry{}, false
	}
	entry := coreManifestEntry{
		Version:    spec.Version,
		ArchiveSHA: spec.ArchiveSHA,
		ExeSHA:     spec.ExeSHA,
		ExeSize:    spec.ExeSize,
	}
	candidates := []string{spec.Dst}
	if exe, err := os.Executable(); err == nil {
		exeDir := filepath.Dir(exe)
		candidates = append(candidates,
			filepath.Join(exeDir, "cores", spec.ExeName),
			filepath.Join(exeDir, "core", spec.ExeName),
		)
	}
	for _, candidate := range candidates {
		if candidate == "" {
			continue
		}
		st, err := os.Stat(candidate)
		if err != nil || st.IsDir() || st.Size() != spec.ExeSize {
			continue
		}
		sum, size, err := verifyFileSHA(candidate)
		if err != nil || size != spec.ExeSize || sum != spec.ExeSHA {
			continue
		}
		if candidate != spec.Dst {
			f, err := os.Open(candidate)
			if err != nil {
				continue
			}
			_, _, copyErr := writeCoreExe(f, spec)
			f.Close()
			if copyErr != nil {
				continue
			}
		}
		return entry, true
	}
	return coreManifestEntry{}, false
}

func downloadZipExe(ctx context.Context, spec coreSpec) (coreManifestEntry, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, spec.URL, nil)
	if err != nil {
		return coreManifestEntry{}, err
	}
	req.Header.Set("User-Agent", "Lumen-Desktop/"+Version)
	client := &http.Client{Timeout: 8 * time.Minute}
	resp, err := client.Do(req)
	if err != nil {
		return coreManifestEntry{}, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return coreManifestEntry{}, fmt.Errorf("HTTP %d from %s", resp.StatusCode, spec.URL)
	}
	part := spec.Dst + ".download.part"
	_ = os.Remove(part)
	f, err := os.Create(part)
	if err != nil {
		return coreManifestEntry{}, err
	}
	cleanupPart := true
	defer func() {
		if cleanupPart {
			_ = os.Remove(part)
		}
	}()
	h := sha256.New()
	limited := io.LimitReader(resp.Body, spec.ArchiveSize+1)
	written, copyErr := io.Copy(io.MultiWriter(f, h), limited)
	closeErr := f.Close()
	if copyErr != nil {
		return coreManifestEntry{}, copyErr
	}
	if closeErr != nil {
		return coreManifestEntry{}, closeErr
	}
	if written != spec.ArchiveSize {
		return coreManifestEntry{}, fmt.Errorf("archive size mismatch: got %d, want %d", written, spec.ArchiveSize)
	}
	if got := hex.EncodeToString(h.Sum(nil)); got != spec.ArchiveSHA {
		return coreManifestEntry{}, fmt.Errorf("archive sha256 mismatch: got %s", got)
	}
	rv, err := extractCoreArchive(part, spec)
	if err != nil {
		return coreManifestEntry{}, err
	}
	return rv, nil
}

func coreEntryMatches(spec coreSpec, entryName string) bool {
	base := strings.ToLower(path.Base(strings.ReplaceAll(entryName, "\\", "/")))
	want := strings.ToLower(spec.ExeName)
	if base == want {
		return true
	}
	if strings.HasPrefix(want, "mihomo") {
		return strings.HasPrefix(base, "mihomo") && (strings.HasSuffix(base, ".exe") || !strings.Contains(base, "."))
	}
	return false
}

func extractCoreArchive(archivePath string, spec coreSpec) (coreManifestEntry, error) {
	switch spec.ArchiveKind {
	case "zip":
		zr, err := zip.OpenReader(archivePath)
		if err != nil {
			return coreManifestEntry{}, fmt.Errorf("open archive: %w", err)
		}
		defer zr.Close()
		for _, zf := range zr.File {
			if zf.FileInfo().IsDir() || !coreEntryMatches(spec, zf.Name) {
				continue
			}
			if zf.UncompressedSize64 > uint64(spec.MaxExeSize) {
				return coreManifestEntry{}, fmt.Errorf("%s is too large inside archive", zf.Name)
			}
			rc, err := zf.Open()
			if err != nil {
				return coreManifestEntry{}, err
			}
			exeSHA, n, err := writeCoreExe(rc, spec)
			rc.Close()
			if err != nil {
				return coreManifestEntry{}, err
			}
			return coreManifestEntry{Version: spec.Version, ArchiveSHA: spec.ArchiveSHA, ExeSHA: exeSHA, ExeSize: n}, nil
		}
		return coreManifestEntry{}, fmt.Errorf("%s not found inside archive", spec.ExeName)

	case "tar.gz":
		f, err := os.Open(archivePath)
		if err != nil {
			return coreManifestEntry{}, err
		}
		defer f.Close()
		gz, err := gzip.NewReader(f)
		if err != nil {
			return coreManifestEntry{}, fmt.Errorf("open gzip archive: %w", err)
		}
		defer gz.Close()
		tr := tar.NewReader(gz)
		for {
			hdr, err := tr.Next()
			if errors.Is(err, io.EOF) {
				break
			}
			if err != nil {
				return coreManifestEntry{}, fmt.Errorf("read tar archive: %w", err)
			}
			if hdr.Typeflag != tar.TypeReg && hdr.Typeflag != tar.TypeRegA {
				continue
			}
			if !coreEntryMatches(spec, hdr.Name) {
				continue
			}
			if hdr.Size > spec.MaxExeSize {
				return coreManifestEntry{}, fmt.Errorf("%s is too large inside archive", hdr.Name)
			}
			exeSHA, n, err := writeCoreExe(tr, spec)
			if err != nil {
				return coreManifestEntry{}, err
			}
			return coreManifestEntry{Version: spec.Version, ArchiveSHA: spec.ArchiveSHA, ExeSHA: exeSHA, ExeSize: n}, nil
		}
		return coreManifestEntry{}, fmt.Errorf("%s not found inside archive", spec.ExeName)

	case "gz":
		f, err := os.Open(archivePath)
		if err != nil {
			return coreManifestEntry{}, err
		}
		defer f.Close()
		gz, err := gzip.NewReader(f)
		if err != nil {
			return coreManifestEntry{}, fmt.Errorf("open gzip archive: %w", err)
		}
		defer gz.Close()
		exeSHA, n, err := writeCoreExe(gz, spec)
		if err != nil {
			return coreManifestEntry{}, err
		}
		return coreManifestEntry{Version: spec.Version, ArchiveSHA: spec.ArchiveSHA, ExeSHA: exeSHA, ExeSize: n}, nil

	default:
		return coreManifestEntry{}, fmt.Errorf("unsupported core archive kind %q", spec.ArchiveKind)
	}
}

func writeCoreExe(r io.Reader, spec coreSpec) (string, int64, error) {
	newPath := spec.Dst + ".new"
	_ = os.Remove(newPath)
	out, err := os.OpenFile(newPath, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o755)
	if err != nil {
		return "", 0, err
	}
	exeHash := sha256.New()
	n, copyErr := io.Copy(io.MultiWriter(out, exeHash), io.LimitReader(r, spec.MaxExeSize+1))
	syncErr := out.Sync()
	closeErr := out.Close()
	if copyErr != nil || syncErr != nil || closeErr != nil {
		_ = os.Remove(newPath)
		if copyErr != nil {
			return "", 0, copyErr
		}
		if syncErr != nil {
			return "", 0, syncErr
		}
		return "", 0, closeErr
	}
	if n <= 0 || n > spec.MaxExeSize {
		_ = os.Remove(newPath)
		return "", 0, fmt.Errorf("%s extracted size is invalid (%d bytes)", spec.ExeName, n)
	}
	_ = os.Chmod(newPath, 0o755)
	if err := os.Rename(newPath, spec.Dst); err != nil {
		_ = os.Remove(newPath)
		return "", 0, err
	}
	return hex.EncodeToString(exeHash.Sum(nil)), n, nil
}

// loadAccount reads account.json (warpscout format).
func (e *Engine) loadAccount() (*account, error) {
	data, err := os.ReadFile(e.accountPath())
	if err != nil {
		return nil, err
	}
	var a account
	if err := json.Unmarshal(data, &a); err != nil {
		return nil, fmt.Errorf("parse account: %w", err)
	}
	if !a.valid() {
		return nil, errors.New("account file is incomplete")
	}
	return &a, nil
}

// registerAccount creates a fresh WARP device through the warpscout engine.
func (e *Engine) registerAccount(ctx context.Context) error {
	if !fileExists(e.warpscoutPath()) {
		return errors.New("warpscout core is not available")
	}
	e.logs.Infof("Registering a new WARP device...")
	cctx, cancel := context.WithTimeout(ctx, 150*time.Second)
	defer cancel()
	cmd := exec.CommandContext(cctx, e.warpscoutPath(), "register", "-a", e.accountPath())
	cmd.Dir = e.home
	winsys.HideWindow(cmd)
	var out bytes.Buffer
	cmd.Stdout = &out
	cmd.Stderr = &out
	err := cmd.Run()
	for _, line := range strings.Split(strings.TrimSpace(out.String()), "\n") {
		line = strings.TrimSpace(line)
		if line != "" {
			e.logs.Infof("warpscout: %s", line)
		}
	}
	if err != nil {
		return fmt.Errorf("registration failed: %w", err)
	}
	if _, err := e.loadAccount(); err != nil {
		return fmt.Errorf("registration finished but the account file is unusable: %w", err)
	}
	e.logs.Infof("WARP device registered")
	return nil
}

type wsProgressEvent struct {
	Event string `json:"event"`
	Phase string `json:"phase"`
	Done  int    `json:"done"`
	Total int    `json:"total"`
}

type wsEndpointEvent struct {
	Event    string   `json:"event"`
	Endpoint Endpoint `json:"endpoint"`
}

type wsResult struct {
	Total        int        `json:"total"`
	WorkingCount int        `json:"working_count"`
	Best         *string    `json:"best"`
	Picks        []Endpoint `json:"picks"`
	Working      []Endpoint `json:"working"`
	Torn         []Endpoint `json:"torn"`
}

type wsDoneEvent struct {
	Event  string   `json:"event"`
	Result wsResult `json:"result"`
}

type wsErrorEvent struct {
	Event string `json:"event"`
	Error string `json:"error"`
}

// scanProto runs the warpscout scanner for one protocol and returns the parsed
// result. Live progress is published through the engine scan state.
func (e *Engine) scanProto(ctx context.Context, proto string) (*ScanResult, error) {
	if !fileExists(e.warpscoutPath()) {
		return nil, errors.New("warpscout core is not available")
	}
	args := []string{"scan", "-a", e.accountPath(), "-p", proto, "-P", "-stream-json", "-no-report"}
	if proto == ProtoWG || proto == ProtoAWG {
		args = append(args, "-n", fmt.Sprintf("%d", e.Settings().SamplePerSubnet), "-timeout", "2")
	}
	e.logs.Infof("Scanning %s endpoints (warpscout)...", proto)
	cmd := exec.CommandContext(ctx, e.warpscoutPath(), args...)
	cmd.Dir = e.home
	winsys.HideWindow(cmd)
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		return nil, err
	}
	stderr, err := cmd.StderrPipe()
	if err != nil {
		return nil, err
	}
	if err := cmd.Start(); err != nil {
		return nil, err
	}

	var result *wsResult
	go func() {
		sc := bufio.NewScanner(stderr)
		for sc.Scan() {
			line := strings.TrimSpace(sc.Text())
			if line != "" {
				e.logs.Add("WARN", "warpscout: "+line)
			}
		}
	}()

	sc := bufio.NewScanner(stdout)
	sc.Buffer(make([]byte, 0, 64*1024), 4*1024*1024)
	for sc.Scan() {
		line := strings.TrimSpace(sc.Text())
		if line == "" {
			continue
		}
		var head struct {
			Event string `json:"event"`
		}
		if json.Unmarshal([]byte(line), &head) != nil {
			continue
		}
		switch head.Event {
		case "progress":
			var ev wsProgressEvent
			if json.Unmarshal([]byte(line), &ev) == nil {
				e.setScanProgress(func(p *ScanProgress) {
					p.Phase = ev.Phase
					p.Done = ev.Done
					p.Total = ev.Total
				})
			}
		case "done":
			var ev wsDoneEvent
			if json.Unmarshal([]byte(line), &ev) == nil {
				r := ev.Result
				result = &r
			}
		case "error":
			var ev wsErrorEvent
			if json.Unmarshal([]byte(line), &ev) == nil && ev.Error != "" {
				e.logs.Warnf("warpscout: %s", ev.Error)
			}
		}
	}
	waitErr := cmd.Wait()
	if result == nil {
		if waitErr != nil {
			return nil, fmt.Errorf("%s scan failed: %w", proto, waitErr)
		}
		return nil, fmt.Errorf("%s scan returned no result", proto)
	}
	res := &ScanResult{
		Proto:        proto,
		Total:        result.Total,
		WorkingCount: result.WorkingCount,
		Best:         result.Best,
		Picks:        result.Picks,
		Working:      result.Working,
		Torn:         result.Torn,
		ScannedAt:    time.Now().UTC(),
	}
	if res.Picks == nil {
		res.Picks = []Endpoint{}
	}
	if res.Working == nil {
		res.Working = []Endpoint{}
	}
	if res.Torn == nil {
		res.Torn = []Endpoint{}
	}
	e.logs.Infof("%s scan finished: %d working of %d probed", proto, res.WorkingCount, res.Total)
	return res, nil
}
