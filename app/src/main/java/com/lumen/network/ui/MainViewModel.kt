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


enum class CheckState { SKIP, RUNNING, PASS, FAIL }

data class CheckItem(
    val name: String,
    val state: CheckState = CheckState.SKIP,
    val detail: String = I18n.tr("Not tested")
)

class MainViewModel(private val app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val channelStore = ChannelStore.get(app).also { it.ensureBuiltins() }

    val settings: StateFlow<com.lumen.network.data.LumenSettings> =
        store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, com.lumen.network.data.LumenSettings())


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
            CheckItem("Basic network"),
            CheckItem("DNS resolution"),
            CheckItem("Google reachability"),
            CheckItem("WARP tunnel")
        )
    )
    val checks: StateFlow<List<CheckItem>> = _checks.asStateFlow()

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    private val _permissionRequests = MutableSharedFlow<android.content.Intent>(extraBufferCapacity = 1)
    val permissionRequests: SharedFlow<android.content.Intent> = _permissionRequests

    private val _toast = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toast: SharedFlow<String> = _toast


    private val _updateTag = MutableStateFlow<String?>(null)
    val updateTag: StateFlow<String?> = _updateTag.asStateFlow()


    private var qualityJob: Job? = null
    private var publicIpJob: Job? = null

    init {
        viewModelScope.launch {
            LumenVpnService.lastError.collect { message ->
                if (!message.isNullOrBlank()) _toast.emit(message)
            }
        }

        viewModelScope.launch {
            var previous = ConnState.IDLE
            connState.collect { current ->
                if (current == ConnState.CONNECTED && previous != ConnState.CONNECTED) {
                    delay(2_000)

                    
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
                addLog("ERROR", "VPN", "VPN permission check failed: ${e.message ?: e.javaClass.simpleName}")
                null
            }
            if (prepare != null) {

                viewModelScope.launch { _permissionRequests.emit(prepare) }
            } else {
                LumenVpnService.start(app.applicationContext)
                startWatchConnection()
                refreshPublicIp()
            }
        } catch (e: Exception) {
            addLog("ERROR", "VPN", "Failed to toggle connection: ${e.message ?: e.javaClass.simpleName}")
        }
    }


    private var autoRetries = 0


    private var watchJob: Job? = null

    private fun startWatchConnection() {
        watchJob?.cancel()
        watchJob = viewModelScope.launch { watchConnection() }
    }

    private suspend fun watchConnection() {

        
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
                    addLog("INFO", "VPN", "First attempt failed; retrying automatically ($autoRetries/1)")
                    delay(600)
                    LumenVpnService.clearError()
                    LumenVpnService.start(app.applicationContext)
                }
                else -> Unit
            }
        }
        if (connState.value != ConnState.CONNECTED) {
            LumenVpnService.reportError(
                I18n.tr("Connection timed out: neither MASQUE nor WireGuard came up. Try another network.")
            )
        }
    }


    fun rotateEndpoint() = viewModelScope.launch {
        if (connState.value != ConnState.CONNECTED) {
            _toast.emit(I18n.tr("Connect first, then switch endpoints"))
            return@launch
        }
        val err = withContext(Dispatchers.IO) { LumenVpnService.rotate() }
        _toast.emit(if (err.isBlank()) I18n.tr("Switching to the next endpoint…") else err)
        if (err.isBlank()) {

            delay(3_000)
            refreshPublicIp()
            refreshQuality()
        }
    }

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
        _toast.emit(I18n.tr("Per-app routing saved; applies after reconnect"))
    }

    fun setSplitApps(apps: List<String>) = viewModelScope.launch {
        update(Keys.splitApps, org.json.JSONArray(apps).toString())
        _toast.emit(I18n.trf("%d apps selected; applies after reconnect", apps.size))
    }

    fun setDnsServer(value: String) = viewModelScope.launch {
        update(Keys.dnsServer, value)
        _toast.emit(I18n.trf("DNS switched to %s; applies after reconnect", value))
    }

    fun setProbeBeforeConnect(on: Boolean) = viewModelScope.launch {
        update(Keys.probeBeforeConnect, on)
    }


    fun resetWarp() = viewModelScope.launch {
        val wasConnected = connState.value == ConnState.CONNECTED
        if (wasConnected) {
            watchJob?.cancel()
            LumenVpnService.stopAndWait(app)
        }

        
        store.set(Keys.warpProfile, "")
        store.set(Keys.masqueProfile, "")
        store.set(Keys.masqueLastGood, "")

        store.set(Keys.warpEndpoint, "")
        _toast.emit(I18n.tr("WARP account cleared; next connect re-registers and re-probes endpoints"))
    }

    fun applyProtocol(key: String) = viewModelScope.launch {
        val proto = com.lumen.network.data.Protocol.from(key)
        if (settings.value.protocol == proto.key) return@launch
        val wasConnected = connState.value == ConnState.CONNECTED
        update(Keys.protocol, proto.key)
        val protoName = I18n.tr(proto.label)
        _toast.emit(
            if (wasConnected) I18n.trf("Switched to %s, reconnecting…", protoName)
            else I18n.trf("Switched to %s", protoName)
        )
        if (!wasConnected) return@launch
        watchJob?.cancel()
        LumenVpnService.stopAndWait(app)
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
            addLog("ERROR", "VPN", "Reconnect after protocol switch failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) {
            LumenVpnService.clearError()
            LumenVpnService.start(app.applicationContext)
            startWatchConnection()
            refreshPublicIp()
        } else {
            LumenVpnService.reportError(I18n.tr("VPN permission was denied; the tunnel is off"))
            viewModelScope.launch { _toast.emit(I18n.tr("VPN permission is required to start the tunnel")) }
        }
    }


    suspend fun <T> update(key: Preferences.Key<T>, value: T) {
        store.set(key, value)
    }

    fun refreshQuality() {
        qualityJob?.cancel()

        _quality.value = QualitySnapshot(-1, 0, -1.0, 0)
        qualityJob = viewModelScope.launch {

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

    private fun refreshPublicIp() {
        publicIpJob?.cancel()
        publicIpJob = viewModelScope.launch {
            _publicIp.value = withContext(Dispatchers.IO) {
                runCatching { NetworkProbe.publicIp() }.getOrDefault("—")
            }
        }
    }


    fun checkUpdate() = viewModelScope.launch(Dispatchers.IO) {
        val remote = runCatching { NetworkProbe.latestReleaseTag("looomix/Lumen-app") }.getOrNull() ?: return@launch
        if (isNewer(remote, com.lumen.network.BuildConfig.VERSION_NAME)) {
            _updateTag.value = remote
        }
    }

    private fun isNewer(remote: String, current: String): Boolean =
        com.lumen.network.data.Versioning.isNewer(remote, current)

    fun shareLogs(context: android.content.Context) {
        val entries = logs.logs.value.reversed()
        if (entries.isEmpty()) {
            viewModelScope.launch { _toast.emit(I18n.tr("No logs to export yet. Connect once first.")) }
            return
        }
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        val body = buildString {
            appendLine("Lumen ${com.lumen.network.BuildConfig.VERSION_NAME} (${com.lumen.network.BuildConfig.VERSION_CODE})")
            appendLine("${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}")
            appendLine(I18n.trf("Status: %s", connState.value.label) + (hint.value?.let { " · $it" } ?: ""))
            appendLine("----")
            entries.forEach { log ->
                appendLine("${time.format(log.time)} [${log.level}] ${log.tag}: ${log.message}")
            }
        }
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, I18n.tr("Lumen diagnostics"))
            putExtra(android.content.Intent.EXTRA_TEXT, body)
        }
        runCatching {
            context.startActivity(
                android.content.Intent.createChooser(send, I18n.tr("Export logs"))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }


    fun runSelfTest() = viewModelScope.launch {
        if (_checking.value) return@launch
        _checking.value = true
        _checks.value = _checks.value.map {
            it.copy(state = CheckState.RUNNING, detail = I18n.tr("Testing…"))
        }

        fun set(name: String, state: CheckState, detail: String) {
            _checks.value = _checks.value.map { item ->
                if (item.name == name) item.copy(state = state, detail = detail) else item
            }
        }

        val ip = NetworkProbe.publicIp()
        if (ip != "unknown" && ip.isNotBlank()) {
            set("Basic network", CheckState.PASS, I18n.trf("Egress IP %s", ip))
        } else {
            set("Basic network", CheckState.FAIL, I18n.tr("No internet access"))
        }

        val dnsIp = NetworkProbe.systemDnsTest()
        if (dnsIp != null) {
            set("DNS resolution", CheckState.PASS, "www.baidu.com → $dnsIp")
        } else {
            set("DNS resolution", CheckState.FAIL, I18n.tr("System DNS lookup failed"))
        }

        if (connState.value == ConnState.CONNECTED) {
            val code = NetworkProbe.httpsStatus("https://www.google.com/generate_204")
            if (code == 204 || code == 200) {
                set("Google reachability", CheckState.PASS, I18n.trf("Google reachable via WARP (HTTP %d)", code))
            } else {
                val reason = if (code == 0) I18n.tr("connection failed") else I18n.trf("HTTP %d", code)
                set("Google reachability", CheckState.FAIL, I18n.trf("Google unreachable via WARP (%s)", reason))
            }
        } else {
            set("Google reachability", CheckState.SKIP, I18n.tr("Tunnel off; Google reachability not tested"))
        }

        when (connState.value) {
            ConnState.CONNECTED -> {
                val tt = tunnelTraffic.value
                set(
                    "WARP tunnel", CheckState.PASS,
                    I18n.trf(
                        "Running · ↑%s ↓%s · egress via Cloudflare",
                        formatBytes(tt.upBytes), formatBytes(tt.downBytes)
                    )
                )
            }
            ConnState.ERROR -> set("WARP tunnel", CheckState.FAIL, I18n.tr("Tunnel failed; check the logs"))
            else -> set("WARP tunnel", CheckState.SKIP, I18n.tr("Tunnel off"))
        }

        _checking.value = false
        _toast.emit(I18n.tr("Self-test completed"))
    }


    fun addLog(level: String, tag: String, message: String) = LumenVpnService.logs.add(level, tag, message)

    fun clearLogs() = LumenVpnService.logs.clear()
}
