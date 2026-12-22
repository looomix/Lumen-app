<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>Ein ruhigerer Weg ins offene Internet.</strong><br>
  Cloudflare-WARP-Client für Android, Windows- und Linux-Desktop<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11 Sprachen · 9 Designs
</p>

<p align="center">
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue.svg">
  <img alt="Platform: Android 7.0+ | Windows 10/11 | Linux x64" src="https://img.shields.io/badge/platform-Android%207.0%2B%20%7C%20Windows%2010%2F11%20%7C%20Linux%20x64-green.svg">
  <img alt="Version: 1.6.4" src="https://img.shields.io/badge/version-1.6.4-orange.svg">
  <a href="../../actions/workflows/android-release.yml"><img alt="Build: GitHub Actions" src="https://img.shields.io/badge/build-GitHub%20Actions-blue.svg"></a>
</p>

<p align="center">
  <a href="README.md">English</a> |
  <a href="README.zh-CN.md">简体中文</a> |
  <a href="README.zh-TW.md">繁體中文</a> |
  <a href="README.fr.md">Français</a> |
  <b>Deutsch</b> |
  <a href="README.es.md">Español</a> |
  <a href="README.pt.md">Português</a> |
  <a href="README.ja.md">日本語</a> |
  <a href="README.ko.md">한국어</a> |
  <a href="README.ru.md">Русский</a> |
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Lumen ist ein Open-Source-Cloudflare-WARP-Client für **Android**, **Windows-Desktop** und **Linux-Desktop**. Er leitet Geräteverkehr über MASQUE (HTTP/3 und HTTP/2) oder WireGuard an den WARP-Ausgang von Cloudflare weiter und nutzt dabei den kostenlosen WARP-Dienst von Cloudflare. Es handelt sich ausschließlich um einen Client: Er verkauft, hostet oder betreibt keine Proxy-, Knoten-, Abo- oder Netzzugangsdienste.

- **Android-App** – Kotlin + Jetpack Compose; die Go-Datenebene wird als `liblumenengine.so` ausgeliefert (MASQUE H3/H2 + WireGuard + AmneziaWG in einer Engine).
- **Desktop-App (Windows und Linux)** – eine einzige native ausführbare Datei (`Lumen.exe` unter Windows, `Lumen` unter Linux). Beim Start startet sie sich im versteckten `--engine-daemon`-Modus als unabhängigen Hintergrund-Worker neu, der eine tokengeschützte lokale HTTP-API bereitstellt und die eingebettete Oberfläche ausliefert; die Oberfläche spricht nur mit dieser API. Eine separate Engine-Datei wird nicht mehr mitgeliefert.

## Funktionen

- **Protokolle**: MASQUE HTTP/3 (UDP 443), MASQUE HTTP/2 (TCP 443), WireGuard (UDP 2408), automatisches Rennen mit Fallback
- **Endpunkte**: WARP-Registrierung, Endpunkt-Scan nach echter Handshake-Latenz sortiert, Cache pro Netzwerk, manuelle Rotation, Failover auf die besten drei aus dem Cache
- **DNS**: Cloudflare / Google / AliDNS, innerhalb des Tunnels angewendet
- **Routing**: pro App auf Android; System-Proxy oder TUN-Modus (Administrator erforderlich) auf dem Desktop
- **Diagnose**: Konnektivitätstest, Latenz-, Jitter-, Verlust- und Durchsatzmessung, geschwärztes Speicherprotokoll
- **Oberfläche**: 11 Sprachen, 9 Designs per Dropdown, automatisches Verbinden, anonyme Registrierung mit einem Tipp

## Build

Android benötigt JDK 17 und Android SDK 35; Windows-/Linux-Desktop benötigt Go 1.26 (Linux x64, TUN-Modus mit root). Vollständige Schritte und API-Referenz stehen im [englischen README](README.md).

## Lizenz

Quellcode unter der MIT-Lizenz. Nutzungsbedingungen und Haftungsausschluss stehen in [DISCLAIMER.md](DISCLAIMER.md) (englisch).

---

[English README](README.md) · [DISCLAIMER.md](DISCLAIMER.md)
