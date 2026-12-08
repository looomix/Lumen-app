package com.lumen.network.core

import com.lumen.network.data.WarpProfile
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * WARP 连接器：把一个候选端点真正立起来，并验证「隧道里能跑通一次完整 TLS 握手」。
 *
 * 为什么不在这里连着试多个端点：实测这台机器上 TUN 一旦断开，
 * 系统会立刻把 VpnService 收走，同一次连接里换端点等于自杀。
 * 所以一次只试一个端点，换端点交给「重开服务 + 游标推进」，
 * 由界面侧的自动重试串成一条阶梯。
 */
object WarpConnector {

    /** 单个端点的总预算：握手 + 若干次探测。 */
    private const val ATTEMPT_BUDGET_MS = 10_000L

    /** 单次 TLS 探测超时。境外 TLS 抖动时 4s 比 1s 靠谱得多。 */
    private const val PROBE_TIMEOUT_MS = 4_000

    data class Outcome(val endpoint: WarpEndpoint, val firstPacketMs: Int)

    /** 用户在探测过程中点了断开：不当作连接失败上报。 */
    class Cancelled : Exception("连接已取消")

    /**
     * 把 [endpoint] 设成当前隧道并验证数据面。
     *
     * 成功时隧道保持 UP，调用方不要再 setState(DOWN)；
     * 失败时抛异常，隧道由调用方统一收拾。
     *
     * @param cancelled 探测循环里检查，用于支持「连接中直接断开」
     */
    suspend fun connect(
        engine: GoBackend,
        tunnel: Tunnel,
        profile: WarpProfile,
        endpoint: WarpEndpoint,
        onLog: (String, String, String) -> Unit,
        cancelled: () -> Boolean = { false }
    ): Outcome = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        try {
            val config = WarpClient.toConfig(profile, endpoint)
            engine.setState(tunnel, Tunnel.State.UP, config)
            val firstPacket = probe(ATTEMPT_BUDGET_MS, cancelled)
            if (firstPacket >= 0) {
                onLog("INFO", "WARP", "端点可用 · ${endpoint.label} · 首包 ${firstPacket}ms")
                return@withContext Outcome(endpoint, firstPacket)
            }
            val spent = System.currentTimeMillis() - startedAt
            onLog("WARN", "WARP", "${endpoint.label} 无首包（${spent}ms）")
            throw IllegalStateException("${endpoint.label} 无首包（${spent}ms）")
        } catch (e: Cancelled) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            val reason = e.message ?: e.javaClass.simpleName
            onLog("WARN", "WARP", "${endpoint.label} 握手失败：$reason")
            throw IllegalStateException("${endpoint.label} 握手失败：$reason", e)
        }
    }

    /**
     * 数据面验证：在隧道里对 Cloudflare 的 1.1.1.1:443 做一次完整 TLS 握手，成功才算通。
     *
     * 不用「发个 UDP DNS 包」做判据：那种小包在坏链路上也可能通，
     * 结果就是界面显示已连接、浏览器却打不开网页。TLS 握手会真发几百字节，
     * 能顺带暴露「小包通、大包被吞」这类 MTU / 链路问题。
     *
     * @return 首包耗时（ms），失败返回 -1
     */
    private suspend fun probe(budgetMs: Long, cancelled: () -> Boolean): Int {
        val startedAt = System.currentTimeMillis()
        while (true) {
            if (cancelled()) throw Cancelled()
            val remaining = budgetMs - (System.currentTimeMillis() - startedAt)
            if (remaining <= 500) return -1
            val timeout = minOf(PROBE_TIMEOUT_MS.toLong(), remaining).toInt()

            if (NetworkProbe.tunnelTlsProbe(timeout)) {
                return (System.currentTimeMillis() - startedAt).toInt()
            }
            delay(120)
        }
    }
}
