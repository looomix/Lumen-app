package engine

import (
	"bytes"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
)

func newTestServer(t *testing.T) (*Server, *httptest.Server) {
	t.Helper()
	eng := New(t.TempDir())
	srv := NewServer(eng, "master-token", 17897, func() {})
	ts := httptest.NewServer(srv.Handler())
	t.Cleanup(func() { ts.Close(); eng.Shutdown() })
	return srv, ts
}

func doReq(t *testing.T, ts *httptest.Server, method, path, token string, body any, mutate func(*http.Request)) (*http.Response, map[string]any, string) {
	t.Helper()
	var rdr io.Reader
	if body != nil {
		b, _ := json.Marshal(body)
		rdr = bytes.NewReader(b)
	}
	req, err := http.NewRequest(method, ts.URL+path, rdr)
	if err != nil {
		t.Fatal(err)
	}
	req.Host = "127.0.0.1:17897"
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	if token != "" {
		req.Header.Set("X-Lumen-Token", token)
	}
	if mutate != nil {
		mutate(req)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	raw, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	var parsed map[string]any
	_ = json.Unmarshal(raw, &parsed)
	return resp, parsed, string(raw)
}

func TestServerAuthBootstrapSession(t *testing.T) {
	_, ts := newTestServer(t)

	resp, body, _ := doReq(t, ts, http.MethodGet, "/api/health", "", nil, nil)
	if resp.StatusCode != 200 || body["ok"] != true || body["instance_id"] == "" {
		t.Fatalf("health failed: %d %v", resp.StatusCode, body)
	}

	// Query tokens were removed and must not authenticate.
	resp, _, _ = doReq(t, ts, http.MethodGet, "/api/status?token=master-token", "", nil, nil)
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("query token must not authenticate, got %d", resp.StatusCode)
	}

	// Bootstrap requires the master token header.
	resp, _, _ = doReq(t, ts, http.MethodPost, "/api/bootstrap", "", map[string]any{}, nil)
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("bootstrap without token = %d", resp.StatusCode)
	}
	resp, boot, _ := doReq(t, ts, http.MethodPost, "/api/bootstrap", "master-token", nil, nil)
	if resp.StatusCode != 200 || boot["code"] == "" {
		t.Fatalf("bootstrap failed: %d %v", resp.StatusCode, boot)
	}
	code := boot["code"].(string)

	resp, _, raw := doReq(t, ts, http.MethodPost, "/api/session", "", map[string]any{"bootstrap": code}, nil)
	if resp.StatusCode != 200 {
		t.Fatalf("session exchange failed: %d %s", resp.StatusCode, raw)
	}
	cookies := resp.Cookies()
	if len(cookies) == 0 || cookies[0].Name != sessionCookieName || !cookies[0].HttpOnly || cookies[0].SameSite != http.SameSiteStrictMode {
		t.Fatalf("unexpected session cookie: %+v", cookies)
	}
	cookie := cookies[0]

	// Bootstrap codes are single-use.
	resp, _, _ = doReq(t, ts, http.MethodPost, "/api/session", "", map[string]any{"bootstrap": code}, nil)
	if resp.StatusCode == 200 {
		t.Fatalf("bootstrap code was reusable")
	}

	resp, _, _ = doReq(t, ts, http.MethodGet, "/api/status", "", nil, func(r *http.Request) {
		r.AddCookie(cookie)
	})
	if resp.StatusCode != 200 {
		t.Fatalf("cookie auth failed: %d", resp.StatusCode)
	}
}

func TestServerGuardAndHeaders(t *testing.T) {
	_, ts := newTestServer(t)
	resp, _, _ := doReq(t, ts, http.MethodGet, "/api/health", "", nil, func(r *http.Request) {
		r.Host = "evil.example:17897"
	})
	if resp.StatusCode != http.StatusForbidden {
		t.Fatalf("bad Host not rejected: %d", resp.StatusCode)
	}
	resp, _, _ = doReq(t, ts, http.MethodGet, "/api/health", "", nil, func(r *http.Request) {
		r.Header.Set("Origin", "http://evil.example")
	})
	if resp.StatusCode != http.StatusForbidden {
		t.Fatalf("bad Origin not rejected: %d", resp.StatusCode)
	}
	resp, _, _ = doReq(t, ts, http.MethodGet, "/api/health", "", nil, func(r *http.Request) {
		r.Header.Set("Sec-Fetch-Site", "cross-site")
	})
	if resp.StatusCode != http.StatusForbidden {
		t.Fatalf("cross-site request not rejected: %d", resp.StatusCode)
	}
	resp, _, _ = doReq(t, ts, http.MethodGet, "/api/health", "", nil, nil)
	if !strings.Contains(resp.Header.Get("Content-Security-Policy"), "frame-ancestors 'none'") {
		t.Fatalf("CSP header missing: %q", resp.Header.Get("Content-Security-Policy"))
	}
	if resp.Header.Get("X-Frame-Options") != "DENY" || resp.Header.Get("X-Content-Type-Options") != "nosniff" {
		t.Fatalf("security headers missing: %+v", resp.Header)
	}
}

func TestServerSettingsValidationAndUnknownFields(t *testing.T) {
	_, ts := newTestServer(t)
	resp, _, _ := doReq(t, ts, http.MethodPut, "/api/settings", "master-token", map[string]any{"dns": "not-an-ip"}, nil)
	if resp.StatusCode != http.StatusBadRequest {
		t.Fatalf("invalid settings accepted: %d", resp.StatusCode)
	}
	resp, _, _ = doReq(t, ts, http.MethodPut, "/api/settings", "master-token", map[string]any{"bogus_field": 1}, nil)
	if resp.StatusCode != http.StatusBadRequest {
		t.Fatalf("unknown field accepted: %d", resp.StatusCode)
	}
	resp, _, _ = doReq(t, ts, http.MethodPut, "/api/settings", "master-token", map[string]any{}, func(r *http.Request) {
		r.Header.Set("Content-Type", "text/plain")
	})
	if resp.StatusCode != http.StatusBadRequest && resp.StatusCode != http.StatusUnsupportedMediaType {
		t.Fatalf("non-JSON content type not rejected: %d", resp.StatusCode)
	}
}

func TestServerLogsSince(t *testing.T) {
	srv, ts := newTestServer(t)
	_, baseCursor := srv.eng.logs.Since(0, 500)
	srv.eng.logs.Add("INFO", "first")
	srv.eng.logs.Add("WARN", "second")
	resp, body, raw := doReq(t, ts, http.MethodGet, "/api/logs?since="+strconv.FormatInt(baseCursor, 10), "master-token", nil, nil)
	if resp.StatusCode != 200 {
		t.Fatalf("logs failed: %d %s", resp.StatusCode, raw)
	}
	if int64(body["cursor"].(float64)) != baseCursor+2 {
		t.Fatalf("unexpected cursor: base=%d body=%v", baseCursor, body)
	}
	logs := body["logs"].([]any)
	if len(logs) != 2 {
		t.Fatalf("expected two incremental logs, got %d: %s", len(logs), raw)
	}
}
