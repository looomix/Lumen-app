package com.lumen.network

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.lumen.network.data.Keys
import com.lumen.network.ui.MainViewModel
import com.lumen.network.ui.i18n.AppLanguage
import com.lumen.network.ui.i18n.I18n
import com.lumen.network.ui.i18n.LocalAppLanguage
import com.lumen.network.ui.i18n.tr
import com.lumen.network.ui.screens.HomeScreen
import com.lumen.network.ui.screens.SettingsScreen
import com.lumen.network.ui.screens.ToolsScreen
import com.lumen.network.ui.theme.LumenTheme
import com.lumen.network.ui.theme.LocalLumenColors
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var vm: MainViewModel

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (::vm.isInitialized) vm.onPermissionResult(result.resultCode == RESULT_OK)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }

        vm = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                    return MainViewModel(application) as T
                }
            }
        )[MainViewModel::class.java]

        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val settingsLoaded by vm.settingsLoaded.collectAsStateWithLifecycle()
            val snackbar = remember { SnackbarHostState() }
            LaunchedEffect(Unit) {
                vm.permissionRequests.collect { intent -> vpnPermission.launch(intent) }
            }
            LaunchedEffect(Unit) {
                vm.toast.collect { msg -> snackbar.showSnackbar(msg) }
            }
            LumenTheme(themeMode = settings.theme) {
                val language = AppLanguage.resolve(settings.language)
                CompositionLocalProvider(LocalAppLanguage provides language) {
                    SideEffect { I18n.current = language }
                    AppContent(vm, snackbar)
                    if (settingsLoaded && !settings.disclaimerAccepted) {
                        DisclaimerGate(
                            onAccept = {
                                lifecycleScope.launch { vm.update(Keys.disclaimerAccepted, true) }
                            },
                            onDecline = { finishAffinity() }
                        )
                    }
                }
            }
        }
    }
}

private data class Tab(val route: String, val icon: ImageVector, val label: String)

/**
 * 首次启动的免责声明闸门：不同意就不进主界面。
 *
 * 放在 MainActivity 而不是某个页面，是为了保证「用户一定看见过」，
 * 而不是藏在设置页第 5 屏、连接之后才可能被翻到。
 */
@Composable
private fun DisclaimerGate(onAccept: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text(tr("使用前请阅读", "Please read before use"), fontSize = 16.sp) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    tr(
                        "Lumen 是开源的 Cloudflare WARP 客户端，只负责把本机流量转发到 Cloudflare 的出口，" +
                            "不提供、不运营任何代理服务或网络接入服务。",
                        "Lumen is an open-source Cloudflare WARP client. It only forwards local traffic to " +
                            "Cloudflare's WARP egress; it does not provide or operate any proxy or network access service."
                    ),
                    fontSize = 13.sp
                )
                Text(
                    tr(
                        "\n请确认：你仅在遵守所在地法律法规、运营商条款与 Cloudflare 服务条款的前提下使用本软件；" +
                            "不将其用于任何违法用途；因使用本软件产生的一切后果由你自行承担。",
                        "\nBy continuing, you confirm that you will use this software only in compliance with " +
                            "applicable laws, your carrier's terms, and Cloudflare's terms of service; you will not " +
                            "use it for any unlawful purpose; and you accept all consequences of using it."
                    ),
                    fontSize = 13.sp
                )
                Text(
                    tr(
                        "\n软件按“现状”提供，不附带任何明示或暗示的担保，包括但不限于可用性、特定用途适用性与不侵权担保。" +
                            "作者不对连接中断、数据损失或第三方服务变更负责。",
                        "\nThe software is provided \"AS IS\", without any express or implied warranty, including " +
                            "merCHANTABILITY, fitness for a particular purpose, and non-infringement. The authors are " +
                            "not liable for connection interruptions, data loss, or changes to third-party services."
                    ),
                    fontSize = 13.sp
                )
                Text(
                    tr(
                        "\n本软件不收集分析数据、不接第三方 SDK；日志只保存在本机内存并在写入前脱敏。" +
                            "完整条款见项目 README 的「免责声明」章节。",
                        "\nThis app collects no analytics and bundles no third-party SDKs. Logs stay in local memory " +
                            "and are redacted before writing. See the Disclaimer section in the project README for the full terms."
                    ),
                    fontSize = 13.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept) { Text(tr("我已阅读并同意", "I have read and agree")) }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text(tr("不同意并退出", "Disagree and exit")) }
        }
    )
}

/**
 * 页面切换使用单一的 tab 状态，而不是导航回退栈：
 * 任何页面点底栏都会直接落到目标页，不存在"点了没反应"的可能；
 * 系统返回键在非首页时也会先回到首页。
 */
@Composable
private fun AppContent(vm: MainViewModel, snackbar: SnackbarHostState) {
    val c = LocalLumenColors.current
    var tab by rememberSaveable { mutableStateOf("home") }

    BackHandler(enabled = tab != "home") {
        tab = "home"
    }

    val tabs = listOf(
        Tab("home", Icons.Filled.Home, tr("首页", "Home")),
        Tab("tools", Icons.Filled.Build, tr("工具", "Tools")),
        Tab("settings", Icons.Filled.Settings, tr("设置", "Settings"))
    )

    Scaffold(
        containerColor = c.bg,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp),
                containerColor = c.bgElevated.copy(alpha = 0.94f),
                tonalElevation = 0.dp,
                windowInsets = WindowInsets(0, 0, 0, 0)
            ) {
                tabs.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item.route,
                        onClick = {
                            tab = item.route
                        },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { Text(item.label, fontSize = 10.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = c.primary,
                            selectedTextColor = c.primary,
                            unselectedIconColor = c.textSub,
                            unselectedTextColor = c.textSub,
                            indicatorColor = c.primary.copy(alpha = 0.14f)
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            com.lumen.network.ui.components.AuroraBackground(Modifier.fillMaxSize())
            when {
                tab == "tools" -> ToolsScreen(vm)
                tab == "settings" -> SettingsScreen(vm)
                else -> HomeScreen(vm)
            }
        }
    }
}
