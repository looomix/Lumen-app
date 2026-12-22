<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>Una forma más tranquila de salir a la internet abierta.</strong><br>
  Cliente Cloudflare WARP para Android, escritorio Windows y Linux<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11 idiomas · 9 temas
</p>

<p align="center">
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue.svg">
  <img alt="Platform: Android 7.0+ | Windows 10/11 | Linux x64" src="https://img.shields.io/badge/platform-Android%207.0%2B%20%7C%20Windows%2010%2F11%20%7C%20Linux%20x64-green.svg">
  <img alt="Version: 1.6.3" src="https://img.shields.io/badge/version-1.6.3-orange.svg">
  <a href="../../actions/workflows/android-release.yml"><img alt="Build: GitHub Actions" src="https://img.shields.io/badge/build-GitHub%20Actions-blue.svg"></a>
</p>

<p align="center">
  <a href="README.md">English</a> |
  <a href="README.zh-CN.md">简体中文</a> |
  <a href="README.zh-TW.md">繁體中文</a> |
  <a href="README.fr.md">Français</a> |
  <a href="README.de.md">Deutsch</a> |
  <b>Español</b> |
  <a href="README.pt.md">Português</a> |
  <a href="README.ja.md">日本語</a> |
  <a href="README.ko.md">한국어</a> |
  <a href="README.ru.md">Русский</a> |
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Lumen es un cliente de Cloudflare WARP de código abierto para **Android**, **escritorio Windows** y **escritorio Linux**. Reenvía el tráfico del dispositivo hacia la salida WARP de Cloudflare mediante MASQUE (HTTP/3 y HTTP/2) o WireGuard, usando el servicio WARP gratuito de Cloudflare. Es solo un cliente: no vende, aloja ni opera ningún servicio de proxy, nodo, suscripción o acceso a la red.

- **Aplicación Android** – Kotlin + Jetpack Compose; el motor Go se incluye como `liblumenengine.so` (MASQUE H3/H2 + WireGuard + AmneziaWG en un solo motor).
- **Aplicación de escritorio (Windows y Linux)** – un único ejecutable nativo (`Lumen.exe` en Windows, `Lumen` en Linux). Al iniciarse se relanza en modo oculto `--engine-daemon` como un proceso de trabajo en segundo plano independiente que expone una API HTTP local protegida por token y sirve la interfaz integrada; la interfaz nunca toca directamente la pila de red. Ya no se distribuye un ejecutable de motor separado.

## Funciones

- **Protocolos**: MASQUE HTTP/3 (UDP 443), MASQUE HTTP/2 (TCP 443), WireGuard (UDP 2408), carrera automática con alternativa
- **Nodos**: registro WARP, escaneo de puntos de salida ordenado por latencia real de handshake, caché por red, rotación manual, conmutación a los tres mejores en caché
- **DNS**: Cloudflare / Google / AliDNS, aplicado dentro del túnel
- **Enrutamiento**: por aplicación en Android; proxy del sistema o modo TUN (requiere administrador) en escritorio
- **Diagnóstico**: autoprueba de conectividad, sondas de latencia, jitter, pérdida y rendimiento, registro en memoria redactado
- **Interfaz**: 11 idiomas, 9 temas en lista desplegable, conexión automática, registro anónimo con un toque

## Compilación

Android requiere JDK 17 y Android SDK 35; el escritorio Windows/Linux requiere Go 1.26 (Linux x64, modo TUN con root). Los pasos completos y la referencia de la API están en el [README en inglés](README.md).

## Licencia

Código fuente bajo la licencia MIT. Los términos de uso y la exención de responsabilidad están en [DISCLAIMER.md](DISCLAIMER.md) (en inglés).

---

[English README](README.md) · [DISCLAIMER.md](DISCLAIMER.md)
