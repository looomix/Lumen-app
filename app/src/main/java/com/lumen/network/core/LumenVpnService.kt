package com.lumen.network.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.lumen.network.MainActivity
import com.lumen.network.R
import com.lumen.network.data.ChannelKind
import com.lumen.network.data.ChannelStore
import com.lumen.network.data.ConnState
import com.lumen.network.data.Keys
import com.lumen.network.data.LogRepository
import com.lumen.network.data.Protocol
import com.lumen.network.data.LumenSettings
import com.lumen.network.data.SettingsStore
import com.lumen.network.data.TunnelTraffic
import com.lumen.network.data.formatBytes
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import java.net.InetAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * 全流量隧道服务。
 *
 * 连接顺序（自上而下，前一条通了就不再往下走）：
 *   1. MASQUE-H2 —— TCP/443 上的 CONNECT-IP。蜂窝网络普遍封 UDP，但 TCP/443 一定放行，
 *      这是「打不开谷歌」现场唯一可行的一条路，实现放在 Go 引擎里。
 *   2. MASQUE-H3 —— UDP/443。网络允许 UDP 时延迟更低，由引擎在同一条隧道内自动降级/升级。
 *   3. WARP over WireGuard —— UDP/2408 等端口。国内多数蜂窝网络已封，作为最后的兜底。
 *
 * 三条通道共用「Cloudflare WARP 出口」，界面上是同一个开关，用户不需要选协议。
 */
