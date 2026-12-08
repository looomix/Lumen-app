package com.lumen.network.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.network.data.AppEntry
import com.lumen.network.data.Keys
import com.lumen.network.data.Protocol
import com.lumen.network.data.ThemeMode
import com.lumen.network.ui.MainViewModel
import android.content.Intent
import android.net.Uri
import com.lumen.network.ui.components.GlassCard
import com.lumen.network.ui.components.Segmented
import com.lumen.network.ui.components.SwitchRow
import com.lumen.network.ui.components.TopBar
import com.lumen.network.ui.theme.LocalLumenColors
import kotlinx.coroutines.launch

/**
 * 设置页：外观、连接、连接协议、出口与分流（测速 / DNS / 分应用）、WARP 账号、关于。
 *
 * 所有开关都直接作用在数据面上，不存在「调了也不生效」的占位项。
 */
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val c = LocalLumenColors.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val updateTag by vm.updateTag.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showPicker by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(20.dp))
            TopBar("设置", "外观、连接协议与 Cloudflare 账号")
            Spacer(Modifier.height(14.dp))

            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Text("外观", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(12.dp))
                            Segmented(ThemeMode.entries.map { it.label }, ThemeMode.entries.indexOf(s.theme), {
                                scope.launch { vm.update(Keys.theme, ThemeMode.entries[it].name) }
                            })
                        }
                    }
                }
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Text("连接", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            SwitchRow(
                                title = "开机自动连接",
                                subtitle = "开机或应用重启后自动拉起 WARP",
                                checked = s.autoConnect,
                                onCheckedChange = { scope.launch { vm.update(Keys.autoConnect, it) } }
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "出口入口按实测延迟排序，DNS 与分应用在下方「出口与分流」里调整。",
                                color = c.textSub, fontSize = 11.sp
                            )
                        }
                    }
                }
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("连接协议", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("切换将重连", color = c.textSub, fontSize = 11.sp)
                            }
                            Spacer(Modifier.height(12.dp))
                            ProtocolPicker(s.protocolMode) { scope.launch { vm.applyProtocol(it.key) } }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "自动：H3 与 H2 同时拨，先出首包者胜；两条都失败会在同一进程里直接换成 WireGuard，不需要重开应用。手动选某条时只拨那一条。",
                                color = c.textSub, fontSize = 11.sp
                            )
                        }
                    }
                }
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("出口与分流", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("重连后生效", color = c.textSub, fontSize = 11.sp)
                            }
                            Spacer(Modifier.height(6.dp))
                            SwitchRow(
                                title = "连接前测速",
                                subtitle = "先探 4–8 个入口，按真实握手延迟排序，再决定从哪个入口拨",
                                checked = s.probeBeforeConnect,
                                onCheckedChange = { scope.launch { vm.setProbeBeforeConnect(it) } }
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("DNS", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            Dropdown(
                                current = s.dnsServer,
                                options = DNS_OPTIONS,
                                onPick = { scope.launch { vm.setDnsServer(it) } }
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("分应用代理", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            Dropdown(
                                current = s.splitMode,
                                options = SPLIT_OPTIONS,
                                onPick = { scope.launch { vm.setSplitMode(it) } }
                            )
                            if (s.splitMode != "off") {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "已选择 ${s.splitApps.size} 个应用",
                                        color = c.textSub, fontSize = 12.sp
                                    )
                                    Text(
                                        "选择应用 ›",
                                        color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                        modifier = Modifier.clickable { showPicker = true }
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Text("WARP 账号", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (s.warpProfile?.ready == true)
                                        "已注册 · ${s.warpProfile?.addressV4.orEmpty()}"
                                    else "未注册（首次连接自动创建）",
                                    color = if (s.warpProfile?.ready == true) c.success else c.textSub,
                                    fontSize = 12.sp, modifier = Modifier.weight(1f)
                                )
                                if (s.warpProfile?.ready == true) {
                                    Text(
                                        "重新注册",
                                        color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                        modifier = Modifier.clickable { vm.resetWarp() }
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "WARP 是 Cloudflare 的免费出口，首次连接会注册一个匿名账号（约 1–2 秒），之后复用。重新注册会换账号，出口 IP 随之变化。",
                                color = c.textSub, fontSize = 11.sp
                            )
                        }
                    }
                }
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Text("关于", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(10.dp))
                            SettingLine("版本", "Lumen ${com.lumen.network.BuildConfig.VERSION_NAME} (${com.lumen.network.BuildConfig.VERSION_CODE}) · 三通道")
                            SettingLine("数据面", "MASQUE H3 / H2 / WireGuard，可切换")
                            SettingLine("权限", "仅 VPN 服务，无存储、无定位、无通讯录")
                            SettingLine("日志", "只在本机内存，脱敏后最多 300 条")
                            SettingLine("许可", "MIT · 仅供个人学习与研究")
                            SettingLine("免责声明", "见首页底部与 README")
                            if (updateTag != null) {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 6.dp)
                                        .clickable {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/looomix/lumen-app/releases"))
                                                )
                                            }
                                        },
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("新版本", color = c.textSub, fontSize = 12.sp)
                                    Text(
                                        "$updateTag · 点击查看",
                                        color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
        if (showPicker) {
            SplitAppPicker(
                current = s.splitApps,
                load = { vm.installedApps() },
                onDismiss = { showPicker = false },
                onConfirm = {
                    showPicker = false
                    scope.launch { vm.setSplitApps(it) }
                }
            )
        }
    }
}

