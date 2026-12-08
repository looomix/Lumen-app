package com.lumen.network.ui

import android.app.Application
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lumen.network.core.LumenVpnService
import com.lumen.network.core.NetworkProbe
import com.lumen.network.data.AppEntry
import com.lumen.network.data.Channel
import com.lumen.network.data.ChannelStore
import com.lumen.network.data.ConnState
import com.lumen.network.data.Keys
import com.lumen.network.data.QualitySnapshot
import com.lumen.network.data.SettingsStore
import com.lumen.network.data.SpeedSample
import com.lumen.network.data.TunnelTraffic
import com.lumen.network.data.formatBytes
import com.lumen.network.ui.i18n.I18n
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 自检项状态。 */
enum class CheckState { SKIP, RUNNING, PASS, FAIL }

data class CheckItem(
    val name: String,
    val nameEn: String,
    val state: CheckState = CheckState.SKIP,
    val detail: String = "未检测",
    val detailEn: String = "Not tested"
)

/**
 * 三通道（MASQUE H3 / H2 / WireGuard）共用一套界面状态。
 *
 * 这里只保留「连接 / 状态 / 流量 / 自检 / 日志」这几件事：
 * 路由规则、加密 DNS、广告拦截、本地代理、上游 SOCKS5 在 WARP 全流量模式下都没有落点，
 * 全部删除，不再用「不生效的开关」占位。
 */
