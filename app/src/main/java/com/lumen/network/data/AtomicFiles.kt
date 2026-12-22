package com.lumen.network.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Small crash-safe file helpers used by the data stores. */
object AtomicFiles {

    fun <T> load(file: File, parse: (String) -> T?): T? {
        var mainCorrupt = false
        if (file.exists()) {
            val text = runCatching { file.readText() }.getOrNull()
            if (text != null) {
                val parsed = runCatching { parse(text) }.getOrNull()
                if (parsed != null) return parsed
            }
            mainCorrupt = true
        }
        if (mainCorrupt) {
            val quarantine = File(file.parentFile, file.name + ".corrupt-" + System.currentTimeMillis())
            runCatching { file.renameTo(quarantine) }
        }
        val backup = File(file.parentFile, file.name + ".bak")
        if (backup.exists()) {
            val text = runCatching { backup.readText() }.getOrNull()
            val parsed = text?.let { runCatching { parse(it) }.getOrNull() }
            if (parsed != null && text != null) {
                runCatching { writeRaw(file, text, keepBackup = false) }
                return parsed
            }
        }
        return null
    }

    fun write(file: File, text: String) {
        val backup = File(file.parentFile, file.name + ".bak")
        if (file.exists()) {
            val old = runCatching { file.readText() }.getOrNull()
            if (old != null && looksLikeJson(old)) {
                runCatching { writeRaw(backup, old, keepBackup = false) }
            }
        }
        writeRaw(file, text, keepBackup = false)
    }

    private fun writeRaw(file: File, text: String, keepBackup: Boolean) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "." + file.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            runCatching { out.fd.sync() }
        }
        if (!tmp.renameTo(file)) {
            // Some filesystems do not replace on rename; remove then rename.
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
        if (!keepBackup) {
            // Nothing else to do; backup is managed by callers through write().
        }
    }

    private fun looksLikeJson(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        return runCatching {
            if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
            true
        }.getOrDefault(false)
    }
}
