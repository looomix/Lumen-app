package engine

import (
	"archive/zip"
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"time"

	"github.com/looomix/lumen/desktop/internal/winsys"
)

const (
	warpscoutURL = "https://github.com/vernette/warpscout/releases/download/v0.19.0/warpscout_0.19.0_windows_amd64.zip"
	mihomoURL    = "https://github.com/MetaCubeX/mihomo/releases/download/v1.19.35/mihomo-windows-amd64-compatible-v1.19.35.zip"
)

func (e *Engine) warpscoutPath() string {
	return filepath.Join(e.coreDir, "warpscout.exe")
}

func (e *Engine) mihomoPath() string {
	return filepath.Join(e.coreDir, "mihomo.exe")
}

func (e *Engine) accountPath() string {
	return filepath.Join(e.home, "account.json")
}

// ensureCores makes sure both sidecar binaries exist, downloading them from
// their official GitHub releases when they are missing.
func (e *Engine) ensureCores(ctx context.Context) error {
	if err := ensureDir(e.coreDir); err != nil {
		return err
	}
	if !fileExists(e.warpscoutPath()) {
		e.logs.Infof("Downloading warpscout scan engine...")
		if err := downloadZipExe(ctx, warpscoutURL, "warpscout.exe", e.warpscoutPath()); err != nil {
			return fmt.Errorf("warpscout core is missing and download failed: %w", err)
		}
		e.logs.Infof("warpscout scan engine ready")
	}
	if !fileExists(e.mihomoPath()) {
		e.logs.Infof("Downloading mihomo routing core...")
		if err := downloadZipExe(ctx, mihomoURL, "mihomo.exe", e.mihomoPath()); err != nil {
			return fmt.Errorf("mihomo core is missing and download failed: %w", err)
		}
		e.logs.Infof("mihomo routing core ready")
	}
	return nil
}

func downloadZipExe(ctx context.Context, url, wantName, dst string) error {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return err
	}
	req.Header.Set("User-Agent", "Lumen-Desktop/"+Version)
	client := &http.Client{Timeout: 5 * time.Minute}
	resp, err := client.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("HTTP %d from %s", resp.StatusCode, url)
	}
	tmp := dst + ".download.zip"
	f, err := os.Create(tmp)
	if err != nil {
		return err
	}
	if _, err := io.Copy(f, resp.Body); err != nil {
		f.Close()
		_ = os.Remove(tmp)
		return err
	}
	f.Close()
	defer os.Remove(tmp)

	zr, err := zip.OpenReader(tmp)
	if err != nil {
		return fmt.Errorf("open archive: %w", err)
	}
	defer zr.Close()
	for _, zf := range zr.File {
		if zf.FileInfo().IsDir() {
			continue
		}
		base := strings.ToLower(filepath.Base(zf.Name))
		if base != wantName && !(wantName == "mihomo.exe" && strings.HasPrefix(base, "mihomo") && strings.HasSuffix(base, ".exe")) {
			continue
		}
		rc, err := zf.Open()
		if err != nil {
			return err
		}
		out, err := os.OpenFile(dst, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o755)
		if err != nil {
			rc.Close()
			return err
		}
		_, copyErr := io.Copy(out, rc)
		rc.Close()
		out.Close()
		if copyErr != nil {
			return copyErr
		}
		return nil
	}
	return fmt.Errorf("%s not found inside archive", wantName)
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
		args = append(args, "-n", fmt.Sprintf("%d", e.settings.SamplePerSubnet), "-timeout", "2")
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