class LumenVpnService : GoBackend.VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var serviceAlive = true

    /** WARP over WireGuard 的官方 userspace 后端（只在 MASQUE 全部失败时才用）。 */
    @Volatile private var backend: GoBackend? = null
    @Volatile private var backendError: String? = null

    /** liblumenengine 是否已经在本进程里载入过（只有跑 MASQUE 才会置 true）。 */
    @Volatile private var engineLoaded = false
    /** 正在承载流量的是 WireGuard 隧道。 */
    @Volatile private var warpUp = false
    /** 正在承载流量的是 MASQUE 隧道（H3 或 H2）。 */
    @Volatile private var masqueUp = false
    /** 连接流程正在跑，用于阻止重复点击。 */
    @Volatile private var connecting = false
    @Volatile private var currentChannelId: String? = null
    @Volatile private var settingsCache: LumenSettings? = null

    private var channelStore: ChannelStore? = null

    /** 默认网络变化（Wi-Fi ↔ 蜂窝 / 换卡）时置位，由守护循环立刻重建隧道。 */
    @Volatile private var networkChanged = false
    /** 上一次看到的默认网络，用来区分"真的换了"和重复回调。 */
    private var lastNetwork: Network? = null
    /** 当前承载流量的协议（h3 / h2），用于通知栏展示。 */
    @Volatile private var liveProtocol = ""
    /** 通知栏上次刷新时间，避免每次都刷。 */
    private var lastNotifyAt = 0L
    /** 网络回调句柄，onDestroy 要注销，否则服务销毁后仍持有实例。 */
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    /** WireGuard 流量统计循环；重连时必须换一个新的，否则旧循环已随 warpUp=false 退出。 */
    private var warpStatsJob: Job? = null

    /** MASQUE 的 TUN。整条 MASQUE 生命周期只有这一块，隧道重连不碰它。 */
    private var tun: ParcelFileDescriptor? = null
    /** 当前一代受保护的传输 socket。 */
    private var transport: MasqueTransport? = null

    private val warpTunnel = object : Tunnel {
        override fun getName(): String = "lumen-warp"

        override fun onStateChange(newState: Tunnel.State) {
            when (newState) {
                // 探测阶段每次试连都会 UP，此时还不能算「已连接」，
                // 只有 WarpConnector 验证到首包后才会把状态置为 CONNECTED。
                Tunnel.State.UP -> if (warpUp) _state.value = ConnState.CONNECTED
                Tunnel.State.DOWN -> {
                    if (warpUp) {
                        warpUp = false
                        if (_state.value == ConnState.CONNECTED) _state.value = ConnState.IDLE
                    }
                }
                else -> Unit
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        channelStore = ChannelStore.get(applicationContext).also { it.ensureBuiltins() }
        // 通知渠道只建一次：原来每次刷新通知都重建一遍，属于白跑的系统调用。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
        // GoBackend 依赖本服务实例（其静态 future 在父类 onCreate 完成），并把 TUN 交给 wireguard-go。
        try {
            backend = GoBackend(applicationContext)
        } catch (e: Exception) {
            backendError = e.message ?: e.javaClass.simpleName
            logs.add("ERROR", "WARPG", "WireGuard 后端加载失败：$backendError")
        }
        // 两个 Go 运行时（libwg-go 与 liblumenengine）不能共存于同一进程：
        // 谁后载入，谁就接管 SIGSEGV 处理，另一套内核一跑就崩。
        // 所以这里不做任何预热——只有真正要跑 MASQUE 时才去碰 GoEngine（见 connectFlow），
        // 选 WireGuard 的进程则永远不载入 liblumenengine。
        // 网络一换（Wi-Fi → 蜂窝、换卡、飞行模式恢复），底层 socket 立即失效。
        // 只靠 60 秒一次的探活要连失败 3 次才反应，这里直接通知守护循环重建。
        runCatching {
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val prev = lastNetwork
                    lastNetwork = network
                    if (prev != null && prev != network && (masqueUp || warpUp)) {
                        networkChanged = true
                        logs.add("INFO", "NET", "默认网络已切换，准备重建隧道")
                    }
                }
            }
            netCallback = cb
            getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(cb)
        }
    }

    /** 显式拆除：三条通道全关，可重复调用。 */
    fun teardown() {
        closeMasque("用户断开")
        if (warpUp) {
            try {
                backend?.setState(warpTunnel, Tunnel.State.DOWN, null)
                logs.add("INFO", "WARPG", "WireGuard 隧道已关闭")
            } catch (e: Exception) {
                logs.add("WARN", "WARPG", "关闭 WireGuard 失败：${e.message ?: e.javaClass.simpleName}")
            }
            warpUp = false
        }
        warpStatsJob?.cancel()
        warpStatsJob = null
        connecting = false
        currentChannelId = null
        _hint.value = null
        serviceAlive = false
        liveProtocol = ""
        networkChanged = false
        runCatching {
            netCallback?.let { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) }
        }
        netCallback = null
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val CHANNEL = "lumen_vpn"
        private const val HEALTH_PROBE = "https://www.gstatic.com/generate_204"
        private const val NOTIFICATION_ID = 2026

        /** 通道因为换网而中断（不是故障），调用方不应计入失败次数。 */
        private const val NET_CHANGED = "默认网络已切换"

        /** 隧道 MTU：1280 是 WARP / MASQUE 的常用安全值，IPv6 场景也不会分片。 */
        private const val MTU = 1280

        /** 一次连接最多等多久（引擎内部 H3 池 + H2 池全部试一遍约 30 秒）。 */
        private const val MASQUE_DEADLINE = 45_000L

        private val _state = MutableStateFlow(ConnState.IDLE)
        val state = _state.asStateFlow()

        private val _lastError = MutableStateFlow<String?>(null)
        val lastError = _lastError.asStateFlow()

        /** 连接过程中的实时提示（例如「正在建立 MASQUE 通道（h2）」）。 */
        private val _hint = MutableStateFlow<String?>(null)
        val hint = _hint.asStateFlow()

        private val _tunnelTraffic = MutableStateFlow(TunnelTraffic())
        val tunnelTraffic = _tunnelTraffic.asStateFlow()

        val logs = LogRepository()

        @Volatile
        private var instance: LumenVpnService? = null

        fun clearError() {
            _lastError.value = null
        }

        fun reportError(message: String) {
            _lastError.value = message
            _state.value = ConnState.ERROR
            logs.add("ERROR", "VPN", message)
        }

        fun prepareIntent(context: Context): Intent? = VpnService.prepare(context)

        fun start(context: Context) {
            try {
                _lastError.value = null
                val intent = Intent(context.applicationContext, LumenVpnService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                reportError("启动服务失败：${e.message ?: e.javaClass.simpleName}")
            }
        }

        fun stop(context: Context) {
            logs.add("INFO", "VPN", "收到断开请求，开始拆除隧道")
            // 先让当前实例显式拆除隧道，再 stopService。只依赖 stopService 时，
            // 前台服务有时会残留，隧道仍在线。
            try {
                instance?.teardown()
            } catch (_: Exception) {
            }
            try {
                context.stopService(Intent(context.applicationContext, LumenVpnService::class.java))
            } catch (_: Exception) {
            }
            _lastError.value = null
            _hint.value = null
            _state.value = ConnState.IDLE
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        serviceAlive = true
        if (masqueUp || warpUp) {
            // 系统重启服务时通知已被清掉，必须重新挂上，否则会被判定为前台服务超时。
            promoteToForeground(notificationText())
            return START_STICKY
        }
        if (connecting) return START_STICKY

        // Android 14+ 要求前台服务声明类型，并在 startForeground 时传入，
        // 否则会抛 MissingForegroundServiceTypeException 并导致服务被系统销毁。
        // 必须在做任何耗时工作之前先把通知挂上去。
        if (!promoteToForeground("正在建立连接…")) {
            stopSelf()
            return START_NOT_STICKY
        }

        _state.value = ConnState.PREPARING
        val store = SettingsStore(applicationContext)
        val settings = try {
            runBlocking { store.settings.first() }
        } catch (e: Exception) {
            reportError("读取设置失败：${e.message ?: "未知错误"}")
            stopSelf()
            return START_NOT_STICKY
        }
        connecting = true
        scope.launch { connectFlow(store, settings) }
        return START_STICKY
    }

    /**
     * 三条通道的调度：MASQUE（H3/H2，由内置 WARP 通道承载）→ WireGuard 兜底。
     * 任何一步成功都会一直运行到用户断开或网络彻底不可用。
     */
    private suspend fun connectFlow(store: SettingsStore, settings: LumenSettings) {
        settingsCache = settings
        try {
            // 用户手动选了 WireGuard：不碰 MASQUE，也不载入 liblumenengine，
            // 让这个进程里只有 wireguard-go 一套 Go 运行时。
            if (settings.protocolMode == Protocol.WG) {
                logs.add("INFO", "VPN", "按设置使用 WireGuard（本进程不载入 MASQUE 引擎）")
                val engine = backend
                if (engine == null) {
                    reportError("WireGuard 后端未加载（${backendError ?: "未知原因"}）")
                    stopSelf()
                    return
                }
                connectWarp(engine, store, firstAttempt = true)
                return
            }

            val masqueOk = try {
                runMasque(store, settings)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logs.add("ERROR", "MASQUE", "MASQUE 流程异常：${e.message ?: e.javaClass.simpleName}")
                false
            }
            if (masqueOk) return
            if (!serviceAlive) return

            // 进程里已经载入了 liblumenengine，此时再调 wireguard-go 会 SIGSEGV（两套 Go 运行时冲突），
            // 所以不在同一次连接里硬切，改为把协议落到 WireGuard 并请用户重开应用（新进程只载 wg-go）。
            logs.add("WARN", "VPN", "MASQUE 通道不可用；同进程不能改用 WireGuard，已把协议切到 WireGuard")
            runCatching { store.set(Keys.protocol, Protocol.WG.key) }
            reportError("当前网络走不通 MASQUE（H3/H2 都不通），已切换到 WireGuard；请关掉再重新打开 Lumen 后点连接")
            stopSelf()
        } finally {
            connecting = false
        }
    }

    // ---------------------------------------------------------------- MASQUE

    /**
     * 建立并守住 MASQUE 隧道。
     * @return true 表示 MASQUE 曾经成功接管过连接（不需要再回退 WireGuard）；
     *         false 表示从头到尾都没连上，调用方应回退。
     */
    private suspend fun runMasque(store: SettingsStore, settings: LumenSettings): Boolean {
        engineLoaded = true
        if (!GoEngine.available) return false

        val profileJson = ensureMasqueProfile(store, settings) ?: return false
        val prof = MasqueProfile.parse(profileJson) ?: return false
        val pfd = ensureTun(prof) ?: return false
        // 通道健康数据仍记在唯一的内置通道上：界面只有一条「WARP · 自动选路」
        currentChannelId = channelStore?.snapshot()
            ?.firstOrNull { it.kind == ChannelKind.WARP_WG && it.enabled }?.id

        // 默认 auto：H3 与 H2 每次并行竞速。用户手动指定 h3 / h2 时只拨那一条，
        // 但仍保留 3 次重试与「失败回退 WireGuard」，不会出现选错就永远连不上。
        val proto = settings.protocolMode
        val mode = if (proto == Protocol.H3 || proto == Protocol.H2) proto.key else "auto"
        val wantTcp = mode != Protocol.H3.key
        val netKey = networkKey()
        // 每个网络记各自己的入口：蜂窝能走的 IP 在有些 Wi-Fi 上会被 reset，
        // 全局只记一个会让换网后的第一次拨号白等一轮超时。
        var lastGood = settings.masqueLastGoodByNet[netKey] ?: settings.masqueLastGood
        var failures = 0
        var everConnected = false

        while (serviceAlive) {
            _state.value = if (everConnected) ConnState.CONNECTING else ConnState.PREPARING
            _hint.value = when (mode) {
                Protocol.H3.key -> "正在建立 MASQUE 通道（HTTP/3 · UDP 443）…"
                Protocol.H2.key -> "正在建立 MASQUE 通道（HTTP/2 · TCP 443）…"
                else -> "正在建立 MASQUE 通道（H3 / H2 竞速）…"
            }

            val tr = try {
                // 已知走 h3 的网络不必再花时间拨 TCP；只有可能用到 H2 时才准备它。
                MasqueTransport.open(this, wantTcp = wantTcp)
            } catch (e: Exception) {
                logs.add("WARN", "MASQUE", "传输 socket 准备失败：${e.message ?: e.javaClass.simpleName}")
                null
            }
            if (tr == null) {
                failures++
                if (failures >= 2) return everConnected
                delay(800)
                continue
            }

            transport?.close()
            transport = tr

            val started = SystemClock.elapsedRealtime()
            val err = withContext(Dispatchers.IO) {
                GoEngine.nativeStart(pfd.fd, MTU, mode, profileJson, tr.udpFd, tr.tcpFd, lastGood)
            }
            if (err.isNotBlank()) {
                logs.add("WARN", "MASQUE", "引擎启动失败：$err")
                closeTransport()
                failures++
                if (failures >= 3) return everConnected
                delay(500)
                continue
            }

            val info = awaitMasqueConnect()
            if (info == null) {
                closeTransport()
                failures++
                if (failures >= 3) return everConnected
                delay(600)
                continue
            }

            // 连上了
            everConnected = true
            failures = 0
            val protocol = info.substringBefore(' ').ifBlank { mode }
            val host = info.substringAfter(' ', "")
            if (host.isNotBlank()) {
                lastGood = host
                runCatching { store.rememberMasqueHost(netKey, host) }
            }
            currentChannelId?.let { channelStore?.markSuccess(it, (SystemClock.elapsedRealtime() - started).toInt()) }
            masqueUp = true
            liveProtocol = protocol
            _hint.value = null
            _state.value = ConnState.CONNECTED
            logs.add(
                "INFO", "MASQUE",
                "已连接 · $protocol $host · 首包 ${SystemClock.elapsedRealtime() - started}ms"
            )
            promoteToForeground(notificationText())

            val lost = monitorMasque()
            masqueUp = false
            closeTransport()
            if (!serviceAlive) return true

            logs.add("WARN", "MASQUE", "通道中断：$lost")
            // 换网不是故障：Wi-Fi ↔ 蜂窝时通道必然断一次，按失败计数会让用户
            // 在地铁里坐两站就被判定「连续 3 次中断」而停止重连。
            if (lost == NET_CHANGED) failures = 0 else failures++
            if (failures >= 3) {
                // 引擎已经收摊，TUN 留在系统里会把所有流量黑洞化，必须一起拆掉。
                closeMasque("多次中断")
                reportError("MASQUE 通道多次中断：$lost")
                stopSelf()
                return true
            }
            _state.value = ConnState.CONNECTING
            _hint.value = "通道中断，正在重建…"
            delay(800)
        }
        return true
    }

    /**
     * 注册一台 MASQUE 设备（与 WG 档案是两台独立设备，密钥体系不同）。
     *
     * 注册是直连 api.cloudflareclient.com 的两次 HTTPS，国内网络偶发 TLS 握手中断，
     * 一次失败不代表不可用，所以重试两次；只有全部失败才回退 WireGuard。
     */
    private suspend fun ensureMasqueProfile(store: SettingsStore, settings: LumenSettings): String? {
        val cached = settings.masqueProfile
        if (MasqueProfile.parse(cached) != null) return cached

        repeat(2) { attempt ->
            _hint.value = if (attempt == 0) "正在注册 MASQUE 设备…" else "正在重试注册 MASQUE 设备…"
            val raw = withContext(Dispatchers.IO) { GoEngine.nativeRegister() }
            if (MasqueProfile.parse(raw) != null) {
                runCatching { store.set(Keys.masqueProfile, raw) }
                logs.add("INFO", "MASQUE", "MASQUE 设备已就绪")
                return raw
            }
            logs.add("WARN", "MASQUE", "设备注册失败（第 ${attempt + 1} 次）：$raw")
            if (attempt == 0) delay(1_200)
        }
        return null
    }

    /** 建 MASQUE 用的 TUN。只配 IPv4：IPv6 在部分蜂窝网络里不可用，配了反而让 App 先试 IPv6 再回退。 */
    private fun ensureTun(prof: MasqueProfile): ParcelFileDescriptor? {
        // 系统可能已经撤掉 VPN（用户从设置里停止、或另一个 VPN 抢占），
        // 复用失效的 pfd 会让每次重连都失败，这里先校验再复用。
        tun?.let { old ->
            if (old.fd >= 0) return old
            runCatching { old.close() }
            tun = null
        }
        val pfd = try {
            val builder = Builder()
                .setSession("Lumen")
                .setMtu(MTU)
                .addAddress(InetAddress.getByName(prof.v4), 32)
                .addRoute(InetAddress.getByName("0.0.0.0"), 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("1.0.0.1")
            builder.establish()
        } catch (e: Exception) {
            logs.add("ERROR", "MASQUE", "建立 TUN 失败：${e.message ?: e.javaClass.simpleName}")
            null
        }
        if (pfd == null) {
            reportError("无法建立本地隧道（VPN 授权可能已被撤销）")
            return null
        }
        tun = pfd
        logs.add("INFO", "MASQUE", "隧道接口已建立 · ${prof.v4}/32 · MTU $MTU")
        return pfd
    }

    /**
     * 网络指纹：蜂窝统一归成 cell（rmnet_data0/3 会随卡槽变化），Wi-Fi 归成 wifi。
     *
     * 只用 LinkProperties.interfaceName —— 读 SSID 需要定位权限，为了记一个入口不值得。
     */
    private fun networkKey(): String {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return "default"
        val network = cm.activeNetwork ?: return "default"
        val iface = runCatching { cm.getLinkProperties(network)?.interfaceName }.getOrNull() ?: return "default"
        return when {
            iface.startsWith("rmnet") -> "cell"
            iface.startsWith("wlan") -> "wifi"
            else -> iface
        }
    }

    /** 轮询引擎状态，直到 connected / error / 超时。返回 "<协议> <入口IP>"。 */
    private suspend fun awaitMasqueConnect(): String? {
        val start = SystemClock.elapsedRealtime()
        while (serviceAlive && SystemClock.elapsedRealtime() - start < MASQUE_DEADLINE) {
            pumpEngineLogs()
            val st = GoEngine.state()
            if (st.connected && st.info.isNotBlank()) return st.info
            // phase 回到 idle 只有一个含义：引擎这一轮已经收摊（失败或停止），
            // 不把它当终止条件会白等满 MASQUE_DEADLINE。
            if (st.failed || st.stopped) {
                logs.add("WARN", "MASQUE", "引擎报错：${st.info}")
                return null
            }
            delay(300)
        }
        return null
    }

    /** 已连接状态的守护：拉日志、刷流量、每 60 秒做一次端到端探活。 */
    private suspend fun monitorMasque(): String {
        var probeFails = 0
        var lastProbe = SystemClock.elapsedRealtime()
        val power = getSystemService(PowerManager::class.java)
        while (serviceAlive && masqueUp) {
            // 息屏时没人看界面，轮询从 700ms 放宽到 2s；探活节奏不变。
            delay(if (power?.isInteractive == true) 700L else 2000L)
            pumpEngineLogs()
            val (up, down) = GoEngine.traffic()
            _tunnelTraffic.value = TunnelTraffic(up, down)
            notifyTraffic(up, down)
            if (networkChanged) {
                networkChanged = false
                return NET_CHANGED
            }
            val st = GoEngine.state()
            if (st.failed || st.stopped) return st.info.ifBlank { "引擎报告通道中断" }

            if (SystemClock.elapsedRealtime() - lastProbe >= 60_000) {
                lastProbe = SystemClock.elapsedRealtime()
                val code = NetworkProbe.httpsStatus(HEALTH_PROBE, 4_000)
                if (code == 204 || code == 200) {
                    probeFails = 0
                    currentChannelId?.let { channelStore?.markAlive(it) }
                } else {
                    probeFails++
                    currentChannelId?.let { channelStore?.markFailure(it) }
                    logs.add("WARN", "HEALTH", "探活失败 $probeFails/3（HTTP $code）")
                    if (probeFails >= 3) return "连续 3 次探活失败"
                }
            }
        }
        return "服务已停止"
    }

    /** 把引擎侧排队的日志搬进应用日志，tag 统一成 MASQUE。 */
    private fun pumpEngineLogs() {
        if (!engineLoaded) return
        val raw = try {
            GoEngine.nativeLogs()
        } catch (_: Throwable) {
            return
        }
        if (raw.isBlank()) return
        // 引擎一次可能吐上百行，逐条 add 会让列表反复整体拷贝，这里一次性入库。
        val lines = raw.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isNotEmpty()) logs.addLines("INFO", "MASQUE", lines)
    }

    /**
     * 停止 Go 引擎。engine.Stop() 要等在飞的 goroutine 收摊（最多约 2 秒），
     * 而 teardown / onDestroy 可能跑在主线程上，直接调用会把 UI 卡死。
     */
    private fun stopEngine() {
        val job = Runnable { runCatching { GoEngine.nativeStop() } }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            Thread(job, "lumen-engine-stop").start()
        } else {
            job.run()
        }
    }

    private fun closeTransport() {
        transport?.close()
        transport = null
    }

    /** 关闭 MASQUE 的全部资源。TUN 关掉后系统会收回 VPN，所以只在真正断开时调用。 */
    private fun closeMasque(reason: String) {
        val had = masqueUp || tun != null || transport != null
        // 只有真跑过 MASQUE 才碰 GoEngine：WireGuard 模式下一旦载入 liblumenengine，
        // 两套 Go 运行时就会互相踩信号处理，后续 wireguard-go 调用必然 SIGSEGV。
        if (engineLoaded) stopEngine()
        closeTransport()
        runCatching { tun?.close() }
        tun = null
        masqueUp = false
        if (had) logs.add("INFO", "MASQUE", "MASQUE 隧道已关闭（$reason）")
    }

    // -------------------------------------------------------------- WireGuard

    private suspend fun connectWarp(engine: GoBackend, store: SettingsStore, firstAttempt: Boolean) {
        _hint.value = "正在回退 WARP · WireGuard…"
        try {
            val settings = settingsCache ?: store.settings.first()
            val profile = WarpClient.ensureProfile(settings.warpProfile, store) { level, tag, msg ->
                logs.add(level, tag, msg)
            }

            val channel = channelStore?.snapshot()?.firstOrNull { it.kind == ChannelKind.WARP_WG && it.enabled }
                ?: throw IllegalStateException("内置 WARP 通道缺失，请重新安装应用")
            // 内置通道里指定了具体端点就用它，否则走候选池。
            val pinned = if (channel.host.isNotBlank()) WarpEndpoint(channel.host, channel.port) else null
            val ladder = WarpEndpoints.ladder(profile, pinned ?: WarpEndpoints.parse(settings.warpEndpoint))
            val cursor = settings.endpointCursor.mod(ladder.size)
            val endpoint = ladder[cursor]
            _hint.value = "正在连接通道 ${cursor + 1}/${ladder.size} · ${endpoint.label}"

            val outcome = WarpConnector.connect(
                engine = engine,
                tunnel = warpTunnel,
                profile = profile,
                endpoint = endpoint,
                onLog = { level, tag, msg -> logs.add(level, tag, msg) },
                cancelled = { !serviceAlive }
            )

            if (!serviceAlive) return
            warpUp = true
            currentChannelId = channel.id
            channelStore?.markSuccess(channel.id, outcome.firstPacketMs)
            // 成功的端点记为下次的首选，并把游标归零，让下一次连接仍从这个好端点开始。
            runCatching { store.set(Keys.warpEndpoint, outcome.endpoint.label) }
            runCatching { store.set(Keys.endpointCursor, 0) }
            _hint.value = null
            _state.value = ConnState.CONNECTED
            logs.add(
                "INFO", "WARPG",
                "已连接 · ${channel.name} · ${outcome.endpoint.label} · 首包 ${outcome.firstPacketMs}ms"
            )
            promoteToForeground(notificationText())
            startWarpStats(engine)
            if (firstAttempt) startHealthLoop(engine, store)
        } catch (e: WarpConnector.Cancelled) {
            warpUp = false
            _hint.value = null
            logs.add("INFO", "WARPG", "连接已被用户取消")
        } catch (e: Exception) {
            warpUp = false
            _hint.value = null
            // 交棒给下一个候选端点：下次连接（自动重试或用户再点）就不会卡在同一个坏端点上。
            runCatching { store.set(Keys.endpointCursor, (settingsCache?.endpointCursor ?: 0) + 1) }
            if (!serviceAlive) return
            reportError("三条通道均不可用：${e.message ?: e.javaClass.simpleName}")
            runCatching { engine.setState(warpTunnel, Tunnel.State.DOWN, null) }
            stopSelf()
        }
    }

    /**
     * WireGuard 的上下行字节由 wireguard-go 统计。
     *
     * 这个循环以 warpUp 为存活条件，换网重连时 warpUp 会短暂为 false 导致它退出，
     * 所以每次连成功都重新拉一个；旧的还活着就复用，避免多条循环重复写同一个 StateFlow。
     */
    private fun startWarpStats(engine: GoBackend) {
        if (warpStatsJob?.isActive == true) return
        warpStatsJob = scope.launch {
            while (serviceAlive && warpUp) {
                val stats = try {
                    engine.getStatistics(warpTunnel)
                } catch (_: Exception) {
                    null
                }
                if (stats != null) {
                    _tunnelTraffic.value = TunnelTraffic(stats.totalTx(), stats.totalRx())
                }
                delay(700)
            }
        }
    }

    /**
     * 运行中探活：每 60 秒一次 204，连续两次失败就重新选端点。
     * 整个连接周期最多自动切换两次，避免网络真断时反复重连耗电。
     */
    private fun startHealthLoop(engine: GoBackend, store: SettingsStore) {
        scope.launch {
            var fails = 0
            var switches = 0
            var lastProbe = SystemClock.elapsedRealtime()
            while (serviceAlive && warpUp) {
                // 1 秒一跳：既用于网络切换的即时响应，也用来刷新通知栏速率。
                delay(1_000)
                if (!serviceAlive || !warpUp) break

                val stats = runCatching { engine.getStatistics(warpTunnel) }.getOrNull()
                if (stats != null) notifyTraffic(stats.totalTx(), stats.totalRx())

                if (networkChanged) {
                    networkChanged = false
                    logs.add("INFO", "NET", "网络已切换，正在重建 WireGuard 通道")
                    _hint.value = "网络已切换，正在重建通道…"
                    _state.value = ConnState.CONNECTING
                    warpUp = false
                    connectWarp(engine, store, firstAttempt = false)
                    lastProbe = SystemClock.elapsedRealtime()
                    continue
                }
                if (SystemClock.elapsedRealtime() - lastProbe < 60_000) continue
                lastProbe = SystemClock.elapsedRealtime()

                val code = NetworkProbe.httpsStatus(HEALTH_PROBE, 4_000)
                if (code == 204 || code == 200) {
                    fails = 0
                    currentChannelId?.let { channelStore?.markAlive(it) }
                    continue
                }

                fails++
                currentChannelId?.let { channelStore?.markFailure(it) }
                logs.add("WARN", "HEALTH", "探活失败 $fails/2（HTTP $code）")
                if (fails < 2) continue

                if (switches >= 2) {
                    logs.add("WARN", "HEALTH", "已自动切换 $switches 次仍未恢复，停止重连并保留当前状态")
                    break
                }
                switches++
                fails = 0
                logs.add("WARN", "HEALTH", "连续 2 次探活失败，重新选择端点")
                _hint.value = "网络异常，正在重新选择通道…"
                _state.value = ConnState.CONNECTING
                // 保持 TUN 不降：一降系统就会收走整个服务，重连也就没机会了。
                // warpUp 先清零，等新端点真跑出首包再置回，避免界面提前显示「已连接」。
                warpUp = false
                connectWarp(engine, store, firstAttempt = false)
                _hint.value = null
            }
        }
    }

    // --------------------------------------------------------------- 基础设施

    private fun notificationText(): String = when {
        masqueUp -> buildString {
            append("MASQUE ").append(liveProtocol.ifBlank { "auto" }).append(" · 全流量")
            val t = _tunnelTraffic.value
            if (t.upBytes + t.downBytes > 0) {
                append(" · ↑").append(formatBytes(t.upBytes)).append(" ↓").append(formatBytes(t.downBytes))
            }
        }
        warpUp -> buildString {
            append("WARP · WireGuard · 全流量")
            val t = _tunnelTraffic.value
            if (t.upBytes + t.downBytes > 0) {
                append(" · ↑").append(formatBytes(t.upBytes)).append(" ↓").append(formatBytes(t.downBytes))
            }
        }
        else -> "正在建立连接…"
    }

    /**
     * 用同一个通知 ID 更新文案（而不是再走一次 startForeground）。
     * 3 秒节流：隧道每秒都在变，但没人需要每秒闪一次通知栏。
     */
    private fun notifyTraffic(up: Long, down: Long) {
        if (!masqueUp && !warpUp) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotifyAt < 3_000) return
        lastNotifyAt = now
        _tunnelTraffic.value = TunnelTraffic(up, down)
        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, notification(notificationText()))
        }
    }

    /** 以正确的 foregroundServiceType 启动前台通知；失败时把原因暴露给界面。 */
    private fun promoteToForeground(text: String): Boolean = try {
        val n = notification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, n,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
        true
    } catch (e: Exception) {
        reportError("前台服务通知失败：${e.message ?: e.javaClass.simpleName}")
        false
    }

    private fun notification(text: String): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile_lumen)
            .setContentTitle(getString(R.string.vpn_notification_title))
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        // 连接还没建完就被系统收走（例如隧道被断开、用户从系统设置里停了 VPN），
        // 不能静默回到 IDLE，否则界面看起来像「点了没反应」。
        val pending = _state.value == ConnState.PREPARING || _state.value == ConnState.CONNECTING
        teardown()
        scope.cancel()
        when {
            _state.value == ConnState.ERROR -> Unit
            pending -> reportError("连接被中断：隧道未能建立，请重新连接")
            else -> _state.value = ConnState.IDLE
        }
        _tunnelTraffic.value = TunnelTraffic()
        super.onDestroy()
    }
}
