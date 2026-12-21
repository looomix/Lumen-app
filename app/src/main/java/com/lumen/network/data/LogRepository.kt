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

    fun addAll(items: List<AppLog>) {
        if (items.isEmpty()) return
        val merged = ArrayList<AppLog>(minOf(items.size + _logs.value.size, CAP))
        merged.addAll(items.asReversed())   
        merged.addAll(_logs.value)
        _logs.value = if (merged.size > CAP) merged.subList(0, CAP) else merged
    }


    fun addLines(level: String, tag: String, lines: List<String>) {
        addAll(lines.map { entry(level, tag, it) })
    }

    fun clear() { _logs.value = emptyList() }

    private fun entry(level: String, tag: String, message: String): AppLog {
        val safe = redact(message)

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


    private fun redact(text: String): String {
        var out = text
        MARKERS.forEach { marker ->
            val i = out.lowercase().indexOf(marker)
            if (i < 0) return@forEach
            var valueStart = i + marker.length

            
            while (valueStart < out.length && out[valueStart] == ' ') valueStart++
            if (out.regionMatches(valueStart, "Bearer ", 0, 7, ignoreCase = true)) {
                valueStart += 7
            }

            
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
