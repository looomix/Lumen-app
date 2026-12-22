package com.lumen.network.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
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
import com.lumen.network.data.LumenSettings
import com.lumen.network.data.Protocol
import com.lumen.network.data.SettingsStore
import com.lumen.network.data.TunnelTraffic
import com.lumen.network.data.formatBytes
import com.lumen.network.ui.i18n.I18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

class LumenVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val teardownMutex = Mutex()

    @Volatile private var serviceAlive = true
    @Volatile private var engineLoaded = false
    @Volatile private var wgUp = false
    @Volatile private var masqueUp = false
    @Volatile private var connecting = false
    @Volatile private var currentChannelId: String? = null

    private var channelStore: ChannelStore? = null

    @Volatile private var networkChanged = false
    private val physicalNetworks = ConcurrentHashMap<Network, String>()
    private val netStateLock = Any()
    private var lastPhysicalKey: String? = null
    private var netBaselineReady = false
    private var netDebounceJob: Job? = null
    private var connectJob: Job? = null

    @Volatile private var liveProtocol = ""
    private var lastNotifyAt = 0L
    private var lastNotificationText = ""
    private var lastLogPumpAt = 0L
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    private var tun: ParcelFileDescriptor? = null
    private var tunMtu = 0
    private var tunV4 = ""
    private var tunV6 = ""
    private var transport: MasqueTransport? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        channelStore = ChannelStore.get(applicationContext).also { it.ensureBuiltins() }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
        registerNetworkCallback()
    }

    private fun registerNetworkCallback() {
        runCatching {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val caps = cm.getNetworkCapabilities(network) ?: return
                    if (!isPhysicalNetwork(caps)) return
                    physicalNetworks[network] = capsTransportKey(caps)
                    publishPhysicalNetworks()
                }

                override fun onLost(network: Network) {
                    if (physicalNetworks.remove(network) != null) {
                        publishPhysicalNetworks()
                    }
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (!isPhysicalNetwork(caps)) {
                        if (physicalNetworks.remove(network) != null) publishPhysicalNetworks()
                        return
                    }
                    val key = capsTransportKey(caps)
                    if (physicalNetworks.put(network, key) != key) {
                        publishPhysicalNetworks()
                    }
                }
            }
            netCallback = cb
            // Only watch physical (non-VPN) networks. A default-network callback also reports our
            // own VPN network, which made every connect look like a network change and tore down
            // the tunnel in a loop.
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(request, cb)
            // Let the initial callback burst settle before treating changes as real handovers.
            scope.launch {
                delay(1200)
                synchronized(netStateLock) {
                    lastPhysicalKey = physicalNetworkKey()
                    netBaselineReady = true
                }
            }
        }
    }

    private fun isPhysicalNetwork(caps: NetworkCapabilities): Boolean =
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)

    private fun physicalNetworkKey(): String =
        physicalNetworks.values.distinct().sorted().joinToString(",")

    private fun publishPhysicalNetworks() {
        val key = physicalNetworkKey()
        var changed = false
        synchronized(netStateLock) {
            if (key != lastPhysicalKey) {
                val hadBaseline = netBaselineReady && lastPhysicalKey != null
                lastPhysicalKey = key
                changed = hadBaseline
            }
        }
        if (changed) {
            scheduleNetworkRebuild(if (key.isEmpty()) "physical network lost" else "physical network changed")
        }
    }

    private fun scheduleNetworkRebuild(reason: String) {
        if (!serviceAlive) return
        netDebounceJob?.cancel()
        netDebounceJob = scope.launch {
            delay(NET_DEBOUNCE_MS)
            if (!serviceAlive) return@launch
            // Never abort a handshake that is still in progress; only rebuild an established tunnel.
            if (masqueUp || wgUp) {
                networkChanged = true
                logs.add("INFO", "NET", "$reason, rebuilding tunnel")
            }
        }
    }

    private fun capsTransportKey(caps: NetworkCapabilities): String = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
        else -> "other"
    }

    /** Tears down everything once; safe to call from any lifecycle path. */
    private suspend fun disconnectAndTeardown(reason: String, finalState: ConnState? = null) {
        serviceAlive = false
        connecting = false
        netDebounceJob?.cancel()
        netDebounceJob = null
        teardownMutex.withLock {
            val job = connectJob
            connectJob = null
            job?.cancel()
            job?.join()
            cleanupResources(reason)
            if (finalState != null) _state.value = finalState
        }
    }

    private fun cleanupResources(reason: String) {
        val hadTunnel = masqueUp || wgUp || tun != null || transport != null
        stopEngine()
        closeTransport()
        closeTun()
        masqueUp = false
        wgUp = false
        engineLoaded = false
        connecting = false
        currentChannelId = null
        _hint.value = null
        liveProtocol = ""
        networkChanged = false
        _liveEndpoint.value = ""
        _liveMtu.value = DEFAULT_MTU
        lastNotificationText = ""
        if (hadTunnel) logs.add("INFO", "VPN", "Tunnel closed ($reason)")
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
    }

    companion object {
        private const val CHANNEL = "lumen_vpn"
        private const val HEALTH_PROBE = "https://www.gstatic.com/generate_204"
        private const val NOTIFICATION_ID = 2026
        private const val NET_CHANGED = "network changed"
        private const val NET_DEBOUNCE_MS = 400L
        private const val DEFAULT_MTU = 1280
        private const val MAX_MTU = 1360
        private const val MASQUE_DEADLINE = 45_000L
        private const val WG_DEADLINE = 20_000L

        private val _state = MutableStateFlow(ConnState.IDLE)
        val state = _state.asStateFlow()

        private val _lastError = MutableStateFlow<String?>(null)
        val lastError = _lastError.asStateFlow()

        private val _hint = MutableStateFlow<String?>(null)
        val hint = _hint.asStateFlow()

        private val _tunnelTraffic = MutableStateFlow(TunnelTraffic())
        val tunnelTraffic = _tunnelTraffic.asStateFlow()

        private val _liveEndpoint = MutableStateFlow("")
        val liveEndpoint = _liveEndpoint.asStateFlow()

        private val _liveMtu = MutableStateFlow(DEFAULT_MTU)
        val liveMtu = _liveMtu.asStateFlow()

        fun rotate(): String {
            if (instance == null) return I18n.tr("Service is not running")
            logs.add("INFO", "MASQUE", "Manual endpoint rotation")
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
                reportError(I18n.trf("Failed to start service: %s", e.message ?: e.javaClass.simpleName))
            }
        }

        fun stop(context: Context) {
            logs.add("INFO", "VPN", "Disconnect requested, tearing down the tunnel")
            _lastError.value = null
            _hint.value = null
            _state.value = ConnState.IDLE
            val svc = instance
            if (svc != null) {
                svc.serviceAlive = false
                svc.connecting = false
                svc.netDebounceJob?.cancel()
                svc.scope.launch { svc.disconnectAndTeardown("user disconnect") }
            }
            try {
                context.stopService(Intent(context.applicationContext, LumenVpnService::class.java))
            } catch (_: Exception) {
            }
        }

        /** Suspends until the current tunnel is fully torn down; used before a reconnect. */
        suspend fun stopAndWait(context: Context) {
            logs.add("INFO", "VPN", "Disconnect requested, tearing down the tunnel")
            _lastError.value = null
            _hint.value = null
            _state.value = ConnState.IDLE
            instance?.disconnectAndTeardown("user disconnect", ConnState.IDLE)
            try {
                context.stopService(Intent(context.applicationContext, LumenVpnService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        serviceAlive = true
        if (connectJob?.isActive == true || masqueUp || wgUp) {
            promoteToForeground(notificationText())
            return START_STICKY
        }
        if (!promoteToForeground(I18n.tr("Connecting…"))) {
            stopSelf()
            return START_NOT_STICKY
        }

        _state.value = ConnState.PREPARING
        connecting = true
        connectJob = scope.launch {
            try {
                val store = SettingsStore(applicationContext)
                val settings = try {
                    store.settings.first()
                } catch (e: Exception) {
                    reportError(I18n.trf("Failed to read settings: %s", e.message ?: I18n.tr("unknown error")))
                    stopSelf()
                    return@launch
                }
                connectFlow(store, settings)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logs.add("ERROR", "VPN", "Connect flow crashed: ${e.message ?: e.javaClass.simpleName}")
                if (serviceAlive) {
                    reportError(I18n.tr("Connection interrupted: the tunnel was not established, please reconnect"))
                    stopSelf()
                }
            } finally {
                connecting = false
            }
        }
        return START_STICKY
    }

    private suspend fun connectFlow(store: SettingsStore, settings: LumenSettings) {
        try {
            if (settings.protocolMode == Protocol.WG) {
                logs.add("INFO", "VPN", "Protocol pinned to WireGuard by settings")
                if (runWireGuard(store, settings, remember = true)) return
                if (!serviceAlive) return
                reportError(I18n.tr("WireGuard channel unavailable; check your network or try again later"))
                stopSelf()
                return
            }

            val masqueOk = try {
                runMasque(store, settings)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logs.add("ERROR", "MASQUE", "MASQUE flow failed: ${e.message ?: e.javaClass.simpleName}")
                false
            }
            if (masqueOk) return
            if (!serviceAlive) return

            cleanupResources("MASQUE fallback")
            logs.add("WARN", "VPN", "MASQUE unavailable, falling back to WireGuard")
            if (runWireGuard(store, settings, remember = false)) return
            if (!serviceAlive) return
            reportError(I18n.tr("All channels unavailable: neither MASQUE (H3/H2) nor WireGuard can connect"))
            stopSelf()
        } finally {
            connecting = false
        }
    }

    // ---------------------------------------------------------------- MASQUE

    private suspend fun runMasque(store: SettingsStore, settings: LumenSettings): Boolean {
        if (!GoEngine.available) return false
        engineLoaded = true

        val profileJson = ensureMasqueProfile(store, settings) ?: return false
        val prof = MasqueProfile.parse(profileJson) ?: return false

        currentChannelId = channelStore?.snapshot()
            ?.firstOrNull { it.kind == ChannelKind.WARP_WG && it.enabled }?.id

        val proto = settings.protocolMode
        val mode = if (proto == Protocol.H3 || proto == Protocol.H2) proto.key else "auto"
        val wantTcp = mode != Protocol.H3.key
        val netKey = networkKey()

        var lastGood = settings.masqueLastGoodByNet[netKey] ?: settings.masqueLastGood
        var mtu = settings.masqueMtu.coerceIn(DEFAULT_MTU, MAX_MTU)
        var rank = cachedRank(settings, netKey)
        var failures = 0
        var everConnected = false

        while (serviceAlive) {
            if (networkChanged) {
                networkChanged = false
                failures = 0
            }
            _state.value = if (everConnected) ConnState.CONNECTING else ConnState.PREPARING
            _hint.value = when (mode) {
                Protocol.H3.key -> I18n.tr("Opening MASQUE channel (HTTP/3 · UDP)…")
                Protocol.H2.key -> I18n.tr("Opening MASQUE channel (HTTP/2 · TCP)…")
                else -> I18n.tr("Opening MASQUE channel (H3 / H2 race)…")
            }

            val tr = try {
                MasqueTransport.open(this, wantTcp = wantTcp)
            } catch (e: Exception) {
                logs.add("WARN", "MASQUE", "Transport socket setup failed: ${e.message ?: e.javaClass.simpleName}")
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

            if (settings.probeBeforeConnect && rank.isBlank() && (tr.udpFd > 0 || tr.tcpFds.isNotEmpty())) {
                _hint.value = I18n.tr("Probing endpoints to pick the fastest…")
                val probe = withContext(Dispatchers.IO) {
                    GoEngine.probe(profileJson, tr.udpFd, tr.tcpFds, 3000, mode)
                }
                if (probe != null) {
                    val pm = probe.optInt("mtu", 0)
                    if (pm in DEFAULT_MTU..MAX_MTU) mtu = pm
                    val pr = probe.optString("rank")
                    if (pr.isNotBlank()) rank = pr
                    runCatching { store.set(Keys.masqueMtu, mtu) }
                    runCatching { store.rememberMasqueRank(netKey, probe.toString()) }
                    logs.add("INFO", "MASQUE", "Endpoint probe finished · MTU $mtu · ${probe.optJSONArray("results")?.length() ?: 0} candidates")
                }
            }

            if (networkChanged) {
                networkChanged = false
                failures = 0
                closeTransport()
                continue
            }

            val pfd = ensureTun(prof.v4, prof.v6, mtu, settings)
            if (pfd == null) {
                cleanupMasqueAttempt()
                return everConnected
            }
            _liveMtu.value = mtu

            val started = SystemClock.elapsedRealtime()
            val err = withContext(Dispatchers.IO) {
                GoEngine.start(pfd.fd, mtu, mode, profileJson, tr.udpFd, tr.tcpFds, lastGood, rank)
            }
            if (err.isNotBlank()) {
                logs.add("WARN", "MASQUE", "Engine failed to start: $err")
                cleanupMasqueAttempt()
                if (mtu > DEFAULT_MTU) mtu = DEFAULT_MTU
                failures++
                if (failures >= 3) return everConnected
                delay(500)
                continue
            }

            val info = awaitMasqueConnect()
            if (info == null) {
                val lostNetwork = networkChanged
                cleanupMasqueAttempt()
                if (mtu > DEFAULT_MTU) mtu = DEFAULT_MTU
                if (lostNetwork) {
                    networkChanged = false
                    failures = 0
                } else {
                    failures++
                }
                if (failures >= 3) return everConnected
                delay(if (lostNetwork) 300 else 600)
                continue
            }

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
            lastNotificationText = ""
            logs.add(
                "INFO", "MASQUE",
                "Connected · $protocol $host · MTU $mtu · first packet ${SystemClock.elapsedRealtime() - started}ms"
            )
            promoteToForeground(notificationText())

            val lost = monitorTunnel()
            masqueUp = false
            cleanupMasqueAttempt()
            if (!serviceAlive) return true

            logs.add("WARN", "MASQUE", "Channel interrupted: $lost")
            if (lost == NET_CHANGED) {
                networkChanged = false
                failures = 0
            } else {
                failures++
            }
            if (failures >= 3) {
                reportError(I18n.trf("MASQUE channel dropped repeatedly: %s", lost))
                stopSelf()
                return true
            }
            _state.value = ConnState.CONNECTING
            _hint.value = I18n.tr("Channel interrupted, rebuilding…")
            delay(if (lost == NET_CHANGED) 300 else 800)
        }
        return true
    }

    private fun cleanupMasqueAttempt() {
        stopEngine()
        closeTransport()
        closeTun()
    }

    private suspend fun ensureMasqueProfile(store: SettingsStore, settings: LumenSettings): String? {
        val cached = settings.masqueProfile
        if (MasqueProfile.parse(cached) != null) return cached

        repeat(2) { attempt ->
            _hint.value = if (attempt == 0) I18n.tr("Registering MASQUE device…") else I18n.tr("Retrying MASQUE device registration…")
            val raw = withContext(Dispatchers.IO) { GoEngine.register() }
            if (MasqueProfile.parse(raw) != null) {
                runCatching { store.set(Keys.masqueProfile, raw) }
                logs.add("INFO", "MASQUE", "MASQUE device ready")
                return raw
            }
            logs.add("WARN", "MASQUE", "Device registration failed (attempt ${attempt + 1}): $raw")
            if (attempt == 0) delay(1_200)
        }
        return null
    }

    private fun cachedRank(settings: LumenSettings, netKey: String): String {
        val raw = settings.masqueRankByNet[netKey] ?: return ""
        return try {
            val o = org.json.JSONObject(raw)
            val at = o.optLong("probed_at", 0)
            if (!CachePolicy.isValidTimestamp(at, System.currentTimeMillis())) return ""
            o.optString("rank")
        } catch (_: Exception) {
            ""
        }
    }

    @Suppress("DEPRECATION")
    private fun networkKey(): String {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return "default"
        val active = cm.activeNetwork
        val activeCaps = active?.let { cm.getNetworkCapabilities(it) }
        if (activeCaps != null) {
            val key = capsTransportKey(activeCaps)
            if (key != "other" && key != "vpn") return key
        }
        val networks = cm.allNetworks
        val wifi = networks.firstOrNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@firstOrNull false
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        val cell = networks.firstOrNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@firstOrNull false
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        val chosen = wifi ?: cell ?: active ?: return "default"
        val caps = cm.getNetworkCapabilities(chosen)
        val byCaps = caps?.let { capsTransportKey(it) } ?: "other"
        if (byCaps != "other" && byCaps != "vpn") return byCaps
        val iface = runCatching { cm.getLinkProperties(chosen)?.interfaceName }.getOrNull()
        return if (iface.isNullOrBlank()) "default" else "iface:$iface"
    }

    private suspend fun awaitMasqueConnect(): String? {
        val start = SystemClock.elapsedRealtime()
        while (serviceAlive && SystemClock.elapsedRealtime() - start < MASQUE_DEADLINE) {
            pumpEngineLogs()
            if (networkChanged) return null
            val st = GoEngine.state()
            if (st.connected && st.info.isNotBlank()) return st.info
            if (st.failed || st.stopped) {
                logs.add("WARN", "MASQUE", "Engine error: ${st.info}")
                return null
            }
            delay(300)
        }
        return null
    }

    private suspend fun monitorTunnel(): String {
        var probeFails = 0
        var lastProbe = SystemClock.elapsedRealtime()
        val power = getSystemService(PowerManager::class.java)
        while (serviceAlive && (masqueUp || wgUp)) {
            val interactive = power?.isInteractive == true
            delay(if (interactive) 1_000L else 3_000L)
            pumpEngineLogs()
            val (up, down) = GoEngine.traffic()
            _tunnelTraffic.value = TunnelTraffic(up, down)
            notifyTraffic(up, down, interactive)
            if (networkChanged) {
                networkChanged = false
                return NET_CHANGED
            }
            val st = GoEngine.state()
            if (st.failed || st.stopped) return st.info.ifBlank { "engine reported a channel drop" }

            if (st.connected && st.info.isNotBlank() && st.info != _liveEndpoint.value) {
                _liveEndpoint.value = st.info
                logs.add("INFO", "MASQUE", "Current endpoint: ${st.info}")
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
                    logs.add("WARN", "HEALTH", "Health probe failed $probeFails/3 (HTTP $code)")
                    if (probeFails >= 3) return "3 consecutive health probe failures"
                }
            }
        }
        return if (serviceAlive) "channel closed" else "service stopped"
    }

    private fun pumpEngineLogs() {
        if (!engineLoaded) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastLogPumpAt < 500L) return
        lastLogPumpAt = now
        val raw = runCatching { GoEngine.logs() }.getOrDefault("")
        if (raw.isBlank()) return
        val lines = raw.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isNotEmpty()) logs.addLines("INFO", "MASQUE", lines)
    }

    private fun stopEngine() {
        if (!engineLoaded) return
        val stopped = GoEngine.stopBlocking(2500)
        if (!stopped) logs.add("WARN", "ENGINE", "Engine stop is still in progress")
    }

    private fun closeTransport() {
        runCatching { transport?.close() }
        transport = null
    }

    // -------------------------------------------------------------- WireGuard

    private suspend fun runWireGuard(
        store: SettingsStore,
        settings: LumenSettings,
        remember: Boolean
    ): Boolean {
        if (!GoEngine.available) {
            logs.add("ERROR", "WARPG", "Go engine not loaded (liblumenengine.so missing for this ABI)")
            return false
        }
        engineLoaded = true
        val profile = try {
            WarpClient.ensureProfile(settings.warpProfile, store) { level, tag, msg ->
                logs.add(level, tag, msg)
            }
        } catch (e: Exception) {
            logs.add("ERROR", "WARP", "WARP account unavailable: ${e.message ?: e.javaClass.simpleName}")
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
            if (networkChanged) {
                networkChanged = false
                failures = 0
            }
            _state.value = if (everConnected) ConnState.CONNECTING else ConnState.PREPARING
            val endpoint = ladder[cursor.mod(ladder.size)]
            _hint.value = I18n.trf("Opening WireGuard channel · %s", endpoint.label)

            val pfd = ensureTun(profile.addressV4, profile.addressV6, DEFAULT_MTU, settings)
            if (pfd == null) {
                cleanupEngineAttempt()
                return everConnected
            }
            val started = GoEngine.start(
                pfd.fd, DEFAULT_MTU, "wg", profile.toJson(), -1, intArrayOf(), endpoint.host + ":" + endpoint.port, ""
            )
            if (started.isNotBlank()) {
                logs.add("WARN", "WARPG", "Engine refused to start: $started")
                cleanupEngineAttempt()
                failures++
                cursor++
                if (failures >= 3) return everConnected
                delay(600)
                continue
            }

            protectEngineSockets()
            val upErr = GoEngine.startWgIO()
            if (upErr.isNotBlank()) {
                logs.add("WARN", "WARPG", "WireGuard failed to start: $upErr")
                cleanupEngineAttempt()
                failures++
                cursor++
                if (failures >= 3) return everConnected
                delay(600)
                continue
            }

            val info = awaitEngineConnect(WG_DEADLINE)
            if (info == null) {
                val lostNetwork = networkChanged
                cleanupEngineAttempt()
                if (lostNetwork) {
                    networkChanged = false
                    failures = 0
                } else {
                    logs.add("WARN", "WARPG", "Handshake failed for ${endpoint.label}, trying the next endpoint")
                    failures++
                    cursor++
                }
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
            lastNotificationText = ""
            logs.add("INFO", "WARPG", "Connected · WireGuard · ${endpoint.label} · handshake $info")
            promoteToForeground(notificationText())

            val reason = monitorTunnel()
            wgUp = false
            cleanupEngineAttempt()
            if (!serviceAlive) return true
            if (reason == NET_CHANGED) {
                failures = 0
                logs.add("INFO", "WARPG", "Network changed, rebuilding tunnel")
                continue
            }
            logs.add("WARN", "WARPG", "WireGuard disconnected: $reason")
            failures++
            cursor++
            if (failures >= 3) {
                reportError(I18n.trf("WireGuard channel dropped repeatedly: %s", reason))
                stopSelf()
                return true
            }
            _state.value = ConnState.CONNECTING
            _hint.value = I18n.tr("Channel interrupted, rebuilding…")
            delay(800)
        }
        return everConnected
    }

    private fun cleanupEngineAttempt() {
        stopEngine()
        closeTransport()
        closeTun()
    }

    private suspend fun protectEngineSockets() {
        repeat(10) {
            val fds = GoEngine.wgFds()
            if (fds.isNotEmpty()) {
                fds.forEach { fd -> runCatching { protect(fd) } }
                return
            }
            delay(150)
        }
        logs.add("WARN", "WARPG", "No WireGuard socket captured; the handshake may be swallowed by our own TUN")
    }

    private fun ensureTun(v4: String, v6: String, mtu: Int, settings: LumenSettings): ParcelFileDescriptor? {
        tun?.let { old ->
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

            if (v6.isNotBlank()) {
                runCatching {
                    builder.addAddress(InetAddress.getByName(v6), 128)
                    builder.addRoute(InetAddress.getByName("::"), 0)
                }
            } else {
                // No IPv6 address from the profile: route IPv6 into the TUN as a
                // blackhole rather than letting IPv6 bypass the tunnel.
                runCatching { builder.addRoute(InetAddress.getByName("::"), 0) }
            }

            settings.dnsServers().forEach { runCatching { builder.addDnsServer(it) } }

            val apps = settings.splitApps.filter { it.isNotBlank() }
            when (settings.splitMode) {
                "include" -> {
                    if (apps.isEmpty()) {
                        logs.add("WARN", "VPN", "Per-app include list is empty; using full tunnel")
                    } else {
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
            logs.add("ERROR", "VPN", "TUN setup failed: ${e.message ?: e.javaClass.simpleName}")
            null
        }
        if (pfd == null) {
            reportError(I18n.tr("Cannot establish the local tunnel (VPN permission may have been revoked)"))
            return null
        }
        tun = pfd
        tunMtu = mtu
        tunV4 = v4
        tunV6 = v6
        logs.add(
            "INFO", "VPN",
            "Tunnel up · $v4/32 · v6 ${v6.ifBlank { "blackhole" }} · MTU $mtu · DNS ${settings.dnsServer} · split ${settings.splitMode}"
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

    private suspend fun awaitEngineConnect(deadlineMs: Long): String? {
        val start = SystemClock.elapsedRealtime()
        while (serviceAlive && SystemClock.elapsedRealtime() - start < deadlineMs) {
            pumpEngineLogs()
            if (networkChanged) return null
            val st = GoEngine.state()
            if (st.connected && st.info.isNotBlank()) return st.info
            if (st.failed || st.stopped) {
                logs.add("WARN", "ENGINE", "Engine error: ${st.info}")
                return null
            }
            delay(300)
        }
        return null
    }

    private fun notificationText(): String = when {
        masqueUp -> buildString {
            append("MASQUE ").append(liveProtocol.ifBlank { "auto" }).append(" · ").append(I18n.tr("full tunnel"))
            val t = _tunnelTraffic.value
            if (t.upBytes + t.downBytes > 0) {
                append(" · ↑").append(formatBytes(t.upBytes)).append(" ↓").append(formatBytes(t.downBytes))
            }
        }
        wgUp -> buildString {
            append("WARP · WireGuard · ").append(I18n.tr("full tunnel"))
            val t = _tunnelTraffic.value
            if (t.upBytes + t.downBytes > 0) {
                append(" · ↑").append(formatBytes(t.upBytes)).append(" ↓").append(formatBytes(t.downBytes))
            }
        }
        else -> I18n.tr("Connecting…")
    }

    private fun notifyTraffic(up: Long, down: Long, interactive: Boolean) {
        if (!masqueUp && !wgUp) return
        val now = SystemClock.elapsedRealtime()
        val minInterval = if (interactive) 5_000L else 15_000L
        if (now - lastNotifyAt < minInterval) return
        val text = notificationText()
        if (text == lastNotificationText && now - lastNotifyAt < minInterval * 2) return
        lastNotifyAt = now
        lastNotificationText = text
        _tunnelTraffic.value = TunnelTraffic(up, down)
        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, notification(text))
        }
    }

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
        reportError(I18n.trf("Foreground service notification failed: %s", e.message ?: e.javaClass.simpleName))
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

    override fun onRevoke() {
        logs.add("WARN", "VPN", "VPN permission revoked by the system")
        reportError(I18n.tr("VPN permission was revoked, please reconnect"))
        scope.launch {
            disconnectAndTeardown("VPN permission revoked")
            stopSelf()
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        val wasPending = _state.value == ConnState.PREPARING || _state.value == ConnState.CONNECTING
        val keepError = _state.value == ConnState.ERROR
        runCatching {
            netCallback?.let { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) }
        }
        netCallback = null
        runBlocking(Dispatchers.IO) {
            disconnectAndTeardown("service destroyed", if (keepError) null else if (wasPending) ConnState.ERROR else ConnState.IDLE)
        }
        if (wasPending && !keepError) {
            val message = I18n.tr("Connection interrupted: the tunnel was not established, please reconnect")
            _lastError.value = message
            logs.add("ERROR", "VPN", message)
        }
        _tunnelTraffic.value = TunnelTraffic()
        scope.cancel()
        super.onDestroy()
    }
}
