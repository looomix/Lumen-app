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
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.lumen.network.MainActivity
import com.lumen.network.R
import com.lumen.network.ui.i18n.I18n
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
 *   1. MASQUE —— 「自动」模式下 H3（UDP 443）与 H2（TCP 443）并行竞速，先出首包者胜；
 *      用户也可以手动指定只走其中一条。引擎内部还会在入口池里按实测延迟逐个补位。
 *   2. WARP over WireGuard —— MASQUE 全部失败后在同一个 Go 引擎里切过去，也是最后的兜底。
 *
 * 三条通道共用「Cloudflare WARP 出口」，界面上是同一个开关，用户不需要选协议。
 */
class LumenVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var serviceAlive = true

    /** liblumenengine 是否已经在本进程里载入过（只有跑 MASQUE 才会置 true）。 */
    @Volatile private var engineLoaded = false
    /** 正在承载流量的是 WireGuard 隧道。 */
    @Volatile private var wgUp = false
    /** 正在承载流量的是 MASQUE 隧道（H3 或 H2）。 */
    @Volatile private var masqueUp = false
    /** 连接流程正在跑，用于阻止重复点击。 */
    @Volatile private var connecting = false
    @Volatile private var currentChannelId: String? = null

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
    /** MASQUE 的 TUN。整条 MASQUE 生命周期只有这一块，隧道重连不碰它。 */
    private var tun: ParcelFileDescriptor? = null
    /** 当前 TUN 的 MTU；0 表示没有 TUN。用于判断是否需要重建。 */
    private var tunMtu = 0
    /** 当前 TUN 绑定的 v4/v6 地址；地址变了也必须重建，否则新引擎会拿着旧地址发包。 */
    private var tunV4 = ""
    private var tunV6 = ""
    /** 当前一代受保护的传输 socket。 */
    private var transport: MasqueTransport? = null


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
        // 1.5.x 只有一套 Go 运行时：liblumenengine 同时承载 MASQUE 与 WireGuard，
        // 不再有 libwg-go。这里不做预热，第一次真正要拨号时才加载（见 GoEngine）。
        // 网络一换（Wi-Fi → 蜂窝、换卡、飞行模式恢复），底层 socket 立即失效。
        // 只靠 60 秒一次的探活要连失败 3 次才反应，这里直接通知守护循环重建。
        runCatching {
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val prev = lastNetwork
                    lastNetwork = network
                    if (prev != null && prev != network && (masqueUp || wgUp)) {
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
    fun teardown(reason: String = "用户断开") {
        closeMasque(reason)
        if (wgUp) {
            // WireGuard 也跑在同一个 Go 引擎里，nativeStop 会把两套会话都收掉。
            stopEngine()
            closeTun()
            wgUp = false
            logs.add("INFO", "WARPG", "WireGuard 隧道已关闭")
        }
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

        /** 隧道 MTU 安全下限：1280 是 WARP / MASQUE 的保守值，IPv6 场景也不会分片。 */
        private const val DEFAULT_MTU = 1280

        /** 探测得到的 MTU 上限：再大就会在部分蜂窝网络被分片。 */
        private const val MAX_MTU = 1360

        /** 一次连接最多等多久（引擎内部 H3 池 + H2 池全部试一遍约 30 秒）。 */
        private const val MASQUE_DEADLINE = 45_000L

        /** WireGuard 单端点等待握手的上限；超过就换下一个端点。 */
        private const val WG_DEADLINE = 20_000L

        private val _state = MutableStateFlow(ConnState.IDLE)
        val state = _state.asStateFlow()

        private val _lastError = MutableStateFlow<String?>(null)
        val lastError = _lastError.asStateFlow()

        /** 连接过程中的实时提示（例如「正在建立 MASQUE 通道（h2）」）。 */
        private val _hint = MutableStateFlow<String?>(null)
        val hint = _hint.asStateFlow()

        private val _tunnelTraffic = MutableStateFlow(TunnelTraffic())
        val tunnelTraffic = _tunnelTraffic.asStateFlow()

        /** 当前入口（"h3 162.159.199.2:8095"），供首页展示与「换入口」。 */
        private val _liveEndpoint = MutableStateFlow("")
        val liveEndpoint = _liveEndpoint.asStateFlow()

        /** 当前 MTU，供首页展示。 */
        private val _liveMtu = MutableStateFlow(DEFAULT_MTU)
        val liveMtu = _liveMtu.asStateFlow()

        /** 立即换下一个入口：不重开服务，只让引擎重拨。 */
        fun rotate(): String {
            if (instance == null) return "服务未运行"
            logs.add("INFO", "MASQUE", "手动切换出口入口")
            return GoEngine.rotate()
        }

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
        if (masqueUp || wgUp) {
            // 系统重启服务时通知已被清掉，必须重新挂上，否则会被判定为前台服务超时。
            promoteToForeground(notificationText())
            return START_STICKY
        }
        if (connecting) return START_STICKY

        // Android 14+ 要求前台服务声明类型，并在 startForeground 时传入，
        // 否则会抛 MissingForegroundServiceTypeException 并导致服务被系统销毁。
        // 必须在做任何耗时工作之前先把通知挂上去。
        if (!promoteToForeground(I18n.tr("正在建立连接…", "Connecting…"))) {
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
        try {
            // 用户手动选了 WireGuard：跳过 MASQUE 直接起 GUI 引擎里的 WG 会话。
            if (settings.protocolMode == Protocol.WG) {
                logs.add("INFO", "VPN", "按设置只使用 WireGuard")
                if (runWireGuard(store, settings, remember = true)) return
                if (!serviceAlive) return
                reportError("WireGuard 通道不可用，请检查网络或稍后重试")
                stopSelf()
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

            // 两套 Go 运行时已经合进同一个引擎，这里可以放心在同一进程里回退 WireGuard。
            // 先把 MASQUE 那一轮残留的引擎会话和传输收干净，再让引擎切到 wg 模式。
            if (engineLoaded) stopEngine()
            closeTransport()
            logs.add("WARN", "VPN", "MASQUE 通道不可用，回退 WireGuard")
            if (runWireGuard(store, settings, remember = false)) return
            if (!serviceAlive) return
            reportError("三条通道均不可用：MASQUE（H3/H2）与 WireGuard 都连不上")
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
        var mtu = settings.masqueMtu.coerceIn(DEFAULT_MTU, MAX_MTU)
        var rank = cachedRank(settings, netKey)
        var failures = 0
        var everConnected = false

        while (serviceAlive) {
            _state.value = if (everConnected) ConnState.CONNECTING else ConnState.PREPARING
            _hint.value = when (mode) {
                Protocol.H3.key -> "正在建立 MASQUE 通道（HTTP/3 · UDP）…"
                Protocol.H2.key -> "正在建立 MASQUE 通道（HTTP/2 · TCP）…"
                else -> "正在建立 MASQUE 通道（H3 / H2 竞速）…"
            }

            val tr = try {
                // 已知走 h3 的网络不必再花时间拨 TCP；只有可能用到 H2 时才准备它。
                // 注意：TCP socket 只 protect、不预连，入口由引擎决定。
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

            // 连接前测速：同一个受保护的 UDP socket，顺序探 4–8 个入口，
            // 同时顺便量出这条路径能承载的 MTU。有缓存且未过期就跳过。
            if (settings.probeBeforeConnect && rank.isBlank() && (tr.udpFd > 0 || tr.tcpFd > 0)) {
                _hint.value = "正在测速选择最优入口…"
                val probe = withContext(Dispatchers.IO) {
                    GoEngine.probe(profileJson, tr.udpFd, tr.tcpFd, 3000, mode)
                }
                if (probe != null) {
                    val pm = probe.optInt("mtu", 0)
                    if (pm in DEFAULT_MTU..MAX_MTU) mtu = pm
                    val pr = probe.optString("rank")
                    if (pr.isNotBlank()) rank = pr
                    runCatching { store.set(Keys.masqueMtu, mtu) }
                    runCatching { store.rememberMasqueRank(netKey, probe.toString()) }
                    logs.add("INFO", "MASQUE", "入口测速完成 · MTU $mtu · ${probe.optJSONArray("results")?.length() ?: 0} 个候选")
                }
            }

            val pfd = ensureTun(prof.v4, prof.v6, mtu, settings)
            if (pfd == null) {
                closeTransport()
                return everConnected
            }
            _liveMtu.value = mtu

            val started = SystemClock.elapsedRealtime()
            val err = withContext(Dispatchers.IO) {
                GoEngine.nativeStart(pfd.fd, mtu, mode, profileJson, tr.udpFd, tr.tcpFd, lastGood, rank)
            }
            if (err.isNotBlank()) {
                logs.add("WARN", "MASQUE", "引擎启动失败：$err")
                closeTransport()
                // MTU 过大是最常见的启动失败原因：退回 1280 再试一轮。
                if (mtu > DEFAULT_MTU) mtu = DEFAULT_MTU
                failures++
                if (failures >= 3) return everConnected
                delay(500)
                continue
            }

            val info = awaitMasqueConnect()
            if (info == null) {
                closeTransport()
                if (mtu > DEFAULT_MTU) mtu = DEFAULT_MTU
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
            _liveEndpoint.value = info
            _hint.value = null
            _state.value = ConnState.CONNECTED
            logs.add(
                "INFO", "MASQUE",
                "已连接 · $protocol $host · MTU $mtu · 首包 ${SystemClock.elapsedRealtime() - started}ms"
            )
            promoteToForeground(notificationText())

            val lost = monitorTunnel()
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

    /**
     * 取这个网络下缓存的入口排序。
     *
     * 测速只在「首次连接 / 换网 / 缓存为空」时做：每次都扫一遍会把首连拖慢 2–3 秒，
     * 而同一网络 10 分钟内入口排序基本不变。缓存值里带 probed_at，过期就重测。
     */
    private fun cachedRank(settings: LumenSettings, netKey: String): String {
        val raw = settings.masqueRankByNet[netKey] ?: return ""
        return try {
            val o = org.json.JSONObject(raw)
            val at = o.optLong("probed_at", 0)
            if (at > 0 && System.currentTimeMillis() - at * 1000 > 10 * 60 * 1000) return ""
            o.optString("rank")
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * 网络指纹：蜂窝统一归成 cell（rmnet_data0/3 会随卡槽变化），Wi-Fi 归成 wifi。
     *
     * 不能只看 activeNetwork：隧道建立后默认网络就是 VPN 自己（tun0），
     * 拿它做 key 会让「按网络记忆入口」全部落到同一个桶里。这里显式跳过
     * TRANSPORT_VPN，Wi-Fi 优先于蜂窝（手机插卡时两张网会同时在线）。
     *
     * 只用 LinkProperties.interfaceName —— 读 SSID 需要定位权限，为了记一个入口不值得。
     */
    @Suppress("DEPRECATION") // allNetworks 是唯一能同步枚举「物理网 + VPN 网」的 API；回调方案要额外维护状态
    private fun networkKey(): String {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return "default"
        val networks = cm.allNetworks
        fun capsOf(n: Network) = cm.getNetworkCapabilities(n)
        val wifi = networks.firstOrNull { n ->
            val caps = capsOf(n) ?: return@firstOrNull false
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        val cell = networks.firstOrNull { n ->
            val caps = capsOf(n) ?: return@firstOrNull false
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        val chosen = wifi ?: cell ?: cm.activeNetwork ?: return "default"
        val iface = runCatching { cm.getLinkProperties(chosen)?.interfaceName }.getOrNull() ?: return "default"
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
    private suspend fun monitorTunnel(): String {
        var probeFails = 0
        var lastProbe = SystemClock.elapsedRealtime()
        val power = getSystemService(PowerManager::class.java)
        while (serviceAlive && (masqueUp || wgUp)) {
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
            // 「换入口」由引擎内部重拨，Kotlin 不参与拨号；这里把引擎的新入口同步到界面，
            // 否则首页会一直停在换之前那条 4500/21384ms 的记录。
            if (st.connected && st.info.isNotBlank() && st.info != _liveEndpoint.value) {
                _liveEndpoint.value = st.info
                logs.add("INFO", "MASQUE", "当前入口：${st.info}")
            }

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
        return if (serviceAlive) "通道已断开" else "服务已停止"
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
        // nativo 引擎和 WireGuard 现在是同一份 Go 运行时，停引擎不会牵连 WG 会话。
        if (engineLoaded) stopEngine()
        closeTransport()
        runCatching { tun?.close() }
        tun = null
        tunMtu = 0
        tunV4 = ""
        tunV6 = ""
        masqueUp = false
        _liveEndpoint.value = ""
        _liveMtu.value = DEFAULT_MTU
        if (had) logs.add("INFO", "MASQUE", "MASQUE 隧道已关闭（$reason）")
    }

    // -------------------------------------------------------------- WireGuard

    /**
     * WireGuard 通道：注册 WARP 账号 → 按候选端点顺序起引擎会话 → 握手成功即接管流量。
     *
     * @param remember 手动选 WireGuard 时把成功端点记下来；作为 MASQUE 的兜底则不改设置。
     * @return true 表示这一次成功把隧道立起来过（后续由守护循环接管）。
     */
    private suspend fun runWireGuard(
        store: SettingsStore,
        settings: LumenSettings,
        remember: Boolean
    ): Boolean {
        if (!GoEngine.available) {
            logs.add("ERROR", "WARPG", "Go 引擎未加载（当前 ABI 缺少 liblumenengine.so）")
            return false
        }
        val profile = try {
            WarpClient.ensureProfile(settings.warpProfile, store) { level, tag, msg ->
                logs.add(level, tag, msg)
            }
        } catch (e: Exception) {
            logs.add("ERROR", "WARP", "WARP 账号不可用：${e.message ?: e.javaClass.simpleName}")
            return false
        }

        val channel = channelStore?.snapshot()
            ?.firstOrNull { it.kind == ChannelKind.WARP_WG && it.enabled }
        val pinned = if (channel != null && channel.host.isNotBlank()) {
            WarpEndpoint(channel.host, channel.port)
        } else {
            WarpEndpoints.parse(settings.warpEndpoint)
        }
        val ladder = WarpEndpoints.ladder(profile, pinned)
        var cursor = settings.endpointCursor.mod(ladder.size)
        var failures = 0
        var everConnected = false

        while (serviceAlive) {
            _state.value = if (everConnected) ConnState.CONNECTING else ConnState.PREPARING
            val endpoint = ladder[cursor.mod(ladder.size)]
            _hint.value = "正在建立 WireGuard 通道 · ${endpoint.label}"

            val pfd = ensureTun(profile.addressV4, profile.addressV6, DEFAULT_MTU, settings) ?: return everConnected
            val started = GoEngine.nativeStart(
                pfd.fd, DEFAULT_MTU, "wg", profile.toJson(), -1, -1, endpoint.host + ":" + endpoint.port, ""
            )
            if (started.isNotBlank()) {
                logs.add("WARN", "WARPG", "引擎拒绝启动：$started")
                closeTun()
                failures++
                cursor++
                if (failures >= 3) return everConnected
                delay(600)
                continue
            }
            // wireguard-go 的握手 socket 必须由 VpnService.protect() 保护：
            // 否则它自己的 UDP 包会被自己刚建的全流量 TUN 再吞回去，形成回环。
            // 引擎现在只把 socket 建出来、不急着握手，等这里 protect 完再由 startWgIO 起跳。
            protectEngineSockets()
            val upErr = GoEngine.startWgIO()
            if (upErr.isNotBlank()) {
                logs.add("WARN", "WARPG", "WireGuard 启动失败：$upErr")
                stopEngine()
                closeTun()
                failures++
                cursor++
                if (failures >= 3) return everConnected
                delay(600)
                continue
            }

            val info = awaitEngineConnect(WG_DEADLINE)
            if (info == null) {
                logs.add("WARN", "WARPG", "${endpoint.label} 握手失败，换下一个端点")
                stopEngine()
                closeTun()
                failures++
                cursor++
                if (failures >= 3) return everConnected
                delay(600)
                continue
            }

            everConnected = true
            failures = 0
            wgUp = true
            liveProtocol = "wg"
            currentChannelId = channel?.id
            channel?.id?.let { channelStore?.markSuccess(it, 0) }
            if (remember) {
                runCatching { store.set(Keys.warpEndpoint, endpoint.label) }
                runCatching { store.set(Keys.endpointCursor, 0) }
            }
            _hint.value = null
            _state.value = ConnState.CONNECTED
            logs.add("INFO", "WARPG", "已连接 · WireGuard · ${endpoint.label} · 握手 ${info}")
            promoteToForeground(notificationText())

            val reason = monitorTunnel()
            wgUp = false
            stopEngine()
            closeTun()
            if (!serviceAlive) return true
            if (reason == NET_CHANGED) {
                failures = 0
                continue
            }
            logs.add("WARN", "WARPG", "WireGuard 断开：$reason")
            cursor++
        }
        return everConnected
    }

    /** 把引擎里 wireguard 的 UDP socket 从 VPN 路由里摘出来（最多等 1.5 秒）。 */
    private suspend fun protectEngineSockets() {
        repeat(10) {
            val fds = GoEngine.wgFds()
            if (fds.isNotEmpty()) {
                fds.forEach { fd -> runCatching { protect(fd) } }
                return
            }
            delay(150)
        }
        logs.add("WARN", "WARPG", "没拿到 wireguard socket，握手可能被自己的 TUN 吞掉")
    }

    /** 起一条干净的 TUN（WireGuard 与 MASQUE 共用；地址从档案里取）。 */
    private fun ensureTun(v4: String, v6: String, mtu: Int, settings: LumenSettings): ParcelFileDescriptor? {
        tun?.let { old ->
            // MTU / 地址变化必须重建 TUN：Builder 只在 establish() 时生效，
            // 复用旧 fd 会让「退回小 MTU」或「换账号后的新地址」变成无效动作。
            if (old.fd >= 0 && tunMtu == mtu && tunV4 == v4 && tunV6 == v6) return old
            runCatching { old.close() }
            tun = null
            tunMtu = 0
            tunV4 = ""
            tunV6 = ""
        }
        val pfd = try {
            val builder = Builder()
                .setSession("Lumen")
                .setMtu(mtu)
                .addAddress(InetAddress.getByName(v4), 32)
                .addRoute(InetAddress.getByName("0.0.0.0"), 0)

            // IPv6 必须一起处理：只加 v4 路由时，Android 会把应用的 v6 流量
            // 直接放回物理网络（真实 IPv6 出口 IP 就这样漏出去，实测 ipify
            // 返回 240e:…）。有 v6 地址就把 ::/0 也送进隧道；没有地址仍加一条
            // 黑洞路由，宁可让 v6 站点走不通，也不把真实地址暴露给目标站。
            if (v6.isNotBlank()) {
                builder.addAddress(InetAddress.getByName(v6), 128)
            }
            builder.addRoute(InetAddress.getByName("::"), 0)

            // DNS：默认走 Cloudflare，也可以换成 Google / AliDNS。
            // 这些查询在隧道里是明文 UDP，由 WARP 出口转发。
            settings.dnsServers().forEach { runCatching { builder.addDnsServer(it) } }

            // 分应用代理：include = 只让选中的应用走隧道；exclude = 选中的应用直连。
            // include 模式把本应用也加进去：探活和出口 IP 必须经隧道，否则读到的是
            // 物理网络地址。exclude 模式无法同时 include 自己，本应用只能直连，
            // 出口 IP 在该模式下不具参考意义（README「已知限制」写明了这一点）。
            val apps = settings.splitApps.filter { it.isNotBlank() }
            when (settings.splitMode) {
                "include" -> {
                    if (apps.isEmpty()) {
                        logs.add("WARN", "VPN", "分应用代理选中列表为空，按全流量处理")
                    } else {
                        // 本应用也要进 include：否则界面的 204 探活与「出口 IP」
                        // 走的是物理网络，会显示真实 IP，并且隧道坏了也探不出来。
                        runCatching { builder.addAllowedApplication(packageName) }
                        apps.forEach { pkg -> runCatching { builder.addAllowedApplication(pkg) } }
                    }
                }
                "exclude" -> {
                    runCatching { builder.addDisallowedApplication(packageName) }
                    apps.forEach { pkg ->
                        if (pkg != packageName) runCatching { builder.addDisallowedApplication(pkg) }
                    }
                }
            }

            builder.establish()
        } catch (e: Exception) {
            logs.add("ERROR", "VPN", "建立 TUN 失败：${e.message ?: e.javaClass.simpleName}")
            null
        }
        if (pfd == null) {
            reportError("无法建立本地隧道（VPN 授权可能已被撤销）")
            return null
        }
        tun = pfd
        tunMtu = mtu
        tunV4 = v4
        tunV6 = v6
        logs.add(
            "INFO", "VPN",
            "隧道接口已建立 · $v4/32 · v6 ${v6.ifBlank { "黑洞" }} · MTU $mtu · DNS ${settings.dnsServer} · 分应用 ${settings.splitMode}"
        )
        return pfd
    }

    private fun closeTun() {
        runCatching { tun?.close() }
        tun = null
        tunMtu = 0
        tunV4 = ""
        tunV6 = ""
    }

    /** 轮询引擎状态直到 connected / failed，返回引擎给的 protocol+endpoint 描述。 */
    private suspend fun awaitEngineConnect(deadlineMs: Long): String? {
        val start = SystemClock.elapsedRealtime()
        while (serviceAlive && SystemClock.elapsedRealtime() - start < deadlineMs) {
            pumpEngineLogs()
            val st = GoEngine.state()
            if (st.connected && st.info.isNotBlank()) return st.info
            if (st.failed || st.stopped) {
                logs.add("WARN", "ENGINE", "引擎报错：${st.info}")
                return null
            }
            delay(300)
        }
        return null
    }

    // --------------------------------------------------------------- 基础设施

    private fun notificationText(): String = when {
        masqueUp -> buildString {
            append("MASQUE ").append(liveProtocol.ifBlank { "auto" }).append(" · ").append(I18n.tr("全流量", "full tunnel"))
            val t = _tunnelTraffic.value
            if (t.upBytes + t.downBytes > 0) {
                append(" · ↑").append(formatBytes(t.upBytes)).append(" ↓").append(formatBytes(t.downBytes))
            }
        }
        wgUp -> buildString {
            append("WARP · WireGuard · ").append(I18n.tr("全流量", "full tunnel"))
            val t = _tunnelTraffic.value
            if (t.upBytes + t.downBytes > 0) {
                append(" · ↑").append(formatBytes(t.upBytes)).append(" ↓").append(formatBytes(t.downBytes))
            }
        }
        else -> I18n.tr("正在建立连接…", "Connecting…")
    }

    /**
     * 用同一个通知 ID 更新文案（而不是再走一次 startForeground）。
     * 3 秒节流：隧道每秒都在变，但没人需要每秒闪一次通知栏。
     */
    private fun notifyTraffic(up: Long, down: Long) {
        if (!masqueUp && !wgUp) return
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

    /** 系统或另一个 VPN 撤销了本应用的 VPN 授权。 */
    override fun onRevoke() {
        logs.add("WARN", "VPN", "VPN 授权已被系统撤销")
        runCatching { teardown("VPN 授权被撤销") }
        _hint.value = "VPN 授权已撤销，请重新连接"
        _state.value = ConnState.ERROR
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        // 系统撤销 VPN / 回收服务时也必须停协程与引擎：否则 scope 还活着，
        // connectFlow 的 while(serviceAlive) 会一直重连，把一个已销毁的
        // Service 实例和 TUN 泄漏在后台。
        runCatching { teardown("服务销毁") }
        scope.cancel()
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
