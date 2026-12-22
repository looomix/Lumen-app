package engine

import (
	"bytes"
	"context"
	"crypto/subtle"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/looomix/lumen/desktop/internal/webui"
)

const (
	sessionCookieName = "lumen_session"
	bootstrapTTL      = 90 * time.Second
	sessionTTL        = 24 * time.Hour
	updateCacheTTL    = 6 * time.Hour
)

// Server exposes the engine HTTP API and the embedded web interface.
type Server struct {
	eng        *Engine
	token      string
	instanceID string
	port       int
	onQuit     func()
	assets     fs.FS
	started    time.Time

	authMu     sync.Mutex
	bootstrap  map[string]time.Time
	sessions   map[string]time.Time
	updateMu   sync.Mutex
	updateAt   time.Time
	updateETag string
	updateBody map[string]any
}

// NewServer builds the HTTP handler set for the engine.
func NewServer(eng *Engine, token string, port int, onQuit func()) *Server {
	return &Server{
		eng:        eng,
		token:      token,
		instanceID: eng.InstanceID(),
		port:       port,
		onQuit:     onQuit,
		assets:     webui.Assets(),
		started:    time.Now(),
		bootstrap:  map[string]time.Time{},
		sessions:   map[string]time.Time{},
	}
}

func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/api/health", s.handleHealth)
	mux.HandleFunc("/api/bootstrap", s.tokenOnly(s.handleBootstrap))
	mux.HandleFunc("/api/session", s.handleSession)
	mux.HandleFunc("/api/status", s.auth(s.handleStatus))
	mux.HandleFunc("/api/connect", s.auth(s.handleConnect))
	mux.HandleFunc("/api/disconnect", s.auth(s.handleDisconnect))
	mux.HandleFunc("/api/scan", s.auth(s.handleScan))
	mux.HandleFunc("/api/register", s.auth(s.handleRegister))
	mux.HandleFunc("/api/settings", s.auth(s.handleSettings))
	mux.HandleFunc("/api/endpoints", s.auth(s.handleEndpoints))
	mux.HandleFunc("/api/logs", s.auth(s.handleLogs))
	mux.HandleFunc("/api/update", s.auth(s.handleUpdate))
	mux.HandleFunc("/api/quit", s.auth(s.handleQuit))
	mux.Handle("/", s.staticHandler())
	return s.guard(mux)
}

func (s *Server) allowedOrigins() (map[string]bool, error) {
	host := fmt.Sprintf("127.0.0.1:%d", s.port)
	localhost := fmt.Sprintf("localhost:%d", s.port)
	return map[string]bool{
		host:                  true,
		localhost:             true,
		"http://" + host:      true,
		"http://" + localhost: true,
	}, nil
}

func (s *Server) guard(next http.Handler) http.Handler {
	allowed, _ := s.allowedOrigins()
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !allowed[strings.ToLower(r.Host)] {
			writeJSON(w, http.StatusForbidden, map[string]any{"ok": false, "error": "host not allowed"})
			return
		}
		if origin := strings.TrimRight(r.Header.Get("Origin"), "/"); origin != "" && !allowed[strings.ToLower(origin)] {
			writeJSON(w, http.StatusForbidden, map[string]any{"ok": false, "error": "origin not allowed"})
			return
		}
		if strings.EqualFold(r.Header.Get("Sec-Fetch-Site"), "cross-site") {
			writeJSON(w, http.StatusForbidden, map[string]any{"ok": false, "error": "cross-site request blocked"})
			return
		}
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("X-Frame-Options", "DENY")
		w.Header().Set("Referrer-Policy", "no-referrer")
		w.Header().Set("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
		next.ServeHTTP(w, r)
	})
}

func (s *Server) tokenOnly(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !s.masterTokenOK(r.Header.Get("X-Lumen-Token")) {
			writeJSON(w, http.StatusUnauthorized, map[string]any{"ok": false, "error": "unauthorized"})
			return
		}
		next(w, r)
	}
}

func (s *Server) masterTokenOK(got string) bool {
	return len(got) > 0 && subtle.ConstantTimeCompare([]byte(got), []byte(s.token)) == 1
}

