<p align="center">
  <b>Lumen · 流光网络</b><br>
  Android 上的一条 Cloudflare WARP 隧道：MASQUE H3 / H2 / WireGuard，点一下就连上。
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%208.0%2B-6C8CFF">
  <img alt="Stack" src="https://img.shields.io/badge/stack-Kotlin%20%7C%20Compose%20%7C%20Go-8B5CF6">
  <img alt="Version" src="https://img.shields.io/badge/version-1.5.1-22D3EE">
  <img alt="License" src="https://img.shields.io/badge/license-MIT-22D3EE">
</p>

---

## 这是什么

Lumen 是一个开源的 Android 客户端：把手机流量交给 Cloudflare WARP 出口，用于在限制 UDP 的网络里保持一条稳定、加密的国际链路。

它不提供节点、不卖订阅、不运营任何代理服务。所有流量都发往 Cloudflare 官方的 WARP 入口，客户端只负责选择一条当前网络能走通的传输方式。

- **MASQUE over HTTP/3（UDP）** —— 网络放行 UDP 时的首选，延迟最低；
- **MASQUE over HTTP/2（TCP 443）** —— 蜂窝网络封 UDP 时的主力，TCP 443 几乎总能出去；
- **WARP over WireGuard（UDP 2408 / 500 / 1701 / 4500 / 443）** —— 前两条都失败时的兜底。

「自动」模式下 H3 与 H2 并行竞速，先出首包者胜；两条都失败就在同一个进程里切到 WireGuard。三条通道共用同一个 Cloudflare 出口，界面上只有一个开关。

## 1.5.x 做了什么

这一版的重点不是「多一个开关」，而是让入口选择变得可测量：

| 能力 | 实现 |
| --- | --- |
| **入口池** | H3 七个端口（443 / 8443 / 500 / 1701 / 4500 / 4443 / 8095）× 四个 anycast IP；H2 六个端口（443 / 8443 / 2053 / 2096 / 2087 / 2083）× 同一组 IP；有全局 IPv6 时才加入 v6 入口 |
| **启动前测速** | 连接前用已 protect 的 UDP socket 对前 8 个候选做完整 QUIC/TLS 握手，按实测延迟排序；结果按网络指纹缓存 10 分钟 |
| **MTU 自动探测** | 同一轮握手依次尝试 1400 / 1350 / 1280 的 Initial 包，成功档位减 40 字节作为 TUN MTU（限制在 1280–1360，失败自动退回 1280） |
| **SNI 轮换** | 首拨用官方 SNI；同一入口失败后才在 `consumer-masque` / `cloudflareaccess` / `speed` / `zt-masque` 之间推进一格 |
| **BBR** | vendored quic-go v0.60.0，新增 `Config.CongestionControl` 与精简 BBRv1；国际链路随机丢包下不再反复缩窗 |
| **断线自愈** | 每个入口按 `ip:port` 记失败次数，≥2 的推到队尾；「换入口」直接给当前入口 +3 并打断 pump，不重开 VpnService、不换 TUN |
| **出口与分流** | 首页显示当前 `协议 ip:port`、DNS、MTU，可一键换入口；设置页可选 DNS（Cloudflare / Google / 阿里）与分应用代理（仅选中 / 排除选中） |

**没有做的**：DoH（需要本地 DNS 代理，当前是隧道内明文 DNS）、按域名分流、出口地区选择。这些没有用「不生效的开关」占位。

## 界面

| 页面 | 作用 |
| --- | --- |
| **首页** | 连接开关、延迟/丢包/速度/出口 IP、当前通道、连接详情（入口 / DNS / MTU / 换入口）、免责声明 |
| **工具** | 网络自检（基础网络 / DNS 解析 / Google 可达性 / WARP 隧道）、网络质量曲线、实时日志（可导出） |
| **设置** | 语言（跟随系统 / 中文 / English）、主题、开机自连、连接协议、出口与分流（测速 / DNS / 分应用）、WARP 账号、关于 |

界面支持中英文切换，首次启动跟随系统语言；切换后立即生效，不需要重启。

「网络自检」里的 **Google 可达性** 是最值得看的一项：它会经隧道请求 `google.com/generate_204`，返回 204 才说明这条通道真的能用。

