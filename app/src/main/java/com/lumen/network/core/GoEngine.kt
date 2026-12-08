package com.lumen.network.core

import org.json.JSONObject

/**
 * Go 引擎门面（MASQUE H3/H2 + WireGuard 兜底，同一份 liblumenengine）。
 *
 * 设计上刻意只做同步调用、不做任何 Java 回调：
 * 引擎把状态、日志、流量都放在 native 侧的全局变量里，Kotlin 侧轮询取走。
 * 这样 JNI 边界只有字符串进字符串出，不存在线程切换和局部引用管理的坑。
 *
 * udpFd / tcpFd 必须是应用侧 VpnService.protect() 过的 socket：
 * TUN 会接管全流量，隧道自己的 socket 不 protect 就会被自己吞掉，
 * 表现就是「握手包发出去了、永远没有回包」。
 */
object GoEngine {

    /** 引擎阶段。与 Go 侧 phase 枚举一一对应（code 相同），不再靠比对字符串。 */
    enum class Phase(val code: Int) {
        IDLE(0), CONNECTING(1), CONNECTED(2), ERROR(3);

        companion object {
            fun from(name: String?, code: Int): Phase =
                entries.firstOrNull { it.code == code } ?: entries.firstOrNull { it.name.equals(name, true) } ?: IDLE
        }
    }

    /**
     * 库是否加载成功。没加载成功时调用任何 native 方法都会直接崩，必须先看这个。
     * 首次访问会触发 System.loadLibrary；不在 Application 预热，
     * 第一次真正拨号（或需要 keyPair/register）时才加载，加载失败由 [available] 兜住。
     */
    val available: Boolean by lazy {
        try {
            System.loadLibrary("lumenengine")
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * 启动隧道。
     * @param mode auto（H3 与 H2 并行竞速）/ h3 / h2
     * @return 空串表示已启动，非空串是失败原因
     */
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

    /**
     * 连接前入口测速：返回 {"mtu":1360,"rank":"h3|ip|port|ms\n...","results":[...]}。
     * 失败返回 "ERR: …"。会做 QUIC/TLS 握手，必须在 IO 线程调用。
     */
    external fun nativeProbe(profileJson: String, udpFd: Int, tcpFd: Int, budgetMs: Int, mode: String): String

    /** 立即换下一个入口（不重开 VpnService、不换 TUN）。空串表示成功。 */
    external fun nativeRotate(): String

    fun rotate(): String = try {
        nativeRotate()
    } catch (e: Throwable) {
        "ERR: " + (e.message ?: e.javaClass.simpleName)
    }

    /** 解析 nativeProbe 的返回；失败返回 null。 */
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

    /** 状态 JSON：{"phase":"connected","code":2,"info":"h3 162.159.198.1:443"} */
    external fun nativeState(): String

    /** 取走并清空自上次调用以来的引擎日志（每行一条）。 */
    external fun nativeLogs(): String

    /** "上行|下行" 字节数。 */
    external fun nativeStats(): String

    /** 注册一台 MASQUE 设备，返回档案 JSON；失败返回 "ERR: …"。要放在 IO 线程调用。 */
    external fun nativeRegister(): String

    /** 生成 X25519 密钥对，返回 "私钥base64|公钥base64"；失败返回 "ERR: …"。 */
    external fun nativeKeyPair(): String

    /** WireGuard 自己的 UDP socket fd（"IPv4fd|IPv6fd"），Kotlin 侧要用 VpnService.protect() 保护它们。 */
    external fun nativeWgFds(): String

    /** 解析 nativeWgFds；失败返回空数组。 */
    fun wgFds(): List<Int> {
        val raw = try {
            nativeWgFds()
        } catch (_: Throwable) {
            return emptyList()
        }
        return raw.split('|').mapNotNull { it.toIntOrNull() }.filter { it > 0 }
    }

    /**
     * 让引擎里的 WireGuard 开始握手。必须在 [wgFds] 都被 VpnService.protect() 之后调用，
     * 否则第一个握手包会被自己的 TUN 吞掉。返回空串表示成功。
     */
    external fun nativeWgStartIO(): String

    fun startWgIO(): String = try {
        nativeWgStartIO()
    } catch (e: Throwable) {
        "ERR: " + (e.message ?: e.javaClass.simpleName)
    }

    /** 解析 nativeKeyPair 的结果；失败返回 null。 */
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

    /** 解析引擎状态。任何异常都折算成 ERROR，调用方不需要再 try。 */
    fun state(): State {
        val raw = try {
            nativeState()
        } catch (_: Throwable) {
            return State(Phase.ERROR, "引擎未加载")
        }
        if (raw.isEmpty()) return State(Phase.IDLE, "")
        return try {
            val o = JSONObject(raw)
            State(Phase.from(o.optString("phase"), o.optInt("code", -1)), o.optString("info"))
        } catch (_: Throwable) {
            // 兼容旧版引擎的 "phase|info" 文本格式
            val i = raw.indexOf('|')
            if (i < 0) State(Phase.from(raw, -1), "") else
                State(Phase.from(raw.substring(0, i), -1), raw.substring(i + 1))
        }
    }

    /** 读取流量计数；失败时返回 0,0，界面显示 0 不影响隧道本身。 */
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
