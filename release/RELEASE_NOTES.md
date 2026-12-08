# Lumen 版本说明

## v1.4.0（WARP 单数据面 · 砍掉所有无效开关）

只走 WARP 之后，很多功能失去了物理落点。这一版把它们全部删除，并给留下的功能选定唯一正确值，
不再用「调了没变化」的开关制造错觉。

删除：
- 路由规则整套：`RouteResolver`、`RouteRule`、`RouteMode`（全局 / 智能分流 / 自定义）、路由规则页与增删改。
- 加密 DNS 整套：`DnsMode`（系统 / DoH / DoT / AdGuard）、`doHUrl`/`dotHost`、`DnsProxy`、DNS 自检项。
- 广告拦截：`adsEnabled` 与 REJECT 规则（WARP 接管数据面后域名拦截没有执行点）。
- 上游 SOCKS5：`UpstreamConfig`、`upstream*` 五个设置、上游连通性测试。
- 本地代理：`Socks5Proxy`、`HttpProxy`、`Socks5Client`、本地 SOCKS5 / HTTP 端口与开关。
- 本地隧道模式：`TcpTunnel`、`TunnelMode.LOCAL`、整套 TUN 转发与 DNS 截获循环。
- 分应用控制：`AppRuleMode`、`selectedApps`、`AppPickerScreen`（WARP 的 TUN 由 wireguard-go 建立，规则传不进去）。
- 通道管理：`ChannelPlanner`、通道启用/删除/测速、`ChannelKind` 里除 WARP_WG 外的全部类型。
- `NetworkProbe` 里随之失效的 dohTest / socksProxyTest / httpProxyTest / tcpProbe 等探针。

锁死（不再暴露为选项）：
- 路由范围：全流量。
- DNS：由 WARP 托管（1.1.1.1 / 1.0.0.1，随 wg 配置下发）。
- MTU：1280。
- 端点：注册端点 + 候选池自动选路，按首包延迟择优。
- 应用范围：全部应用。

界面：首页 / 工具 / 设置 三页。工具页只剩「诊断 + 日志」，设置页只剩「外观 + 开机自连 + WARP 账号 + 关于」。

---
## v1.3.0（精简版 · 只留 WARP）

这一版按「少而可靠」重做：订阅节点的自定义协议栈在真实网络下无法稳定承载流量，
与其留一个点得开、连不上的功能，不如彻底删掉，只保留真的能跑通的 WARP 通道。

删除：
- 「订阅」页与整套订阅能力：`SubscriptionsScreen`、`SubscriptionService`、`SubscriptionParser`、
  `SubscriptionStore`、订阅相关的 ViewModel 状态（导入 / 刷新 / 优选 IP / 全部更新）。
- 「通道」页与节点管理：`ChannelsScreen`、手动 SOCKS5 出口、通道启用/删除/测速。
- 内置节点引擎：`NodeProxy`、`Transport`（VLESS / Trojan 自研客户端）。它能把 TLS 与
  WebSocket 握手打通，但在 CF Worker 链路上无法稳定拿到数据，继续留着就是长期故障源。
- 磁盘上已导入的订阅节点在启动时自动丢弃，只保留内置通道。

保留并保持可用：
- 首页一键连接：WARP over WireGuard，端点阶梯自动选路 + 首包验证；
- 工具箱：路由规则、加密 DNS、广告拦截、诊断自检、日志；
- 设置：MTU、DNS 模式、分应用控制等。

界面：底部导航由 5 项收敛为 3 项（首页 / 工具 / 设置），首页「当前通道」只展示内置 WARP。

---
## v1.1.1（清理 · 去重 · 修缺陷）

这一版不加功能，专做三件事：删掉没有实现的功能、合并重复代码、修掉会真正影响体验的缺陷。

删除（都是「能点但没有任何行为」的）：
- 「场景」整块：`ProfilesScreen`、`ProfileRepository`、`Profile` 模型、`applyProfile/saveProfile/duplicateProfile`。
  它在 M1 就已经不再挂载，只是代码还在。
