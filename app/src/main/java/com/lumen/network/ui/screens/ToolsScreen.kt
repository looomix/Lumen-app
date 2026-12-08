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
import com.lumen.network.ui.components.EmptyHint
import com.lumen.network.ui.components.GlassCard
import com.lumen.network.ui.components.Segmented
import com.lumen.network.ui.components.Sparkline
import com.lumen.network.ui.components.StatChip
import com.lumen.network.ui.components.TopBar
import com.lumen.network.ui.theme.LocalLumenColors

@Composable
fun ToolsScreen(vm: MainViewModel) {
    var tab by remember { mutableStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(20.dp))
        TopBar("工具箱", "连接质量、网络自检与本地日志")
        Spacer(Modifier.height(14.dp))
        Segmented(listOf("诊断", "日志"), tab, { tab = it }, Modifier.padding(horizontal = 20.dp))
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
                    Text("网络自检", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "四项验证：基础网络、DNS 解析、境外站点、WARP 隧道。全部通过才说明这条通道真的能用。",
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
                            Text(item.name, color = c.text, fontSize = 13.sp, modifier = Modifier.width(104.dp))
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
                            if (checking) "正在检测…" else "开始自检",
                            color = c.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text("网络质量", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatChip("延迟", if (q.latencyMs < 0) "—" else "${q.latencyMs}ms", c.success)
                        StatChip("抖动", "${q.jitterMs}ms", c.primary)
                        StatChip("丢包", "${q.lossPercent}%", c.warning)
                        StatChip("下载", String.format("%.1fM", q.throughputMbps), c.tertiary)
                    }
                    Spacer(Modifier.height(18.dp))
                    Sparkline(samples.map { it.value }, Modifier.fillMaxWidth().height(90.dp))
                    Spacer(Modifier.height(16.dp))
                    Box(
                        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(13.dp))
                            .background(c.primary.copy(alpha = 0.2f)).clickable { vm.refreshQuality() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("重新检测", color = c.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text("连接信息", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(10.dp))
                    InfoLine("当前出口 IP", ip)
                    InfoLine(
                        "隧道流量",
                        "↑${formatTraffic(tunnel.upBytes)} ↓${formatTraffic(tunnel.downBytes)}"
                    )
                    InfoLine("数据面", "MASQUE H3 / H2 → WireGuard 兜底（Cloudflare）")
                    InfoLine("检测方式", "本地加密探测，不上传数据")
                    InfoLine("隐私承诺", "无分析、无遥测、日志本地脱敏")
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

private fun formatTraffic(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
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
                Text("${logs.size} 条本地日志", color = c.textSub, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "导出", color = c.primary, fontSize = 12.sp,
                        modifier = Modifier.clickable { vm.shareLogs(context) }
                    )
                    Spacer(Modifier.width(16.dp))
                    Text("清空", color = c.primary, fontSize = 12.sp, modifier = Modifier.clickable { vm.clearLogs() })
                }
            }
        }
        if (logs.isEmpty()) item { EmptyHint("暂无日志。连接后会显示脱敏后的运行状态。") }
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
