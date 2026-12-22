package com.lumen.network.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.outlined.Language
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumen.network.R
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
        // Soft colour field
        listOf(
            Triple(Offset(w * 0.08f, h * 0.02f), c.primary, w * 0.88f),
            Triple(Offset(w * 0.98f, h * 0.24f), c.secondary, w * 0.70f),
            Triple(Offset(w * 0.58f, h * 0.80f), c.tertiary, w * 0.64f)
        ).forEachIndexed { index, (center, color, radius) ->
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        color.copy(alpha = if (c.isDark) (if (index == 0) 0.20f else 0.14f) else 0.10f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                ),
                center = center,
                radius = radius
            )
        }
        // Fine concentric arcs for depth
        val arcColor = c.text.copy(alpha = if (c.isDark) 0.035f else 0.045f)
        for (i in 1..4) {
            drawCircle(
                color = arcColor,
                radius = w * (0.42f + i * 0.13f),
                center = Offset(w * 0.86f, h * 0.12f),
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    corner: Dp = 24.dp,
    content: @Composable () -> Unit
) {
    val c = LocalLumenColors.current
    val shape = RoundedCornerShape(corner)
    val top = if (tonal) c.surfaceStrong.copy(alpha = if (c.isDark) 0.82f else 0.96f)
    else c.surface.copy(alpha = if (c.isDark) 0.78f else 0.92f)
    val bottom = if (tonal) c.surfaceStrong.copy(alpha = if (c.isDark) 0.62f else 0.88f)
    else c.bgElevated.copy(alpha = if (c.isDark) 0.70f else 0.88f)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(top, bottom)))
            .border(1.dp, c.border, shape)
    ) { content() }
}