class MainViewModel(private val app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val channelStore = ChannelStore.get(app).also { it.ensureBuiltins() }

    val settings: StateFlow<com.lumen.network.data.LumenSettings> =
        store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, com.lumen.network.data.LumenSettings())

    /** DataStore 的第一次值回来之前，默认值是「未同意」——不能拿它当用户选择去弹免责声明。 */
    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()
    init {
        viewModelScope.launch { store.settings.collect { _settingsLoaded.value = true } }
    }

    val channels: StateFlow<List<Channel>> = channelStore.channels

    val connState: StateFlow<ConnState> = LumenVpnService.state
    val hint: StateFlow<String?> = LumenVpnService.hint
    val tunnelTraffic: StateFlow<TunnelTraffic> = LumenVpnService.tunnelTraffic
    val liveEndpoint: StateFlow<String> = LumenVpnService.liveEndpoint
    val liveMtu: StateFlow<Int> = LumenVpnService.liveMtu
    val logs = LumenVpnService.logs

    private val _quality = MutableStateFlow(QualitySnapshot(-1, 0, -1.0, 0))
    val quality: StateFlow<QualitySnapshot> = _quality.asStateFlow()

    private val _samples = MutableStateFlow<List<SpeedSample>>(emptyList())
    val samples: StateFlow<List<SpeedSample>> = _samples.asStateFlow()

    private val _publicIp = MutableStateFlow("—")
    val publicIp: StateFlow<String> = _publicIp.asStateFlow()

    private val _checks = MutableStateFlow(
        listOf(
            CheckItem("基础网络", "Basic network"),
            CheckItem("DNS 解析", "DNS resolution"),
            CheckItem("Google 可达性", "Google reachability"),
            CheckItem("WARP 隧道", "WARP tunnel")
        )
    )
    val checks: StateFlow<List<CheckItem>> = _checks.asStateFlow()

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    private val _permissionRequests = MutableSharedFlow<android.content.Intent>(extraBufferCapacity = 1)
    val permissionRequests: SharedFlow<android.content.Intent> = _permissionRequests

    private val _toast = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toast: SharedFlow<String> = _toast

    /** 远端有新版本时给出 tag（例如 v1.4.6），没有更新或没检查出来则为 null。 */
    private val _updateTag = MutableStateFlow<String?>(null)
    val updateTag: StateFlow<String?> = _updateTag.asStateFlow()

    /** 同一时刻只保留一次测速任务：新的一轮（尤其是连上之后的）要能取消旧的直连测量。 */
    private var qualityJob: Job? = null
    private var publicIpJob: Job? = null

    init {
        viewModelScope.launch {
            LumenVpnService.lastError.collect { message ->
                if (!message.isNullOrBlank()) _toast.emit(message)
            }
        }
        // 连上之后延迟与出口 IP 都会变，这里在状态跃迁时补一次刷新，
        // 避免首页一直显示直连时的旧数据。等 2 秒再测：隧道刚建立时 TCP/TLS 还在铺路，
        // 立刻测会量到 4 秒以上的假延迟。
        viewModelScope.launch {
            var previous = ConnState.IDLE
            connState.collect { current ->
                if (current == ConnState.CONNECTED && previous != ConnState.CONNECTED) {
                    delay(2_000)
                    // 连接过程中可能已经换过状态（例如刚连上就被换入口），
                    // 必须按当前状态重新判断，否则会把「连接前」的直连结果留在首页。
                    if (connState.value == ConnState.CONNECTED) {
                        refreshPublicIp()
                        refreshQuality()
                    }
                }
                previous = current
            }
        }
        refreshQuality()
        checkUpdate()
    }

    fun toggleConnection() {
        try {
            if (connState.value == ConnState.CONNECTED || connState.value == ConnState.CONNECTING ||
                connState.value == ConnState.PREPARING
            ) {
                watchJob?.cancel()
                LumenVpnService.stop(app)
                return
            }
            LumenVpnService.clearError()
            autoRetries = 0
            val prepare = try {
                LumenVpnService.prepareIntent(app.applicationContext)
            } catch (e: Exception) {
                addLog("ERROR", "VPN", "VPN 授权检查失败：${e.message ?: e.javaClass.simpleName}")
                null
            }
            if (prepare != null) {
                // 授权弹窗由系统托管，等待用户操作，不在这里做超时判断。
                viewModelScope.launch { _permissionRequests.emit(prepare) }
            } else {
                LumenVpnService.start(app.applicationContext)
                startWatchConnection()
                refreshPublicIp()
            }
        } catch (e: Exception) {
            addLog("ERROR", "VPN", "切换连接失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** 自动换端点重试的次数上限：一次点击最多串三个候选，再多就该换网络了。 */
    private var autoRetries = 0

    /** 连接守护只允许有一个：重复点击/授权回调会各自起一个协程，全部叠加重试。 */
    private var watchJob: Job? = null

    private fun startWatchConnection() {
        watchJob?.cancel()
        watchJob = viewModelScope.launch { watchConnection() }
    }

    /**
     * 给连接流程兜底：连不上就自动换一个端点重来，全部不行再明确报错。
     *
     * 换端点不能在同一次连接里做——TUN 一断系统就会收走 VpnService，
     * 所以这里是「重开服务」，游标由服务侧推进。
     */
    private suspend fun watchConnection() {
        // 一次连接里服务侧会把 MASQUE（H3→H2）与 WireGuard 都试一遍，90 秒不够。
        // 上限 120 秒：再多就不是端点的问题，而是当前网络彻底不通外网。
        val deadline = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < deadline) {
            delay(300)
            when (connState.value) {
                ConnState.CONNECTED -> {
                    autoRetries = 0
                    return
                }
                ConnState.ERROR -> {
                    if (autoRetries >= 1) return
                    autoRetries++
                    addLog("INFO", "VPN", "首次失败，自动再试一次（$autoRetries/1）")
                    delay(600)
                    LumenVpnService.clearError()
                    LumenVpnService.start(app.applicationContext)
                }
                else -> Unit
            }
        }
        if (connState.value != ConnState.CONNECTED) {
            LumenVpnService.reportError(
                I18n.tr(
                    "连接超时：MASQUE 与 WireGuard 通道都未建立，可更换网络后重试",
                    "Connection timed out: neither MASQUE nor WireGuard came up. Try another network."
                )
            )
        }
    }

    /** 立即换下一个入口：引擎内部重拨，界面只会看到入口/延迟变化。 */
    fun rotateEndpoint() = viewModelScope.launch {
        if (connState.value != ConnState.CONNECTED) {
            _toast.emit(I18n.tr("先连接成功后再切换入口", "Connect first, then switch endpoints"))
            return@launch
        }
        val err = withContext(Dispatchers.IO) { LumenVpnService.rotate() }
        _toast.emit(if (err.isBlank()) I18n.tr("正在切换到下一个入口…", "Switching to the next endpoint…") else err)
        if (err.isBlank()) {
            // 新入口的延迟与出口 IP 都可能变，等引擎重拨完成后重测一次。
            delay(3_000)
            refreshPublicIp()
            refreshQuality()
        }
    }

    /**
     * 读取已安装应用（排除自己），供分应用代理选择。
     * 只在用户打开选择器时调用一次：PackageManager 的全量枚举要 100–300ms。
     */
    suspend fun installedApps(): List<AppEntry> = withContext(Dispatchers.IO) {
        val pm = app.packageManager
        val self = app.packageName
        pm.getInstalledApplications(0)
            .asSequence()
            .filter { it.packageName != self }
            .map { AppEntry(it.packageName, pm.getApplicationLabel(it).toString()) }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun setSplitMode(mode: String) = viewModelScope.launch {
        update(Keys.splitMode, mode)
        _toast.emit(I18n.tr("分应用策略已保存，重连后生效", "Per-app routing saved; applies after reconnect"))
    }

    fun setSplitApps(apps: List<String>) = viewModelScope.launch {
        update(Keys.splitApps, org.json.JSONArray(apps).toString())
        _toast.emit(I18n.tr("已选择 ${apps.size} 个应用，重连后生效", "${apps.size} apps selected; applies after reconnect"))
    }

    fun setDnsServer(value: String) = viewModelScope.launch {
        update(Keys.dnsServer, value)
        _toast.emit(I18n.tr("DNS 已切换为 $value，重连后生效", "DNS switched to $value; applies after reconnect"))
    }

    fun setProbeBeforeConnect(on: Boolean) = viewModelScope.launch {
        update(Keys.probeBeforeConnect, on)
    }

    /** 重新注册 WARP 账号（换一个干净账号，出口 IP 也会变）。 */
    fun resetWarp() = viewModelScope.launch {
        val wasConnected = connState.value == ConnState.CONNECTED
        if (wasConnected) {
            watchJob?.cancel()
            LumenVpnService.stop(app)
            delay(600)
        }
        // MASQUE 与 WG 是两台独立设备。只清 WG 档案的话，下次还是从旧 MASQUE 账号出去，
        // 用户点「换账号」会发现出口 IP 没变。
        store.set(Keys.warpProfile, "")
        store.set(Keys.masqueProfile, "")
        store.set(Keys.masqueLastGood, "")
        // 换账号就重新扫端点：旧端点在同一网络下仍可用，但换号后重扫一次更稳。
        store.set(Keys.warpEndpoint, "")
        _toast.emit(I18n.tr("已清除 WARP 账号，下次连接会重新注册并重新探测端点", "WARP account cleared; next connect re-registers and re-probes endpoints"))
    }

    /**
     * 切换连接协议。已连接时直接按新协议重连（参考做法：切换即重连），
     * 未连接时只落盘，下次点连接生效。
     */
    fun applyProtocol(key: String) = viewModelScope.launch {
        val proto = com.lumen.network.data.Protocol.from(key)
        if (settings.value.protocol == proto.key) return@launch
        val wasConnected = connState.value == ConnState.CONNECTED
        update(Keys.protocol, proto.key)
        val protoName = I18n.tr(proto.label, proto.labelEn)
        _toast.emit(
            if (wasConnected) I18n.tr("已切换到 $protoName，正在重连…", "Switched to $protoName, reconnecting…")
            else I18n.tr("已切换到 $protoName", "Switched to $protoName")
        )
        if (!wasConnected) return@launch
        watchJob?.cancel()
        LumenVpnService.stop(app)
        delay(800)
        try {
            val prepare = LumenVpnService.prepareIntent(app.applicationContext)
            if (prepare != null) {
                _permissionRequests.emit(prepare)
            } else {
                LumenVpnService.clearError()
                LumenVpnService.start(app.applicationContext)
                startWatchConnection()
                refreshPublicIp()
            }
        } catch (e: Exception) {
            addLog("ERROR", "VPN", "切换协议后重连失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) {
            LumenVpnService.clearError()
            LumenVpnService.start(app.applicationContext)
            startWatchConnection()
            refreshPublicIp()
        } else {
            LumenVpnService.reportError(I18n.tr("已取消 VPN 授权，隧道未启用", "VPN permission was denied; the tunnel is off"))
            viewModelScope.launch { _toast.emit(I18n.tr("需要 VPN 授权才能启用隐私隧道", "VPN permission is required to start the tunnel")) }
        }
    }

    /** 写设置项的统一入口：UI 层不直接碰 DataStore。 */
    suspend fun <T> update(key: Preferences.Key<T>, value: T) {
        store.set(key, value)
    }

    fun refreshQuality() {
        qualityJob?.cancel()
        // 测量期间不要拿上一轮的 0 值占位：先切成「—」，测完再写真实值。
        _quality.value = QualitySnapshot(-1, 0, -1.0, 0)
        qualityJob = viewModelScope.launch {
            // 连接过程中（PREPARING/CONNECTING）测出来的是半条路径：
            // 之前这里直接 return，导致连上后首页停在初始的 0ms/0%/0.0M。
            // 现在最多等 20 秒，等状态稳定后再测；期间被取消就自然退出。
            var waited = 0
            while ((connState.value == ConnState.PREPARING || connState.value == ConnState.CONNECTING) && waited < 20_000) {
                delay(500)
                waited += 500
            }
            val result = NetworkProbe.measure { sample ->
                _samples.value = (_samples.value + sample).takeLast(30)
            }
            _quality.value = result
            refreshPublicIp()
        }
    }

    /**
     * 出口 IP 单独一个任务：连接前的那次直连查询可能跑 10 秒以上，
     * 等它结束时隧道已经起来，会把「真实的物理网 IPv6」写回首页。
     * 每次刷新都取消上一轮，确保只剩「当前网络路径」的结果。
     */
    private fun refreshPublicIp() {
        publicIpJob?.cancel()
        publicIpJob = viewModelScope.launch {
            _publicIp.value = withContext(Dispatchers.IO) {
                runCatching { NetworkProbe.publicIp() }.getOrDefault("—")
            }
        }
    }

    /** 静默查一次最新版本；网络不允许就永远保持 null，不打扰任何人。 */
    fun checkUpdate() = viewModelScope.launch(Dispatchers.IO) {
        val remote = runCatching { NetworkProbe.latestReleaseTag("looomix/lumen-app") }.getOrNull() ?: return@launch
        if (isNewer(remote, com.lumen.network.BuildConfig.VERSION_NAME)) {
            _updateTag.value = remote
        }
    }

    private fun isNewer(remote: String, current: String): Boolean {
        val a = remote.removePrefix("v").split('.').mapNotNull { it.toIntOrNull() }
        val b = current.removePrefix("v").split('.').mapNotNull { it.toIntOrNull() }
        if (a.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /**
     * 把当前日志整理成可分享的纯文本。
     *
     * 原来只能对着屏幕截图；连不上时最需要的恰恰是「把这 300 行原样发出来」。
     * 内容已经经过 [com.lumen.network.data.LogRepository] 的脱敏处理。
     */
    fun shareLogs(context: android.content.Context) {
        val entries = logs.logs.value.reversed()
        if (entries.isEmpty()) {
            viewModelScope.launch { _toast.emit(I18n.tr("暂无日志可导出，先连接一次", "No logs to export yet. Connect once first.")) }
            return
        }
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        val body = buildString {
            appendLine("Lumen ${com.lumen.network.BuildConfig.VERSION_NAME} (${com.lumen.network.BuildConfig.VERSION_CODE})")
            appendLine("${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}")
            appendLine(I18n.tr("状态：${connState.value.label}", "Status: ${connState.value.labelEn}") + (hint.value?.let { " · $it" } ?: ""))
            appendLine("----")
            entries.forEach { log ->
                appendLine("${time.format(log.time)} [${log.level}] ${log.tag}: ${log.message}")
            }
        }
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, I18n.tr("Lumen 诊断日志", "Lumen diagnostics"))
            putExtra(android.content.Intent.EXTRA_TEXT, body)
        }
        runCatching {
            context.startActivity(
                android.content.Intent.createChooser(send, I18n.tr("导出日志", "Export logs"))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** 逐项自检：只检查 WARP 这一条数据面是否真的能用。 */
    fun runSelfTest() = viewModelScope.launch {
        if (_checking.value) return@launch
        _checking.value = true
        _checks.value = _checks.value.map {
            it.copy(state = CheckState.RUNNING, detail = "检测中…", detailEn = "Testing…")
        }

        fun set(name: String, state: CheckState, detail: String, detailEn: String) {
            _checks.value = _checks.value.map { item ->
                if (item.name == name) item.copy(state = state, detail = detail, detailEn = detailEn) else item
            }
        }

        val ip = NetworkProbe.publicIp()
        if (ip != "未知" && ip.isNotBlank()) {
            set("基础网络", CheckState.PASS, "出口 IP $ip", "Egress IP $ip")
        } else {
            set("基础网络", CheckState.FAIL, "无法访问外网", "No internet access")
        }

        val dnsIp = NetworkProbe.systemDnsTest()
        if (dnsIp != null) {
            set("DNS 解析", CheckState.PASS, "www.baidu.com → $dnsIp", "www.baidu.com → $dnsIp")
        } else {
            set("DNS 解析", CheckState.FAIL, "系统解析失败", "System DNS lookup failed")
        }

        if (connState.value == ConnState.CONNECTED) {
            val code = NetworkProbe.httpsStatus("https://www.google.com/generate_204")
            if (code == 204 || code == 200) {
                set("Google 可达性", CheckState.PASS, "经 WARP 访问 Google 成功（HTTP $code）", "Google reachable via WARP (HTTP $code)")
            } else {
                set(
                    "Google 可达性", CheckState.FAIL,
                    "经 WARP 访问 Google 失败（${if (code == 0) "连接失败" else "HTTP $code"}）",
                    "Google unreachable via WARP (${if (code == 0) "connection failed" else "HTTP $code"})"
                )
            }
        } else {
            set("Google 可达性", CheckState.SKIP, "隧道未开启，无法验证 Google 可达性", "Tunnel off; Google reachability not tested")
        }

        when (connState.value) {
            ConnState.CONNECTED -> {
                val tt = tunnelTraffic.value
                set(
                    "WARP 隧道", CheckState.PASS,
                    "运行中 · ↑${formatBytes(tt.upBytes)} ↓${formatBytes(tt.downBytes)} · 出口已切换为 Cloudflare",
                    "Running · ↑${formatBytes(tt.upBytes)} ↓${formatBytes(tt.downBytes)} · egress via Cloudflare"
                )
            }
            ConnState.ERROR -> set("WARP 隧道", CheckState.FAIL, "隧道建立失败，请查看日志", "Tunnel failed; check the logs")
            else -> set("WARP 隧道", CheckState.SKIP, "隧道未开启", "Tunnel off")
        }

        _checking.value = false
        _toast.emit(I18n.tr("网络自检完成", "Self-test completed"))
    }


    fun addLog(level: String, tag: String, message: String) = LumenVpnService.logs.add(level, tag, message)

    fun clearLogs() = LumenVpnService.logs.clear()
}