连不上时去「工具 → 日志 → 导出」：会带上版本、机型、系统版本、当前状态和最近 300 行脱敏日志。

## 工作方式

```
点击开关
  └─ VpnService.prepare → 建立 TUN（172.16.0.2/32，MTU 1280–1360，DNS 可配）
       └─ 注册一台 MASQUE 设备（api.cloudflareclient.com，失败重试 1 次）
            └─ 可选：连接前入口测速（前 8 个候选，含 MTU 探测）
                 └─ Go 引擎启动：H3 首选 与 H2 首选并行竞速，先出首包者胜
                      └─ 引擎接管 TUN fd + 已 protect 的 UDP/TCP socket fd
                           └─ CONNECT-IP 隧道里跑全部 IPv4 流量
                                └─ 每 60 秒 204 探活，连续 3 次失败重建通道
                                     └─ 若 MASQUE 全灭，同一进程回退 WARP over WireGuard
```

关键实现细节，都是踩过坑之后才这么写的：

- **fd 所有权**：Go 侧拿到 Java 的 fd 后先 `unix.Dup`，只关副本。直接 `close` 会让 `ParcelFileDescriptor` 的 fd 被 bionic 的 fdsan 判定为双重关闭，进程被直接 abort。
- **TCP 只 protect、不预连**：Kotlin 建一个未 connect 的 `Socket` 并 protect，交给 Go 做非阻塞 `connect`；否则 H2 入口池再宽也只能用死一个 `IP:port`。
- **竞速的 cancel 生命周期**：赢家的拨号 ctx 必须活到隧道结束（否则对端会 RESET 刚建好的 CONNECT-IP 流）；输家的 ctx 立刻 cancel，并在 2 秒窗口内关掉可能已建好的半成品。
- **网络指纹**：隧道起来后 `activeNetwork` 是 `tun0`，所以按网络记忆入口时必须跳过 `TRANSPORT_VPN`，否则蜂窝和 Wi-Fi 会共用同一个桶。
- **16 KB 页对齐**：三个 ABI 的 `.so` 都带 `-Wl,-z,max-page-size=16384`，否则 Android 15/16 的 16 KB 页设备会拒绝加载。

## 版本与状态

引擎与界面之间只有字符串进出，状态用 JSON 传递（`{"phase":"connected","code":2,"info":"h3 162.159.198.1:443"}`），Kotlin 侧靠 `Phase` 枚举判断，不再比对中英文文案。旧版 `phase|info` 文本仍可解析。

当前 JNI 面：`nativeRegister` / `nativeStart` / `nativeStop` / `nativeState` / `nativeLogs` / `nativeStats` / `nativeKeyPair` / `nativeWgFds` / `nativeWgStartIO` / `nativeProbe` / `nativeRotate`，以及为旧壳保留的 `nativeLastGood`。

## 安装

