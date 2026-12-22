package com.lumen.network

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.lumen.network.data.Keys
import com.lumen.network.ui.MainViewModel
import com.lumen.network.ui.components.AuroraBackground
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

@Composable
private fun DisclaimerGate(onAccept: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text(tr("Please read before use"), fontSize = 16.sp) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    tr("Lumen is an open-source Cloudflare WARP client. It only forwards local traffic to Cloudflare's WARP egress; it does not provide or operate any proxy or network access service."),
                    fontSize = 13.sp
                )
                Text(
                    tr("\nUse this software only where permitted by the laws and regulations of your country or region, your carrier's terms, and Cloudflare's terms of service. Do not download, install, or use it where it is prohibited. Strictly no commercial use is permitted, including resale, paid services, bundling, or paid distribution. You accept all consequences of use."),
                    fontSize = 13.sp
                )
                Text(
                    tr("\nThe software is provided \"AS IS\", without any express or implied warranty, including merchantability, fitness for a particular purpose, and non-infringement. The authors are not liable for connection interruptions, data loss, or changes to third-party services."),
                    fontSize = 13.sp
                )
                Text(
                    tr("\nThis app collects no analytics and bundles no third-party SDKs. Logs stay in local memory and are redacted before writing. See the Disclaimer section in the project README for the full terms."),
                    fontSize = 13.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept) { Text(tr("I have read and agree")) }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text(tr("Disagree and exit")) }
        }
    )
}

@Composable
private fun AppContent(vm: MainViewModel, snackbar: SnackbarHostState) {
    val c = LocalLumenColors.current
    var tab by rememberSaveable { mutableStateOf("home") }

    BackHandler(enabled = tab != "home") {
        tab = "home"
    }

    val tabs = listOf(
        Tab("home", Icons.Filled.Home, tr("Home")),
        Tab("tools", Icons.Filled.Build, tr("Tools")),
        Tab("settings", Icons.Filled.Settings, tr("Settings"))
    )

    Box(Modifier.fillMaxSize().background(c.bg)) {
        AuroraBackground(Modifier.fillMaxSize())
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(c.bgElevated.copy(alpha = 0.94f))
                            .border(1.dp, c.border, RoundedCornerShape(24.dp))
                            .padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tabs.forEach { item ->
                            val active = tab == item.route
                            val shape = RoundedCornerShape(19.dp)
                            Row(
                                Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .clip(shape)
                                    .background(
                                        if (active) Brush.linearGradient(
                                            listOf(c.primary.copy(alpha = 0.24f), c.secondary.copy(alpha = 0.14f))
                                        ) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                                    )
                                    .border(
                                        1.dp,
                                        if (active) c.primary.copy(alpha = 0.36f) else Color.Transparent,
                                        shape
                                    )
                                    .clickable { tab = item.route }
                                    .padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    item.icon,
                                    contentDescription = item.label,
                                    tint = if (active) c.primary else c.textSub,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    item.label,
                                    color = if (active) c.text else c.textSub,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (tab) {
                    "tools" -> ToolsScreen(vm)
                    "settings" -> SettingsScreen(vm)
                    else -> HomeScreen(vm)
                }
            }
        }
    }
}