- 「节点」页：`NodesScreen`、`NodeRepository`、`VpnNode` 模型、`refreshNodes/measureNode/useNode/addCustomNode`。
  自定义出口改由「通道」页统一管理。
- **出口类型 / 传输协议**两个设置：`ExitType`、`Transport` 枚举 + 两个 Segmented 控件。
  它们在本地隧道模式下也只是一句「策略标签」，从没进过数据面——继续留着就是骗人。
- 未使用的设置项：`language`、`exitHost`、`exitPort`、`killSwitchHint`、`lanBypass`、`activeProfileId`。
- 无用 import 若干。

修复：
- **日志脱敏把后半行吃掉了**：`password=xxx 后面的说明` 被截成 `password=••••`，现在只替换凭据本体。
- **删除订阅留下孤儿节点**：删订阅时连带删它的通道；停用订阅时连带停用它的节点。
- **订阅刷新重置用户开关**：同一节点刷新后保留用户改过的启用状态与延迟/健康数据。
- **优选地址解析失败会清空订阅**：现在解析不到节点就保留原配置并报错。
- **内核连接在 WARP 已连接时切模式**：先拆旧隧道再起新隧道，避免路由错乱。
- **测「需内核」节点会写入假延迟**：现在只报「端口可达 xx ms，要出网仍需内核」，不写延迟。
- 「全部更新」原本是死代码，现在接到订阅页标题右侧。

## v1.1.0（M1–M3 · 通道抽象 / 订阅一键导入 / 引擎分层）

新增：
- **通道模型（M1）**：内置 WARP、订阅节点、手动 SOCKS5 统一成 `Channel`，
  一键连接按分数排序取用；连接成功回写延迟与健康状态，连续失败 3 次自动降权。
- **连接编排**：`ChannelPlanner` 先筛出真正能承载流量的通道，不能的写清原因（「需代理内核」）进日志，不再静默跳过。
- **运行中自愈**：连上之后每 60 秒探活一次，连续 2 次失败重新选端点，单个连接周期最多自动切换 2 次。
- **订阅一键导入（M2）**：粘贴链接即可，自动识别 Clash / sing-box / base64 节点列表 / WireGuard 配置；
  支持 ETag/Last-Modified 增量更新，原文缓存可离线重解析。
- **优选地址**：订阅里 CF Worker 域名直连不通时，填一个优选 IP 只替换连接地址，SNI 保持原域名。
- **丢弃报告**：导入时被跳过的条目逐条说明原因，不再「导入 30 个只剩 24 个但不知道为什么」。
- **引擎分层（M3 架构）**：`TunnelEngine` 接口 + `CoreManager` 运行时探测 + `MihomoConfig` 配置渲染器，
  内核以可选 AAR 形式接入，未接入时应用行为与 1.0.8 完全一致。

界面：
- 底部导航调整为 首页 / 通道 / 订阅 / 工具 / 设置，首页「当前场景」改为「当前通道」。

已知限制：
- VLESS / VMess / Trojan / Shadowsocks / Hysteria2 节点可导入、可管理，但需要接入代理内核才能承载流量，
  列表里明确标「需内核」；内核接入方式见 `docs/M3-换核指南.md`。

## v1.0.8（M0 · 诚实化 + 端点阶梯）

这一版不加功能，只把「看起来能用但其实没生效」的东西改成真话，并让 WARP 自己选入口。

新增：
- **WARP 端点阶梯**（`WarpEndpoints` + `WarpConnector`）：不再写死 `engage.cloudflareclient.com:2408`，
  改为「上次成功的 → 注册返回的 → 内置网段 × 端口」依次试连，最多 5 个，端口覆盖 2408 / 500 / 1701 / 4500 / 443。
