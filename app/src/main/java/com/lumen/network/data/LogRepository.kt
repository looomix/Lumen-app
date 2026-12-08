package com.lumen.network.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class LogRepository {
    private val _logs = MutableStateFlow<List<AppLog>>(emptyList())
    val logs: StateFlow<List<AppLog>> = _logs.asStateFlow()

    fun add(level: String, tag: String, message: String) {
        addAll(listOf(entry(level, tag, message)))
    }

    /**
     * 批量追加。引擎一次可能吐出上百行，逐条 add 每次都复制整个列表（O(n²)），
     * 合并成一次拷贝。
     */
    fun addAll(items: List<AppLog>) {
        if (items.isEmpty()) return
        val merged = ArrayList<AppLog>(minOf(items.size + _logs.value.size, CAP))
        merged.addAll(items.asReversed())   // 最新的在最前
        merged.addAll(_logs.value)
        _logs.value = if (merged.size > CAP) merged.subList(0, CAP) else merged
    }

    /** 同一条来源一次吐出很多行时用这个，避免调用方自己拼 [AppLog]。 */
    fun addLines(level: String, tag: String, lines: List<String>) {
        addAll(lines.map { entry(level, tag, it) })
    }

    fun clear() { _logs.value = emptyList() }

    private fun entry(level: String, tag: String, message: String): AppLog {
        val safe = redact(message)
        // 同时打到 logcat：连不上时用户能直接把日志导出来，排查不用再猜。
        android.util.Log.println(
            when (level) {
                "ERROR" -> android.util.Log.ERROR
                "WARN" -> android.util.Log.WARN
                else -> android.util.Log.INFO
            },
            "Lumen/$tag", safe
        )
        return AppLog(System.nanoTime(), System.currentTimeMillis(), level, tag, safe)
    }

    /** 日志中不允许出现凭据、token 等敏感字段。 */
    private fun redact(text: String): String {
        var out = text
        MARKERS.forEach { marker ->
            val i = out.lowercase().indexOf(marker)
            if (i < 0) return@forEach
            var valueStart = i + marker.length
            // 跳过 "Authorization: Bearer <token>" 里的空白与 Bearer 前缀，
            // 否则只抹掉冒号后面的空格，token 仍留在日志里。
            while (valueStart < out.length && out[valueStart] == ' ') valueStart++
            if (out.regionMatches(valueStart, "Bearer ", 0, 7, ignoreCase = true)) {
                valueStart += 7
            }
            // 只抹掉凭据本体：遇到空白就停；整行都是凭据时抹到行尾。
            // （原来的 dropWhile 在凭据位于行尾时会吞掉整段尾部文字。）
            val valueEnd = out.indexOfAny(charArrayOf(' ', '\n', '\t'), valueStart)
                .let { if (it < 0) out.length else it }
            out = out.take(valueStart) + "••••" + out.drop(valueEnd)
        }
        return out
    }

    companion object {
        private const val CAP = 300
        private val MARKERS = listOf("token=", "secret=", "password=", "authorization:")
    }
}
