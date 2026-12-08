package com.lumen.network.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class LogRepository {
    private val _logs = MutableStateFlow<List<AppLog>>(emptyList())
    val logs: StateFlow<List<AppLog>> = _logs.asStateFlow()

    fun add(level: String, tag: String, message: String) {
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
        val entry = AppLog(System.nanoTime(), System.currentTimeMillis(), level, tag, safe)
        _logs.value = (listOf(entry) + _logs.value).take(300)
    }

    fun clear() { _logs.value = emptyList() }

    /** 日志中不允许出现凭据、token 等敏感字段。 */
    private fun redact(text: String): String {
        var out = text
        listOf("token=", "secret=", "password=", "authorization:").forEach { marker ->
            val i = out.lowercase().indexOf(marker)
            if (i >= 0) {
                val head = out.take(i + marker.length)
                val tail = out.drop(i + marker.length)
                // 只替换凭据本体，后面的说明文字要保留，否则日志会被截断成无用的一行。
                out = head + "••••" + tail.dropWhile { it != ' ' && it != '\n' }
            }
        }
        return out
    }
}
