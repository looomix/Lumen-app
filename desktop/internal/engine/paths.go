package engine

import (
	"fmt"
	"os"
	"path/filepath"
	"strings"
)

// ResolveHome picks the writable data directory. A portable extraction keeps
// everything next to the executable; when that directory is read-only (for
// example under Program Files) the per-user AppData folder is used instead.
func ResolveHome() string {
	if v := strings.TrimSpace(os.Getenv("LUMEN_HOME")); v != "" {
		_ = os.MkdirAll(v, 0o755)
		return v
	}
	if exe, err := os.Executable(); err == nil {
		dir := filepath.Dir(exe)
		probe := filepath.Join(dir, ".lumen-write-test")
		if err := os.WriteFile(probe, []byte("ok"), 0o644); err == nil {
			_ = os.Remove(probe)
			return dir
		}
	}
	base, err := os.UserConfigDir()
	if err != nil || base == "" {
		base = os.TempDir()
	}
	home := filepath.Join(base, "Lumen")
	_ = os.MkdirAll(home, 0o755)
	return home
}

// CoreDir returns the directory that holds the sidecar binaries.
func CoreDir(home string) string {
	if v := strings.TrimSpace(os.Getenv("LUMEN_CORE_DIR")); v != "" {
		return v
	}
	candidates := []string{
		filepath.Join(home, "cores"),
	}
	if exe, err := os.Executable(); err == nil {
		exeDir := filepath.Dir(exe)
		candidates = append(candidates,
			filepath.Join(exeDir, "cores"),
			filepath.Join(exeDir, "core"),
		)
	}
	for _, c := range candidates {
		if _, err := os.Stat(c); err == nil {
			return c
		}
	}
	return candidates[0]
}

func fileExists(path string) bool {
	st, err := os.Stat(path)
	return err == nil && !st.IsDir()
}

func ensureDir(path string) error {
	if err := os.MkdirAll(path, 0o755); err != nil {
		return fmt.Errorf("create %s: %w", path, err)
	}
	return nil
}
