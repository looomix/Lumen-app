package com.lumen.network.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumen.network.data.Keys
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
 * 设置页只留真正有作用的三件事：外观、开机自连、WARP 账号。
 *
 * 路由范围、DNS、MTU、分应用控制、本地代理、上游 SOCKS5 已经删除——
 * WARP 全流量模式只有一种走法，把它们做成开关只会制造「调了没变化」的错觉。
 */
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val c = LocalLumenColors.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val updateTag by vm.updateTag.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(20.dp))
            TopBar("设置", "外观、开机自连与 Cloudflare 账号")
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
                                "固定策略：全流量进入隧道，DNS 由 WARP 托管，MTU 1280。没有其它选项，也就没有调错的可能。",
                                color = c.textSub, fontSize = 11.sp
                            )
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
                            SettingLine("数据面", "MASQUE H3 / H2 → WireGuard 兜底")
                            SettingLine("权限", "仅 VPN 服务，无存储、无定位、无通讯录")
                            SettingLine("日志", "只在本机，脱敏后保存")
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
