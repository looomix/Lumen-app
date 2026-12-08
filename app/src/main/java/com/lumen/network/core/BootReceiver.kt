package com.lumen.network.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lumen.network.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != "android.intent.action.LOCKED_BOOT_COMPLETED"
        ) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val auto = SettingsStore(context.applicationContext).settings.first().autoConnect
                if (auto && LumenVpnService.prepareIntent(context.applicationContext) == null) {
                    LumenVpnService.start(context.applicationContext)
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