func (s *Server) auth(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if s.masterTokenOK(r.Header.Get("X-Lumen-Token")) {
			next(w, r)
			return
		}
		if c, err := r.Cookie(sessionCookieName); err == nil && s.sessionValid(c.Value) {
			next(w, r)
			return
		}
		writeJSON(w, http.StatusUnauthorized, map[string]any{"ok": false, "error": "unauthorized"})
	}
}

func (s *Server) sessionValid(token string) bool {
	if token == "" {
		return false
	}
	s.authMu.Lock()
	defer s.authMu.Unlock()
	exp, ok := s.sessions[token]
	if !ok {
		return false
	}
	if time.Now().After(exp) {
		delete(s.sessions, token)
		return false
	}
	return true
}

func (s *Server) handleBootstrap(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use POST"})
		return
	}
	code := randomHex(18)
	now := time.Now()
	s.authMu.Lock()
	for k, exp := range s.bootstrap {
		if now.After(exp) {
			delete(s.bootstrap, k)
		}
	}
	s.bootstrap[code] = now.Add(bootstrapTTL)
	s.authMu.Unlock()
	writeJSON(w, http.StatusOK, map[string]any{"ok": true, "code": code, "expires_in": int(bootstrapTTL.Seconds())})
}

func (s *Server) handleSession(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use POST"})
		return
	}
	var body struct {
		Bootstrap string `json:"bootstrap"`
	}
	if err := decodeBody(r, &body); err != nil || strings.TrimSpace(body.Bootstrap) == "" {
		writeJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "bootstrap code required"})
		return
	}
	now := time.Now()
	s.authMu.Lock()
	exp, ok := s.bootstrap[body.Bootstrap]
	if ok {
		delete(s.bootstrap, body.Bootstrap)
	}
	if !ok || now.After(exp) {
		s.authMu.Unlock()
		writeJSON(w, http.StatusUnauthorized, map[string]any{"ok": false, "error": "invalid or expired bootstrap code"})
		return
	}
	session := randomHex(24)
	// Prune expired sessions opportunistically.
	for k, v := range s.sessions {
		if now.After(v) {
			delete(s.sessions, k)
		}
	}
	s.sessions[session] = now.Add(sessionTTL)
	s.authMu.Unlock()
	http.SetCookie(w, &http.Cookie{
		Name:     sessionCookieName,
		Value:    session,
		Path:     "/",
		HttpOnly: true,
		SameSite: http.SameSiteStrictMode,
	})
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (s *Server) staticHandler() http.Handler {
	fileServer := http.FileServer(http.FS(s.assets))
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasPrefix(r.URL.Path, "/api/") {
			http.NotFound(w, r)
			return
		}
		if r.Method != http.MethodGet && r.Method != http.MethodHead {
			http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
			return
		}
		p := r.URL.Path
		if p == "/" || p == "" {
			data, err := fs.ReadFile(s.assets, "index.html")
			if err != nil {
				http.Error(w, "UI assets missing", http.StatusInternalServerError)
				return
			}
			w.Header().Set("Content-Type", "text/html; charset=utf-8")
			w.Header().Set("Cache-Control", "no-store")
			_, _ = w.Write(data)
			return
		}
		if !strings.HasPrefix(p, "/assets/") {
			http.NotFound(w, r)
			return
		}
		w.Header().Set("Cache-Control", "no-cache")
		r2 := r.Clone(r.Context())
		r2.URL.Path = strings.TrimPrefix(p, "/assets/")
		r2.URL.Path = "/" + r2.URL.Path
		fileServer.ServeHTTP(w, r2)
	})
}

func writeJSON(w http.ResponseWriter, code int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(code)
	_ = json.NewEncoder(w).Encode(v)
}

