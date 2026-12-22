# Lumen Desktop (Windows and Linux)

Pure Go standard-library implementation shipped as a **single client executable** (`Lumen.exe` on
Windows, `Lumen` on Linux). On launch the client re-launches itself in a hidden background-worker
mode (`--engine-daemon`) that exposes a token-protected local HTTP API and the embedded UI.

## Layout

```
desktop/
├── go.mod
├── main.go                       Client entry: ensures the worker runs, opens the app window
├── platform_windows.go           Windows detached worker + Edge/Chrome app window
├── platform_linux.go             Linux setsid worker + Chromium app window / xdg-open
├── platform_other.go             Fallback platform helpers
├── cmd/lumen-engine/main.go      Optional development entry point for the worker
└── internal/
    ├── daemon/                   Background worker: API, token, single-instance lock, lifecycle
    ├── engine/                   WARP account, endpoint scan, mihomo supervision, API
    │   ├── cores_windows.go      Pinned Windows core URLs, sizes and SHA-256 hashes
    │   └── cores_linux.go        Pinned Linux amd64 core URLs, sizes and SHA-256 hashes
    ├── winsys/                   Windows proxy registry / elevation; Linux root check
    └── webui/
        ├── webui.go              go:embed of assets/
        └── assets/               index.html, style.css, i18n.js, app.js, logo.png
```

## Build

```powershell
# Windows
$env:CGO_ENABLED = "0"
go build -trimpath -ldflags "-s -w -H=windowsgui" -o dist\Lumen.exe .
```

```bash
# Linux amd64
CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -trimpath -ldflags "-s -w" -o dist/Lumen .
```

Copy the matching `cores/warpscout` and `cores/mihomo` binaries (`warpscout.exe` / `mihomo.exe` on
Windows) next to the client (or let the worker fetch them from GitHub on first run).

## Engine flow

1. The client checks `engine.json` in the data directory and verifies the running worker through
   `/api/health` (including its per-process `instance_id`). If the worker is not running, the client
   starts **itself** with `--engine-daemon -home <dir>` detached (no console window on Windows) and
   waits for `engine.json` to contain a fresh port, token and `instance_id`.
2. The worker acquires a single-instance lock (`lumen-engine.lock`), binds `127.0.0.1:<free port>`,
   atomically writes `engine.json`, and serves the embedded UI.
3. On connect: ensure account (`warpscout register -a account.json`), ensure endpoint ranking
   (`warpscout scan -a account.json -p <proto> -P -stream-json -no-report`, cached 6 h), render the
   mihomo config (with an ownership `secret`), start `mihomo -f config.yaml` (inside a Windows Job
   Object on Windows), wait for the controller, probe latency through `/proxies/<name>/delay`, then
   verify real egress through `/proxies/<name>` with `https://www.cloudflare.com/cdn-cgi/trace`.
4. On Windows, apply the system proxy (journal the original HKCU values in `proxy-backup.json`
   first) unless TUN mode is selected; TUN mode requires administrator rights. On Linux, TUN mode is
   always used and requires root (`sudo ./Lumen`).
5. A 60-second health probe and child-process supervisor restart a failed mihomo; stale generations
   cannot write state after a reconnect.
6. On disconnect, fatal data-plane exit or `/api/quit`, restore the original Windows proxy settings
   only when they still point to Lumen's own port, stop mihomo and remove `mihomo/config.yaml` (it
   contains private keys).

## API

`/api/health`, `/api/bootstrap` and `/api/session` are the unauthenticated entry points (protected by
Host/Origin/cross-site checks). All other endpoints require either the `X-Lumen-Token: <token>`
master-token header or the `lumen_session` cookie issued by `/api/session`; query-string tokens are
rejected.

- `GET /api/health` – `ok`, `version`, `pid`, `uptime`, `instance_id`
- `POST /api/bootstrap` – master-token header only; returns a one-time 90-second login code
- `POST /api/session` – exchange the one-time code for a 24-hour `HttpOnly; SameSite=Strict` cookie
- `GET /api/status`
- `POST /api/connect` `{ "protocol": "auto|masque|masque-h2|wg|awg", "mode": "proxy|tun" }`
- `POST /api/disconnect`
- `POST /api/scan` `{ "protocol": "auto|masque|masque-h2|wg|awg", "force": true }`
- `POST /api/register`
- `GET /api/settings`, `PUT /api/settings` (validated; reports `restart_required` / `pending_fields`)
- `GET /api/endpoints?protocol=`
- `GET /api/logs?since=&n=` (redacted, incremental IDs, repeated-message deduplication)
- `GET /api/update` (cached, ETag-aware)
- `POST /api/quit`

JSON request bodies are limited to 1 MiB, require `application/json`, and reject unknown fields.

## UI

- 11 languages in `assets/i18n.js` (English, 简体中文, 繁體中文, Français, Deutsch, Español, Português,
  日本語, 한국어, Русский, हिन्दी). Language and skin are stored in `localStorage`.
- 9 skins in `assets/style.css` via `data-skin` on `<html>`: system, dark, light, midnight, ocean,
  aurora, sunset, sakura, nord.

## Notes

- `warpscout` and `mihomo` are pinned third-party binaries (versions, archive sizes and SHA-256
  checksums are verified on download and recorded in `cores/manifest.json`); their license files are
  shipped in `cores/`.
- The worker writes only to its data directory: `engine.json`, `lumen-engine.lock`, `account.json`,
  `config.json`, `scan-cache.json`, `proxy-backup.json`, `mihomo/config.yaml`,
  `mihomo/controller.secret`, `cores/manifest.json` and `ui-profile/`.