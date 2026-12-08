package com.lumen.network.core

/**
 * Go 引擎门面（MASQUE H3/H2）。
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

    /** 库是否加载成功。没加载成功时调用任何 native 方法都会直接崩，必须先看这个。 */
    val available: Boolean = try {
        System.loadLibrary("lumenengine")
        true
    } catch (_: Throwable) {
        false
    }

    /**
     * 启动隧道。
     * @param mode auto（先 H3 后 H2）/ h3 / h2
     * @return 空串表示已启动，非空串是失败原因
     */
    external fun nativeStart(
        tunFd: Int,
        mtu: Int,
        mode: String,
        profileJson: String,
        udpFd: Int,
        tcpFd: Int,
        overrideHost: String
    ): String

    external fun nativeStop()

    /** "idle" / "connecting|…" / "connected|h2 162.159.198.2" / "error|原因" */
    external fun nativeState(): String

    /** 取走并清空自上次调用以来的引擎日志（每行一条）。 */
    external fun nativeLogs(): String

    /** "上行|下行" 字节数。 */
    external fun nativeStats(): String

    /** 注册一台 MASQUE 设备，返回档案 JSON；失败返回 "ERR: …"。要放在 IO 线程调用。 */
    external fun nativeRegister(): String

    external fun nativeLastGood(): String

    data class State(val phase: String, val info: String) {
        val connected: Boolean get() = phase == "connected"
        val failed: Boolean get() = phase == "error"
    }

    fun state(): State {
        val raw = try {
            nativeState()
        } catch (_: Throwable) {
            return State("error", "引擎未加载")
        }
        val i = raw.indexOf('|')
        return if (i < 0) State(raw, "") else State(raw.substring(0, i), raw.substring(i + 1))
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
