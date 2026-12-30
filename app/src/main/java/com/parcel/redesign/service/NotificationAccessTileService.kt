package com.parcel.redesign.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.parcel.redesign.data.LegacyData

/** 通知监听快速设置磁贴（移植自原项目） */
class NotificationAccessTileService : TileService() {
    companion object { private var lastFixTime = 0L }

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
        val now = System.currentTimeMillis()
        if (now - lastFixTime > 3000L) { lastFixTime = now; fixRestart() }
    }

    private fun hasAccess(): Boolean {
        val flat = try {
            Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        } catch (_: Exception) { "" }
        val cn = ComponentName(this, ParcelNotificationListenerService::class.java)
        return flat.contains(cn.flattenToString()) ||
                flat.contains("${packageName}/${ParcelNotificationListenerService::class.java.name}")
    }

    private fun updateTileState() {
        try {
            val tile = qsTile ?: return
            val on = LegacyData.getMainSwitch(this) && hasAccess()
            tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.label = "取件码"
            tile.updateTile()
        } catch (_: Exception) {}
    }

    override fun onClick() {
        super.onClick()
        try {
            if (!hasAccess()) {
                val i = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (Build.VERSION.SDK_INT >= 34) {
                    val pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION") startActivityAndCollapse(i)
                }
            } else {
                val on = !LegacyData.getMainSwitch(this)
                LegacyData.setMainSwitch(this, on)
                if (on) {
                    try { android.service.notification.NotificationListenerService.requestRebind(ComponentName(this, ParcelNotificationListenerService::class.java)) } catch (_: Exception) {}
                    ListenerKeepAliveService.start(this)
                    fixRestart()
                } else {
                    ListenerKeepAliveService.stop(this)
                }
            }
            updateTileState()
        } catch (_: Exception) {}
    }

    private fun fixRestart() {
        Thread {
            try {
                val cn = ComponentName(this, ParcelNotificationListenerService::class.java)
                val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
                val name = cn.flattenToString()
                val cleaned = flat.split(":").filter { it != name && it != "${packageName}/${ParcelNotificationListenerService::class.java.name}" }
                    .filter { it.isNotBlank() }.joinToString(":")
                Settings.Secure.putString(contentResolver, "enabled_notification_listeners", cleaned)
                Thread.sleep(1000)
                val next = if (cleaned.isBlank()) name else "$cleaned:$name"
                Settings.Secure.putString(contentResolver, "enabled_notification_listeners", next)
                Thread.sleep(2000)
                try { android.service.notification.NotificationListenerService.requestRebind(cn) } catch (_: Exception) {}
            } catch (_: Exception) {}
        }.start()
    }
}
