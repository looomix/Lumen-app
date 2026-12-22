package engine

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"time"
)

// writeFileAtomic writes data to a temporary file in the same directory,
// flushes it, and atomically swaps it into place.
func writeFileAtomic(path string, data []byte, perm os.FileMode) error {
	dir := filepath.Dir(path)
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return err
	}
	tmp, err := os.CreateTemp(dir, "."+filepath.Base(path)+".tmp-*")
	if err != nil {
		return err
	}
	tmpName := tmp.Name()
	cleanup := true
	defer func() {
		if cleanup {
			_ = os.Remove(tmpName)
		}
	}()
	if err := tmp.Chmod(perm); err != nil && runtime.GOOS != "windows" {
		_ = tmp.Close()
		return err
	}
	if _, err := tmp.Write(data); err != nil {
		_ = tmp.Close()
		return err
	}
	if err := tmp.Sync(); err != nil {
		_ = tmp.Close()
		return err
	}
	if err := tmp.Close(); err != nil {
		return err
	}
	if err := os.Rename(tmpName, path); err != nil {
		return err
	}
	cleanup = false
	if runtime.GOOS != "windows" {
		if d, err := os.Open(dir); err == nil {
			_ = d.Sync()
			_ = d.Close()
		}
	}
	return nil
}

func writeJSONAtomic(path string, v any) error {
	data, err := json.MarshalIndent(v, "", "  ")
	if err != nil {
		return err
	}
	data = append(data, '\n')
	if old, err := os.ReadFile(path); err == nil && json.Valid(old) {
		_ = writeFileAtomic(path+".bak", old, 0o600)
	}
	return writeFileAtomic(path, data, 0o600)
}

func decodeJSONFile(path string, v any) error {
	raw, err := os.ReadFile(path)
	if err != nil {
		return err
	}
	if err := json.Unmarshal(raw, v); err != nil {
		return fmt.Errorf("%s: %w", path, err)
	}
	return nil
}

// readJSONWithBackup loads path, quarantines a corrupt primary and restores
// the last known-good .bak copy when possible.
func readJSONWithBackup(path string, v any) (recovered bool, err error) {
	primaryErr := decodeJSONFile(path, v)
	if primaryErr == nil {
		return false, nil
	}
	if !errors.Is(primaryErr, os.ErrNotExist) {
		quarantine := fmt.Sprintf("%s.corrupt-%d", path, time.Now().Unix())
		if renameErr := os.Rename(path, quarantine); renameErr == nil {
			primaryErr = fmt.Errorf("%w (quarantined as %s)", primaryErr, filepath.Base(quarantine))
		}
	}
	backupPath := path + ".bak"
	backupRaw, readErr := os.ReadFile(backupPath)
	if readErr == nil {
		if err := json.Unmarshal(backupRaw, v); err == nil {
			_ = writeFileAtomic(path, backupRaw, 0o600)
			return true, nil
		}
	}
	if errors.Is(primaryErr, os.ErrNotExist) && errors.Is(readErr, os.ErrNotExist) {
		return false, os.ErrNotExist
	}
	if readErr != nil {
		return false, fmt.Errorf("%v; backup unavailable: %v", primaryErr, readErr)
	}
	return false, fmt.Errorf("%v; backup is corrupt", primaryErr)
}
