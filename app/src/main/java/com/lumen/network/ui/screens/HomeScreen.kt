package com.lumen.network.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.lumen.network.ui.components.StatusOrb
import com.lumen.network.ui.components.TopBar
import com.lumen.network.ui.i18n.AppLanguage
import com.lumen.network.ui.i18n.tr
import com.lumen.network.ui.i18n.trf
import com.lumen.network.ui.theme.LocalLumenColors
import kotlinx.coroutines.launch
import java.util.Locale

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
    val busy = state == ConnState.CONNECTING || state == ConnState.PREPARING
    val failed = state == ConnState.ERROR
    val resolvedLanguage = AppLanguage.resolve(s.language)
    val stateColor = when {
        connected -> c.success
        failed -> c.danger
        busy -> c.warning
        else -> c.textSub
    }
    val chipLabel = when {
        connected -> tr("Connected")
        busy -> tr("Connecting…")
        failed -> tr("Connection failed")
        else -> tr("Connect")
    }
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
            .padding(bottom = 108.dp)
    ) {
        Spacer(Modifier.height(18.dp))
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
        Spacer(Modifier.height(16.dp))

        /* ---------- Connection hero ---------- */
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp), tonal = true) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                stateColor.copy(alpha = if (c.isDark) 0.10f else 0.06f),
                                Color.Transparent,
                                c.primary.copy(alpha = if (c.isDark) 0.05f else 0.03f)
                            )
                        )
                    )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(c.surfaceStrong.copy(alpha = 0.55f))
                            .border(1.dp, c.border, RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Dot(stateColor)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            chipLabel,
                            color = c.text,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.2.sp
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    StatusOrb(
                        connected = connected,
                        busy = busy,
                        onClick = { vm.toggleConnection() }
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        statusText,
                        color = if (connected) c.success else if (failed) c.danger else c.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 22.dp)
                    )
                    if (busy && !hint.isNullOrBlank()) {
                        Text(
                            hint!!,
                            color = c.textSub,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 5.dp, start = 24.dp, end = 24.dp)
                        )
                    }
                    if (failed && !lastError.isNullOrBlank()) {
                        Text(
                            lastError!!,
                            color = c.danger,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp)
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TrafficPill(
                            label = "↑",
                            value = formatBytes(tunnel.upBytes),
                            color = c.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                        TrafficPill(
                            label = "↓",
                            value = formatBytes(tunnel.downBytes),
                            color = c.success,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        /* ---------- Network quality ---------- */
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        tr("Network quality"),
                        color = c.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        trf("WARP ↑%s · ↓%s", formatBytes(tunnel.upBytes), formatBytes(tunnel.downBytes)),
                        color = c.textSub,
                        fontSize = 10.sp
                    )
                }
                Spacer(Modifier.height(12.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    MetricTile(
                        label = tr("Latency"),
                        value = if (quality.latencyMs < 0) "—" else "${quality.latencyMs}ms",
                        accent = if (quality.latencyMs in 0..120) c.success else c.warning,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = tr("Loss"),
                        value = if (quality.lossPercent < 0) "—" else "${quality.lossPercent}%",
                        accent = if (quality.lossPercent == 0) c.success else c.warning,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(9.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    MetricTile(
                        label = tr("Speed"),
                        value = if (quality.throughputMbps < 0) "—" else String.format(Locale.US, "%.1fM", quality.throughputMbps),
                        accent = c.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = tr("Exit"),
                        value = if (ip.length > 14) ip.take(12) + "…" else ip,
                        accent = c.primary,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.surfaceStrong.copy(alpha = 0.38f))
                        .border(1.dp, c.border, RoundedCornerShape(14.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Sparkline(samples.map { it.value }, Modifier.fillMaxWidth().height(58.dp))
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        /* ---------- Protocol ---------- */
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Protocol"), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(tr("Switching reconnects"), color = c.textSub, fontSize = 10.sp)
                }
                Spacer(Modifier.height(11.dp))
                ProtocolPicker(s.protocolMode) { scope.launch { vm.applyProtocol(it.key) } }
                Spacer(Modifier.height(10.dp))
                Text(
                    tr("Auto: H3 and H2 are dialed together; the first to answer wins. If both fail, WireGuard is tried in the same process without restarting the app. Manual mode dials only the selected channel."),
                    color = c.textSub,
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        /* ---------- Connection details ---------- */
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Connection details"), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    if (connected) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(c.primary.copy(alpha = 0.14f))
                                .clickable { vm.rotateEndpoint() }
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            Text(tr("Rotate ↻"), color = c.primary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                DetailRow(
                    tr("Endpoint"),
                    endpoint.ifBlank { s.masqueLastGood.ifBlank { s.warpEndpoint }.ifBlank { tr("Auto (lowest latency)") } }
                )
                DetailRow(tr("Data plane"), tr("WARP · MASQUE H3/H2 → WireGuard fallback"))
                DetailRow("DNS", s.dnsServer.ifBlank { tr("Managed by WARP") })
                DetailRow("MTU", trf("%s · auto-probed", mtu))
            }
        }

        Spacer(Modifier.height(14.dp))

        /* ---------- Disclaimer ---------- */
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Row(Modifier.padding(16.dp)) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.warning.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        tint = c.warning,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("Disclaimer"), color = c.warning, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tr("For personal, non-commercial use only, and only where permitted by the laws and regulations of your country or region, your carrier's terms, and Cloudflare's terms of service. Do not use where prohibited. Lumen is an open-source Cloudflare WARP client and is not affiliated with Cloudflare, Inc."),
                        color = c.textSub,
                        fontSize = 10.5.sp,
                        lineHeight = 15.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tr("Provided \"AS IS\", without any express or implied warranty. See the project Disclaimer for full terms."),
                        color = c.textSub,
                        fontSize = 10.sp,
                        lineHeight = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun TrafficPill(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    val c = LocalLumenColors.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(c.surfaceStrong.copy(alpha = 0.42f))
            .border(1.dp, c.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(7.dp))
        Text(value, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MetricTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    val c = LocalLumenColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(c.surfaceStrong.copy(alpha = 0.40f))
            .border(1.dp, c.border, RoundedCornerShape(15.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(6.dp))
            Text(label.uppercase(), color = c.textSub, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
        }
        Spacer(Modifier.height(5.dp))
        Text(value, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    val c = LocalLumenColors.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = c.textSub, fontSize = 12.sp)
        Spacer(Modifier.width(14.dp))
        Text(
            value,
            color = c.text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 2,
            modifier = Modifier.weight(1f)
        )
    }
}
