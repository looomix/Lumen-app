# Lumen Desktop (Windows)

Pure Go standard-library implementation: a launcher (`Lumen.exe`) and a background engine daemon
(`lumen-engine.exe`) exposing a token-protected local HTTP API and the embedded UI.

## Layout

```
desktop/
├── go.mod
├── main.go                       Lumen.exe: ensures the engine runs, opens the app window
├── cmd/lumen-engine/main.go      lumen-engine.exe entry point
└── internal/
    ├── engine/                   WARP account, endpoint scan, mihomo supervision, API
    ├── winsys/                   Windows proxy registry, elevation check, process helpers
    └── webui/
        ├── webui.go              go:embed of assets/
        └── assets/               index.html, style.css, i18n.js, app.js, logo.png
```

## Build

```powershell
$env:CGO_ENABLED = "0"
go build -trimpath -ldflags "-s -w -H=windowsgui" -o dist\Lumen.exe .
go build -trimpath -ldflags "-s -w" -o dist\lumen-engine.exe .\cmd\lumen-engine
```

Copy `cores\warpscout.exe` and `cores\mihomo.exe` next to the executables (or let the engine fetch
them from GitHub on first run).

## Engine flow

1. Launcher checks `engine.json` in the data directory and verifies the running engine through
   `/api/health` (including its per-process `instance_id`). If the recorded PID is not alive it starts
   `lumen-engine.exe` detached (no console window) and waits for `engine.json` to contain a fresh
   port, token and `instance_id`.
2. Engine acquires a single-instance lock (`lumen-engine.lock`), binds `127.0.0.1:<free port>`,
   atomically writes `engine.json`, and serves the embedded UI.
3. On connect: ensure account (`warpscout register -a account.json`), ensure endpoint ranking
   (`warpscout scan -a account.json -p <proto> -P -stream-json -no-report`, cached 6 h), render the
   mihomo config (with an ownership `secret`), start `mihomo.exe -f config.yaml` inside a Windows Job
   Object, wait for the controller, probe latency through `/proxies/<name>/delay`, then verify real
   egress through `/proxies/<name>` with `https://www.cloudflare.com/cdn-cgi/trace`.
4. Apply the Windows system proxy (journal the original HKCU values in `proxy-backup.json` first)
   unless TUN mode is selected. TUN mode requires administrator rights.
5. A 60-second health probe and child-process supervisor restart a failed mihomo; stale generations
   cannot write state after a reconnect.
6. On disconnect, fatal data-plane exit or `/api/quit`, restore the original proxy settings only when
   they still point to Lumen's own port, stop mihomo and remove `mihomo/config.yaml` (it contains
   private keys).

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

- `warpscout.exe` and `mihomo.exe` are pinned third-party binaries (versions, archive sizes and
  SHA-256 checksums are verified on download and recorded in `cores/manifest.json`); their license
  files are shipped in `cores/`.
- The engine writes only to its data directory: `engine.json`, `lumen-engine.lock`, `account.json`,
  `config.json`, `scan-cache.json`, `proxy-backup.json`, `mihomo/config.yaml`,
  `mihomo/controller.secret`, `cores/manifest.json` and `ui-profile/`.