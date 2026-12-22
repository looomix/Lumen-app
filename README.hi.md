<p align="center">
  <img src="assets/lumen-logo.png" alt="Lumen logo" width="132" height="132">
</p>

<h1 align="center">Lumen</h1>

<p align="center">
  <strong>खुले इंटरनेट तक एक शांत रास्ता।</strong><br>
  Android और Windows डेस्कटॉप के लिए Cloudflare WARP क्लाइंट<br>
  MASQUE HTTP/3 · MASQUE HTTP/2 · WireGuard · 11 भाषाएँ · 9 स्किन
</p>

<p align="center">
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue.svg">
  <img alt="Platform: Android 7.0+ | Windows 10/11" src="https://img.shields.io/badge/platform-Android%207.0%2B%20%7C%20Windows%2010%2F11-green.svg">
  <img alt="Version: 1.6.1" src="https://img.shields.io/badge/version-1.6.1-orange.svg">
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
  <a href="README.ru.md">Русский</a> |
  <b>हिन्दी</b>
</p>

---

Lumen **Android** और **Windows डेस्कटॉप** के लिए एक ओपन-सोर्स Cloudflare WARP क्लाइंट है। यह डिवाइस का ट्रैफ़िक MASQUE (HTTP/3 और HTTP/2) या WireGuard के ज़रिए Cloudflare के WARP एग्ज़िट तक भेजता है और Cloudflare की मुफ़्त WARP सेवा का उपयोग करता है। यह केवल एक क्लाइंट है: यह कोई प्रॉक्सी, नोड, सब्सक्रिप्शन या नेटवर्क-एक्सेस सेवा न बेचता है, न होस्ट करता है और न चलाता है।

- **Android ऐप** – Kotlin + Jetpack Compose, Go डेटा-प्लेन इंजन `liblumenengine.so` के रूप में शामिल (MASQUE H3/H2 + WireGuard + AmneziaWG एक ही इंजन में)।
- **Windows डेस्कटॉप ऐप** – एक छोटा नेटिव लॉन्चर (`Lumen.exe`) और एक **अलग बैकग्राउंड इंजन प्रोसेस** (`lumen-engine.exe`), जो टोकन-सुरक्षित लोकल HTTP API देता है और एम्बेडेड UI परोसता है। UI नेटवर्क स्टैक को सीधे नहीं छूता, केवल इंजन API से बात करता है।

## मुख्य विशेषताएँ

- **प्रोटोकॉल**: MASQUE HTTP/3 (UDP 443), MASQUE HTTP/2 (TCP 443), WireGuard (UDP 2408), ऑटो दौड़ और फ़ॉलबैक
- **एंडपॉइंट**: WARP पंजीकरण, असली हैंडशेक लेटेंसी के आधार पर क्रमबद्ध एंडपॉइंट स्कैन, नेटवर्क-वार कैश, मैनुअल रोटेशन, कैश किए गए शीर्ष तीन पर फ़ेलओवर
- **DNS**: Cloudflare / Google / AliDNS, टनल के अंदर लागू
- **रूटिंग**: Android पर प्रति-ऐप; डेस्कटॉप पर सिस्टम प्रॉक्सी या TUN मोड (एडमिनिस्ट्रेटर आवश्यक)
- **निदान**: कनेक्टिविटी सेल्फ़-टेस्ट, लेटेंसी / जिटर / लॉस / थ्रूपुट जाँच, संवेदनशील जानकारी हटाए गए इन-मेमोरी लॉग
- **UI**: 11 भाषाएँ, ड्रॉपडाउन से 9 स्किन, ऑटो-कनेक्ट, एक टैप में अनाम पंजीकरण

## बिल्ड

Android के लिए JDK 17 और Android SDK 35; Windows डेस्कटॉप के लिए Windows 10/11 x64 और Go 1.26 आवश्यक हैं। पूरे चरण और API संदर्भ के लिए [अंग्रेज़ी README](README.md) देखें।

## लाइसेंस

सोर्स कोड MIT लाइसेंस के अंतर्गत है। उपयोग की शर्तें और अस्वीकरण [DISCLAIMER.md](DISCLAIMER.md) (अंग्रेज़ी) में हैं।

---

[English README](README.md) · [DISCLAIMER.md](DISCLAIMER.md)
