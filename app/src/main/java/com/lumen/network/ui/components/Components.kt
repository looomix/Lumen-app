package com.lumen.network.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumen.network.data.Protocol
import com.lumen.network.ui.i18n.AppLanguage
import com.lumen.network.ui.i18n.tr
import com.lumen.network.ui.theme.LocalLumenColors

@Composable
fun AuroraBackground(modifier: Modifier = Modifier) {
    val c = LocalLumenColors.current
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRect(color = c.bg)
        listOf(
            Triple(Offset(w * 0.14f, h * 0.06f), c.primary, w * 0.75f),
            Triple(Offset(w * 0.92f, h * 0.22f), c.secondary, w * 0.62f),
            Triple(Offset(w * 0.62f, h * 0.72f), c.tertiary, w * 0.55f)
        ).forEach { (center, color, radius) ->
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = if (c.isDark) 0.20f else 0.13f), Color.Transparent),
                    center = center,
                    radius = radius
                ),
                center = center,
                radius = radius
            )
        }
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    corner: Dp = 22.dp,
    content: @Composable () -> Unit
) {
    val c = LocalLumenColors.current
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(corner),
        colors = CardDefaults.cardColors(
            containerColor = if (tonal) c.surfaceStrong.copy(alpha = 0.72f) else c.surface.copy(alpha = if (c.isDark) 0.66f else 0.86f)
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.border),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) { content() }
}

@Composable
fun SectionTitle(title: String) {
    val c = LocalLumenColors.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun StatusOrb(
    connected: Boolean,
    busy: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = LocalLumenColors.current
    val context = LocalContext.current
    val reduceMotion = remember {
        runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
    val infinite = rememberInfiniteTransition(label = "orb")
    val animatedPulse by infinite.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Restart),
        label = "pulse"
    )
    val pulse = if (reduceMotion) 0f else animatedPulse
    val size = 214.dp
    val actionLabel = if (connected || busy) tr("Disconnect") else tr("Connect")

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size)) {
            val center = Offset(this.size.width / 2, this.size.height / 2)
            for (i in 0..2) {
                drawCircle(
                    color = (if (connected) c.success else c.primary).copy(alpha = 0.16f),
                    radius = this.size.minDimension / 2 - 8.dp.toPx() - i * 12.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
            if (connected || busy) {
                drawCircle(
                    color = (if (connected) c.success else c.primary).copy(alpha = 0.45f * (1 - pulse)),
                    radius = (this.size.minDimension / 2 - 10.dp.toPx()) * (0.72f + pulse * 0.28f),
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }
        Box(
            modifier = Modifier
                .size(146.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            if (connected) c.success else c.primary,
                            if (connected) c.tertiary else c.secondary
                        )
                    )
                )
                .semantics {
                    contentDescription = actionLabel
                    role = Role.Button
                }
                .clickable(role = Role.Button) { onClick() },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(130.dp)
                    .clip(CircleShape)
                    .background(c.bgElevated.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.PowerSettingsNew,
                    contentDescription = null,
                    tint = if (connected) c.success else c.primary,
                    modifier = Modifier.size(44.dp)
                )
            }
        }
    }
}

@Composable
fun StatChip(label: String, value: String, color: Color? = null) {
    val c = LocalLumenColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color ?: c.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(label, color = c.textSub, fontSize = 11.sp)
    }
}

@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalLumenColors.current
    val scrollable = options.size > 4 || options.any { it.length > 7 }
    val bar = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(14.dp))
        .background(c.surfaceStrong.copy(alpha = 0.7f))
        .padding(4.dp)

    @Composable
    fun RowScope.Chip(index: Int, label: String) {
        val active = index == selected
        Box(
            modifier = Modifier
                .then(if (scrollable) Modifier.widthIn(min = 92.dp) else Modifier.weight(1f))
                .height(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (active) c.primary.copy(alpha = 0.24f) else Color.Transparent)
                .border(1.dp, if (active) c.primary.copy(alpha = 0.6f) else Color.Transparent, RoundedCornerShape(11.dp))
                .clickable { onSelect(index) },
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = if (active) c.text else c.textSub, fontSize = 12.sp, maxLines = 1, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
        }
    }

    if (scrollable) {
        Row(
            modifier.then(bar).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEachIndexed { i, label -> Chip(i, label) }
        }
    } else {
        Row(modifier.then(bar), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEachIndexed { i, label -> Chip(i, label) }
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = LocalLumenColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = c.textSub, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = c.primary,
                uncheckedTrackColor = c.surfaceStrong
            )
        )
    }
}

