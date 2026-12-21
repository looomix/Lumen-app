# Lumen 1.6.0 - Release Notes

## Highlights

- **Windows desktop edition**: native `Lumen.exe` launcher + separate background engine process
  (`lumen-engine.exe`) with a token-protected local HTTP API and an embedded web UI. The UI only
  renders state; all networking runs in the engine daemon.
- **11 UI languages** on both Android and Windows: English, 简体中文, 繁體中文, Français, Deutsch,
  Español, Português, 日本語, 한국어, Русский, हिन्दी, plus "Follow system" that resolves against the
  device locale.
- **9 selectable skins** on both platforms: System, Dark, Light, Midnight, Ocean, Aurora, Sunset,
  Sakura, Nord - picked from a dropdown in Settings.
- **Project links and contact** are now permanently shown in Settings -> About (release page and
  e-mail), and the in-app update check opens the release page.
- **Project language**: all source code, comments, build scripts, workflows and documentation are
  written in English; Chinese text remains only inside the localization tables.

## Android

- Rewritten localization layer (`ui/i18n/I18n.kt`, generated `L10n.kt`) keyed by English source
  strings with `tr()` / `trf()` helpers; 189 strings translated into 10 languages.
- Language and skin pickers switched from segmented buttons to dropdowns.
- About card always shows the GitHub Releases link and the contact e-mail address.
- Notifications, VPN service hints and error messages are localized.
- Version 1.6.0 (versionCode 24).

## Windows desktop

- Launcher (`Lumen.exe`): starts the engine hidden, reads `engine.json` (port + token), opens the UI
  in an app-mode Edge/Chrome window with an isolated profile.
- Engine (`lumen-engine.exe`): pure Go standard library; no runtime dependencies.
  - WARP registration and endpoint scanning through bundled `warpscout.exe`.
  - Data plane through bundled `mihomo.exe`; protocols: auto (MASQUE H3/H2 race), MASQUE H3,
    MASQUE H2, WireGuard, AmneziaWG.
  - Endpoint scan cache (6 h per protocol), top-3 candidates verified through the local proxy before
    being reported as connected, live exit IP/colo via `cdn-cgi/trace`.
  - System proxy mode (saves and restores HKCU Internet Settings) and TUN mode (requires
    administrator).
  - Live traffic counters, latency probing, bounded log ring, update check against GitHub releases.
- Embedded UI with the same 11 languages and 9 skins as Android.

## Packaging

- `dist/Lumen-Android-1.6.0/` - universal debug APK plus arm64-v8a, armeabi-v7a and x86_64 APKs.
- `dist/Lumen-Desktop-win64/` - `Lumen.exe`, `lumen-engine.exe`, `cores/` (warpscout, mihomo and
  their license texts) and `README.txt`.

## Known limitations

- Desktop TUN mode requires elevation; system-proxy mode only covers applications that honour the
  Windows system proxy.
- The desktop app window relies on Microsoft Edge or Google Chrome being installed.
- First run of the desktop engine needs network access to GitHub if the bundled cores are missing.
- Debug APKs are signed with the Android debug key and are intended for testing.