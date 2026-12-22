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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.network.data.ConnState
import com.lumen.network.data.Keys
import com.lumen.network.data.formatBytes
import com.lumen.network.ui.MainViewModel
import com.lumen.network.ui.components.Dot
import com.lumen.network.ui.components.GlassCard
import com.lumen.network.ui.components.LanguageMenuButton
import com.lumen.network.ui.components.ProtocolPicker
import com.lumen.network.ui.components.Sparkline
import com.lumen.network.ui.components.StatChip
import com.lumen.network.ui.components.StatusOrb
import com.lumen.network.ui.components.TopBar
import com.lumen.network.ui.i18n.AppLanguage
import com.lumen.network.ui.i18n.tr
import com.lumen.network.ui.i18n.trf
import com.lumen.network.ui.theme.LocalLumenColors
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(vm: MainViewModel) {
    val c = LocalLumenColors.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val state by vm.connState.collectAsStateWithLifecycle()
    val tunnel by vm.tunnelTraffic.collectAsStateWithLifecycle()
    val quality by vm.quality.collectAsStateWithLifecycle()
    val samples by vm.samples.collectAsStateWithLifecycle()
    val ip by vm.publicIp.collectAsStateWithLifecycle()
    val lastError by com.lumen.network.core.LumenVpnService.lastError.collectAsStateWithLifecycle()
    val hint by vm.hint.collectAsStateWithLifecycle()
    val endpoint by vm.liveEndpoint.collectAsStateWithLifecycle()
    val mtu by vm.liveMtu.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val connected = state == ConnState.CONNECTED
    val resolvedLanguage = AppLanguage.resolve(s.language)

    val statusText = when (state) {
        ConnState.CONNECTED -> tr("Connected · WARP full tunnel, traffic encrypted")
        ConnState.CONNECTING, ConnState.PREPARING -> tr("Establishing secure connection…")
        ConnState.ERROR -> tr("Connection failed, please retry")
        ConnState.IDLE -> tr("Tap the button to connect to WARP")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar(
            title = "Lumen",
            subtitle = tr("One-tap connect, no setup required"),
            badge = "WARP",
            trailing = {
                LanguageMenuButton(
                    selectedKey = s.language,
                    resolvedLabel = resolvedLanguage.endonym,
                    onPick = { key -> scope.launch { vm.update(Keys.language, key) } }
                )
            }
        )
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
                trf(
                    "WARP ↑%s · ↓%s",
                    formatBytes(tunnel.upBytes), formatBytes(tunnel.downBytes)
                ),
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
                        tr("Latency"), if (quality.latencyMs < 0) "—" else "${quality.latencyMs}ms",
                        if (quality.latencyMs in 0..120) c.success else c.text
                    )
                    StatChip(tr("Loss"), if (quality.lossPercent < 0) "—" else "${quality.lossPercent}%", if (quality.lossPercent == 0) c.success else c.warning)
                    StatChip(tr("Speed"), if (quality.throughputMbps < 0) "—" else String.format(java.util.Locale.US, "%.1fM", quality.throughputMbps), c.tertiary)
                    StatChip(tr("Exit"), if (ip.length > 10) ip.take(7) + "…" else ip, c.primary)
                }
                Spacer(Modifier.height(14.dp))
                Sparkline(samples.map { it.value }, Modifier.fillMaxWidth().height(44.dp))
            }
        }

        Spacer(Modifier.height(18.dp))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Column(Modifier.padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(tr("Protocol"), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(tr("Switching reconnects"), color = c.textSub, fontSize = 11.sp)
                }
                Spacer(Modifier.height(12.dp))
                ProtocolPicker(s.protocolMode) { scope.launch { vm.applyProtocol(it.key) } }
                Spacer(Modifier.height(10.dp))
                Text(
                    tr("Auto: H3 and H2 are dialed together; the first to answer wins. If both fail, WireGuard is tried in the same process without restarting the app. Manual mode dials only the selected channel."),
                    color = c.textSub, fontSize = 11.sp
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

                    Text(tr("Connection details"), color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    if (connected) {
                        Text(
                            tr("Rotate ↻"),
                            color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clickable { vm.rotateEndpoint() }
                                .padding(start = 12.dp, top = 4.dp, bottom = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                DetailRow(
                    tr("Endpoint"),
                    endpoint.ifBlank { s.masqueLastGood.ifBlank { s.warpEndpoint }.ifBlank { tr("Auto (lowest latency)") } }
                )
                DetailRow(tr("Data plane"), tr("WARP · MASQUE H3/H2 → WireGuard fallback"))
                DetailRow("DNS", s.dnsServer.ifBlank { tr("Managed by WARP") })
                DetailRow("MTU", trf("%s · auto-probed", mtu))
            }
        }


        Spacer(Modifier.height(18.dp))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Column(Modifier.padding(18.dp)) {
                Text(tr("Disclaimer"), color = c.warning, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    tr("For personal, non-commercial use only, and only where permitted by the laws and regulations of your country or region, your carrier's terms, and Cloudflare's terms of service. Do not use where prohibited. Lumen is an open-source Cloudflare WARP client and is not affiliated with Cloudflare, Inc."),
                    color = c.textSub, fontSize = 11.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    tr("Provided \"AS IS\", without any express or implied warranty. See the project Disclaimer for full terms."),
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
