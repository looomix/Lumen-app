<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>更安靜地連上開放的網際網路。</strong><br>
  適用於 Android、Windows 與 Linux 桌面端的 Cloudflare WARP 用戶端<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11 種語言 · 9 款面板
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
  <b>繁體中文</b> |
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

Lumen 是一套適用於 **Android**、**Windows 與 Linux 桌面端**的開源 Cloudflare WARP 用戶端。它透過 MASQUE（HTTP/3 與 HTTP/2）或 WireGuard 將裝置流量轉送到 Cloudflare 的 WARP 出口，並使用 Cloudflare 免費的 WARP 服務。它只是用戶端：不販售、不代管，也不營運任何代理、節點、訂閱或網路存取服務。

- **Android 應用程式** – Kotlin + Jetpack Compose，Go 資料平面引擎以 `liblumenengine.so` 形式隨應用程式提供（MASQUE H3/H2 + WireGuard + AmneziaWG 整合在同一個引擎中）。
- **桌面應用程式（Windows 與 Linux）** – 單一原生執行檔（Windows 為 `Lumen.exe`，Linux 為 `Lumen`）。啟動後以隱藏的 `--engine-daemon` 模式重新啟動自身作為獨立後台工作處理程序，提供受權杖保護的本機 HTTP API 並代管內嵌介面；介面從不直接操作網路堆疊，只與後台工作處理程序 API 通訊。不再隨包分發獨立的引擎執行檔。

## 功能亮點

- **協定**：MASQUE HTTP/3（UDP 443）、MASQUE HTTP/2（TCP 443）、WireGuard（UDP 2408），自動競速並容錯回退
- **節點**：WARP 註冊、依實際握手延遲排序的節點掃描、依網路快取、手動輪替、快取前三名容錯移轉
- **DNS**：Cloudflare / Google / AliDNS，於通道內生效
- **路由**：Android 支援個別應用程式代理；桌面端支援系統代理或 TUN 模式（需要系統管理員權限）
- **診斷**：連線自我測試，延遲、抖動、封包遺失與輸送量探測，去敏的本機記憶體日誌
- **介面**：11 種語言，9 款面板下拉切換，啟動時自動連線，一鍵匿名註冊

## 建置

Android 端需要 JDK 17 與 Android SDK 35；Windows/Linux 桌面端需要 Go 1.26（Linux 為 x64，TUN 模式需 root）。完整步驟與 API 說明請見[英文 README](README.md)。

## 授權

原始碼採用 MIT 授權。使用條款與免責聲明請見 [DISCLAIMER.md](DISCLAIMER.md)（英文）。

---

[English README](README.md) · [DISCLAIMER.md](DISCLAIMER.md)
