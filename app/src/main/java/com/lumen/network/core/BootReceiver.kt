package com.lumen.network.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lumen.network.data.SettingsStore
import com.lumen.network.ui.i18n.AppLanguage
import com.lumen.network.ui.i18n.I18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Manifest 只注册了 BOOT_COMPLETED：LOCKED_BOOT_COMPLETED 在用户解锁前触发，
        // 那时 DataStore 还读不到，判断它只会让开机自连看起来"偶发失效"。
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val s = SettingsStore(context.applicationContext).settings.first()
                I18n.current = AppLanguage.resolve(s.language)
                if (s.autoConnect && LumenVpnService.prepareIntent(context.applicationContext) == null) {
                    LumenVpnService.start(context.applicationContext)
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
