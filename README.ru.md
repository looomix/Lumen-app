<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>Более спокойный путь в открытый интернет.</strong><br>
  Клиент Cloudflare WARP для Android, Windows и Linux<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11 языков · 9 тем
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
  <a href="README.ko.md">한국어</a> |
  <b>Русский</b> |
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Lumen — это клиент Cloudflare WARP с открытым исходным кодом для **Android**, **настольной Windows** и **Linux**. Он передаёт трафик устройства на выход Cloudflare WARP через MASQUE (HTTP/3 и HTTP/2) или WireGuard, используя бесплатный сервис WARP от Cloudflare. Это только клиент: он не продаёт, не размещает и не обслуживает никакие прокси, узлы, подписки или службы сетевого доступа.

- **Приложение Android** – Kotlin + Jetpack Compose; движок плоскости данных на Go поставляется как `liblumenengine.so` (MASQUE H3/H2 + WireGuard + AmneziaWG в одном движке).
- **Настольное приложение (Windows и Linux)** – один исполняемый файл (`Lumen.exe` в Windows, `Lumen` в Linux). При запуске он перезапускает себя в скрытом режиме `--engine-daemon` как независимый фоновый процесс, предоставляющий локальный HTTP API с защитой токеном и встроенный интерфейс; интерфейс обращается только к этому API. Отдельный исполняемый файл движка больше не поставляется.

## Возможности

- **Протоколы**: MASQUE HTTP/3 (UDP 443), MASQUE HTTP/2 (TCP 443), WireGuard (UDP 2408), автоматическая гонка с резервным вариантом
- **Узлы**: регистрация WARP, сканирование точек выхода с сортировкой по реальной задержке рукопожатия, кэш по сети, ручная ротация, переключение на три лучших из кэша
- **DNS**: Cloudflare / Google / AliDNS, применяется внутри туннеля
- **Маршрутизация**: по приложениям на Android; системный прокси или режим TUN (нужны права администратора) на компьютере
- **Диагностика**: самопроверка подключения, замеры задержки, джиттера, потерь и пропускной способности, очищенный журнал в памяти
- **Интерфейс**: 11 языков, 9 тем на выбор в раскрывающемся списке, автоподключение, анонимная регистрация в одно касание

## Сборка

Для Android нужны JDK 17 и Android SDK 35; для Windows/Linux — Go 1.26 (Linux x64, режим TUN требует root). Полные инструкции и описание API — в [README на английском](README.md).

## Лицензия

Исходный код распространяется под лицензией MIT. Условия использования и отказ от ответственности — в [DISCLAIMER.md](DISCLAIMER.md) (на английском).

---

[English README](README.md) · [DISCLAIMER.md](DISCLAIMER.md)
