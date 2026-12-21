package engine

import (
	"context"
	"crypto/subtle"
	"encoding/json"
	"fmt"
	"io"
	"io/fs"
	"net/http"
	"strconv"
	"strings"
	"time"

	"github.com/looomix/lumen/desktop/internal/webui"
)

// Server exposes the engine HTTP API and the embedded web interface.
type Server struct {
	eng      *Engine
	token    string
	port     int
	onQuit   func()
	assets   fs.FS
	started  time.Time
}

// NewServer builds the HTTP handler set for the engine.
func NewServer(eng *Engine, token string, port int, onQuit func()) *Server {
	return &Server{
		eng:     eng,
		token:   token,
		port:    port,
		onQuit:  onQuit,
		assets:  webui.Assets(),
		started: time.Now(),
	}
}

func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/api/health", s.handleHealth)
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
	return mux
}

func (s *Server) auth(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		got := r.Header.Get("X-Lumen-Token")
		if got == "" {
			got = r.URL.Query().Get("token")
		}
		if len(got) == 0 || subtle.ConstantTimeCompare([]byte(got), []byte(s.token)) != 1 {
			writeJSON(w, http.StatusUnauthorized, map[string]any{"ok": false, "error": "unauthorized"})
			return
		}
		next(w, r)
	}
}

func (s *Server) staticHandler() http.Handler {
	fileServer := http.FileServer(http.FS(s.assets))
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasPrefix(r.URL.Path, "/api/") {
			http.NotFound(w, r)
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
		w.Header().Set("Cache-Control", "no-cache")
		r2 := r.Clone(r.Context())
		r2.URL.Path = strings.TrimPrefix(p, "/assets/")
		if !strings.HasPrefix(p, "/assets/") {
			http.NotFound(w, r)
			return
		}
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
	body, err := io.ReadAll(io.LimitReader(r.Body, 1<<20))
	if err != nil {
		return err
	}
	if len(strings.TrimSpace(string(body))) == 0 {
		return nil
	}
	return json.Unmarshal(body, v)
}

func (s *Server) handleHealth(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, map[string]any{
		"ok":      true,
		"version": Version,
		"pid":     pidValue(),
		"uptime":  int(time.Since(s.started).Seconds()),
	})
}

func (s *Server) handleStatus(w http.ResponseWriter, r *http.Request) {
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
	_ = decodeBody(r, &body)
	if body.Mode == ModeSystemProxy || body.Mode == ModeTUN {
		st := s.eng.Settings()
		st.Mode = body.Mode
		s.eng.UpdateSettings(st)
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
	_ = decodeBody(r, &body)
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
		writeJSON(w, http.StatusOK, s.eng.UpdateSettings(st))
	default:
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "use GET or PUT"})
	}
}

func (s *Server) handleEndpoints(w http.ResponseWriter, r *http.Request) {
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
	n, _ := strconv.Atoi(r.URL.Query().Get("n"))
	if n <= 0 {
		n = 200
	}
	writeJSON(w, http.StatusOK, map[string]any{"logs": s.eng.logs.Tail(n)})
}

func (s *Server) handleUpdate(w http.ResponseWriter, r *http.Request) {
	ctx, cancel := context.WithTimeout(r.Context(), 8*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, "https://api.github.com/repos/looomix/Lumen-app/releases/latest", nil)
	if err != nil {
		writeJSON(w, http.StatusOK, map[string]any{"current": Version})
		return
	}
	req.Header.Set("User-Agent", "Lumen-Desktop/"+Version)
	req.Header.Set("Accept", "application/vnd.github+json")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		writeJSON(w, http.StatusOK, map[string]any{"current": Version, "error": "update server unreachable"})
		return
	}
	defer resp.Body.Close()
	var rel struct {
		TagName string `json:"tag_name"`
		HTMLURL string `json:"html_url"`
	}
	if resp.StatusCode != http.StatusOK || json.NewDecoder(resp.Body).Decode(&rel) != nil {
		writeJSON(w, http.StatusOK, map[string]any{"current": Version})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"current": Version,
		"latest":  strings.TrimPrefix(rel.TagName, "v"),
		"url":     rel.HTMLURL,
	})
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