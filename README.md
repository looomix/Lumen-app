<p align="center">
  <b>Lumen · 流光网络</b><br>
  Android 上的一条 Cloudflare WARP 隧道，三种传输方式，点一下就连上。
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%208.0%2B-6C8CFF">
  <img alt="Stack" src="https://img.shields.io/badge/stack-Kotlin%20%7C%20Compose%20%7C%20Go-8B5CF6">
  <img alt="Version" src="https://img.shields.io/badge/version-1.4.4-22D3EE">
  <img alt="License" src="https://img.shields.io/badge/license-MIT-22D3EE">
</p>

---

## 这是什么

Lumen 是一个**只做一件事**的 Android 客户端：把手机的全部流量交给 Cloudflare WARP 出口，让国内蜂窝网络下打不开的 Google / YouTube 能正常打开。

没有订阅、没有节点列表、没有分流规则、没有广告拦截。打开 App，点中间那个按钮，连上就完事。所有复杂的部分都藏在下面：

- **MASQUE over HTTP/3（UDP 443）** — 网络放行 UDP 时的首选，延迟最低；
- **MASQUE over HTTP/2（TCP 443）** — 蜂窝网络封 UDP 时的主力。TCP 443 在任何网络里都放得出去，这是它存在的唯一理由；
- **WARP over WireGuard（UDP 2408 / 500 / 1701 / 4500）** — 前两条都失败时的兜底。

三条通道共用同一个 Cloudflare 出口，界面上只有一个开关。**用户不需要知道自己在用哪一条。**

## 为什么是三种通道，而不是一种

2026 年的国内运营商蜂窝网络（实测中国电信 5G）会出现这种情况：

```
api.cloudflareclient.com  注册成功   ← TCP 443 正常
engage.cloudflareclient.com:2408     无首包   ← UDP 被封
162.159.192.1:2408                   无首包
162.159.192.9:500                    无首包
```

也就是说账号能注册、UDP 全废。WireGuard 只会不停地发 handshake initiation、永远收不到回包，界面表现就是"一直转圈"。

所以 Lumen 把 MASQUE 的 CONNECT-IP 实现放进了内置的 Go 引擎里，跑在 TCP 443 上（H2）——这条路和网页浏览走同一个端口，运营商的 QoS 不会拦它。UDP 443（H3）可用时自动优先，不可用时引擎内部降级，用户感知不到。

## 界面

三个页面，没有第四层设置：

| 页面 | 作用 |
| --- | --- |
| **首页** | 连接开关、延迟/丢包/速度/出口 IP、当前通道、连接详情 |
| **工具** | 网络自检（基础网络 / DNS / 境外站点 / 隧道）、网络质量曲线、实时日志 |
| **设置** | 主题（跟随系统 / 深 / 浅）、开机自连、更换 Cloudflare 账号 |

「网络自检」里那项 **境外站点** 是唯一值得看的指标：它会经隧道请求 `google.com/generate_204`，返回 204 才说明这一条通道真的能用。全部通过才算跑通。

## 工作方式

```
点击开关
  └─ VpnService.prepare  →  建立 TUN（172.16.0.2/32，MTU 1280，DNS 1.1.1.1）
       └─ 注册一台 MASQUE 设备（api.cloudflareclient.com，两次 HTTPS，失败重试 1 次）
            └─ Go 引擎启动：H3 池 → H2 池，逐入口拨号，谁先出首包就用谁
                 └─ 引擎把 TUN 的 fd 和已 protect 的 UDP/TCP socket fd 一起接过去
                      └─ CONNECT-IP 隧道里跑全部 IPv4 流量
                           └─ 每 60 秒一次 204 探活，连续 3 次失败重建通道
                                └─ 若 MASQUE 全灭，回退 WARP over WireGuard
```

关键实现细节，都是踩过坑之后才这么写的：

- **fd 所有权**：Go 侧拿到 Java 的 fd 后先 `unix.Dup`，只关副本。直接 `close` 会让 `ParcelFileDescriptor` 的 fd 被 bionic 的 fdsan 判定为双重关闭，进程被直接 abort。
- **拨号上下文**：H2 的 CONNECT-IP 请求必须活到隧道结束，所以拨号用的是 `WithCancel` + 超时定时器，而不是 `WithTimeout`（后者在返回时立刻取消，对端会 RESET 刚建好的流）。
- **失败要立刻认输**：`closed pipe` / `context canceled` 之后引擎必须退出并置 `idle`，否则两个 goroutine 会空转刷日志，界面上永远停在"正在连接"。
- **H2 不复用 socket**：TLS 连接一旦残废就只能重建，重试时复用同一个 socket 会得到 `first record does not look like a TLS handshake`。
- **16 KB 页对齐**：三个 ABI 的 `.so` 都带 `-Wl,-z,max-page-size=16384`，否则 Android 16/17 会拒绝加载。

## 安装

