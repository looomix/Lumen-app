<p align="center">
  <img src="assets/banner.png" alt="Lumen — 流光网络" width="100%">
</p>

<h1 align="center">Lumen · 流光网络</h1>

<p align="center">
  <b>一个从零设计的 Android 隐私网络客户端</b><br>
  系统级 VPN · 加密 DNS · 场景配置 · 路由规则 · 网络质量诊断
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%208.0%2B-6C8CFF">
  <img alt="Stack" src="https://img.shields.io/badge/stack-Kotlin%20%7C%20Compose-8B5CF6">
  <img alt="License" src="https://img.shields.io/badge/license-MIT-22D3EE">
</p>

---

## 设计思路

Lumen 把「出口 / 传输 / 分流 / DNS / 规则 / 场景」抽象成六层模型，统一为一套可持久化的配置，并配套完整的界面与纯 Kotlin 实现的隐私网络核心。整个应用不依赖任何 native 黑盒，源码可审计、可直接编译。

---

## 功能

### 网络核心
- **系统级 VpnService + TCP 转发**：建立 TUN 接口，DNS 查询与全部 TCP 连接都进入隧道；纯 Kotlin 实现 TCP 状态机与校验和，不依赖 native 库，支持 MTU、分应用白名单 / 黑名单。
- **真实流量统计**：上行/下行字节、数据包数、活跃连接数来自转发器计数器，首页与工具页实时显示。
- **加密 DNS**：DNS over HTTPS（可自定义端点）、DNS over TLS、AdGuard 加密 DNS，带本地缓存与失败回退；隧道运行中切换模式立即生效。
- **广告与追踪拦截**：内置常见广告域名列表，叠加用户自定义 `REJECT` 规则，本地直接返回 NXDOMAIN。
- **本地 SOCKS5 代理 → 用户自己的上游**：支持 `socks5://user:pass@host:port`、独立账号密码、RFC 1929 认证；本地应用接入 `127.0.0.1:1080` 即被链式转发到你的上游。长连接不会被超时掐断。
- **本地 HTTP 代理**：在 `127.0.0.1:8080` 提供 CONNECT 隧道与普通 HTTP 转发，与 SOCKS5 共用路由规则和上游链路。
- **DNS 也走上游**：开启后 DoH / DoT 的 TLS 连接在 SOCKS5 链路上建立，避免填了上游却仍然本机解析。
- **真实流量统计**：首页与诊断页显示 DNS 包数、代理连接数、上下行字节数，全部来自实际转发的数据。

### 出口与规则
- **节点**：可以添加自己的 SOCKS5 出口，测速后一键设为上游；公共节点列表仅用于延迟探测，不会假装能当出口。
- **路由规则**：`DIRECT / REJECT / PROXY` 对 DNS 与本地代理同时生效，支持域名通配与 CIDR。
- **场景**：应用后 DNS 模式、广告拦截与规则立即生效，本地代理按新配置重启，隧道不必断开。

### 体验
- **动态连接球**：多层脉冲圆环 + 渐变核心，连接状态一眼可见。
- **网络自检**：工具 → 诊断一键逐项检测基础网络、系统 DNS、加密 DNS、广告拦截、节点连通性、上游 SOCKS5、本地 SOCKS5、本地 HTTP 代理与 VPN 隧道，每项给出"能/不能"的明确结论。
- **场景 Profiles**：极速、均衡、隐私、自定义四套预设，支持新建、复制、删除与一键应用。
- **节点目录**：拉取 VPN Gate 公共节点列表，按国家筛选、搜索，点击即做 TCP 握手测速；网络不可用时自动回落内置节点。
- **网络质量**：延迟、抖动、丢包、吞吐与 60 秒趋势曲线；多目标探测，单一站点不可达也不会误报 100% 丢包。
- **快捷磁贴 / 开机恢复 / 分应用控制 / 明暗主题**。

### 隐私
- 无统计、无遥测、无自动上传。
- 日志本地脱敏（自动遮蔽 token / secret / password 字段），最多保留 300 条。
- 所有配置保存在应用私有目录，不使用外部存储。

<p align="center">
  <img src="assets/preview-home.png" alt="Lumen 首页预览" width="360">
</p>

---

## 目录结构