- **数据面验证**：每个端点都要真发一次 `generate_204` 并拿到 204/200 才算通，只看接口 UP 不算。
- **首包超时换路**：单个端点 3.6s 内无首包就换下一个，首页实时显示「正在尝试通道 2/5 · 162.159.192.9:500」。
- **端点记忆**：连通后把 `host:port` 写入设置，下次同网络优先直连，正常 1 次即可命中。
- **连接中可取消**：探测途中点断开，协程立刻退出，隧道不会在断开后又被拉起来。

修正（诚实化）：
- WARP 模式下原本可点的「出口类型 / 传输协议 / DNS 泄漏防护 / 分流规则 / 分应用」全部改为明示「不参与数据面」，
  不再假装可调（这些开关只在「本地隧道」模式下有效）。
- 删除内置的伪节点（`WARP · 东京入口`、`MASQUE · 自动入口` 等）：它们用 TCP 握手测速得到的数字没有意义。
- 公共节点列表标注为「仅参考，不能作为出口」，点击测速会明确拒绝而不是给出假延迟。
- 自检里的「节点连通性」只对自定义 SOCKS5 生效，未配置时标记为跳过而不是失败。

已知限制（M0 未解决，属于 M1/M3）：
- WARP 模式仍然由 wireguard-go 自己建 TUN，所以分应用/规则/DNS 策略在该模式下确实无法生效——只能如实告知。
- 仍然只有 WARP (WireGuard) 一条协议；MASQUE / OpenVPN 仍是标签。
- 尚无订阅导入。


## v1.0.7（当前版本，WARP 内置出口）

这一版解决了最根本的问题：**装上就能访问 Google / YouTube，不需要自备服务器。**

新增：
- **内置 Cloudflare WARP**：应用内匿名注册（`api.cloudflareclient.com/v0a2158/reg`）→ 生成 WireGuard 配置 → 由官方 `wireguard-go`（`com.wireguard.android:tunnel`）建立全流量隧道。默认出口方式即 WARP。
- **出口方式切换**：设置 →「出口方式」可在 `WARP 全流量` 与 `本地隧道`（加密 DNS + 自己的 SOCKS5）之间选择；WARP 账号可一键「重新注册」换出口。
- **自检新增「境外站点」**：WARP 模式直接请求 `google.com/generate_204`，用 HTTP 状态码给结论。

修复：
- 断开连接未真正拆除隧道：`stopService` 前台服务有时残留，`tun0` 仍在、出口仍是 Cloudflare。改为先显式 `teardown()`（WARP 走 `setState(DOWN)`，本地模式关 TUN/转发器）再 `stopService`，并保留静态实例引用。
- WARP 注册响应兼容：手机端 `config.interface.addresses.v4` 返回字符串而非数组，导致"配置字段缺失"，已同时兼容两种形态。

真机（Redmi 24117RK2CC / Android 17 / arm64）实测：

| 项目 | 结果 |
|---|---|
| 连接速度 | 点击电源后 3 秒进入 `已连接 · WARP 全流量` |
| 出口 IP | `104.28.192.14`（Cloudflare 段，非本机 IP） |
| Google | `generate_204` → 204，0.79–1.40 s |
| YouTube | `youtube.com` → 200，3.76–5.38 s |
| 浏览器 | YouTube 移动版真实渲染（搜索栏、登录、侧边导航） |
| WARP 流量 | ↑191 KB ↓1.1 MB（wireguard-go 统计） |
| 断开 | `tun0` 消失、`VPN CONNECTED` 归零、Google 重新超时、百度正常 |
| 底栏导航 | 2 轮 12 次切换全部正确 |
| 崩溃 | logcat 无 FATAL EXCEPTION |

已知限制：免费 WARP 不保证速度；部分网络封禁 WARP 端点时可切回本地隧道；MASQUE / OpenVPN 仍只是标签。

四个包 SHA-256：

