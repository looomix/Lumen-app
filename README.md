<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>A quieter way onto the open internet.</strong><br>
  Cloudflare WARP client for Android, Windows and Linux desktop<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11 languages · 9 skins
</p>

<p align="center">
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue.svg">
  <img alt="Platform: Android 7.0+ | Windows 10/11 | Linux x64" src="https://img.shields.io/badge/platform-Android%207.0%2B%20%7C%20Windows%2010%2F11%20%7C%20Linux%20x64-green.svg">
  <img alt="Version: 1.6.4" src="https://img.shields.io/badge/version-1.6.4-orange.svg">
  <a href="actions/workflows/android-release.yml"><img alt="Build: GitHub Actions" src="https://img.shields.io/badge/build-GitHub%20Actions-blue.svg"></a>
</p>

<p align="center">
  <b>English</b> |
  <a href="README.zh-CN.md">简体中文</a> |
  <a href="README.zh-TW.md">繁體中文</a> |
  <a href="README.fr.md">Français</a> |
  <a href="README.de.md">Deutsch</a> |
  <a href="README.es.md">Español</a> |
  <a href="README.pt.md">Português</a> |
  <a href="README.ja.md">日本語</a> |
  <a href="README.ko.md">한국어</a> |
  <a href="README.ru.md">Русский</a> |
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Lumen is an open-source Cloudflare WARP client for **Android**, **Windows** and **Linux desktop**. It forwards
device traffic to Cloudflare's WARP egress over MASQUE (HTTP/3 and HTTP/2) or WireGuard, using
Cloudflare's free WARP service. It is a client only: it does not sell, host or operate any proxy,
node, subscription or network-access service.

- **Android app** – Kotlin + Jetpack Compose, with the Go data-plane engine shipped as
  `liblumenengine.so` (MASQUE H3/H2 + WireGuard + AmneziaWG inside one engine).
- **Desktop app (Windows and Linux)** – one native executable (`Lumen.exe` on Windows, `Lumen` on
  Linux). On launch it re-launches itself in a hidden **background-worker mode**
  (`--engine-daemon`), which exposes a token-protected local HTTP API and serves the embedded UI.
  The UI never touches the network stack directly; it only talks to the worker API. No separate
  engine executable is shipped to users.

## Features

| Area | Details |
| --- | --- |
| Protocols | MASQUE HTTP/3 (UDP 443), MASQUE HTTP/2 (TCP 443), WireGuard (UDP 2408), auto race with fallback |
| Endpoints | WARP registration, H3 default pool (4 IPv4 + 4 IPv6 ingress hosts × 7 UDP ports = 56) and H2 expanded pool (24 IPv4 + 24 IPv6 ingress hosts × 7 TCP ports = 336 when IPv6 is available; 168 IPv4-only), Android WireGuard pool (18 hosts × 7 ports), endpoint scanning ranked by real handshake latency, per-network cache, manual rotation, cached top-3 failover |
| DNS | Cloudflare / Google / AliDNS, applied inside the tunnel |
| Per-app routing (Android) | Off, include list, exclude list |
| Desktop routing | Windows: system proxy mode (default) or TUN mode (requires administrator). Linux: TUN mode (requires root) |
| Diagnostics | Connectivity self-test, latency / jitter / loss / throughput probes, redacted in-memory log ring (max 300 entries) |
| Auto-connect | Start on boot / app launch (opt-in) |
| Languages (11) | English, 简体中文, 繁體中文, Français, Deutsch, Español, Português, 日本語, 한국어, Русский, हिन्दी, plus "Follow system" |
| Skins (9) | System, Dark, Light, Midnight, Ocean, Aurora, Sunset, Sakura, Nord – picked from a dropdown |
| Account | One-tap anonymous WARP registration, re-register to rotate egress IP |

Both apps share the same language list and skin names. The About screen inside each app shows the
project's release page and contact address; those links are intentionally kept in the app, not in
this README.

## Repository layout