从 [Releases](https://github.com/looomix/lumen-app/releases) 下载对应架构的 APK：

| 文件 | 适用设备 |
| --- | --- |
| `lumen-<版本>-arm64-v8a.apk` | 绝大多数现代手机（推荐） |
| `lumen-<版本>-armeabi-v7a.apk` | 32 位老设备 |
| `lumen-<版本>-x86_64.apk` | 模拟器 / x86 平板 |
| `lumen-<版本>-universal.apk` | 不确定架构时用这个（体积大一倍） |

安装后首次连接会弹一次系统的 VPN 授权框，允许即可。MIUI / HyperOS 还需要在「设置 → 应用 → Lumen → 省电策略」里选「无限制」，否则后台会被杀掉。

## 从源码编译

需要 JDK 17、Android SDK 35、NDK 27、Go 1.22+。

```bash
# 1) Go 引擎（三个 ABI）
cd engine
GOOS=android CGO_ENABLED=1 GOARCH=arm64 \
CC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android21-clang \
CGO_LDFLAGS='-Wl,-z,max-page-size=16384' \
go build -buildmode=c-shared -trimpath -ldflags '-s -w' -o out/arm64-v8a/liblumenengine.so .

# 2) App
cd ..
./gradlew :app:assembleRelease
```

引擎源码单独放在 [looomix/lumen-engine](https://github.com/looomix/lumen-engine)，App 只依赖它的 `.so` 与 7 个 JNI 符号（`nativeRegister` / `nativeStart` / `nativeStop` / `nativeStats` / `nativeLogs` / `nativeState` / `nativeVersion`）。

### 签名

Release 构建使用仓库外的 `keystore.properties`（已在 `.gitignore` 中）：

```properties
storeFile=../signing/lumen-release.jks
storePassword=…
keyAlias=lumen
keyPassword=…
```

没有这个文件时 `assembleRelease` 仍会成功，只是产出未签名包——方便别人 clone 下来验证代码，而不是卡在构建失败上。

签名证书 SHA-256：`E9:CF:AB:65:43:9E:8F:4D:DC:53:35:A2:0A:EC:16:41:9A:C5:93:27:CA:5D:24:96:60:A1:89:DC:2F:02:F8:36`。**同一份 keystore 才能覆盖安装**，丢失后只能卸载重装。

## 代码结构

```
app/src/main/java/com/lumen/network/
├── MainActivity.kt             三个 tab 的容器，VPN 授权回调
├── core/
│   ├── GoEngine.kt             JNI 门面 + 加载状态
│   ├── MasqueChannel.kt        MASQUE 档案解析、受保护的 UDP/TCP socket
│   ├── LumenVpnService.kt      连接调度：MASQUE 优先 → WireGuard 兜底
│   ├── WarpClient.kt           WARP 设备注册与 wg-quick 配置
│   ├── WarpConnector.kt        端点逐个试连 + 首包判定
│   ├── WarpEndpoints.kt        候选端点池
│   ├── NetworkProbe.kt         延迟 / 丢包 / 测速 / 出口 IP / TLS 探活
│   ├── LumenTileService.kt      快捷开关磁贴
│   └── BootReceiver.kt         开机自连
├── data/                       设置、通道健康、日志（DataStore）
└── ui/                         Compose 界面：首页 / 工具 / 设置 + 主题
```

R8 对三类东西开了 keep：`GoEngine`（JNI 符号名与类名绑定）、`com.wireguard.**`（GoBackend 走反射）、系统按类名实例化的组件（Service / TileService / Receiver / Activity）。删掉任何一条，release 包都会"装得上、一连就崩"。

## 隐私边界

- 不收集任何分析数据，不接第三方 SDK，不上报崩溃。
- 日志只存在内存里（最多 300 条），断开或杀进程即消失；写日志前会把 `token=` / `password=` 之类的值替换成 `••••`。
- 隧道内 DNS 由 Cloudflare 托管（`1.1.1.1` / `1.0.0.1`），本地不做任何域名解析记录。
- `allowBackup=false`、`usesCleartextTraffic=false`。

## 已知限制

- **出口地区不可选。** Cloudflare 会就近分配机房，中文环境下 `google.com` 可能跳到 `google.cn`（用 `google.com/ncr` 可固定国际版）。这是 Google 的地区策略，不是隧道问题。
- **MASQUE 入口端口固定 443。** 这是 Cloudflare 服务端的约定，客户端只能随机化本地源端口，无法改目的地。
- **部分企业 Wi-Fi / 校园网**同时封 UDP 443 和 TCP 443 到境外，这种情况下三条通道都无能为力。
- **WireGuard 通道在国内蜂窝网络基本不可用**，保留它是为了 Wi-Fi 和境外网络环境。
- 不支持分应用代理、分流规则、自定义 DNS —— 这些在 WARP 全流量模型里没有落点，与其放一个不生效的开关，不如不放。

## 更新日志

### 1.4.4
- 接入 Go MASQUE 引擎，H3 / H2 双协议 + WireGuard 兜底，修复电信蜂窝网络下完全无法连接的问题。
- 新增 release 签名与 R8 混淆/资源裁剪，安装包体积从 27 MB 降到约 13 MB。
- 清理死代码（未使用的 `toConfig` 重载、`Channel.usable`、`QualitySnapshot.timestamp`），界面文案与三通道实现对齐。
- 通知渠道改为只创建一次；引擎日志改为批量入库，避免逐条复制列表。
- 修复：引擎多次中断后 TUN 未释放导致流量黑洞；`resetWarp` 未清 MASQUE 档案导致出口 IP 不变；复用失效 TUN 导致重连死循环；`connectFlow` 异常未捕获导致界面卡在"正在连接"；`nativeStop` 在主线程等待导致界面卡顿。
- 网络探测在连续两次全失败后直接判定断网，不再白跑满 4 轮 × 3 个目标。

### 1.4.3
- 首次把 MASQUE 接进 App（调试版），验证 H3/H2 在电信蜂窝网络可用。

## 许可

MIT。仅供个人学习与自用，请遵守所在地法律法规与网络服务条款。
