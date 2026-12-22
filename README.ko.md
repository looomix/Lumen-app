<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>더 조용하게, 열린 인터넷으로.</strong><br>
  Android, Windows 및 Linux 데스크톱용 Cloudflare WARP 클라이언트<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11개 언어 · 9개 스킨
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
  <a href="README.pt.md">Português</a> |
  <a href="README.ja.md">日本語</a> |
  <b>한국어</b> |
  <a href="README.ru.md">Русский</a> |
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Lumen은 **Android**, **Windows 데스크톱** 및 **Linux 데스크톱**을 위한 오픈 소스 Cloudflare WARP 클라이언트입니다. MASQUE(HTTP/3 및 HTTP/2) 또는 WireGuard를 통해 기기 트래픽을 Cloudflare WARP 출구로 전달하며, Cloudflare의 무료 WARP 서비스를 사용합니다. 이 소프트웨어는 클라이언트일 뿐이며 프록시, 노드, 구독 또는 네트워크 접속 서비스를 판매·호스팅·운영하지 않습니다.

- **Android 앱** – Kotlin + Jetpack Compose, Go 데이터 플레인 엔진을 `liblumenengine.so`로 포함(MASQUE H3/H2 + WireGuard + AmneziaWG를 하나의 엔진에 통합).
- **데스크톱 앱(Windows 및 Linux)** – 단일 네이티브 실행 파일(Windows는 `Lumen.exe`, Linux는 `Lumen`). 실행 시 숨겨진 `--engine-daemon` 모드로 자체 재실행되어 독립 백그라운드 워커로서 토큰 보호 로컬 HTTP API와 내장 UI를 제공합니다. UI는 네트워크 스택을 직접 건드리지 않고 이 API와만 통신합니다. 별도의 엔진 실행 파일은 더 이상 배포되지 않습니다.

## 주요 기능

- **프로토콜**: MASQUE HTTP/3(UDP 443), MASQUE HTTP/2(TCP 443), WireGuard(UDP 2408), 자동 경쟁 및 폴백
- **엔드포인트**: WARP 등록, 실제 핸드셰이크 지연으로 정렬하는 엔드포인트 스캔, 네트워크별 캐시, 수동 회전, 캐시된 상위 3개 장애 조치
- **DNS**: Cloudflare / Google / AliDNS, 터널 내부에서 적용
- **라우팅**: Android는 앱별 라우팅, 데스크톱은 시스템 프록시 또는 TUN 모드(관리자 권한 필요)
- **진단**: 연결 자가 진단, 지연·지터·손실·처리량 측정, 민감 정보가 제거된 메모리 로그
- **UI**: 11개 언어, 드롭다운에서 선택하는 9개 스킨, 자동 연결, 원탭 익명 등록

## 빌드

Android는 JDK 17과 Android SDK 35가, Windows/Linux 데스크톱은 Go 1.26이 필요합니다(Linux x64, TUN 모드는 root 필요). 전체 단계와 API 참고 자료는 [영문 README](README.md)를 확인하세요.

## 라이선스

소스 코드는 MIT 라이선스를 따릅니다. 이용 약관과 면책 고지는 [DISCLAIMER.md](DISCLAIMER.md)(영문)를 참고하세요.

---

[English README](README.md) · [DISCLAIMER.md](DISCLAIMER.md)