| 文件 | SHA-256 |
|---|---|
| lumen-v1.0.7-arm64-v8a-debug.apk | `4a70cc56a4096d327e43a06725dcfbabb24de0c2ab01ff87a98e9240be0f6c3f` |
| lumen-v1.0.7-armeabi-v7a-debug.apk | `54eac00b25e1c3cd4b65b7f3c8ee1f7dca3dc7fe072e703bbdfcc671a8ec0d63` |
| lumen-v1.0.7-x86_64-debug.apk | `ba5a3de33cc5cfd719df41295a41f8d58d2680b982b65f3e78ff050a8386fcb0` |
| lumen-v1.0.7-universal-debug.apk | `a4b20e0055d57e4cc1264a6755bbbbed882efa77d2c88247534de3d1535626bf` |

## v1.0.6（当前版本，全流量转发版）

这一版把"只有 DNS 进隧道"升级为真正的全流量代理，并修掉一个必崩输入。

新增：
- **纯 Kotlin TCP 转发**（`TcpTunnel`）：IPv4 TCP 状态机（SYN/SYN-ACK/ACK/FIN/RST、序号与窗口、校验和），从 TUN 接管应用连接，经上游 SOCKS5 或直连送出，回程重新封装。IPv6 下发黑洞路由，强制回落 IPv4，避免绕过代理。
- **真实流量统计**：上行/下行字节、总包数、活跃连接数，来源为转发器原子计数器。
- **网络自检新增「境外站点」**：经上游访问 `google.com/generate_204`，直接回答"能不能到 Google"。
- **全流量代理开关**（工具 → DNS）：可随时退回仅加密 DNS 的模式。

修复：
- 地址栏输入 `host:`（冒号结尾）触发 `NumberFormatException` 闪退 —— 空串 `all{isDigit()}` 为 true 导致 `toInt()` 抛异常。
- 底栏导航改为确定性 tab 状态，去掉 `restoreState` 与"已选中则不响应"的守卫；任意页面点底栏必定切换，返回键先回首页。
- 场景预设清掉 WARP / MASQUE 的误导性文案，三套模式改为如实描述（系统 DNS / DoH / AdGuard + 全流量转发）。

真机（Redmi 24117RK2CC / Android 17 / arm64）实测：

| 项目 | 结果 |
|---|---|
| 全流量代理 | 已连接 · 全流量隧道运行中 |
| 隧道下载 | `curl` 269,219 B → 下行计数 +270 KB / +237 包 |
| 隧道上传 | `curl` POST 204,800 B → 上行计数 +206 KB |
| 浏览器 | 真实打开网页并完整渲染 |
| 三套场景 | 极速 / 均衡 / 隐私 逐个切换，下载均 200，计数同步增长 |
| 底栏导航 | 3 轮共 27 次切换全部正确，含 节点 → 场景 → 首页 |
| 断开 | 回到"点击中央按钮启用隐私保护"，直连恢复 |
| 崩溃 | logcat 无 FATAL EXCEPTION |

已知限制：UDP（除 DNS）不转发，QUIC 会被 ICMP 拒绝并回落 TCP；隧道内 ICMP ping 不通；Google / YouTube 可达性取决于是否配置了可达的境外上游。

四个包 SHA-256：

| 文件 | SHA-256 |
|---|---|
| lumen-v1.0.6-arm64-v8a-debug.apk | `a66c65e1376225325d47a8c2afc31b40fb65f2b3103a72a9a97d8b2c631cbf3c` |
| lumen-v1.0.6-armeabi-v7a-debug.apk | `0e4dc2aafefbc7e5c8d74100ef68055b0a5648c55528c8a51e43efb232910fd5` |
| lumen-v1.0.6-x86_64-debug.apk | `ce58c0a11568c66cee5d926053f0d8d77ed5a12f6d4619ef3011f19b89c04901` |
| lumen-v1.0.6-universal-debug.apk | `8c0f89bded7d4f9cae43da50aacc8ba187cbd7002c5acc2b45a68a540c8c5ecf` |

