<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>もっと静かに、開かれたインターネットへ。</strong><br>
  Android、Windows、Linux デスクトップ向けの Cloudflare WARP クライアント<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11 言語 · 9 テーマ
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
  <a href="README.es.md">Español</a> |
  <a href="README.pt.md">Português</a> |
  <b>日本語</b> |
  <a href="README.ko.md">한국어</a> |
  <a href="README.ru.md">Русский</a> |
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Lumen は **Android**、**Windows デスクトップ**、**Linux デスクトップ**向けのオープンソース Cloudflare WARP クライアントです。デバイスの通信を MASQUE（HTTP/3 および HTTP/2）または WireGuard 経由で Cloudflare の WARP 出口へ転送し、Cloudflare の無料 WARP サービスを利用します。本ソフトウェアはクライアントのみであり、プロキシ、ノード、サブスクリプション、ネットワークアクセスサービスを販売・ホスト・運営することはありません。

- **Android アプリ** – Kotlin + Jetpack Compose。Go 製データプレーンエンジンを `liblumenengine.so` として同梱（MASQUE H3/H2 + WireGuard + AmneziaWG を 1 つのエンジンに統合）。
- **デスクトップアプリ（Windows / Linux）** – 単一のネイティブ実行ファイル（Windows は `Lumen.exe`、Linux は `Lumen`）。起動時に隠し `--engine-daemon` モードで自身を再起動し、独立したバックグラウンドワーカーとしてトークン保護のローカル HTTP API と組み込み UI を提供します。UI はネットワークスタックに直接触れず、この API とのみ通信します。独立したエンジン実行ファイルは同梱されません。

## 主な機能

- **プロトコル**：MASQUE HTTP/3（UDP 443）、MASQUE HTTP/2（TCP 443）、WireGuard（UDP 2408）、自動競争とフォールバック
- **エンドポイント**：WARP 登録、実際のハンドシェイク遅延で並べ替えるエンドポイントスキャン、ネットワークごとのキャッシュ、手動ローテーション、キャッシュ上位 3 件へのフェイルオーバー
- **DNS**：Cloudflare / Google / AliDNS をトンネル内で適用
- **ルーティング**：Android はアプリ単位、デスクトップはシステムプロキシまたは TUN モード（管理者権限が必要）
- **診断**：接続セルフテスト、遅延・ジッター・損失・スループット測定、マスク済みメモリログ
- **UI**：11 言語、9 テーマのドロップダウン選択、自動接続、ワンタップの匿名登録

## ビルド

Android には JDK 17 と Android SDK 35、Windows/Linux デスクトップには Go 1.26 が必要です（Linux は x64、TUN モードは root が必要）。詳細な手順と API リファレンスは[英語 README](README.md)をご覧ください。

## ライセンス

ソースコードは MIT ライセンスです。利用規約と免責事項は [DISCLAIMER.md](DISCLAIMER.md)（英語）をご覧ください。

---

[English README](README.md) · [DISCLAIMER.md](DISCLAIMER.md)
