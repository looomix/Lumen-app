<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>Une façon plus sereine d'accéder à l'internet ouvert.</strong><br>
  Client Cloudflare WARP pour Android et Windows desktop<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11 langues · 9 thèmes
</p>

<p align="center">
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue.svg">
  <img alt="Platform: Android 7.0+ | Windows 10/11" src="https://img.shields.io/badge/platform-Android%207.0%2B%20%7C%20Windows%2010%2F11-green.svg">
  <img alt="Version: 1.6.2" src="https://img.shields.io/badge/version-1.6.2-orange.svg">
  <a href="../../actions/workflows/android-release.yml"><img alt="Build: GitHub Actions" src="https://img.shields.io/badge/build-GitHub%20Actions-blue.svg"></a>
</p>

<p align="center">
  <a href="README.md">English</a> |
  <a href="README.zh-CN.md">简体中文</a> |
  <a href="README.zh-TW.md">繁體中文</a> |
  <b>Français</b> |
  <a href="README.de.md">Deutsch</a> |
  <a href="README.es.md">Español</a> |
  <a href="README.pt.md">Português</a> |
  <a href="README.ja.md">日本語</a> |
  <a href="README.ko.md">한국어</a> |
  <a href="README.ru.md">Русский</a> |
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Lumen est un client Cloudflare WARP open source pour **Android** et **Windows desktop**. Il achemine le trafic de l'appareil vers la sortie WARP de Cloudflare via MASQUE (HTTP/3 et HTTP/2) ou WireGuard, en utilisant le service WARP gratuit de Cloudflare. C'est uniquement un client : il ne vend, n'héberge et n'exploite aucun service de proxy, de nœud, d'abonnement ou d'accès réseau.

- **Application Android** – Kotlin + Jetpack Compose, le moteur Go de plan de données étant fourni sous forme de `liblumenengine.so` (MASQUE H3/H2 + WireGuard + AmneziaWG dans un seul moteur).
- **Application Windows** – un petit lanceur natif (`Lumen.exe`) et un **processus moteur d'arrière-plan distinct** (`lumen-engine.exe`) qui expose une API HTTP locale protégée par jeton et sert l'interface intégrée. L'interface ne touche jamais directement à la pile réseau ; elle dialogue uniquement avec l'API du moteur.

## Fonctionnalités

- **Protocoles** : MASQUE HTTP/3 (UDP 443), MASQUE HTTP/2 (TCP 443), WireGuard (UDP 2408), course automatique avec repli
- **Nœuds** : enregistrement WARP, analyse des points de sortie classés par latence réelle de handshake, cache par réseau, rotation manuelle, bascule vers les trois meilleurs en cache
- **DNS** : Cloudflare / Google / AliDNS, appliqué à l'intérieur du tunnel
- **Routage** : par application sur Android ; proxy système ou mode TUN (administrateur requis) sur ordinateur
- **Diagnostic** : autotest de connectivité, sondes de latence, gigue, perte et débit, journal en mémoire expurgé
- **Interface** : 11 langues, 9 apparences au choix dans une liste déroulante, connexion automatique, enregistrement anonyme en un geste

## Compilation

Android requiert JDK 17 et Android SDK 35 ; Windows desktop requiert Windows 10/11 x64 et Go 1.26. Les étapes complètes et la référence de l'API se trouvent dans le [README en anglais](README.md).

## Licence

Code source sous licence MIT. Les conditions d'utilisation et l'avertissement légal figurent dans [DISCLAIMER.md](DISCLAIMER.md) (en anglais).

---

[English README](README.md) · [DISCLAIMER.md](DISCLAIMER.md)