func decodeBody(r *http.Request, v any) error {
	if r.Body == nil {
		return nil
	}
	body, err := io.ReadAll(io.LimitReader(r.Body, (1<<20)+1))
	if err != nil {
		return err
	}
	if len(body) > 1<<20 {
		return errors.New("request body too large")
	}
	if len(bytes.TrimSpace(body)) == 0 {
		return nil
	}
	ct := strings.ToLower(r.Header.Get("Content-Type"))
	if !strings.HasPrefix(strings.TrimSpace(ct), "application/json") {
		return errors.New("content-type must be application/json")
	}
	dec := json.NewDecoder(bytes.NewReader(body))
	dec.DisallowUnknownFields()
	if err := dec.Decode(v); err != nil {
		return err
	}
	var extra any
	if err := dec.Decode(&extra); err != io.EOF {
		return errors.New("request body must contain one JSON object")
	}
	return nil
}

func (s *Server) handleHealth(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use GET"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"ok":          true,
		"version":     Version,
		"pid":         pidValue(),
		"uptime":      int(time.Since(s.started).Seconds()),
		"instance_id": s.instanceID,
	})
}

func (s *Server) handleStatus(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use GET"})
		return
	}
	writeJSON(w, http.StatusOK, s.eng.Status())
}

func (s *Server) handleConnect(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use POST"})
		return
	}
	var body struct {
		Protocol string `json:"protocol"`
		Mode     string `json:"mode"`
	}
	if err := decodeBody(r, &body); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": err.Error()})
		return
	}
	if body.Mode != "" {
		if body.Mode != ModeSystemProxy && body.Mode != ModeTUN {
			writeJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "unsupported mode"})
			return
		}
		st := s.eng.Settings()
		st.Mode = body.Mode
		if _, err := s.eng.UpdateSettings(st); err != nil {
			writeJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": err.Error()})
			return
		}
	}
	if body.Protocol != "" && !containsString(Protocols, body.Protocol) && body.Protocol != ProtoAuto {
		writeJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": "unsupported protocol"})
		return
	}
	if err := s.eng.ConnectAsync(body.Protocol); err != nil {
		writeJSON(w, http.StatusConflict, map[string]any{"ok": false, "error": err.Error()})
		return
	}
	writeJSON(w, http.StatusAccepted, map[string]any{"ok": true})
}

func (s *Server) handleDisconnect(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use POST"})
		return
	}
	s.eng.DisconnectAsync()
	writeJSON(w, http.StatusAccepted, map[string]any{"ok": true})
}

func (s *Server) handleScan(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use POST"})
		return
	}
	var body struct {
		Protocol string `json:"protocol"`
		Force    bool   `json:"force"`
	}
	if err := decodeBody(r, &body); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": err.Error()})
		return
	}
	if err := s.eng.ScanAsync(body.Protocol, body.Force); err != nil {
		writeJSON(w, http.StatusConflict, map[string]any{"ok": false, "error": err.Error()})
		return
	}
	writeJSON(w, http.StatusAccepted, map[string]any{"ok": true})
}

func (s *Server) handleRegister(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use POST"})
		return
	}
	if err := s.eng.RegisterAsync(); err != nil {
		writeJSON(w, http.StatusConflict, map[string]any{"ok": false, "error": err.Error()})
		return
	}
	writeJSON(w, http.StatusAccepted, map[string]any{"ok": true})
}

func (s *Server) handleSettings(w http.ResponseWriter, r *http.Request) {
	switch r.Method {
	case http.MethodGet:
		writeJSON(w, http.StatusOK, s.eng.Settings())
	case http.MethodPut:
		var st Settings
		if err := decodeBody(r, &st); err != nil {
			writeJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": err.Error()})
			return
		}
		next, err := s.eng.UpdateSettings(st)
		if err != nil {
			writeJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": err.Error()})
			return
		}
		snap := s.eng.Status()
		writeJSON(w, http.StatusOK, map[string]any{
			"ok":               true,
			"settings":         next,
			"restart_required": snap.PendingRestart,
			"pending_fields":   snap.PendingFields,
		})
	default:
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use GET or PUT"})
	}
}

