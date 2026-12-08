<p align="center">
  <b>Lumen · 流光网络</b><br>
  Android 上的一条 Cloudflare WARP 隧道，三种传输方式，点一下就连上。
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%208.0%2B-6C8CFF">
  <img alt="Stack" src="https://img.shields.io/badge/stack-Kotlin%20%7C%20Compose%20%7C%20Go-8B5CF6">
  <img alt="Version" src="https://img.shields.io/badge/version-1.4.5-22D3EE">
  <img alt="License" src="https://img.shields.io/badge/license-MIT-22D3EE">
</p>

---

## 这是什么

Lumen 是一个**只做一件事**的 Android 客户端：把手机的全部流量交给 Cloudflare WARP 出口，让国内蜂窝网络下打不开的 Google / YouTube 能正常打开。

没有订阅、没有节点列表、没有分流规则、没有广告拦截。打开 App，点中间那个按钮，连上就完事。所有复杂的部分都藏在下面：

- **MASQUE over HTTP/3（UDP 443）** — 网络放行 UDP 时的首选，延迟最低；
- **MASQUE over HTTP/2（TCP 443）** — 蜂窝网络封 UDP 时的主力。TCP 443 在任何网络里都放得出去，这是它存在的唯一理由；
- **WARP over WireGuard（UDP 2408 / 500 / 1701 / 4500 / 443）** — 前两条都失败时的兜底。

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

所以 Lumen 把 MASQUE 的 CONNECT-IP 实现放进了内置的 Go 引擎里：H3 走 UDP 443，H2 走 TCP 443（和网页浏览同一个端口，运营商的 QoS 不会拦它）。**两条路是并行竞速的**，谁先出首包用谁，不再"先等 H3 全部超时再试 H2"。

## 界面

三个页面，没有第四层设置：

| 页面 | 作用 |
| --- | --- |
| **首页** | 连接开关、延迟/丢包/速度/出口 IP、当前通道、连接详情 |
| **工具** | 网络自检（基础网络 / DNS / 境外站点 / 隧道）、网络质量曲线、实时日志（可导出） |
| **设置** | 主题（跟随系统 / 深 / 浅）、开机自连、更换 Cloudflare 账号、新版本提示 |

「网络自检」里那项 **境外站点** 是唯一值得看的指标：它会经隧道请求 `google.com/generate_204`，返回 204 才说明这一条通道真的能用。全部通过才算跑通。

连不上时去「工具 → 日志 → 导出」：它会带上版本、机型、系统版本、当前状态和最近 300 行脱敏日志，直接发出来就能定位问题，不用再靠截图。

## 工作方式

```
点击开关
  └─ VpnService.prepare  →  建立 TUN（172.16.0.2/32，MTU 1280，DNS 1.1.1.1）
       └─ 注册一台 MASQUE 设备（api.cloudflareclient.com，两次 HTTPS，失败重试 1 次）
            └─ Go 引擎启动：H3 首选 与 H2 首选并行竞速，先出首包者胜
                 └─ 引擎把 TUN 的 fd 和已 protect 的 UDP/TCP socket fd 一起接过去
                      └─ CONNECT-IP 隧道里跑全部 IPv4 流量
                           └─ 每 60 秒一次 204 探活，连续 3 次失败重建通道
                                └─ 若 MASQUE 全灭，回退 WARP over WireGuard
```

关键实现细节，都是踩过坑之后才这么写的：

- **fd 所有权**：Go 侧拿到 Java 的 fd 后先 `unix.Dup`，只关副本。直接 `close` 会让 `ParcelFileDescriptor` 的 fd 被 bionic 的 fdsan 判定为双重关闭，进程被直接 abort。
- **竞速的 cancel 生命周期**：赢家的拨号 ctx 必须活到隧道结束（否则对端会 RESET 刚建好的 CONNECT-IP 流）；输家的 ctx 立刻 cancel，并在 2 秒窗口内把它可能已经建好的半成品隧道关掉。
- **TCP 只是 H2 的入场券**：UDP/TCP 两个 socket 都是「有就用、没有也能继续」，任一建不起来不再判整条 MASQUE 死亡；已知走 H3 的网络连 TCP 都不拨，省掉最多 2 秒的空等。
- **H2 不复用 socket**：TLS 连接一旦残废就只能重建，重试时复用同一个 socket 会得到 `first record does not look like a TLS handshake`。
- **16 KB 页对齐**：三个 ABI 的 `.so` 都带 `-Wl,-z,max-page-size=16384`，否则 Android 16/17 会拒绝加载。

## 版本与状态

引擎与界面之间只有 7 个 JNI 符号，状态用 JSON 传递（`{"phase":"connected","code":2,"info":"h3 162.159.198.1:443"}`），Kotlin 侧不再靠比对中英文文案猜阶段。旧版 `phase|info` 文本仍可解析，升级引擎不会炸旧壳。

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