```
.
├── app/                     Android application module (Kotlin, Compose)
│   └── src/main/jniLibs/    Prebuilt liblumenengine.so per ABI
├── engine/                  Go source of liblumenengine.so (MASQUE H3/H2 + WireGuard, JNI entry)
│   ├── engine/              Protocol, endpoint plan, session, TUN and WireGuard sources
│   ├── third_party/quic-go/ Vendored QUIC stack (with the BBR congestion control sender)
│   ├── scripts/             Android cross-compilation script
│   └── docs/                JNI integration notes
├── desktop/                 Windows + Linux desktop client (pure Go standard library)
│   ├── main.go              Single client executable (re-launches itself as the hidden worker)
│   ├── platform_*.go        Windows/Linux process, window and privilege helpers
│   ├── cmd/lumen-engine/    Optional development entry point for the worker
│   └── internal/
│       ├── daemon/          Background worker: HTTP API, token, single-instance lock, lifecycle
│       ├── engine/          WARP account, endpoint scan, mihomo supervision, state machine, HTTP API
│       ├── winsys/          Windows proxy/elevation helpers and Linux privilege check
│       └── webui/           Embedded UI (HTML/CSS/JS, 11 languages, 9 skins)
├── dist/                    Ready-to-run packages (see "Artifacts" below)
├── docs/                    Historical notes
├── release/                 Release notes
├── tools/                   Build helpers and smoke tests
├── assets/                  Source logo and artwork
├── DISCLAIMER.md            Terms of use and disclaimer (English)
└── LICENSE                  MIT
```

## Android

Requirements: JDK 17, Android SDK (platform 35, build-tools 35), Gradle wrapper included.

```bash
./gradlew assembleDebug          # debug APKs (arm64-v8a, armeabi-v7a, x86_64, x86, universal)
./gradlew assembleRelease        # release APKs (same five variants; signed when keystore.properties / env vars are present)
```

Release signing reads `LUMEN_STORE_FILE`, `LUMEN_STORE_PASS`, `LUMEN_KEY_ALIAS`, `LUMEN_KEY_PASS`
from the environment first and falls back to `keystore.properties` (git-ignored). Never commit
`keystore.properties`, `local.properties` or keystore files.

Key modules:

- `ui/i18n/I18n.kt`, `ui/i18n/L10n.kt` – language enum (11 languages + system), lookup tables, `tr()` / `trf()`.
- `ui/theme/Theme.kt` – the nine colour palettes.
- `core/LumenVpnService.kt` – foreground VPN service, MASQUE/WireGuard scheduling, TUN setup, health watchdog.
- `core/GoEngine.kt` – JNI facade over `liblumenengine.so`.
- `data/Models.kt`, `data/SettingsStore.kt`, `data/ChannelStore.kt` – settings and channel state.

## Mobile engine source

The Go source that builds `liblumenengine.so` lives in [`engine/`](engine/README.md). It is the same
code that is shipped inside the APKs (MASQUE H3/H2, WireGuard, TUN pump and JNI facade), and its
prebuilt binaries are already placed under `app/src/main/jniLibs/` (four ABIs: `arm64-v8a`,
`armeabi-v7a`, `x86_64`, `x86`). Rebuild them with `engine/scripts/build-android.sh` using an
Android NDK. Unit tests run on Linux with `cd engine && go test ./engine`; tests that need a real
network are skipped unless `LUMEN_LIVE=1`.

## Desktop (Windows and Linux)

Requirements: Windows 10/11 x64 or Linux x64, Go 1.26+ for building. The desktop package ships a
single executable; the background worker is the same binary started with the hidden
`--engine-daemon` flag.

```powershell
# Windows
cd desktop
go build -trimpath -ldflags "-s -w -H=windowsgui" -o ..\dist\Lumen-Desktop-win64\Lumen.exe .
```

```bash
# Linux
cd desktop
GOOS=linux GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags "-s -w" -o ../dist/Lumen-Desktop-linux-x64/Lumen .
```

