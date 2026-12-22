package com.lumen.network.core

import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Safe Kotlin facade over the Go engine JNI. Native symbols stay private so
 * callers cannot bypass availability checks, serialization, or stop handling.
 */
object GoEngine {
    enum class Phase(val code: Int) {
        IDLE(0), CONNECTING(1), CONNECTED(2), ERROR(3);

        companion object {
            fun from(name: String?, code: Int): Phase =
                entries.firstOrNull { it.code == code } ?: entries.firstOrNull { it.name.equals(name, true) } ?: IDLE
        }
    }

    private val started = AtomicBoolean(false)

    val available: Boolean by lazy {
        try {
            System.loadLibrary("lumenengine")
            true
        } catch (_: Throwable) {
            false
        }
    }

    private external fun nativeStart(
        tunFd: Int,
        mtu: Int,
        mode: String,
        profileJson: String,
        udpFd: Int,
        tcpFds: IntArray,
        overrideHost: String,
        rank: String
    ): String

    private external fun nativeProbe(profileJson: String, udpFd: Int, tcpFds: IntArray, budgetMs: Int, mode: String): String

    private external fun nativeRotate(): String

    private external fun nativeStop(): Unit

    private external fun nativeState(): String

    private external fun nativeLogs(): String

    private external fun nativeStats(): String

    private external fun nativeRegister(): String

    private external fun nativeKeyPair(): String

    private external fun nativeWgFds(): String

    private external fun nativeWgStartIO(): String

    /** Starts a fresh session; any previous native session is stopped first. */
    @Synchronized
    fun start(
        tunFd: Int,
        mtu: Int,
        mode: String,
        profileJson: String,
        udpFd: Int,
        tcpFds: IntArray,
        overrideHost: String,
        rank: String
    ): String {
        if (!available) return "ERR: engine native library unavailable"
        if (started.get()) {
            if (!stopBlocking()) return "ERR: previous session is still stopping"
        }
        return try {
            val raw = nativeStart(tunFd, mtu, mode, profileJson, udpFd, tcpFds, overrideHost, rank)
            if (!raw.startsWith("ERR")) started.set(true)
            raw
        } catch (e: Throwable) {
            "ERR: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Stops the engine synchronously. When called on the main thread, nativeStop
     * runs on a daemon worker so a blocking JNI teardown cannot freeze the UI.
     * Returns false if the timeout elapsed before the stop finished.
     */
    @Synchronized
    fun stopBlocking(timeoutMs: Long = 3000): Boolean {
        if (!available) {
            started.set(false)
            return true
        }
        if (!started.get()) return true
        val done = AtomicBoolean(false)
        val work = Runnable {
            runCatching { nativeStop() }
            done.set(true)
        }
        val onMain = runCatching { Looper.myLooper() == Looper.getMainLooper() }.getOrDefault(false)
        if (onMain) {
            val thread = Thread(work, "lumen-engine-stop")
            thread.isDaemon = true
            thread.start()
            thread.join(timeoutMs.coerceAtLeast(1))
            if (!done.get()) return false
        } else {
            work.run()
        }
        started.set(false)
        return done.get()
    }

    fun rotate(): String {
        if (!available) return "ERR: engine native library unavailable"
        return try {
            nativeRotate()
        } catch (e: Throwable) {
            "ERR: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    fun register(): String {
        if (!available) return "ERR: engine native library unavailable"
        return try {
            nativeRegister()
        } catch (e: Throwable) {
            "ERR: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    fun probe(profileJson: String, udpFd: Int, tcpFds: IntArray, budgetMs: Int = 3000, mode: String = "auto"): JSONObject? {
        if (!available) return null
        val raw = try {
            nativeProbe(profileJson, udpFd, tcpFds, budgetMs, mode)
        } catch (_: Throwable) {
            return null
        }
        if (raw.isBlank() || raw.startsWith("ERR:")) return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    fun logs(): String {
        if (!available) return ""
        return try {
            nativeLogs()
        } catch (_: Throwable) {
            ""
        }
    }

    fun wgFds(): List<Int> {
        if (!available) return emptyList()
        val raw = try {
            nativeWgFds()
        } catch (_: Throwable) {
            return emptyList()
        }
        return raw.split('|').mapNotNull { it.toIntOrNull() }.filter { it > 0 }
    }

    fun startWgIO(): String {
        if (!available) return "ERR: engine native library unavailable"
        return try {
            nativeWgStartIO()
        } catch (e: Throwable) {
            "ERR: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    fun keyPair(): Pair<String, String>? {
        if (!available) return null
        val raw = try {
            nativeKeyPair()
        } catch (_: Throwable) {
            return null
        }
        if (!raw.contains('|') || raw.startsWith("ERR:")) return null
        val priv = raw.substringBefore('|')
        val pub = raw.substringAfter('|')
        if (priv.isBlank() || pub.isBlank()) return null
        return priv to pub
    }

    data class State(val phase: Phase, val info: String) {
        val connected: Boolean get() = phase == Phase.CONNECTED
        val failed: Boolean get() = phase == Phase.ERROR
        val stopped: Boolean get() = phase == Phase.IDLE
    }

    fun state(): State {
        if (!available) return State(Phase.ERROR, "Engine not loaded")
        val raw = try {
            nativeState()
        } catch (_: Throwable) {
            return State(Phase.ERROR, "Engine not loaded")
        }
        if (raw.isEmpty()) return State(Phase.IDLE, "")
        return try {
            val o = JSONObject(raw)
            State(Phase.from(o.optString("phase"), o.optInt("code", -1)), o.optString("info"))
        } catch (_: Throwable) {
            val i = raw.indexOf('|')
            if (i < 0) State(Phase.from(raw, -1), "") else
                State(Phase.from(raw.substring(0, i), -1), raw.substring(i + 1))
        }
    }

    fun traffic(): Pair<Long, Long> {
        if (!available) return 0L to 0L
        val raw = try {
            nativeStats()
        } catch (_: Throwable) {
            return 0L to 0L
        }
        val parts = raw.split('|')
        if (parts.size != 2) return 0L to 0L
        return (parts[0].toLongOrNull() ?: 0L) to (parts[1].toLongOrNull() ?: 0L)
    }
}
