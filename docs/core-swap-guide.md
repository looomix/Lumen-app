# Core swap guide (deprecated)

The original plan was to embed mihomo (Clash Meta) as an AAR built with gomobile, acting as a unified
core for subscription protocols such as VMess / Shadowsocks / Hysteria2 / TUIC.

**The plan was abandoned in v1.2.0**: it required an NDK and gomobile artifacts, grew the package by
about 20 MB, pulled in a GPL-3.0 license, and the gomobile toolchain was unreliable to fetch.

**Subscription support was removed entirely in v1.3.0**: the in-house VLESS / Trojan client could
complete a handshake but never carried a stable data plane over CF Worker links, so subscriptions and
node management were dropped. The app keeps only the WARP (WireGuard / MASQUE) channels powered by
`liblumenengine.so`.

This page is kept for historical reference only. Do not build against it.