Runtime layout:

```
Lumen-Desktop-win64\            Lumen-Desktop-linux-x64/
├── Lumen.exe                   ├── Lumen          Single client executable
└── cores\                      └── cores/
    ├── warpscout.exe               ├── warpscout  WARP registration + endpoint scanning (MIT)
    ├── mihomo.exe                  ├── mihomo     MASQUE/WireGuard data plane (GPL-3.0)
    ├── warpscout-LICENSE.txt       ├── warpscout-LICENSE.txt
    └── mihomo-LICENSE.txt          └── mihomo-LICENSE.txt
```

How it works:

1. `Lumen.exe` / `Lumen` checks `engine.json` in the data directory (next to the executable, or
   `-home <dir>`, or `LUMEN_HOME`), verifies the running worker through `/api/health` (including
   its per-process `instance_id`), and if needed re-launches **itself** with
   `--engine-daemon -home <dir>` as a detached background worker. No second executable is shipped.
2. The background worker acquires a single-instance lock (`lumen-engine.lock`), picks a free
   localhost port, atomically writes `engine.json` (port + random master token + `instance_id`),
   registers a WARP account on first use via `warpscout`, scans endpoints, renders a mihomo config
   for the chosen protocol and supervises the `mihomo` child process (Windows Job Object).
3. The UI launcher calls `POST /api/bootstrap` with the master token in `X-Lumen-Token`, then opens
   `http://127.0.0.1:<port>/#bootstrap=<code>` in an app-mode browser window with its own profile
   directory. The UI exchanges the one-time 90-second code via `POST /api/session` for a 24-hour
   `HttpOnly; SameSite=Strict` `lumen_session` cookie; subsequent API calls are same-origin and
   cookie-authenticated. Tokens never appear in URLs, query strings or browser history.
4. Connecting succeeds only after the engine can fetch `cloudflare.com/cdn-cgi/trace` through the
   local mixed proxy, which proves the tunnel carries real traffic. On Windows, system-proxy mode
   journals the previous HKCU proxy settings in `proxy-backup.json` and restores them on disconnect
   or exit only if the current proxy still points to Lumen's own port. A 60-second health probe and
   supervisor restart the data plane if mihomo exits unexpectedly.

Useful flags and environment variables:

- `Lumen.exe -stop` (or `./Lumen -stop`) – stop the running background worker; `-version` – print
  version.
- `Lumen.exe --engine-daemon -home <dir>` – run the background worker directly (normally started
  automatically by the client).
- `LUMEN_HOME` – overrides the data directory; `LUMEN_CORE_DIR` – overrides the `cores` directory.
- `LUMEN_UI_BROWSER` (Linux) – overrides the browser executable used for the app window.