从 [Releases](https://github.com/looomix/lumen-app/releases) 下载对应架构的 APK：

| 文件 | 适用设备 |
| --- | --- |
| `lumen-<版本>-arm64-v8a.apk` | 绝大多数现代手机（推荐） |
| `lumen-<版本>-armeabi-v7a.apk` | 32 位老设备 |
| `lumen-<版本>-x86_64.apk` | 模拟器 / x86 平板 |
| `lumen-<版本>-universal.apk` | 不确定架构时用这个（体积大一倍） |

首次启动会先显示免责声明，同意后才能进入主界面；首次连接会弹一次系统的 VPN 授权框。MIUI / HyperOS 还需要在「设置 → 应用 → Lumen → 省电策略」里选「无限制」，否则后台会被杀掉。

## 从源码编译

需要 JDK 17、Android SDK 35、NDK 27、Go 1.24+（`go.mod` 当前要求 1.26）。

```bash
# 1) Go 引擎（以 arm64 为例，其余 ABI 换 CC 与输出目录）
cd engine
GOOS=android CGO_ENABLED=1 GOARCH=arm64 \
CC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang \
CGO_LDFLAGS='-Wl,-z,max-page-size=16384' \
go build -buildmode=c-shared -trimpath -ldflags '-s -w' -o out/arm64-v8a/liblumenengine.so .

# 2) App
cd ..
cp out/arm64-v8a/liblumenengine.so ../lumen-android-main/app/src/main/jniLibs/arm64-v8a/
./gradlew :app:assembleRelease
```

引擎源码在 [looomix/lumen-engine](https://github.com/looomix/lumen-engine)，App 仓库只保存 `.so` 与 JNI 声明；CI 会用 `LUMEN_ENGINE_TAG` 从引擎 release 下载预编译产物。

### 签名

Release 构建的口令优先从环境变量读，其次才读仓库外的 `keystore.properties`（已在 `.gitignore` 中）：

```bash
export LUMEN_STORE_FILE=../signing/lumen-release.jks
export LUMEN_STORE_PASS=…
export LUMEN_KEY_ALIAS=lumen
export LUMEN_KEY_PASS=…
```

等价于：

```properties
storeFile=../signing/lumen-release.jks
storePassword=…
keyAlias=lumen
keyPassword=…
```

两者都没有、或 keystore 文件不存在时，`assembleRelease` 仍会成功，只是产出未签名包——方便 clone 下来验证代码，而不是卡在构建失败上。

签名证书 SHA-256：`E9:CF:AB:65:43:9E:8F:4D:DC:53:35:A2:0A:EC:16:41:9A:C5:93:27:CA:5D:24:96:60:A1:89:DC:2F:02:F8:36`。**同一份 keystore 才能覆盖安装**，丢失后只能卸载重装。

## 代码结构

```
app/src/main/java/com/lumen/network/
├── LumenApp.kt                  Application（不预热引擎，按需加载）
├── MainActivity.kt              三个 tab 的容器、VPN 授权回调、免责声明闸门
├── core/
│   ├── GoEngine.kt              JNI 门面 + Phase 枚举 + 加载状态
│   ├── MasqueTransport.kt       MASQUE 档案解析、受保护的 UDP/TCP socket
│   ├── LumenVpnService.kt       连接调度、网络切换重建、通知、日志泵
│   ├── WarpClient.kt            WARP 设备注册
│   ├── WarpEndpoints.kt         WireGuard 候选端点池
│   ├── NetworkProbe.kt          延迟 / 丢包 / 测速 / 出口 IP / 版本查询
│   ├── LumenTileService.kt      快捷开关磁贴
│   └── BootReceiver.kt          开机自连
├── data/                        设置、通道健康、日志、字节格式化（DataStore）
└── ui/                          Compose 界面：首页 / 工具 / 设置 + 主题
```

引擎侧（`lumen-engine`）：

```
engine/
├── endpoints.go   入口池、测速 Probe、拨号计划 buildPlan
├── session.go     会话状态机、H3/H2 竞速、串行补位、pump、Rotate
├── masque.go      CONNECT-IP 的 H3 / H2 拨号、UDP 调优、TCP fd connect
├── tun.go         dup 出来的 TUN、非阻塞读写
├── wg.go          wireguard-go 集成与 protectBind
├── profile.go     注册与密钥
└── state.go       阶段 / 日志 / 状态 JSON
third_party/quic-go/   vendored quic-go v0.60.0（含 BBR 补丁）
```

R8 只保留三类东西：JNI 类（`GoEngine`）、Manifest 按类名实例化的组件（Application / Activity / Service / TileService / Receiver）、按字段名解析 JSON 的数据类。删掉任何一条，release 包都会「装得上、一连就崩」。

## 隐私边界

- 不收集分析数据，不接第三方 SDK，不上报崩溃。
- 日志只存在内存里（最多 300 条），断开或杀进程即消失；写日志前会把 `token=` / `password=` 之类的值替换成 `••••`。导出的日志同样脱敏。
- 隧道内 DNS 默认是 Cloudflare `1.1.1.1` / `1.0.0.1`（也可选 Google / 阿里），查询在隧道里由 WARP 出口转发；本机不做任何域名解析记录。
- `allowBackup=false`、`usesCleartextTraffic=false`。版本检查只读 GitHub Releases 的 tag（8 KB），不带设备信息。
- **IPv6 不会绕过隧道**：WARP 分配了 IPv6 地址时，TUN 会同时配置该 v6 地址并添加 `::/0` 路由；只有 IPv4 出口时也会添加 `::/0` 黑洞路由，避免应用把 v6 流量直接交给物理网络（这正是 1.5.1 之前首页读到 `240e:…` 真实地址的原因）。
- **首页的「出口 / 延迟 / 速度」来自本应用自己的探测请求**：默认全流量与 `include` 模式下这些请求经隧道发出，显示的是 WARP 出口；刚启动、尚未连上时的第一次探测是直连结果，连接成功后会自动重测并覆盖。`exclude` 模式下本应用被系统排除在隧道外，这三项反映物理网络。
- 但请注意：**在默认（全流量）与 `include` 模式下，被代理的流量都经过 Cloudflare**；`exclude` 模式下未被选中的应用、以及本应用自己的流量走物理网络。Cloudflare 能看到被代理流量的源 IP、目标 IP 与流量元数据，并按其隐私政策处理。Lumen 无法改变这一点。

## 已知限制

- **出口地区不可选。** Cloudflare 会就近分配机房，中文环境下 `google.com` 可能跳到 `google.cn`（用 `google.com/ncr` 可固定国际版）。这是 Google 的地区策略，不是隧道问题。
- **入口可达性随网络变化。** 企业 Wi-Fi / 校园网可能同时封 UDP 443、TCP 443 到境外，这时三条通道都无能为力；入口池只能提高成功率，不能保证 100%。
- **DoH 未实现。** DNS 选项只是换递归服务器，查询仍在隧道内以明文 UDP 发出。
- **WireGuard 通道在国内蜂窝网络基本不可用**，保留它是为了 Wi-Fi 与境外网络环境。
- **分应用 `exclude` 模式下，本应用始终直连。** 因为系统不允许同一套规则里既 include 自己又 exclude 其他应用；控制面（注册、换入口）需要一条不被隧道拖死的通道。代价是该模式下首页的「出口 IP」与 204 探活反映的是物理网络，不是 WARP 出口；`include` 模式则会把本应用一起纳入隧道，探活与出口 IP 正常。

## 免责声明

完整条款见 [**DISCLAIMER.md**](DISCLAIMER.md)（版本 1.0，2026 年 12 月 9 日生效，附英文参考译本）。以下是摘要，**与完整条款不一致时以 `DISCLAIMER.md` 为准**：

1. **性质与定位。** 本软件是开源的 Cloudflare WARP 客户端，只做「把本机流量转发到 Cloudflare 官方 WARP 入口」一件事。它不是 VPN 服务、不是代理服务，不卖节点与订阅，不运营任何网络接入业务；与 Cloudflare, Inc.、WireGuard 项目、Google LLC 均无隶属、合作或背书关系。
2. **合法使用自负。** 是否可用、在何处可用，由你自行判断并承担全部后果：部分国家和地区对跨境网络接入、国际联网信道实行许可、备案或限制管理，未经许可使用可能违法；你还应遵守运营商与所在组织的网络政策、以及 Cloudflare 的服务条款。**严禁任何违法用途**，相关的行政、民事与刑事责任由你自行承担。
3. **无担保。** 软件按「现状」提供，不保证可连接、速度、延迟、稳定性、出口地区归属、任何站点可访问，**也不提供匿名性或抗追踪能力**。
4. **责任限制。** 在适用法律允许的最大范围内，作者不承担任何直接、间接、附带、特殊或后果性损失；你因违法或不当使用引发的索赔、处罚与纠纷由你自行承担，并应赔偿作者因此受到的损失。法律强制不得排除的责任（如人身损害、故意或重大过失）不受此限。
5. **只从官方渠道获取。** 仅认本仓库 [Releases](https://github.com/looomix/lumen-app/releases)，并请核对与上文「签名」一节一致的证书 SHA-256 指纹。第三方二次打包、加壳或改名的版本与本项目无关。
6. **同意方式。** 下载、安装、点击「我已阅读并同意」、连接隧道，或以任何方式复制、修改、分发本软件，任一行为即视为你已完整阅读并接受全部条款；如不同意，请立即停止使用并删除全部副本。

> 本文件与 `LICENSE` 共同构成你与作者之间的完整协议。条款更新后继续使用视为接受；作者可随时停止维护、停止分发或下架本项目，且不因此承担责任。安全漏洞请走 Security Advisories，请勿在公开 issue 中粘贴凭据或含个人信息的日志。

## 更新日志

### 1.5.1
- 全量代码审查：删除 `com.wireguard.android:tunnel` 依赖（WireGuard 已在 `liblumenengine.so` 内，依赖里再带一份 `libwg-go.so` 等于把「双 Go 运行时 signal 11」的雷埋回去），APK 同步瘦身。
- 修复入口测速的预算分配：原来三档 MTU 共用同一个 700ms ctx，第一档超时后 1350/1280 会被已到期的 ctx 直接判死；现在按 50/30/20 分配，H2 只做一次 TLS 握手。
- 修复 `networkKey()` 在隧道建立后把 `tun0` 当网络指纹的问题：显式跳过 `TRANSPORT_VPN`，Wi-Fi 优先于蜂窝。
- 修复 `tunDevice.close()` 的无锁布尔标志（并发 close 可能重复关 fd），改为 `sync.Once`。
- 清理死代码：`attempt.host`、`masqueTunnel.peer/viaH2`、`retryableH3`、`triesPerEP`、`WarpProfile.toWgQuick`、`WarpEndpoint.toWgQuickString`、`NetworkProbe.tunnelTlsProbe`、`MainViewModel.probeNow`、`ConnState.DISCONNECTING`、`settingsCache`。
- 首次启动增加免责声明闸门（不同意则退出），首页底部常驻免责声明卡片。
- 修复首页延迟/出口长期停在直连结果的问题：探测连接禁用 HTTP keep-alive 与缓存（连接池会复用 VPN 建立前的直连 socket），并在连上后取消连接前的出口查询任务，重新测延迟与出口。
- 延迟改为 3 个目标并行、取最快一次真实 RTT；原来串行 `any{}` 会把前面失败目标的 3 秒超时算进延迟。测速与出口的 0ms / 0.0M 假值随之消失。
- README 全面对齐现状：入口池 / 测速 / MTU / BBR / 分应用 / DNS / IPv6 行为，并补上完整免责声明。
- 三个 ABI 加 `-Wl,-z,max-page-size=16384` 重新编译，兼容 Android 15/16 的 16 KB 页设备。

### 1.5.0
- 入口池：H3 七端口 × 四 IP、H2 六端口 × 四 IP，v6 按设备能力加入；按 override → 上次成功 → 实测延迟 → 默认池排序，失败两次的入口推队尾。
- 连接前测速（前 8 个候选、700ms/个、总预算 3s），结果按网络指纹缓存 10 分钟。
- QUIC 传输调优：4 MB UDP 缓冲、2/8 MB 流窗口、8/16 MB 连接窗口、KeepAlive 15s。
- SNI 轮换、MTU 自动探测（1280–1360）、一键换入口。
- vendored quic-go + 自写 BBRv1（`Config.CongestionControl`）。
- 分应用代理（仅选中 / 排除）与 DNS 服务器选择。
- 修复 CI：`jni.go` 加 `//go:build android`、JNI 垫片内联、`gradlew` 可执行位、签名材料缺失时不再卡 `validateSigningRelease`。

### 1.4.7
- 三种隧道统一进同一份 Go 引擎，选 WireGuard 不再闪退；「自动」成为真正的三级回退。
- WireGuard 握手 socket 交给 `VpnService.protect()`，修掉握手包被自己 TUN 吞回去的回环。

### 1.4.6
- 设置页新增「连接协议」下拉：自动 / H3 / H2 / WireGuard，已连接时切换自动重连。
- 修掉两套 Go 运行时同进程导致的 signal 11；回退 WireGuard 改为同引擎内切换。

### 1.4.5
- H3 与 H2 并行竞速；按网络指纹记忆上次成功入口；监听默认网络变化立即重建，换网不计失败。
- 通知栏实时速率、息屏降频、日志导出、新版本提示。

### 1.4.4
- 接入 Go MASQUE 引擎，H3 / H2 双协议 + WireGuard 兜底；新增 release 签名与 R8。
- 修复 TUN 未释放导致流量黑洞、复用失效 TUN 导致重连死循环等问题。

## 许可

MIT（著作权许可，**不限制商业使用**）。作者以个人身份维护本项目，不以本项目提供任何商业服务、收费接入或订阅；使用时请遵守所在地法律法规与网络服务条款，完整条款见 [DISCLAIMER.md](DISCLAIMER.md)。