func (s *Server) handleEndpoints(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use GET"})
		return
	}
	proto := r.URL.Query().Get("protocol")
	if proto == "" {
		proto = ProtoAuto
	}
	res := s.eng.Endpoints(proto)
	if res == nil {
		writeJSON(w, http.StatusOK, map[string]any{"proto": proto, "empty": true, "picks": []Endpoint{}, "working": []Endpoint{}, "torn": []Endpoint{}})
		return
	}
	writeJSON(w, http.StatusOK, res)
}

func (s *Server) handleLogs(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use GET"})
		return
	}
	n, _ := strconv.Atoi(r.URL.Query().Get("n"))
	if n <= 0 {
		n = 200
	}
	since, _ := strconv.ParseInt(r.URL.Query().Get("since"), 10, 64)
	lines, cursor := s.eng.logs.Since(since, n)
	writeJSON(w, http.StatusOK, map[string]any{"logs": lines, "cursor": cursor})
}

func (s *Server) handleUpdate(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use GET"})
		return
	}
	s.updateMu.Lock()
	if s.updateBody != nil && time.Since(s.updateAt) < updateCacheTTL {
		cached := s.updateBody
		s.updateMu.Unlock()
		writeJSON(w, http.StatusOK, cached)
		return
	}
	etag := s.updateETag
	s.updateMu.Unlock()

	ctx, cancel := context.WithTimeout(r.Context(), 8*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, "https://api.github.com/repos/looomix/Lumen-app/releases/latest", nil)
	if err != nil {
		s.writeUpdateFallback(w, "update request could not be created")
		return
	}
	req.Header.Set("User-Agent", "Lumen-Desktop/"+Version)
	req.Header.Set("Accept", "application/vnd.github+json")
	if etag != "" {
		req.Header.Set("If-None-Match", etag)
	}
	client := &http.Client{Timeout: 8 * time.Second}
	resp, err := client.Do(req)
	if err != nil {
		s.writeUpdateFallback(w, "update server unreachable")
		return
	}
	defer resp.Body.Close()
	if resp.StatusCode == http.StatusNotModified {
		s.updateMu.Lock()
		if s.updateBody != nil {
			cached := s.updateBody
			s.updateMu.Unlock()
			writeJSON(w, http.StatusOK, cached)
			return
		}
		s.updateMu.Unlock()
		s.writeUpdateFallback(w, "update server unreachable")
		return
	}
	if resp.StatusCode != http.StatusOK {
		s.writeUpdateFallback(w, fmt.Sprintf("update check unavailable (HTTP %d)", resp.StatusCode))
		return
	}
	body, err := io.ReadAll(io.LimitReader(resp.Body, 256*1024))
	if err != nil {
		s.writeUpdateFallback(w, "update response unreadable")
		return
	}
	var rel struct {
		TagName string `json:"tag_name"`
		HTMLURL string `json:"html_url"`
	}
	if json.Unmarshal(body, &rel) != nil || strings.TrimSpace(rel.TagName) == "" {
		s.writeUpdateFallback(w, "update response invalid")
		return
	}
	url := rel.HTMLURL
	if !strings.HasPrefix(url, ReleasesURL) {
		s.writeUpdateFallback(w, "update server returned an unexpected release URL")
		return
	}
	payload := map[string]any{
		"current": Version,
		"latest":  strings.TrimPrefix(strings.TrimSpace(rel.TagName), "v"),
		"url":     url,
	}
	s.updateMu.Lock()
	s.updateAt = time.Now()
	s.updateETag = resp.Header.Get("ETag")
	s.updateBody = payload
	s.updateMu.Unlock()
	writeJSON(w, http.StatusOK, payload)
}

func (s *Server) writeUpdateFallback(w http.ResponseWriter, errMsg string) {
	s.updateMu.Lock()
	cached := s.updateBody
	s.updateMu.Unlock()
	if cached != nil {
		writeJSON(w, http.StatusOK, cached)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"current": Version, "error": errMsg})
}

func (s *Server) handleQuit(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use POST"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
	go func() {
		time.Sleep(300 * time.Millisecond)
		if s.onQuit != nil {
			s.onQuit()
		}
	}()
}

// Addr returns the listening address.
func (s *Server) Addr() string {
	return fmt.Sprintf("127.0.0.1:%d", s.port)
}
