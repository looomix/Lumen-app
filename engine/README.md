# Lumen MASQUE Engine

Go network engine embedded in the Lumen Android client: **MASQUE-H3 (QUIC/UDP 443)** and
**MASQUE-H2 (TLS/TCP 443)** alongside the WireGuard (wireguard-go) channel, forming three tunnels.

The build output is `liblumenengine.so` (arm64-v8a, armeabi-v7a, x86_64) exposing seven JNI methods.
See [docs/INTEGRATION.md](docs/INTEGRATION.md) for how the app consumes it.

## Why this design

- **The TUN fd is duplicated, not owned**: when the tunnel layer reconnects or switches protocol it
  only closes its own copy, so the VpnService TUN itself is untouched. This fixes the real-device
  issue seen in 1.4.2 where changing endpoints made the system reclaim the service.
- **H3 to H2 fallback inside the same TUN**: switching transport does not rebuild the TUN, so the UI
  never flashes back to disconnected.
- **No JNI callbacks**: state and logs are polled; the Go side caches no jclass and attaches no
  threads, so there are no reference-table leaks or thread-affinity problems.
- **H2 SNI fix**: Cloudflare's H2 gateway only accepts `cloudflareaccess.com` as SNI; using
  `consumer-masque.*` is reset immediately (measured, not assumed).

## Verified (real network, not simulated)

| Item | Result |
| --- | --- |
| Device registration + MASQUE key enrollment (secp256r1) | Pass, returns v4/v6 addresses |
| H3 to `162.159.198.1:443` | Pass |
| H3 to `162.159.198.2:443` | Pass |
| H2 to `162.159.198.2:443` | Pass (SNI = cloudflareaccess.com) |
| H3 data plane (TCP SYN sent, SYN-ACK received) | Pass |
| H2 data plane (TCP SYN sent, SYN-ACK received) | Pass |

"Handshake works but data does not flow" is the most common failure mode of this protocol, so the
acceptance test sends a real TCP SYN inside the tunnel and waits for a SYN-ACK instead of trusting a
CONNECT 200 response. Reproduce with:

```bash
LUMEN_LIVE=1 go test ./engine -run TestLiveTunnel -v -timeout 120s
LUMEN_LIVE=1 LUMEN_SCAN=1 go test ./engine -run TestLiveScan -v -timeout 180s
```

`TestLiveScan` probes candidate endpoints one by one to confirm the built-in pool. Current result:
ports 443 on `162.159.192.1 / 193.1 / 193.10 / 195.1` are not MASQUE gateways (handshake fails);
only `198.1` and `198.2` work (H2 only on `198.2`).

## Layout

```
engine/            Engine implementation (registration, TLS pinning, H3/H2 dialing, packet pump, TUN adapter)
jni.go             Seven JNI entry points
android/           C header for the JNI surface (liblumenengine.h)
scripts/           NDK cross-compilation script
third_party/       Vendored quic-go (with BBR sender)
```

The compiled libraries live in `app/src/main/jniLibs/<abi>/liblumenengine.so` and the Kotlin bridge
lives in `app/src/main/java/com/lumen/network/core/` (`GoEngine.kt`, `MasqueTransport.kt`).

## Build

```bash
ANDROID_NDK_HOME=/path/to/android-ndk-r27 ./scripts/build-android.sh
```

Go 1.26+ is required (quic-go v0.60 / connect-ip-go). All dependencies are public Go modules.

## License and credits

The MASQUE implementation depends on [connect-ip-go](https://github.com/Diniboy1123/connect-ip-go) (MIT)
and [quic-go](https://github.com/quic-go/quic-go) (MIT). WARP private API constants and protocol
behaviour were derived from [usque](https://github.com/Diniboy1123/usque) (MIT).

## Known limitations

- Cloudflare's MASQUE gateway ports are fixed at 443 (H3 = UDP, H2 = TCP); the client can only
  randomise the local source port and pool gateway IPs, not change the destination port.
- MASQUE and WireGuard devices cannot be shared (different key types), so the app stores a second
  device profile.
- H2 is the fallback when QUIC is blocked; some networks reset it via middleboxes, in which case the
  app falls back to WireGuard.
