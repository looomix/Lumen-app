# Integration Guide (Android side)

The engine is a pure Go `liblumenengine.so` that exposes seven JNI methods and makes no Java
callbacks. The Kotlin side only needs `GoEngine.kt` (JNI facade) and `MasqueTransport.kt` (transport
sockets + profile parsing).

## 1. File placement

```
app/src/main/jniLibs/
|-- arm64-v8a/liblumenengine.so
|-- armeabi-v7a/liblumenengine.so
`-- x86_64/liblumenengine.so
app/src/main/java/com/lumen/network/core/
|-- GoEngine.kt
`-- MasqueTransport.kt
```

In `app/build.gradle.kts` make sure:

```kotlin
android {
    defaultConfig {
        minSdk = 24            // the .so files target API 21, so anything from 21 up works
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
}
```

No `externalNativeBuild`, CMake or NDK setup is needed in Gradle - the `.so` files are prebuilt.
Warm up `System.loadLibrary("lumenengine")` in `Application.onCreate` (this project uses `LumenApp`).

## 2. JNI surface

| Method | Returns | Notes |
| --- | --- | --- |
| `nativeRegister()` | profile JSON / `ERR: ...` | Call on an IO thread; takes 1-3 seconds |
| `nativeStart(tunFd, mtu, mode, profileJson, udpFd, tcpFd, overrideHost)` | `""` on success / error reason | mode = `auto` / `h3` / `h2` |
| `nativeStop()` | - | Waits for goroutines to wind down, at most about 2 seconds |
| `nativeState()` | JSON | See below |
| `nativeLogs()` | text | Drains and clears the buffer, one entry per line |
| `nativeStats()` | `"up|down"` | Byte counters |
| `nativeLastGood()` | string | Last gateway IP that worked |

`nativeState()` returns:

```json
{"phase":"connected","code":2,"info":"h3 162.159.198.1:443"}
```

`phase` is one of `idle(0) / connecting(1) / connected(2) / error(3)`, and `code` is the integer form
of the same enum. Older builds returned a `"phase|info"` string; the parser stays compatible.

## 3. Three integration points

The engine has one rule: **hand the established TUN fd to it, then poll state**.

### 3.1 Start the engine after creating the TUN

```kotlin
val pfd = builder.establish() ?: return   // failed
// udp / tcp must be protected sockets; -1 means absent (the engine skips that protocol)
val err = GoEngine.nativeStart(pfd.fd, 1280, "auto", profileJson, tr.udpFd, tr.tcpFd, lastGood)
if (err.isNotEmpty()) { /* this channel failed; let the caller fall back to WireGuard */ }
```

`mode = "auto"` means the first H3 and first H2 candidates **race in parallel** and the first one to
deliver wins; if all fail, the remaining gateways are tried serially (H3 twice per gateway, H2 once).
The system never calls unbindService and reclaims the VpnService during this process.

`udpFd` and `tcpFd` are both optional: UDP alone means H3 only, TCP alone means H2 only. On networks
where H3 is known to work, skipping TCP avoids a 2-second pre-connect.

### 3.2 Poll state

```kotlin
// every 300-500ms
val st = GoEngine.state()
when {
    st.connected -> { /* then run an in-tunnel TLS liveness probe */ }
    st.failed    -> { /* channel failed: fall back to WireGuard or report an error */ }
    st.stopped   -> { /* engine has shut down */ }
}
GoEngine.nativeLogs()   // move engine logs into the log panel
```

### 3.3 Disconnect

```kotlin
GoEngine.nativeStop()    // stop the engine first (move off the main thread)
pfd.close()              // then close your own TUN fd
```

The order matters: closing the TUN first makes the engine's reader fail and adds a meaningless
"tun closed" entry to the log.

## 4. First use requires registration

MASQUE requires a `secp256r1` key, which cannot share a device with WireGuard's `curve25519`, so the
engine **registers a separate device** and enrolls its own key:

```kotlin
val json = GoEngine.nativeRegister()
if (json.startsWith("ERR: ")) { /* network problem or rate limit; retry later */ }
else store.set(Keys.masqueProfile, json)
```

The result contains the device id/token, ECDSA private key, gateway certificate public key and the
assigned v4 & v6 addresses. Do not retry registration rapidly (repeated registrations from one IP are
blocked by Cloudflare); wait at least 30 seconds.

## 5. Real constraints on ports and gateways

| Item | Adjustable | Notes |
| --- | --- | --- |
| H3 destination port | No | Fixed UDP 443 on Cloudflare's side |
| H2 destination port | No | Fixed TCP 443 on Cloudflare's side |
| Local source port | Yes | Chosen randomly by the kernel, not fixed or scanned |
| H3 gateway IP | Yes (limited) | Measured: `162.159.198.1`, `162.159.198.2` work; 443 on `192.1/193.1/193.10/195.1` are not MASQUE gateways |
| H2 gateway IP | Yes (single) | Only `162.159.198.2` passed |
| Remember last good gateway | Yes | Returned by `nativeLastGood()`; this project stores one per network fingerprint (cell/wifi) |

WireGuard port scanning (2408/500/1701/4500/443) is unaffected and still lives in `WarpEndpoints`.

## 6. Troubleshooting

All engine logs also go to logcat with tag `LumenGo`:

```bash
adb logcat -s LumenGo
```

Common errors:

- `tls handshake failure`: wrong gateway IP (not a MASQUE gateway) or blocked on this network.
- `access denied`: key enrollment failed; call `register()` again.
- `connect-ip(h2) ... EOF`: the H2 SNI must be `cloudflareaccess.com`; `consumer-masque.*` is reset (handled by the engine).
- `all gateways unavailable`: neither H3 nor H2 worked; by design the app falls back to WireGuard instead of retrying forever.
- `race failed` followed by `dial ...` entries is normal: after the race fails, gateways are tried serially.
