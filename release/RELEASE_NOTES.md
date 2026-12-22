# Lumen 1.6.1 - Release Notes

## Highlights

- **Hardened desktop daemon**: single-instance mutex, `instance_id` verified by the launcher,
  one-time bootstrap login exchanged for an `HttpOnly; SameSite=Strict` session cookie, no tokens in
  URLs, Host/Origin/cross-site request checks and strict JSON validation.
- **Crash-safe state**: atomic JSON writes with backups, corrupt-file quarantine, system-proxy
  journal that restores settings only when they still point to Lumen, mihomo config ownership
  secret, Job Object child supervision and automatic recovery from failed health probes.
- **Expanded endpoint pools**: MASQUE gateways grown to 9 IPv4 + 6 IPv6 ingress hosts across the
  7 documented UDP ports (when IPv6 is available); Android WireGuard pool grown to 18 hosts x 7
  ports. Cloudflare's port set is fixed by its firewall documentation; extra capacity comes from
  additional documented anycast ingress addresses.
- **Android lifecycle fixes**: cancellable connect jobs, joiner-safe teardown, network-change
  debouncing and reconnect, main-thread blocking removed, log redaction and bounded log persistence,
  semver-aware update checks.
- **11 UI languages** (English, 简体中文, 繁體中文, Français, Deutsch, Español, Português, 日本語,
  한국어, Русский, हिन्दी) and **9 selectable skins** (System, Dark, Light, Midnight, Ocean, Aurora,
  Sunset, Sakura, Nord) on both Android and Windows.
- **Project links** remain in Settings -> About only; README files intentionally contain no release
  page, contact e-mail or account name.

## Desktop

- `Lumen.exe` launcher and separate `lumen-engine.exe` daemon; the UI talks only to the local HTTP
  API.
- Pinned `warpscout` 0.19.0 and `mihomo` 1.19.35 downloads with archive size/SHA-256 verification
  and a `cores/manifest.json` record.
- Redacted incremental log paging, deduplicated repeated lines, settings validation with pending
  restart fields, cached ETag-aware update checks.
- New Go unit tests cover validation, redaction, atomic storage recovery, log paging, authentication,
  origin checks, CSP headers and request validation.

## Android

- Version 1.6.1 (versionCode 25); signed release APKs built from the current embedded Go engine.
- JNI facade with safe start/stop wrappers, non-blocking stop and session cleanup.
- Atomic channel storage, bounded per-network cache, secret redaction, and JVM unit tests for cache,
  redaction, semver, endpoint matrix and update parsing.

## Packaging

- Release asset `Lumen-Android-1.6.1.zip` - `Lumen-1.6.1-universal.apk` (all ABIs),
  `Lumen-1.6.1-arm64-v8a.apk`, `Lumen-1.6.1-armeabi-v7a.apk`, `Lumen-1.6.1-x86_64.apk`.
- Release asset `Lumen-Desktop-win64.zip` - `Lumen.exe`, `lumen-engine.exe`, `cores/` (warpscout,
  mihomo and their license texts) and `README.txt`.

## Known limitations

- Desktop TUN mode requires elevation; system-proxy mode only covers applications that honour the
  Windows system proxy.
- The desktop app window relies on Microsoft Edge or Google Chrome being installed.
- Actual connectivity of every new endpoint depends on the local network and ISP; the app scans and
  ranks candidates rather than assuming any single ingress is reachable.