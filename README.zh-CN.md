<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>更安静地连接开放互联网。</strong><br>
  面向 Android、Windows 与 Linux 桌面端的 Cloudflare WARP 客户端<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11 种语言 · 9 套皮肤
</p>

<p align="center">
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue.svg">
  <img alt="Platform: Android 7.0+ | Windows 10/11 | Linux x64" src="https://img.shields.io/badge/platform-Android%207.0%2B%20%7C%20Windows%2010%2F11%20%7C%20Linux%20x64-green.svg">
  <img alt="Version: 1.6.3" src="https://img.shields.io/badge/version-1.6.3-orange.svg">
  <a href="../../actions/workflows/android-release.yml"><img alt="Build: GitHub Actions" src="https://img.shields.io/badge/build-GitHub%20Actions-blue.svg"></a>
</p>

<p align="center">
  <a href="README.md">English</a> |
  <b>简体中文</b> |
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

Lumen 是一款面向 **Android**、**Windows 与 Linux 桌面端**的开源 Cloudflare WARP 客户端。它通过 MASQUE（HTTP/3 与 HTTP/2）或 WireGuard 将设备流量转发到 Cloudflare 的 WARP 出口，使用 Cloudflare 免费的 WARP 服务。它只是客户端：不销售、不托管，也不运营任何代理、节点、订阅或网络接入服务。

- **Android 应用** – Kotlin + Jetpack Compose，Go 数据面引擎以 `liblumenengine.so` 形式随应用提供（MASQUE H3/H2 + WireGuard + AmneziaWG 集成在一个引擎中）。
- **桌面应用（Windows 与 Linux）** – 单一原生可执行文件（Windows 为 `Lumen.exe`，Linux 为 `Lumen`）。启动后以隐藏的 `--engine-daemon` 模式重新启动自身作为独立后台工作进程，提供令牌保护的本地 HTTP API 并托管内嵌界面；界面从不直接操作网络栈，只与后台工作进程 API 通信。不再随包分发独立的引擎可执行文件。

## 功能亮点

- **协议**：MASQUE HTTP/3（UDP 443）、MASQUE HTTP/2（TCP 443）、WireGuard（UDP 2408），自动竞速并回退
- **节点**：WARP 注册、按真实握手延迟排序的节点扫描、按网络缓存、手动轮换、缓存前三名故障转移
- **DNS**：Cloudflare / Google / AliDNS，在隧道内生效
- **路由**：Android 支持分应用代理；桌面端支持系统代理或 TUN 模式（需要管理员权限）
- **诊断**：连通性自检，延迟、抖动、丢包与吞吐探测，脱敏的内存日志
- **界面**：11 种语言，9 套皮肤下拉切换，启动时自动连接，一键匿名注册

## 构建

Android 端需要 JDK 17 与 Android SDK 35；Windows/Linux 桌面端需要 Go 1.26（Linux 为 x64，TUN 模式需 root）。完整步骤与 API 说明见[英文 README](README.md)。

## 许可

源代码基于 MIT 许可。使用条款与免责声明见 [DISCLAIMER.md](DISCLAIMER.md)（英文）。

---

[English README](README.md) · [DISCLAIMER.md](DISCLAIMER.md)
