package com.lumen.network.core

import org.json.JSONObject

object GoEngine {


    enum class Phase(val code: Int) {
        IDLE(0), CONNECTING(1), CONNECTED(2), ERROR(3);

        companion object {
            fun from(name: String?, code: Int): Phase =
                entries.firstOrNull { it.code == code } ?: entries.firstOrNull { it.name.equals(name, true) } ?: IDLE
        }
    }

    val available: Boolean by lazy {
        try {
            System.loadLibrary("lumenengine")
            true
        } catch (_: Throwable) {
            false
        }
    }

    external fun nativeStart(
        tunFd: Int,
        mtu: Int,
        mode: String,
        profileJson: String,
        udpFd: Int,
        tcpFd: Int,
        overrideHost: String,
        rank: String
    ): String

    external fun nativeProbe(profileJson: String, udpFd: Int, tcpFd: Int, budgetMs: Int, mode: String): String


    external fun nativeRotate(): String

    fun rotate(): String = try {
        nativeRotate()
    } catch (e: Throwable) {
        "ERR: " + (e.message ?: e.javaClass.simpleName)
    }


    fun probe(profileJson: String, udpFd: Int, tcpFd: Int, budgetMs: Int = 3000, mode: String = "auto"): JSONObject? {
        val raw = try {
            nativeProbe(profileJson, udpFd, tcpFd, budgetMs, mode)
        } catch (_: Throwable) {
            return null
        }
        if (raw.isBlank() || raw.startsWith("ERR:")) return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    external fun nativeStop()


    external fun nativeState(): String


    external fun nativeLogs(): String


    external fun nativeStats(): String


    external fun nativeRegister(): String


    external fun nativeKeyPair(): String


    external fun nativeWgFds(): String


    fun wgFds(): List<Int> {
        val raw = try {
            nativeWgFds()
        } catch (_: Throwable) {
            return emptyList()
        }
        return raw.split('|').mapNotNull { it.toIntOrNull() }.filter { it > 0 }
    }

    external fun nativeWgStartIO(): String

    fun startWgIO(): String = try {
        nativeWgStartIO()
    } catch (e: Throwable) {
        "ERR: " + (e.message ?: e.javaClass.simpleName)
    }


    fun keyPair(): Pair<String, String>? {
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