## v1.0.5（当前版本，功能真实性版）

这一版的目标是：界面上出现的每个开关，都必须真的有对应行为。

补齐原本只是占位的功能：
- **本地 HTTP 代理**：新增 `HttpProxy`，支持 CONNECT 隧道与普通 HTTP 转发，与 SOCKS5 共用路由规则和上游链路。自检实测返回 `HTTP/1.1 200 Connection Established`。
- **自定义 SOCKS5 出口**：节点页新增「我的出口」，可添加 `socks5://host:port`（支持账号密码）、测速、一键设为上游、删除。公共节点明确标注"仅测速"，不再暗示能当出口。
- **真实流量统计**：`ProxyTraffic` 记录连接数与上下行字节，首页与诊断页实时显示；终检时读到 `2 连接 · ↑58 B ↓17 KB`。

修正无效或有害的开关：
- **设置即时生效**：DNS 模式、广告拦截、路由规则改为由隧道内的 StateFlow 驱动，切换后无需重连。三种 DNS 模式（DoH / 系统 / AdGuard）均实测可解析。
- **场景切换**不再重启隧道（原实现会触发 10 秒连接超时），改为热更新。
- **局域网直连**不再把 `192.168/172.16` 路由进 TUN（原实现会让局域网直接不可达）。
- **语言选择器**改为如实显示"简体中文"；**系统级断网提示**改为说明文字，不再伪装成开关。
- **系统 DNS** 重写为直接向物理网络 DNS 发 UDP 查询，不再受隧道解析器影响。
- **智能分流** 对常见国内域名走物理网络 DNS，其余仍加密解析，使"分流策略"真正生效。

其他：
- 网络自检扩展到 9 项：基础网络、系统 DNS、加密 DNS、广告拦截、节点连通性、上游 SOCKS5、本地 SOCKS5、本地 HTTP 代理、VPN 隧道。
- 设置页新增「清除上游」，一键停用并清空上游配置。
- 真机终检：7 项通过、2 项按未启用标注，隧道项显示真实流量；logcat 无 FATAL EXCEPTION / ANR。

四个架构包 SHA-256：

| 文件 | SHA-256 |
|---|---|
| lumen-v1.0.5-arm64-v8a-debug.apk | `41bb6a029aec857adf4bd3cb7edbc32301388ff8cc4d481301634b3f381d6f59` |
| lumen-v1.0.5-armeabi-v7a-debug.apk | `c2646d0b2b89eed29c607618547ebfc00f06ce08cdc2ce40ccafbe838b6c60ea` |
| lumen-v1.0.5-x86_64-debug.apk | `bafca5c67f7ff96fefb54b3c24fc340f823775150c36f4d33d41e84720e23df5` |
| lumen-v1.0.5-universal-debug.apk | `c7c011bb9ac342cbadc1c0030d95de0db4f92923f9d9facaa728f9bd9b2d5bb8` |

## v1.0.4（连通性修复版）

真机（Redmi 24117RK2CC / Android 17 / arm64）实测修复并验证：

- **电源按钮"点击无反应"**：Android 14+ 要求前台服务声明并传入 `foregroundServiceType`。此前 `startForeground()` 抛 `MissingForegroundServiceTypeException`，服务启动 13ms 后自我销毁，`onDestroy` 又把状态重置为 IDLE，界面毫无提示。现已声明 `specialUse` 并通过 `ServiceCompat.startForeground` 传入类型；失败原因会直接显示在首页与日志里。
- **隧道内 DNS 不可用**：应用自身流量也被圈进 VPN，DoH 请求发往自己的 TUN，造成解析自环（`UnknownHostException`）。现已将本应用排除在隧道之外，并把备用 DoH 与系统解析串成回退链；默认 DoH 改为国内可达的 `dns.alidns.com`。
- **底部导航回不到首页**：标签贴近屏幕最底部，落在系统手势区内。导航栏整体上移至手势区之上；分应用子页也保留底部导航，任何页面都能一键回首页。
- **网络质量误报 100% 丢包**：原来对 Cloudflare 发 HEAD 请求，单点不可达即判全丢。改为多目标 GET 探测，并支持出口 IP 多源回退。
- **新增「网络自检」**：工具 → 诊断可逐项验证基础网络、系统 DNS、加密 DNS、节点连通性、上游 SOCKS5、本地代理、VPN 隧道，每项给出明确结论。