@Composable
fun Sparkline(values: List<Double>, modifier: Modifier = Modifier, color: Color? = null) {
    val c = LocalLumenColors.current
    val line = color ?: c.tertiary
    Canvas(modifier = modifier) {
        if (values.size < 2) return@Canvas
        val max = (values.maxOrNull() ?: 1.0).toFloat().coerceAtLeast(1f)
        val min = (values.minOrNull() ?: 0.0).toFloat()
        val span = (max - min).coerceAtLeast(1f)
        val stepX = size.width / (values.size - 1)
        val points = values.mapIndexed { i, v ->
            val normalized = ((v.toFloat() - min) / span).coerceIn(0f, 1f)
            Offset(i * stepX, size.height - (normalized * size.height * 0.82f + size.height * 0.09f))
        }
        for (i in 0 until points.size - 1) {
            drawLine(line, points[i], points[i + 1], strokeWidth = 2.dp.toPx())
        }
        drawLine(
            color = c.border,
            start = Offset(0f, size.height),
            end = Offset(size.width, size.height),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f))
        )
    }
}

@Composable
fun TopBar(
    title: String,
    subtitle: String,
    badge: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val c = LocalLumenColors.current
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(c.primary, c.secondary))),
                contentAlignment = Alignment.Center
            ) {
                Text("L", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Spacer(Modifier.width(10.dp))
            Text(title, color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            if (badge != null) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.primary.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(badge, color = c.primary, fontSize = 10.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            if (trailing != null) trailing()
        }
        Text(subtitle, color = c.textSub, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun LanguageMenuButton(
    selectedKey: String,
    resolvedLabel: String,
    onPick: (String) -> Unit
) {
    val c = LocalLumenColors.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(c.surfaceStrong)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .clickable { expanded = true }
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("🌐", fontSize = 12.sp)
            Spacer(Modifier.width(5.dp))
            Text(
                resolvedLabel,
                color = c.text,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
            Spacer(Modifier.width(4.dp))
            Text("⌄", color = c.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .background(c.surface)
                .heightIn(max = 420.dp)
        ) {
            AppLanguage.entries.forEach { lang ->
                val isCurrent = lang.key == selectedKey
                val label = if (lang == AppLanguage.SYSTEM) tr("Follow system") else lang.endonym
                DropdownMenuItem(
                    text = {
                        Text(
                            label,
                            color = if (isCurrent) c.primary else c.text,
                            fontSize = 13.sp,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    trailingIcon = {
                        if (isCurrent) Text("✓", color = c.primary, fontSize = 13.sp)
                    },
                    onClick = {
                        expanded = false
                        onPick(lang.key)
                    }
                )
            }
        }
    }
}

@Composable
fun ProtocolPicker(current: Protocol, onPick: (Protocol) -> Unit) {
    val c = LocalLumenColors.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(c.surfaceStrong)
                .border(1.dp, c.border, RoundedCornerShape(14.dp))
                .clickable { expanded = true }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(tr(current.label), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                Text(tr(current.detail), color = c.textSub, fontSize = 11.sp)
            }
            Text("⌄", color = c.primary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(c.surface)
        ) {
            Protocol.entries.forEach { p ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                tr(p.label),
                                color = if (p == current) c.primary else c.text,
                                fontSize = 14.sp,
                                fontWeight = if (p == current) FontWeight.SemiBold else FontWeight.Normal
                            )
                            Text(tr(p.detail), color = c.textSub, fontSize = 11.sp)
                        }
                    },
                    trailingIcon = {
                        if (p == current) Text("✓", color = c.primary, fontSize = 14.sp)
                    },
                    onClick = {
                        expanded = false
                        onPick(p)
                    }
                )
            }
        }
    }
}

@Composable
fun Dot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(7.dp).clip(CircleShape).background(color))
}

@Composable
fun EmptyHint(text: String) {
    val c = LocalLumenColors.current
    Text(
        text,
        color = c.textSub,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(24.dp)
    )
}
