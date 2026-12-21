package com.lumen.network.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

class ChannelStore private constructor(context: Context) {

    private val file = context.applicationContext.filesDir.resolve("channels.json")

    private val _channels = MutableStateFlow(load())
    val channels: StateFlow<List<Channel>> = _channels.asStateFlow()

    fun snapshot(): List<Channel> = _channels.value

    fun markSuccess(id: String, latencyMs: Int) {
        update(id) {
            it.copy(
                verified = true,
                latencyMs = latencyMs.coerceAtLeast(0),
                failStreak = 0
            )
        }
    }


    fun markAlive(id: String) {
        update(id) { it.copy(verified = true, failStreak = 0) }
    }

    fun markFailure(id: String) {
        update(id) { it.copy(failStreak = it.failStreak + 1, verified = false) }
    }


    fun ensureBuiltins() {
        if (_channels.value.any { it.id == builtinChannels.first().id }) return
        persist(builtinChannels)
    }

    private fun update(id: String, block: (Channel) -> Channel) {
        val next = _channels.value.map { if (it.id == id) block(it) else it }
        persist(next)
    }

    private fun load(): List<Channel> {
        val fromDisk = try {
            if (!file.exists()) emptyList() else {
                val arr = JSONArray(file.readText())
                (0 until arr.length()).mapNotNull { i -> Channel.fromJson(arr.getJSONObject(i)) }
            }
        } catch (_: Exception) {
            emptyList()
        }

        val builtinIds = builtinChannels.map { it.id }.toSet()
        val onlyBuiltin = fromDisk.filter { it.id in builtinIds }
        if (onlyBuiltin.isEmpty()) return builtinChannels

        val merged = onlyBuiltin.map { disk ->
            builtinChannels.firstOrNull { it.id == disk.id }?.copy(
                enabled = disk.enabled,
                latencyMs = disk.latencyMs,
                verified = disk.verified,
                failStreak = disk.failStreak
            ) ?: disk
        } + builtinChannels.filter { b -> onlyBuiltin.none { it.id == b.id } }
        return merged
    }

    private fun persist(list: List<Channel>) {
        _channels.value = list
        try {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            file.writeText(arr.toString())
        } catch (_: Exception) {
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