真机实测结果：点击电源后显示"已连接 · 加密 DNS 隧道运行中"，DNS 计数 0 → 17 增长；`ping www.baidu.com` 与 `ping www.qq.com` 均可解析并连通；断开后回到 IDLE；导航连续切换 15 次均正确回到首页；全程 logcat 无 FATAL EXCEPTION / ANR。

四个架构包 SHA-256：

| 文件 | SHA-256 |
|---|---|
| lumen-v1.0.4-arm64-v8a-debug.apk | `571a92d29058429820056d4792897056e34a90d6e4b74dbae6183ec274267370` |
| lumen-v1.0.4-armeabi-v7a-debug.apk | `cab3f0cb961719569d1b720f7aa3feec4687e7ea370f72e4118cc92d5229bbef` |
| lumen-v1.0.4-x86_64-debug.apk | `b3cf9937b2ced3316e10e2f19a4152f0f2e370b452919d3b06a315cfc10e6d43` |
| lumen-v1.0.4-universal-debug.apk | `30fed83fb9189921fecf56e123d10dc16287d93947b1d96f1a81e264c17da757` |

## v1.0.3

已在真机（Redmi 24117RK2CC / Android 17 / arm64）完成逐页人工巡检，覆盖首页、节点、场景、工具（路由/DNS/诊断/日志四个子标签）、设置、分应用六个页面及深浅两套主题。全程 logcat 无 FATAL EXCEPTION / ANR。

修复：
- 工具箱路由页规则文字不可见：规则条目中的 `SwitchRow` 使用 `fillMaxWidth()` 把 `weight(1f)` 文字列挤压为 0 宽，改为独立 `Switch`。
- 选项组文字重叠/截断：多项或长标签（出口、传输、DNS 解析模式）改为可横向滚动的选项条，标签单行完整显示。
- 确认深色/浅色主题下均无背景割裂白块，连接球、卡片、底部导航在两套主题下均协调可读。

确认可用：
- 点击电源按钮不再闪退；VPN 授权对话框能正常弹出；应用全程保持前台。
- 分应用选择在授予「读取应用列表」权限后正常加载并显示已安装应用。
- 上游 SOCKS5 配置、DNS 走上游、本地代理开关等设置项交互正常。

四个架构包 SHA-256：

| 文件 | SHA-256 |
|---|---|
| lumen-v1.0.3-arm64-v8a-debug.apk | `00125ab9917618bdd6af391055141a9728d298136285808f581ca5061c3476a6` |
| lumen-v1.0.3-armeabi-v7a-debug.apk | `a561e1c388c53d2474724b8d73c8c7b99d6defec2c723d7c9b66e1f06bc2ac33` |
| lumen-v1.0.3-x86_64-debug.apk | `60d858b94e29bfe299beaa35a399230f067e13a0e8a62e3382cadd3049fad172` |
| lumen-v1.0.3-universal-debug.apk | `2ca8353542744cb0f987a11cc3ef02950273f1aa03bb447956daaf4ff9faf38e` |

## v1.0.2

修复浅色主题背景割裂与连接按钮闪退；默认深色主题；首次产出四个架构包。

## v1.0.1

补全上游 SOCKS5 链路：RFC 1929 认证、DNS 走上游、一键测试出口 IP、修复长连接 60 秒断开。

## v1.0.0

首个公开版本：Kotlin + Jetpack Compose，加密 DNS 隧道、本地 SOCKS5、场景、节点测速、路由规则与网络质量诊断。