API surface (all JSON, localhost only; `/api/health`, `/api/bootstrap` and `/api/session` are the
only unauthenticated entry points and are protected by Host/Origin checks):

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/health` | liveness check (no token): ok, version, pid, uptime, instance_id |
| POST | `/api/bootstrap` | master-token header only; returns a one-time 90-second UI login code |
| POST | `/api/session` | exchange the one-time code for the `HttpOnly; SameSite=Strict` `lumen_session` cookie (24 h) |
| GET | `/api/status` | state, protocol, endpoint, exit IP/colo, latency, traffic, settings, logs, pending restart |
| POST | `/api/connect` | `{ "protocol": "auto\|masque\|masque-h2\|wg\|awg", "mode": "proxy\|tun" }` |
| POST | `/api/disconnect` | stop tunnel and restore system proxy |
| POST | `/api/scan` | `{ "protocol": "...", "force": true }` rescan endpoints |
| POST | `/api/register` | create a new WARP account |
| GET / PUT | `/api/settings` | read / update settings (validated; reports pending fields) |
| GET | `/api/endpoints?protocol=` | cached scan results |
| GET | `/api/logs?since=&n=` | recent engine log lines, redacted, with incremental IDs |
| GET | `/api/update` | latest release tag from GitHub (cached, ETag-aware) |
| POST | `/api/quit` | stop the engine gracefully and restore the proxy |

Authenticated endpoints accept either the `X-Lumen-Token` master-token header (used by the launcher
and local tooling) or the `lumen_session` cookie (used by the embedded UI). Query-string tokens are
rejected; unknown JSON fields, missing `application/json` content types and cross-site requests are
also rejected.

Notes and limits:

- **Windows:** TUN mode needs administrator rights (it creates a WinTUN adapter). System-proxy
  mode works without elevation and covers applications that honour the Windows system proxy.
- **Linux:** the desktop client always uses TUN mode and must run as root (`sudo ./Lumen`).
  Linux distribution packages may require `libcap` / a root launcher of your choice.
- The app window uses a Chromium-based browser (`--app=` mode): Microsoft Edge or Chrome on
  Windows; Chrome, Chromium, Edge or Brave on Linux, falling back to `xdg-open`. If no browser is
  found, open the bootstrap URL printed by the client manually.
- `warpscout` and `mihomo` are downloaded into `cores/` automatically if missing. Network access to
  GitHub is required for the first run or when the bundled cores are absent.

## Build variants and artifacts

| Package | Contents |
| --- | --- |
| Release asset `Lumen-Android-1.6.4.zip` | `Lumen-1.6.4-universal.apk` (all ABIs), `Lumen-1.6.4-arm64-v8a.apk`, `Lumen-1.6.4-armeabi-v7a.apk`, `Lumen-1.6.4-x86_64.apk`, `Lumen-1.6.4-x86.apk` |
| Release asset `Lumen-Desktop-win64.zip` | `Lumen.exe`, `cores/` (warpscout, mihomo, licenses), `README.txt` |
| Release asset `Lumen-Desktop-linux-x64.zip` | `Lumen`, `cores/` (warpscout, mihomo, licenses), `README.txt` |

Release APKs are signed with the project's release keystore, which is kept outside the repository
and supplied through `keystore.properties` or the `LUMEN_STORE_*` / `LUMEN_KEY_*` environment
variables. Rebuild `liblumenengine.so` with `engine/scripts/build-android.sh` (Android NDK r27)
before packaging so the APK carries the current engine.

## Security and privacy

- No analytics, no telemetry, no advertising SDKs, no crash reporting.
- Logs stay in memory (bounded ring buffer), are redacted before storage, and disappear with the
  process. Application backup is disabled on Android.
- The desktop engine API binds to `127.0.0.1` only. The master token stays in `engine.json` (user-only
  data directory) and is exchanged by the launcher for a one-time bootstrap code; the UI keeps only
  an `HttpOnly; SameSite=Strict` session cookie. API requests reject query tokens and cross-site
  origins.
- The Windows system proxy settings you had before connecting are journaled and restored on disconnect
  or shutdown only when they still point to Lumen's own port.

See [DISCLAIMER.md](DISCLAIMER.md) for the full terms of use, warranty disclaimer and limitation of
liability. By installing or using Lumen you accept those terms.

## Third-party components

- [Cloudflare WARP](https://www.cloudflare.com/warp/) registration and MASQUE endpoints (service).
- [warpscout](https://github.com/vernette/warpscout) – WARP registration and endpoint scanning (MIT).
- [mihomo](https://github.com/MetaCubeX/mihomo) – MASQUE / WireGuard data plane on desktop (GPL-3.0).
- [quic-go](https://github.com/quic-go/quic-go) (vendored under `engine/third_party/quic-go`),
  [wireguard-go](https://git.zx2c4.com/wireguard-go/) and AndroidX libraries compiled into the mobile
  engine / app.

Their licenses remain with their respective owners; when redistributing binaries keep the
corresponding license texts and notices.

## License

Source code is licensed under the MIT License (see `LICENSE`). The Lumen name, logo and visual
identity are not covered by the MIT license.