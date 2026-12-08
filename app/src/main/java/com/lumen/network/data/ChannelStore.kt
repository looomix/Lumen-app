package com.lumen.network.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

/**
 * 通道仓库：只保存内置 WARP 通道与其健康数据（上次端点 / 延迟 / 失败次数）。
 *
 * 只有一个通道，写的是几十字节的小文件，不值得引入 Room。
 * 但对外只暴露 StateFlow + 快照，方便以后换存储实现。
 */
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

    /** 探活成功但没测延迟：只刷新健康标记，别把首包延迟清零。 */
    fun markAlive(id: String) {
        update(id) { it.copy(verified = true, failStreak = 0) }
    }

    fun markFailure(id: String) {
        update(id) { it.copy(failStreak = it.failStreak + 1, verified = false) }
    }

    /** 应用启动时确保内置 WARP 通道存在；磁盘上的其它记录一律丢弃。 */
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
        // 订阅功能已下线：磁盘上残留的订阅节点一律丢弃，只保留内置通道。
        val builtinIds = builtinChannels.map { it.id }.toSet()
        val onlyBuiltin = fromDisk.filter { it.id in builtinIds }
        if (onlyBuiltin.isEmpty()) return builtinChannels
        // 内置通道的展示名与实现状态随版本更新，磁盘上的旧记录要向代码看齐。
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

        /** 服务与界面必须共用同一份状态，否则连上之后列表不会更新。 */
        fun get(context: Context): ChannelStore =
            instance ?: synchronized(this) {
                instance ?: ChannelStore(context.applicationContext).also { instance = it }
            }

        /** 内置通道只保留真正能跑的那一条：WARP over WireGuard。 */
        val builtinChannels: List<Channel> = listOf(
            Channel(
                id = "builtin:warp-wg",
                name = "WARP · 自动选路",
                kind = ChannelKind.WARP_WG,
            )
        )
    }
}
