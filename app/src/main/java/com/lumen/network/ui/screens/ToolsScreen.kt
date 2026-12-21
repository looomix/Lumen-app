package com.lumen.network.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.network.ui.CheckState
import com.lumen.network.ui.MainViewModel
import com.lumen.network.data.formatBytes
import com.lumen.network.ui.components.EmptyHint
import com.lumen.network.ui.components.GlassCard
import com.lumen.network.ui.components.Segmented
import com.lumen.network.ui.components.Sparkline
import com.lumen.network.ui.components.StatChip
import com.lumen.network.ui.components.TopBar
import com.lumen.network.ui.i18n.tr
import com.lumen.network.ui.i18n.trf
import com.lumen.network.ui.theme.LocalLumenColors

@Composable
fun ToolsScreen(vm: MainViewModel) {
    var tab by remember { mutableStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(20.dp))
        TopBar(tr("Tools"), tr("Connection quality, self-test and local logs"))
        Spacer(Modifier.height(14.dp))
        Segmented(listOf(tr("Diagnostics"), tr("Logs")), tab, { tab = it }, Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(14.dp))
        when (tab) {
            0 -> DiagnosticsTab(vm)
            else -> LogsTab(vm)
        }
    }
}

@Composable
private fun DiagnosticsTab(vm: MainViewModel) {
    val c = LocalLumenColors.current
    val q by vm.quality.collectAsStateWithLifecycle()
    val samples by vm.samples.collectAsStateWithLifecycle()
    val ip by vm.publicIp.collectAsStateWithLifecycle()
    val tunnel by vm.tunnelTraffic.collectAsStateWithLifecycle()
    val checks by vm.checks.collectAsStateWithLifecycle()
    val checking by vm.checking.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text(tr("Connectivity self-test"), color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tr("Four checks: base network, DNS resolution, Google reachability, and the WARP tunnel. Only when all pass is the path actually usable."),
                        color = c.textSub, fontSize = 11.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    checks.forEach { item ->
                        val (color, mark) = when (item.state) {
                            CheckState.PASS -> c.success to "✓"
                            CheckState.FAIL -> c.danger to "✕"
                            CheckState.SKIP -> c.textSub to "—"
                            CheckState.RUNNING -> c.primary to "…"
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                mark, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(20.dp)
                            )
                            Text(tr(item.name), color = c.text, fontSize = 13.sp, modifier = Modifier.width(104.dp))
                            Text(
                                item.detail, color = color, fontSize = 11.sp,
                                modifier = Modifier.weight(1f), maxLines = 2
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Box(
                        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(13.dp))
                            .background(if (checking) c.surfaceStrong else c.primary.copy(alpha = 0.2f))
                            .clickable(enabled = !checking) { vm.runSelfTest() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (checking) tr("Checking…") else tr("Run self-test"),
                            color = c.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text(tr("Network quality"), color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatChip(tr("Latency"), if (q.latencyMs < 0) "—" else "${q.latencyMs}ms", c.success)
                        StatChip(tr("Jitter"), "${q.jitterMs}ms", c.primary)
                        StatChip(tr("Loss"), "${q.lossPercent}%", c.warning)
                        StatChip(tr("Download"), String.format(java.util.Locale.US, "%.1fM", q.throughputMbps), c.tertiary)
                    }
                    Spacer(Modifier.height(18.dp))
                    Sparkline(samples.map { it.value }, Modifier.fillMaxWidth().height(90.dp))
                    Spacer(Modifier.height(16.dp))
                    Box(
                        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(13.dp))
                            .background(c.primary.copy(alpha = 0.2f)).clickable { vm.refreshQuality() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(tr("Refresh"), color = c.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text(tr("Connection info"), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(10.dp))
                    InfoLine(tr("Current exit IP"), ip)
                    InfoLine(
                        tr("Tunnel traffic"),
                        "↑${formatBytes(tunnel.upBytes)} ↓${formatBytes(tunnel.downBytes)}"
                    )
                    InfoLine(tr("Data plane"), tr("MASQUE H3 / H2 → WireGuard fallback (Cloudflare)"))
                    InfoLine(tr("Probe method"), tr("Local encrypted probes; no data uploaded"))
                    InfoLine(tr("Privacy"), tr("No analytics, no telemetry, logs redacted locally"))
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    val c = LocalLumenColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = c.textSub, fontSize = 12.sp)
        Text(value, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun LogsTab(vm: MainViewModel) {
    val c = LocalLumenColors.current
    val logs by vm.logs.logs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(trf("%d local log entries", logs.size), color = c.textSub, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr("Export"), color = c.primary, fontSize = 12.sp,
                        modifier = Modifier.clickable { vm.shareLogs(context) }
                    )
                    Spacer(Modifier.width(16.dp))
                    Text(tr("Clear"), color = c.primary, fontSize = 12.sp, modifier = Modifier.clickable { vm.clearLogs() })
                }
            }
        }
        if (logs.isEmpty()) item { EmptyHint(tr("No logs yet. Redacted runtime status appears after connecting.")) }
        items(logs, key = { it.id }) { log ->
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(6.dp).clip(RoundedCornerShape(3.dp))
                                .background(if (log.level == "ERROR") c.danger else if (log.level == "WARN") c.warning else c.success)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(log.tag, color = c.primary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text(java.text.SimpleDateFormat("HH:mm:ss").format(log.time), color = c.textSub, fontSize = 10.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(log.message, color = c.text, fontSize = 12.sp)
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}
