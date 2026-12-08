package com.lumen.network.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.network.data.ChannelKind
import com.lumen.network.data.ConnState
import com.lumen.network.data.formatBytes
import com.lumen.network.ui.MainViewModel
import com.lumen.network.ui.components.Dot
import com.lumen.network.ui.components.GlassCard
import com.lumen.network.ui.components.SectionTitle
import com.lumen.network.ui.components.Sparkline
import com.lumen.network.ui.components.StatChip
import com.lumen.network.ui.components.StatusOrb
import com.lumen.network.ui.components.TopBar
import com.lumen.network.ui.theme.LocalLumenColors

/**
 * 首页：一个按钮、一条通道、一组实时数据。
 *
 * 这里是唯一需要用户操作的地方——点一下就连接，其它都是读取状态。
 */
@Composable
fun HomeScreen(vm: MainViewModel) {
    val c = LocalLumenColors.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val state by vm.connState.collectAsStateWithLifecycle()
    val tunnel by vm.tunnelTraffic.collectAsStateWithLifecycle()
    val quality by vm.quality.collectAsStateWithLifecycle()
    val samples by vm.samples.collectAsStateWithLifecycle()
    val ip by vm.publicIp.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()
    val lastError by com.lumen.network.core.LumenVpnService.lastError.collectAsStateWithLifecycle()
    val hint by vm.hint.collectAsStateWithLifecycle()
    val endpoint by vm.liveEndpoint.collectAsStateWithLifecycle()
    val mtu by vm.liveMtu.collectAsStateWithLifecycle()

    val connected = state == ConnState.CONNECTED
    val activeChannel = channels.firstOrNull { it.kind == ChannelKind.WARP_WG && it.enabled }

    val statusText = when (state) {
        ConnState.CONNECTED -> "已连接 · WARP 全流量，可访问境外站点"
        ConnState.CONNECTING, ConnState.PREPARING -> "正在建立安全连接…"
        ConnState.ERROR -> "连接失败，请重试"
        ConnState.IDLE -> "点击中央按钮建立 WARP 连接"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("Lumen", "一键连接，无需设置", badge = "WARP")
        Spacer(Modifier.height(14.dp))

        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            StatusOrb(
                connected = connected,
                busy = state == ConnState.CONNECTING || state == ConnState.PREPARING,
                onClick = { vm.toggleConnection() }
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (connected) c.success else if (state == ConnState.ERROR) c.danger else c.textSub)
                Spacer(Modifier.width(8.dp))
                Text(statusText, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            if ((state == ConnState.CONNECTING || state == ConnState.PREPARING) && !hint.isNullOrBlank()) {
                Text(
                    hint!!, color = c.textSub, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 5.dp, start = 24.dp, end = 24.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            Text(
                "WARP 上行 ↑${formatBytes(tunnel.upBytes)} · 下行 ↓${formatBytes(tunnel.downBytes)}",
                color = if (connected) c.success else c.textSub, fontSize = 11.sp,
                modifier = Modifier.padding(top = 5.dp)
            )
            if (state == ConnState.ERROR && !lastError.isNullOrBlank()) {
                Text(
                    lastError!!, color = c.danger, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Column(Modifier.padding(18.dp)) {
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    StatChip(
                        "延迟", if (quality.latencyMs < 0) "—" else "${quality.latencyMs}ms",
                        if (quality.latencyMs in 0..120) c.success else c.text
                    )
                    StatChip("丢包", if (quality.lossPercent < 0) "—" else "${quality.lossPercent}%", if (quality.lossPercent == 0) c.success else c.warning)
                    StatChip("速度", if (quality.throughputMbps < 0) "—" else String.format(java.util.Locale.US, "%.1fM", quality.throughputMbps), c.tertiary)
                    StatChip("出口", if (ip.length > 10) ip.take(7) + "…" else ip, c.primary)
                }
                Spacer(Modifier.height(14.dp))
                Sparkline(samples.map { it.value }, Modifier.fillMaxWidth().height(44.dp))
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionTitle("当前通道")
        Spacer(Modifier.height(10.dp))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🌐", fontSize = 28.sp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        activeChannel?.name ?: "WARP · 自动选路",
                        color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        activeChannel?.let { "${it.kind.label} · ${it.statusLabel}" } ?: "智能通道 · Cloudflare",
                        color = c.textSub, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp)
                    )
                }
                Text(
                    if (connected) "运行中" else "待连接",
                    color = if (connected) c.success else c.textSub, fontSize = 11.sp
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Column(Modifier.padding(18.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 这里不要用 SectionTitle：它内部是 fillMaxWidth 的 Row，
                    // 放进 SpaceBetween 的外层 Row 会把标题撑满整行、把「换入口」
                    // 挤出卡片，并且把整行高度抬到一百多 dp。
                    Text("连接详情", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    if (connected) {
                        Text(
                            "换入口 ↻",
                            color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clickable { vm.rotateEndpoint() }
                                .padding(start = 12.dp, top = 4.dp, bottom = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                DetailRow(
                    "通道入口",
                    endpoint.ifBlank { s.masqueLastGood.ifBlank { s.warpEndpoint }.ifBlank { "自动选择（最优延迟）" } }
                )
                DetailRow("数据面", "WARP · MASQUE H3/H2 → WireGuard 兜底")
                DetailRow("DNS", s.dnsServer.ifBlank { "由 WARP 托管" })
                DetailRow("MTU", "$mtu · 自动探测")
            }
        }

        // 免责声明常驻首页底部：不折叠、不需要点开，任何一次连接前都能看到。
        Spacer(Modifier.height(18.dp))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Column(Modifier.padding(18.dp)) {
                Text("免责声明", color = c.warning, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Lumen 是一个开源的 Cloudflare WARP 客户端，只负责把本机流量转发到 Cloudflare 的出口，" +
                        "不提供、不运营任何代理服务或网络接入服务。请仅在遵守所在地法律法规、运营商条款与 Cloudflare 服务条款的前提下使用；" +
                        "因使用本软件产生的一切后果由使用者自行承担。",
                    color = c.textSub, fontSize = 11.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "软件按“现状”提供，不附带任何明示或暗示的担保。完整条款见项目 README 的「免责声明」章节。",
                    color = c.textSub, fontSize = 10.sp
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    val c = LocalLumenColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = c.textSub, fontSize = 12.sp)
        Text(value, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