引擎源码单独放在 [looomix/lumen-engine](https://github.com/looomix/lumen-engine)，App 只依赖它的 `.so` 与 7 个 JNI 符号（`nativeRegister` / `nativeStart` / `nativeStop` / `nativeState` / `nativeLogs` / `nativeStats` / `nativeLastGood`）。

### 签名

Release 构建的口令优先从环境变量读，其次才读仓库外的 `keystore.properties`（已在 `.gitignore` 中），所以 CI 上不需要把口令写进文件：

```bash
export LUMEN_STORE_FILE=../signing/lumen-release.jks
export LUMEN_STORE_PASS=…
export LUMEN_KEY_ALIAS=lumen
export LUMEN_KEY_PASS=…
```

等价于下面的 `keystore.properties`：

```properties
storeFile=../signing/lumen-release.jks
storePassword=…
keyAlias=lumen
keyPassword=…
```

两样都没有时 `assembleRelease` 仍会成功，只是产出未签名包——方便别人 clone 下来验证代码，而不是卡在构建失败上。

签名证书 SHA-256：`E9:CF:AB:65:43:9E:8F:4D:DC:53:35:A2:0A:EC:16:41:9A:C5:93:27:CA:5D:24:96:60:A1:89:DC:2F:02:F8:36`。**同一份 keystore 才能覆盖安装**，丢失后只能卸载重装。

## 代码结构

```
app/src/main/java/com/lumen/network/
├── LumenApp.kt                  Application：启动即预热引擎 .so
├── MainActivity.kt              三个 tab 的容器，VPN 授权回调
├── core/
│   ├── GoEngine.kt              JNI 门面 + Phase 枚举 + 加载状态
│   ├── MasqueTransport.kt       MASQUE 档案解析、受保护的 UDP/TCP socket
│   ├── LumenVpnService.kt       连接调度、网络切换重建、通知速率、日志泵
│   ├── WarpClient.kt            WARP 设备注册与 wg-quick 配置
│   ├── WarpConnector.kt         端点逐个试连 + 首包判定
│   ├── WarpEndpoints.kt         候选端点池
│   ├── NetworkProbe.kt          延迟 / 丢包 / 测速 / 出口 IP / TLS 探活 / 版本查询
│   ├── LumenTileService.kt      快捷开关磁贴
│   └── BootReceiver.kt          开机自连
├── data/                        设置、通道健康、日志、字节格式化（DataStore）
└── ui/                          Compose 界面：首页 / 工具 / 设置 + 主题
```

R8 对四类东西开了 keep：`GoEngine`（JNI 符号名与类名绑定）、`LumenApp`（Manifest 里按类名实例化）、`com.wireguard.**`（GoBackend 走反射）、系统按类名实例化的组件（Service / TileService / Receiver / Activity）。删掉任何一条，release 包都会"装得上、一连就崩"。

## 隐私边界

- 不收集任何分析数据，不接第三方 SDK，不上报崩溃。
- 日志只存在内存里（最多 300 条），断开或杀进程即消失；写日志前会把 `token=` / `password=` 之类的值替换成 `••••`。导出的日志同样经过脱敏。
- 隧道内 DNS 由 Cloudflare 托管（`1.1.1.1` / `1.0.0.1`），本地不做任何域名解析记录。
- `allowBackup=false`、`usesCleartextTraffic=false`。版本检查只读 GitHub Releases 的 tag（8 KB），不带任何设备信息。

## 已知限制

- **出口地区不可选。** Cloudflare 会就近分配机房，中文环境下 `google.com` 可能跳到 `google.cn`（用 `google.com/ncr` 可固定国际版）。这是 Google 的地区策略，不是隧道问题。
- **MASQUE 入口端口固定 443。** 这是 Cloudflare 服务端的约定，客户端只能随机化本地源端口（内核随机分配，不固定、不扫描），无法改目的地。
- **部分企业 Wi-Fi / 校园网**同时封 UDP 443 和 TCP 443 到境外，这种情况下三条通道都无能为力。
- **WireGuard 通道在国内蜂窝网络基本不可用**，保留它是为了 Wi-Fi 和境外网络环境。
- 不支持分应用代理、分流规则、自定义 DNS —— 这些在 WARP 全流量模型里没有落点，与其放一个不生效的开关，不如不放。

## 更新日志

### 1.4.7
- 三种隧道统一进同一份 Go 引擎：wireguard-go 编进 `liblumenengine.so`，App 里不再有第二套 Go 运行时，选 WireGuard 不再闪退。
- 「自动」现在是真的三级回退：H3/H2 竞速都失败后，同一进程里直接切到 WireGuard，不再提示重开应用；三条通道各自失败重试 3 次。
- WireGuard 握手 socket 交给 `VpnService.protect()` 保护，修掉握手包被自己 TUN 吞回去的回环（之前 `tx_bytes` 会瞬间涨到几千万、`rx` 只有几十字节）。
- WireGuard 流量统计接进首页/通知栏的上下行速率；连接协议下拉切换即时生效，无需杀进程。
- 真机实测：下拉选 WireGuard → `162.159.192.1:2408` 0.5s 握手，Chrome 打开 Google 与 YouTube 正常；下拉切回 MASQUE H2 → 断开重连 1.6s 首包。

### 1.4.6
- 设置页新增「连接协议」下拉：自动（H3 / H2 竞速）/ MASQUE · HTTP/3 / MASQUE · HTTP/2 / WireGuard 四项，选哪条就只拨哪条；已连接时切换会自动重连。
- 修掉「选 WireGuard 必闪退」：wireguard-go 与 MASQUE 引擎是两套 Go 运行时，同进程里后载入的那套会接管 SIGSEGV 处理，另一套一跑就 signal 11。现在选 WireGuard 的进程完全不载入 MASQUE 引擎，实测 `162.159.192.9:500` 首包 8.3s 后正常打开 Google。
- 同步修掉「MASQUE 失败后在同进程回退 WireGuard」的隐患：那条路同样会崩，改为把协议落成 WireGuard 并提示重开应用（新进程只载 wg-go）。MASQUE 的失败重试仍然保留三次。
- 真机复测：自动模式 `race: h3 162.159.198.1:443 / h2 162.159.198.2:443` → `connected h3 …`，首包 1516ms；手动 H2 首包 1825ms；手动 H3 首包 4235ms。

### 1.4.5'
本轮按「12 条优化建议」逐项落地，并做了一次全量代码审查（BUG / 死代码 / 逻辑 / 效率）：

**连接更快更稳**
- H3 与 H2 改为**并行竞速**：先出首包者胜，赢家的拨号 ctx 活到隧道结束，输家立刻取消并清理半成品。封 UDP 的网络不再先白等一轮 H3 超时。
- 拨号预算从 10 秒收紧到 8 秒；串行兜底改成「同一入口按计划重试、失败再换下一个」（原来 `triesPerEP` 形同虚设，第一次失败就 break）。
- MASQUE 传输 socket 不再互相绑定：UDP 建不起来还能走 H2，TCP 拨不通还能走 H3；已知 h3 的网络跳过 TCP 预连。
- 按网络指纹（cell / wifi）分别记忆上次成功的入口，最多 8 条，换 Wi-Fi 或换卡后不再拿错 IP 去拨。
- 监听默认网络变化，Wi-Fi ↔ 蜂窝立即重建隧道；**换网不计入失败次数**，不会再因为坐地铁被判定「连续中断」而停连。
- 引擎侧修复 WireGuard 流量统计循环在重连后不再重启的问题（重连后首页/通知的速率会恢复）。

**体验**
- 通知栏显示实时速率（3 秒节流，不再反复 `startForeground`）。
- 息屏时引擎轮询从 700ms 放宽到 2s，省电。
- 连上后延迟 2 秒再测速，避免量到隧道刚建立时的假延迟（实测原来会报 4s+）。
- 日志页新增「导出」：一键把版本、机型、状态与最近日志发给别人。
- 设置页会提示 GitHub 上的新版本（静默检查，失败不打扰）。
- 引擎 `.so` 改为在 VPN 服务启动后的后台协程里按正确顺序载入，点连接不再先卡半秒。

**真机修复（1.4.5 补丁）**
- 修掉点击连接即闪退（signal 11）：`Application` 里提前预热会让 `liblumenengine.so` 先于 `libwg-go.so` 载入，两套 Go 运行时顺序反了就必然崩。现在 `Application` 保持空实现，引擎统一在 `LumenVpnService` 里、`libwg-go` 之后加载。
- 不再记忆上次成功的协议：记成 `h3` 后，一旦某个网络把 443/UDP 丢包，每次都要白等满 8 秒（实测首包 9.9s）。现在每次都让 H3 与 H2 并行竞速，实测首包回到 1.8s。
- 蜂窝网络实机验收：`race: h3 162.159.198.1:443 / h2 162.159.198.2:443` → `connected h2 …`，通知栏显示 `MASQUE h2 · 全流量 · ↑ ↓`，Chrome 正常打开 google.com 与 YouTube。

**工程**
- 引擎状态改为 JSON（`phase` + `code` + `info`），Kotlin 侧改用 `Phase` 枚举，不再比字符串。
- 新增纯逻辑单元测试（`plan_test.go`：拨号顺序、上次成功优先、H3/H2 单协议、坏参数、状态 JSON 形状）。
- 签名口令支持环境变量（`LUMEN_STORE_PASS` / `LUMEN_KEY_PASS` / …），CI 无需落盘明文。
- 集中字节格式化到 `data/Format.kt`，去掉首页 / 自检 / 通知三套各自为政的实现。
- 文件更名 `MasqueChannel.kt → MasqueTransport.kt`（内容本来就是传输层）；删掉未使用的 `nativeLastGood` Kotlin 声明、`MasqueProfile.lastGood`、`Channel` 里的空行。
- 日志环形缓冲用 `strings.Builder` 一次拼好（原为逐行 `+=`）；日志导出只创建一个 `SimpleDateFormat`。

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
