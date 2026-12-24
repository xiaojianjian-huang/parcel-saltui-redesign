package com.parcel.redesign.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.parcel.redesign.R
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.util.ACTION_CUSTOM_SMS_ADDED
import com.parcel.redesign.widget.WidgetRefresher

/** 短信同步前台服务：延迟后广播刷新 UI 与小部件（移植自原项目） */
class SmsSyncService : Service() {
    override fun onCreate() {
        super.onCreate()
        try {
            val channelId = "parcel_sync"
            if (Build.VERSION.SDK_INT >= 26) {
                val mgr = getSystemService(NotificationManager::class.java)
                if (mgr?.getNotificationChannel(channelId) == null) {
                    val ch = NotificationChannel(channelId, "数据更新", NotificationManager.IMPORTANCE_MIN)
                    ch.setShowBadge(false); ch.enableLights(false); ch.enableVibration(false)
                    mgr?.createNotificationChannel(ch)
                }
            }
            val notif = NotificationCompat.Builder(this, channelId)
                .setOngoing(true).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("数据更新").setContentText("正在同步取件码")
                .setPriority(NotificationCompat.PRIORITY_MIN).build()
            startForeground(1002, notif)
        } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Thread {
            try { Thread.sleep(1500L) } catch (_: Exception) {}
            try {
                sendBroadcast(Intent(ACTION_CUSTOM_SMS_ADDED).setPackage(packageName))
                WidgetRefresher.refreshAll(this)
                // 后台收短信后同步一次实时更新通知（岛），内部已按开关/时段判断，无需等待回前台
                com.parcel.redesign.util.LiveUpdateManager.syncFromRepository(this)
                LegacyData.addLog(this, "短信同步完成，已刷新小部件")
            } catch (_: Exception) {}
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
            stopSelf()
        }.start()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