```
lumen-android/
├── app/src/main/java/com/lumen/network/
│   ├── MainActivity.kt              # 单 Activity + Compose 导航
│   ├── LumenApp.kt
│   ├── core/
│   │   ├── LumenVpnService.kt       # VpnService / TUN / 前台服务 / 通知
│   │   ├── DnsProxy.kt              # IPv4+UDP DNS 截获、DoH/DoT、广告拦截
│   │   ├── Socks5Proxy.kt           # 本地 SOCKS5 与上游链式转发
│   │   ├── NetworkProbe.kt          # 延迟 / 丢包 / 吞吐 / 出口 IP
│   │   ├── LumenTileService.kt      # 快捷设置磁贴
│   │   └── BootReceiver.kt          # 开机自动恢复
│   ├── data/
│   │   ├── Models.kt                # 六层配置模型
│   │   ├── SettingsStore.kt         # DataStore 持久化
│   │   ├── ProfileRepository.kt     # 场景 JSON 存储
│   │   ├── NodeRepository.kt        # VPN Gate 目录 / 缓存 / 测速
│   │   └── LogRepository.kt         # 脱敏日志
│   └── ui/
│       ├── MainViewModel.kt
│       ├── theme/Theme.kt           # 深空极光配色
│       ├── components/Components.kt # 玻璃卡片 / 连接球 / 曲线
│       └── screens/                 # 首页 / 节点 / 场景 / 工具 / 设置 / 分应用
├── tools/generate_assets.py         # LOGO、横幅与预览图生成器
└── assets/                          # 品牌视觉资源
```

---

## 联网能力自检

工具 → 诊断 → **开始自检**，会把每个功能真实跑一遍，并给出结果：

| 自检项 | 检测内容 | 怎么算通过 |
|---|---|---|
| 基础网络 | 访问公网并读取出口 IP | 返回有效 IP |
| 系统 DNS | 向物理网络 DNS 直接发 UDP 查询 | 返回地址 |
| 加密 DNS | 向配置的 DoH 端点发送真实 DNS 查询 | 返回 NOERROR 且有应答；主地址不可达时改用备用 DoH 并标注 |
| 广告拦截 | 检查内置列表与自定义 REJECT 规则 | 已开启并生效 |
| 节点连通性 | 对首个节点做 TCP 握手 | 3 秒内建立连接 |
| 上游 SOCKS5 | 经你的上游访问 ipify | HTTP 200 |
| 本地 SOCKS5 | 经 `127.0.0.1:1080` 完成 CONNECT 并发起真实 HTTP 请求 | 返回 `HTTP/1.1 200` |
| 本地 HTTP 代理 | 经 `127.0.0.1:8080` 发起 CONNECT | 返回 `200 Connection Established` |
| VPN 隧道 | 读取隧道状态、DNS 包数与代理流量 | 已连接且计数随请求增长 |

只有自检通过的项目，才代表该功能在当前网络下真的能联网。

---

## 下载

v1.0.7 提供四个包（debug 签名，Android 8.0+）：

| 架构 | 文件 | SHA-256 |
|---|---|---|
| arm64-v8a（主流 64 位） | [lumen-v1.0.7-arm64-v8a-debug.apk](release/lumen-v1.0.7-arm64-v8a-debug.apk) | `4a70cc56a4096d327e43a06725dcfbabb24de0c2ab01ff87a98e9240be0f6c3f` |
| armeabi-v7a（旧 32 位） | [lumen-v1.0.7-armeabi-v7a-debug.apk](release/lumen-v1.0.7-armeabi-v7a-debug.apk) | `54eac00b25e1c3cd4b65b7f3c8ee1f7dca3dc7fe072e703bbdfcc671a8ec0d63` |
| x86_64（模拟器 / x86） | [lumen-v1.0.7-x86_64-debug.apk](release/lumen-v1.0.7-x86_64-debug.apk) | `ba5a3de33cc5cfd719df41295a41f8d58d2680b982b65f3e78ff050a8386fcb0` |
| universal（通用） | [lumen-v1.0.7-universal-debug.apk](release/lumen-v1.0.7-universal-debug.apk) | `a4b20e0055d57e4cc1264a6755bbbbed882efa77d2c88247534de3d1535626bf` |

v1.0.7 真机（Redmi / Android 17）实测结果：