private val DNS_OPTIONS = listOf(
    "1.1.1.1,1.0.0.1" to "Cloudflare · 1.1.1.1",
    "8.8.8.8,8.8.4.4" to "Google · 8.8.8.8",
    "223.5.5.5,223.6.6.6" to "阿里 · 223.5.5.5"
)

private val SPLIT_OPTIONS = listOf(
    "off" to "全流量（所有应用走隧道）",
    "include" to "仅选中的应用走隧道",
    "exclude" to "选中的应用直连，其余走隧道"
)

@Composable
private fun Dropdown(current: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    val c = LocalLumenColors.current
    var expanded by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == current }?.second ?: current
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
            Text(label, color = c.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text("⌄", color = c.primary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.background(c.surface)) {
            options.forEach { (key, text) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text,
                            color = if (key == current) c.primary else c.text,
                            fontSize = 13.sp,
                            fontWeight = if (key == current) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        expanded = false
                        onPick(key)
                    }
                )
            }
        }
    }
}

@Composable
private fun SplitAppPicker(
    current: List<String>,
    load: suspend () -> List<AppEntry>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    val c = LocalLumenColors.current
    val selected = remember { mutableStateOf(current.toSet()) }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        apps = load()
        loading = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Text(
                "完成（${selected.value.size}）",
                color = c.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { onConfirm(selected.value.toList()) }
            )
        },
        dismissButton = {
            Text("取消", color = c.textSub, fontSize = 13.sp, modifier = Modifier.clickable { onDismiss() })
        },
        title = { Text("选择应用", color = c.text, fontSize = 15.sp) },
        text = {
            if (loading) {
                Text("正在读取已安装应用…", color = c.textSub, fontSize = 12.sp)
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(apps, key = { it.packageName }) { app ->
                        val checked = app.packageName in selected.value
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                selected.value = if (checked) selected.value - app.packageName else selected.value + app.packageName
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = {
                                selected.value = if (it) selected.value + app.packageName else selected.value - app.packageName
                            })
                            Column(Modifier.weight(1f)) {
                                Text(app.label, color = c.text, fontSize = 13.sp)
                                Text(app.packageName, color = c.textSub, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun ProtocolPicker(current: Protocol, onPick: (Protocol) -> Unit) {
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
                Text(current.label, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                Text(current.detail, color = c.textSub, fontSize = 11.sp)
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
                                p.label,
                                color = if (p == current) c.primary else c.text,
                                fontSize = 14.sp,
                                fontWeight = if (p == current) FontWeight.SemiBold else FontWeight.Normal
                            )
                            Text(p.detail, color = c.textSub, fontSize = 11.sp)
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
private fun SettingLine(label: String, value: String) {
    val c = LocalLumenColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = c.textSub, fontSize = 12.sp)
        Text(value, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
