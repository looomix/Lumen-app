package com.lumen.network.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import java.io.File

/** Thread-safe, crash-safe store for endpoint/channel health state. */
class ChannelStore private constructor(context: Context) {
    private val file = File(context.applicationContext.filesDir, "channels.json")
    private val lock = Any()
    private val _channels = MutableStateFlow(emptyList<Channel>())
    val channels: StateFlow<List<Channel>> = _channels

    init {
        synchronized(lock) {
            _channels.value = load()
            // Persist a recovered/default snapshot atomically on first run.
            persistLocked(_channels.value)
        }
    }

    fun snapshot(): List<Channel> = _channels.value

    fun markSuccess(id: String, latencyMs: Int) {
        update(id) {
            it.copy(verified = true, latencyMs = latencyMs.coerceAtLeast(0), failStreak = 0)
        }
    }

    fun markAlive(id: String) {
        update(id) { it.copy(verified = true, failStreak = 0) }
    }

    fun markFailure(id: String) {
        update(id) { it.copy(failStreak = it.failStreak + 1, verified = false) }
    }

    fun ensureBuiltins() {
        synchronized(lock) {
            if (_channels.value.any { it.id == builtinChannels.first().id }) return
            persistLocked(builtinChannels)
        }
    }

    private fun update(id: String, block: (Channel) -> Channel) {
        synchronized(lock) {
            val next = _channels.value.map { if (it.id == id) block(it) else it }
            persistLocked(next)
        }
    }

    private fun load(): List<Channel> {
        val fromDisk = AtomicFiles.load(file) { raw ->
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> Channel.fromJson(arr.getJSONObject(i)) }
        } ?: emptyList()

        val builtinIds = builtinChannels.map { it.id }.toSet()
        val onlyBuiltin = fromDisk.filter { it.id in builtinIds }
        if (onlyBuiltin.isEmpty()) return builtinChannels

        return onlyBuiltin.map { disk ->
            builtinChannels.firstOrNull { it.id == disk.id }?.copy(
                enabled = disk.enabled,
                latencyMs = disk.latencyMs,
                verified = disk.verified,
                failStreak = disk.failStreak
            ) ?: disk
        } + builtinChannels.filter { b -> onlyBuiltin.none { it.id == b.id } }
    }

    private fun persistLocked(list: List<Channel>) {
        _channels.value = list
        try {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            AtomicFiles.write(file, arr.toString())
        } catch (_: Exception) {
            // A failed cache write must never crash the VPN service.
        }
    }

    companion object {
        @Volatile private var instance: ChannelStore? = null

        fun get(context: Context): ChannelStore =
            instance ?: synchronized(this) {
                instance ?: ChannelStore(context.applicationContext).also { instance = it }
            }

        val builtinChannels: List<Channel> = listOf(
            Channel(
                id = "builtin:warp-wg",
                name = "WARP · Auto routing",
                kind = ChannelKind.WARP_WG,
            )
        )
    }
}
