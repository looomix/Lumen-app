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

1. Launcher checks `engine.json` in the data directory; if the recorded PID is not alive it starts
   `lumen-engine.exe` detached (no console window) and waits for `engine.json` to contain a fresh
   port and token.
2. Engine binds `127.0.0.1:<free port>`, writes `engine.json`, and serves the embedded UI.
3. On connect: ensure account (`warpscout register -a account.json`), ensure endpoint ranking
   (`warpscout scan -a account.json -p <proto> -P -stream-json -no-report`, cached 6 h), render the
   mihomo config, start `mihomo.exe -f config.yaml`, wait for the controller, probe latency through
   `/proxies/<name>/delay`, then verify real egress through `/proxies/<name>` with
   `https://www.cloudflare.com/cdn-cgi/trace`.
4. Apply the Windows system proxy (save original HKCU values first) unless TUN mode is selected.
   TUN mode requires administrator rights.
5. On disconnect, fatal data-plane exit or `/api/quit`, restore the original proxy settings and stop
   mihomo.

## API

All endpoints except `/api/health` require `X-Lumen-Token: <token>` (or `?token=<token>`).

- `GET /api/status`
- `POST /api/connect` `{ "protocol": "auto|masque|masque-h2|wg|awg", "mode": "proxy|tun" }`
- `POST /api/disconnect`
- `POST /api/scan` `{ "protocol": "auto|masque|masque-h2|wg|awg", "force": true }`
- `POST /api/register`
- `GET /api/settings`, `PUT /api/settings`
- `GET /api/endpoints?protocol=`
- `GET /api/logs`
- `GET /api/update`
- `POST /api/quit`

## UI

- 11 languages in `assets/i18n.js` (English, 简体中文, 繁體中文, Français, Deutsch, Español, Português,
  日本語, 한국어, Русский, हिन्दी). Language and skin are stored in `localStorage`.
- 8 skins in `assets/style.css` via `data-skin` on `<html>`: dark, light, midnight, ocean, aurora,
  sunset, sakura, nord.

## Notes

- `warpscout.exe` and `mihomo.exe` are third-party binaries; their license files are shipped in
  `cores/`.
- The engine writes only to its data directory: `engine.json`, `account.json`, `config.json`,
  `scan-cache.json`, `mihomo/config.yaml`, `ui-profile/`.