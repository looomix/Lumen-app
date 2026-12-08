package com.lumen.network.core

import android.annotation.TargetApi
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lumen.network.data.ConnState

@TargetApi(Build.VERSION_CODES.N)
class LumenTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        try {
            val current = LumenVpnService.state.value
            if (current == ConnState.CONNECTED || current == ConnState.CONNECTING || current == ConnState.PREPARING) {
                LumenVpnService.stop(this)
            } else if (LumenVpnService.prepareIntent(this) == null) {
                LumenVpnService.start(this)
            } else {
                // 还没授权：跳应用去弹系统授权框。
                val open = Intent(this, com.lumen.network.MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startActivityAndCollapse(
                        android.app.PendingIntent.getActivity(
                            this, 1, open, android.app.PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(open)
                }
            }
        } catch (_: Exception) {
        }
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val connected = LumenVpnService.state.value == ConnState.CONNECTED
        tile.state = if (connected) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (connected) "Lumen 已连接" else "Lumen 隐私网络"
        tile.updateTile()
    }
}