- **内置 Cloudflare WARP，装上就能出去**：应用内注册免费 WARP 账号（匿名），用官方 wireguard-go 建立全流量隧道。**不需要自己的服务器，不需要填任何地址。**
- **谷歌 / YouTube 实测通过**：`google.com/generate_204` → `204`（0.8–1.4 s）；`youtube.com` → `200`（3.8–5.4 s）；浏览器真实渲染出 YouTube 页面。
- **出口确实变了**：自检「基础网络」读到出口 IP `104.28.192.14`（Cloudflare 段），隧道字节 ↑191 KB ↓1.1 MB。
- **断开即恢复**：关闭后 `tun0` 消失、`VPN CONNECTED` 归零，Google 重新超时、百度正常，说明确实是 WARP 在承载流量。
- **两种出口方式**：设置 →「出口方式」可在 **WARP 全流量** 与 **本地隧道**（加密 DNS + 自己的上游 SOCKS5）之间切换。

旧版本仍在 `release/` 目录。

旧版本仍在 `release/` 目录。

安装前请核对校验值。应用不会请求无障碍权限，也不需要 root。

---

## 构建

需要 JDK 17、Android SDK Platform 35、Build Tools 35.0.0、Gradle 8.9。

```bash
git clone <your-repo-url>
cd lumen-android
./gradlew :app:assembleDebug
# 产物位于 app/build/outputs/apk/debug/：
#   app-arm64-v8a-debug.apk    64 位 ARM（主流机型）
#   app-armeabi-v7a-debug.apk  32 位 ARM（旧机型）
#   app-x86_64-debug.apk       模拟器 / x86 设备
#   app-universal-debug.apk    全架构通用包
```

也可以直接用 Android Studio 打开项目运行。国内网络已在 `settings.gradle.kts` 中配置阿里云镜像。

重新生成品牌资源：

```bash
pip install Pillow
python tools/generate_assets.py
```

---

## 当前版本的能力边界（诚实说明）

v1.0.7 起提供两条真实出口：

1. **Cloudflare WARP（默认，免配置）**：应用内匿名注册 → 生成 WireGuard 配置 → 由官方 `wireguard-go` 建立全流量隧道。所有应用的流量都经 WARP 出去，因此可以直接访问 Google / YouTube。免费 WARP 的出口 IP 属于 Cloudflare 段，速度取决于 Cloudflare 到你所在网络的链路质量。
2. **本地隧道 + 自建上游**：关闭全流量时可只用加密 DNS（DoH / DoT / AdGuard）；也可以填入自己的 SOCKS5，让 TCP 流量走自己的出口。

技术细节：TCP 转发是纯 Kotlin 实现的 IPv4 TCP 状态机（校验和、序号、窗口、MSS），本地模式接管 TUN 后经 socket 送出；WARP 模式直接由 wireguard-go 处理，无需自建 IP 栈。

已知限制，不粉饰：

- **UDP 在本地隧道模式下不转发**（除 DNS 外回 ICMP 端口不可达），会迫使 QUIC 回落 TCP。WARP 模式下 UDP 由 wireguard-go 原生承载，不受此限。
- **隧道内 ICMP ping 不通**（本地模式）。WARP 模式下 ping 会经隧道发出。
- **WARP 是否可用取决于你所在网络**：本机实测 `engage.cloudflareclient.com` 解析为 `162.159.192.1` 且可 ping 通、注册接口可达，因此可用。若某些网络封禁 WARP 端点，请在设置里切回本地隧道并使用自己的上游。
- **免费 WARP 不保证速度与稳定性**，Cloudflare 会限速或轮换出口；需要更快可填入自己的上游。
- `WARP / MASQUE / WireGuard / OpenVPN` 四个"出口标签"里，真正驱动数据面的只有 **WARP** 与 **SOCKS5 上游**；MASQUE、OpenVPN 仍只是标签。

Android 系统级「断网保护」请同时在系统设置中开启 **Always-on VPN** 与 **Block connections without VPN**，应用本身无法在系统进程退出后继续拦截流量。

---

## 合规与使用

本项目仅用于个人网络隐私实验与学习，请在使用前确认所在地区的法律法规及网络服务条款。项目不提供任何账号、订阅或出口服务，也不宣称能够绕过任何网络管理措施。

Cloudflare、WARP 是 Cloudflare, Inc. 的商标；本项目与其无关联。

---

## License

MIT © Lumen contributors
