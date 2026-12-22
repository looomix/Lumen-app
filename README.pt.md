<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>Uma forma mais tranquila de chegar à internet aberta.</strong><br>
  Cliente Cloudflare WARP para Android, desktop Windows e Linux<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11 idiomas · 9 temas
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
  <a href="README.de.md">Deutsch</a> |
  <a href="README.es.md">Español</a> |
  <b>Português</b> |
  <a href="README.ja.md">日本語</a> |
  <a href="README.ko.md">한국어</a> |
  <a href="README.ru.md">Русский</a> |
  <a href="README.hi.md">हिन्दी</a>
</p>

---

O Lumen é um cliente Cloudflare WARP de código aberto para **Android**, **desktop Windows** e **desktop Linux**. Ele encaminha o tráfego do dispositivo para a saída WARP da Cloudflare via MASQUE (HTTP/3 e HTTP/2) ou WireGuard, usando o serviço WARP gratuito da Cloudflare. É apenas um cliente: não vende, hospeda nem opera qualquer serviço de proxy, nó, assinatura ou acesso à rede.

- **Aplicativo Android** – Kotlin + Jetpack Compose, com o motor Go fornecido como `liblumenengine.so` (MASQUE H3/H2 + WireGuard + AmneziaWG em um único motor).
- **Aplicativo para desktop (Windows e Linux)** – um único executável nativo (`Lumen.exe` no Windows, `Lumen` no Linux). Ao abrir, ele se relança no modo oculto `--engine-daemon` como um processo de trabalho em segundo plano independente que expõe uma API HTTP local protegida por token e serve a interface incorporada; a interface nunca toca diretamente a pilha de rede. Nenhum executável de motor separado é distribuído.

## Recursos

- **Protocolos**: MASQUE HTTP/3 (UDP 443), MASQUE HTTP/2 (TCP 443), WireGuard (UDP 2408), disputa automática com fallback
- **Nós**: registro WARP, varredura de endpoints ordenada pela latência real de handshake, cache por rede, rotação manual, failover para os três melhores em cache
- **DNS**: Cloudflare / Google / AliDNS, aplicado dentro do túnel
- **Roteamento**: por aplicativo no Android; proxy do sistema ou modo TUN (requer administrador) no desktop
- **Diagnóstico**: autoteste de conectividade, medições de latência, jitter, perda e vazão, log em memória sanitizado
- **Interface**: 11 idiomas, 9 temas em lista suspensa, conexão automática, registro anônimo com um toque

## Compilação

Android requer JDK 17 e Android SDK 35; o desktop Windows/Linux requer Go 1.26 (Linux x64, modo TUN com root). Os passos completos e a referência da API estão no [README em inglês](README.md).

## Licença

Código-fonte sob a licença MIT. Os termos de uso e o aviso legal estão em [DISCLAIMER.md](DISCLAIMER.md) (em inglês).

---

[English README](README.md) · [DISCLAIMER.md](DISCLAIMER.md)