@Composable
fun SectionTitle(title: String) {
    val c = LocalLumenColors.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(width = 3.dp, height = 16.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Brush.verticalGradient(listOf(c.primary, c.secondary)))
        )
        Spacer(Modifier.width(9.dp))
        Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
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
        animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Restart),
        label = "pulse"
    )
    val pulse = if (reduceMotion) 0f else animatedPulse
    val size = 224.dp
    val accentA = if (connected) c.success else c.primary
    val accentB = if (connected) c.tertiary else c.secondary
    val actionLabel = if (connected || busy) tr("Disconnect") else tr("Connect")

    // The whole orb surface (including the outer halo) is clickable so the first tap always registers.
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .semantics {
                contentDescription = actionLabel
                role = Role.Button
            }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2, this.size.height / 2)
            val radius = this.size.minDimension / 2
            // Ambient glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accentA.copy(alpha = if (c.isDark) 0.26f else 0.18f), Color.Transparent),
                    center = center, radius = radius
                ),
                radius = radius, center = center
            )
            // Static orbit rings
            for (i in 0..2) {
                drawCircle(
                    color = accentA.copy(alpha = 0.18f - i * 0.035f),
                    radius = radius - 8.dp.toPx() - i * 13.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
            // Live pulse ring
            if (connected || busy) {
                drawCircle(
                    color = accentA.copy(alpha = 0.52f * (1 - pulse)),
                    radius = (radius - 10.dp.toPx()) * (0.70f + pulse * 0.30f),
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
            if (busy) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(Color.Transparent, accentA, accentB, Color.Transparent)),
                    startAngle = -90f,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(center.x - (radius - 7.dp.toPx()), center.y - (radius - 7.dp.toPx())),
                    size = androidx.compose.ui.geometry.Size((radius - 7.dp.toPx()) * 2, (radius - 7.dp.toPx()) * 2),
                    style = Stroke(width = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                )
            }
        }

        // Outer gradient body
        Box(
            modifier = Modifier
                .size(154.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(accentA, accentB)))
                .border(
                    1.dp,
                    Brush.linearGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent)),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            // Recessed glass core
            Box(
                modifier = Modifier
                    .size(134.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(c.surfaceStrong.copy(alpha = 0.98f), c.bgElevated.copy(alpha = 0.96f))
                        )
                    )
                    .border(1.dp, accentA.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(92.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(accentA.copy(alpha = 0.18f), Color.Transparent),
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.PowerSettingsNew,
                        contentDescription = null,
                        tint = accentA,
                        modifier = Modifier.size(48.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun StatChip(label: String, value: String, color: Color? = null) {
    val c = LocalLumenColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            color = color ?: c.text,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Spacer(Modifier.height(3.dp))
        Text(
            label.uppercase(),
            color = c.textSub,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp,
            maxLines = 1
        )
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
        .clip(RoundedCornerShape(16.dp))
        .background(c.surfaceStrong.copy(alpha = 0.55f))
        .border(1.dp, c.border, RoundedCornerShape(16.dp))
        .padding(4.dp)

    @Composable
    fun RowScope.Chip(index: Int, label: String) {
        val active = index == selected
        Box(
            modifier = Modifier
                .then(if (scrollable) Modifier.widthIn(min = 92.dp) else Modifier.weight(1f))
                .height(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (active) Brush.linearGradient(listOf(c.primary.copy(alpha = 0.28f), c.secondary.copy(alpha = 0.18f)))
                    else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                )
                .border(
                    1.dp,
                    if (active) c.primary.copy(alpha = 0.45f) else Color.Transparent,
                    RoundedCornerShape(12.dp)
                )
                .clickable { onSelect(index) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                label,
                color = if (active) c.text else c.textSub,
                fontSize = 12.sp,
                maxLines = 1,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
            )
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
        // Baseline grid
        for (i in 1..2) {
            val y = size.height * i / 3f
            drawLine(
                color = c.border,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 7f))
            )
        }
        if (values.size < 2) return@Canvas
        val max = (values.maxOrNull() ?: 1.0).toFloat().coerceAtLeast(1f)
        val min = (values.minOrNull() ?: 0.0).toFloat()
        val span = (max - min).coerceAtLeast(1f)
        val stepX = size.width / (values.size - 1)
        val points = values.mapIndexed { i, v ->
            val normalized = ((v.toFloat() - min) / span).coerceIn(0f, 1f)
            Offset(i * stepX, size.height - (normalized * size.height * 0.78f + size.height * 0.10f))
        }
        // Soft area fill
        val area = Path().apply {
            moveTo(points.first().x, size.height)
            points.forEach { lineTo(it.x, it.y) }
            lineTo(points.last().x, size.height)
            close()
        }
        drawPath(
            path = area,
            brush = Brush.verticalGradient(listOf(line.copy(alpha = 0.30f), Color.Transparent))
        )
        // Smooth stroke
        for (i in 0 until points.size - 1) {
            drawLine(
                color = line,
                start = points[i],
                end = points[i + 1],
                strokeWidth = 2.2.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        }
        drawCircle(color = line, radius = 3.dp.toPx(), center = points.last())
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
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Brush.linearGradient(listOf(c.primary.copy(alpha = 0.30f), c.secondary.copy(alpha = 0.18f))))
                    .border(1.dp, c.border, RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.mipmap.ic_launcher),
                    contentDescription = "Lumen",
                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp))
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp)
                    if (badge != null) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(c.primary.copy(alpha = 0.16f))
                                .border(1.dp, c.primary.copy(alpha = 0.24f), RoundedCornerShape(7.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(badge, color = c.primary, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                        }
                    }
                }
                Text(
                    subtitle,
                    color = c.textSub,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 2.dp),
                    maxLines = 1
                )
            }
            if (trailing != null) trailing()
        }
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
                .clip(RoundedCornerShape(13.dp))
                .background(c.surfaceStrong.copy(alpha = 0.72f))
                .border(1.dp, c.border, RoundedCornerShape(13.dp))
                .clickable(role = Role.Button) { expanded = true }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.Language,
                contentDescription = tr("Language"),
                tint = c.primary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                resolvedLabel,
                color = c.text,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Spacer(Modifier.width(3.dp))
            Text("⌄", color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                .clip(RoundedCornerShape(16.dp))
                .background(c.surfaceStrong.copy(alpha = 0.58f))
                .border(1.dp, c.border, RoundedCornerShape(16.dp))
                .clickable { expanded = true }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Text("⚡", fontSize = 15.sp)
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(tr(current.label), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(tr(current.detail), color = c.textSub, fontSize = 11.sp)
            }
            Text("⌄", color = c.primary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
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
