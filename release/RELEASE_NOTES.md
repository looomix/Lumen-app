# Lumen 1.6.4 - Release Notes

## Highlights

- **Android 1.6.4 hotfix (startup crash)**: fixed an immediate crash on launch on Android 8+.
  The new top bar loaded `R.mipmap.ic_launcher` through Compose `painterResource`, which resolves
  to the XML adaptive-icon definition on API 26+ and throws `IllegalArgumentException`. The logo
  now uses a dedicated raster drawable (`drawable-nodpi/lumen_logo.png`) and was verified on an
  Android 11 (API 30) x86_64 emulator after installing the signed release APK.
- **One desktop client, no separate engine executable**: Windows and Linux packages now ship a
  single executable (`Lumen.exe` / `Lumen`). The client re-launches itself with `--engine-daemon`
  to run the independent background worker; the UI still talks only to the token-protected local
  HTTP API on `127.0.0.1`.
- **Linux desktop support**: new `Lumen-Desktop-linux-x64.zip` with Linux amd64 pinned `warpscout`
  0.19.0 and `mihomo` 1.19.35 cores. Linux uses TUN mode and requires root (`sudo ./Lumen`).
- **Android home screen**: language switcher moved to the top-right corner of the home screen;
  the "Current channel" card is replaced by a "Protocol" module (Auto / MASQUE H3 / MASQUE H2 /
  WireGuard) directly on the home screen.
- **More Android build variants**: `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86` and `universal`
  signed APKs (five files), including the new 32-bit x86 engine library.
- **Desktop connectivity fixes**:
  - Generated mihomo configs now include `proxy-server-nameserver`, fixing the `respect-rules`
    startup error that could prevent the desktop tunnel from starting on every protocol.
  - Desktop traffic verification now checks `www.cloudflare.com/cdn-cgi/trace` and falls back to
    `1.1.1.1/cdn-cgi/trace`; this prevents a false connection failure after the tunnel is already
    carrying traffic.
  - The large desktop power button now responds on the very first click (including its outer ring),
    with matching first-tap behavior on the Android connection orb.
- **Redesigned interface**: both desktop and Android home screens, navigation, cards, protocol
  selectors, settings, endpoints and about views were rebuilt with a cleaner responsive layout,
  refined typography, animated connection feedback and all skins preserved.
- **Connection stability fixes**:
  - The VPN service now watches physical (non-VPN) networks only. Previously the default-network
    callback reported our own VPN network, which made every connect look like a network change
    and repeatedly rebuilt the tunnel. This caused H2/H3 handshakes to be aborted and WireGuard
    to connect/disconnect in a loop.
  - H2 now creates a fresh protected TCP socket per candidate (socket pool of 32), and connects
    through IPv4-mapped IPv6 addresses on Android dual-stack sockets. This fixes the
    `connect tcp fd ...: invalid argument` / `transport endpoint is already connected` failures
    that blocked MASQUE HTTP/2.
  - Handshakes in progress are never cancelled by a network-change signal; only an established
    tunnel is rebuilt on a real physical network change.
- **Disclaimer**: the in-app disclaimer on Android and desktop is concise and updated in all 11
  languages. It now explicitly prohibits commercial use and states that the Software must not be
  downloaded, installed or used where prohibited by local laws or regulations. The full legal
  terms in `DISCLAIMER.md` are updated accordingly.
- **Documentation**: README files, desktop README and release notes updated for 1.6.4. Project
  links and contact address remain inside the app only and are not listed in README files.

## Endpoint pool

- H3: default 8 MASQUE gateway hosts (4 IPv4 + 4 IPv6) x 7 UDP ports = 56 combinations.
- H2: expanded 48-host pool (24 IPv4 + 24 IPv6) x 7 TCP ports = 336 combinations when IPv6 is
  available (168 IPv4-only).
- Android WireGuard: 18 hosts x 7 ports = 126 combinations.

## Desktop

- Windows: `Lumen.exe` (single executable), background worker via `--engine-daemon`, Windows
  system proxy mode (default) or TUN mode (administrator).
- Linux: `Lumen` (single executable), background worker via `--engine-daemon`, TUN mode (root),
  app window via Chromium-based browser `--app=` or `xdg-open`.
- Pinned `warpscout` 0.19.0 and `mihomo` 1.19.35 downloads with archive size/SHA-256 verification.
- Bundled `cores/` binaries are verified offline against pinned executable SHA-256 and size, so the
  packaged desktop client works even when GitHub is unreachable and does not try to re-download
  cores that ship with the release.

## Android

- Version 1.6.4 (versionCode 28); signed release APKs built from the current embedded Go engine.
- 11 UI languages (English, 简体中文, 繁體中文, Français, Deutsch, Español, Português, 日本語,
  한국어, Русский, हिन्दी, plus Follow system) and 9 selectable skins on both Android and desktop.
- Per-ABI engine libraries rebuilt for `arm64-v8a`, `armeabi-v7a`, `x86_64` and `x86`.

## Packaging

- Release asset `Lumen-Android-1.6.4.zip` - `Lumen-1.6.4-universal.apk` (all ABIs),
  `Lumen-1.6.4-arm64-v8a.apk`, `Lumen-1.6.4-armeabi-v7a.apk`, `Lumen-1.6.4-x86_64.apk`,
  `Lumen-1.6.4-x86.apk`.
- Release asset `Lumen-Desktop-win64.zip` - `Lumen.exe`, `cores/` (warpscout, mihomo and their
  license texts) and `README.txt`.
- Release asset `Lumen-Desktop-linux-x64.zip` - `Lumen`, `cores/` (warpscout, mihomo and their
  license texts) and `README.txt`.

## Known limitations

- Windows TUN mode requires administrator rights; system-proxy mode only covers applications that
  honour the Windows system proxy. Linux desktop requires root for TUN mode.
- The desktop app window relies on a Chromium-based browser being installed (Edge/Chrome on
  Windows; Chrome/Chromium/Edge/Brave on Linux).
- Actual connectivity of every endpoint depends on the local network and ISP; the app scans and
  ranks candidates rather than assuming any single ingress is reachable.