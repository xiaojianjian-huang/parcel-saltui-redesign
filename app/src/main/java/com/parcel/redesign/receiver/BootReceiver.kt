package com.parcel.redesign.receiver

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.service.ParcelNotificationListenerService
import com.parcel.redesign.widget.WidgetRefresher
import com.parcel.redesign.worker.NotificationListenerHealthWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** 开机/升级后恢复监听与小部件（移植自原项目） */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        try {
            val action = intent?.action ?: return
            if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_USER_UNLOCKED &&
                action != Intent.ACTION_MY_PACKAGE_REPLACED) return

            // 恢复「每日定时」实况的时段闹钟：开机/升级后 AlarmManager 闹钟全部丢失，必须重排。
            // 放在监听权限检查之前，即使未授予通知监听权限也能恢复闹钟；后台同步一次以决定当前是否上岛。
            try {
                com.parcel.redesign.util.LiveUpdateManager.schedulePeriodAlarms(context)
                val pendingBoot = goAsync()
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    try {
                        // IO 线程只读一次数据，同时刷小组件与实况岛；避免主线程同步读短信阻塞开机
                        val result = com.parcel.redesign.data.Repository.loadProcessResult(context)
                        WidgetRefresher.refreshFromResult(context, result)
                        if (com.parcel.redesign.util.LiveUpdateManager.isEnabled(context)) {
                            com.parcel.redesign.util.LiveUpdateManager.syncFromData(
                                context, result.parcels, com.parcel.redesign.util.LiveUpdateManager.getSortMode(context)
                            )
                        }
                    } catch (_: Exception) {
                    } finally {
                        pendingBoot.finish()
                    }
                }
            } catch (_: Exception) {}

            if (!NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)) return

            try {
                val i = Intent(context, ParcelNotificationListenerService::class.java)
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
            } catch (_: Exception) {}

            // 强制重绑：DISABLED -> ENABLED
            try {
                val cn = ComponentName(context, ParcelNotificationListenerService::class.java)
                val pm = context.packageManager
                pm.setComponentEnabledSetting(cn, 2, 1) // DISABLED, DONT_KILL_APP
                pm.setComponentEnabledSetting(cn, 1, 1) // ENABLED, DONT_KILL_APP
            } catch (_: Exception) {}

            try {
                val req = PeriodicWorkRequestBuilder<NotificationListenerHealthWorker>(15, TimeUnit.MINUTES).build()
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    NotificationListenerHealthWorker.WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req
                )
            } catch (_: Exception) {}
            LegacyData.addLog(context, "开机恢复：监听与小部件已重绑")
        } catch (_: Exception) {}
    }
}
