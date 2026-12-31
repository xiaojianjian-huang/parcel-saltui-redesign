package com.parcel.redesign.receiver

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationManagerCompat
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.service.ParcelNotificationListenerService
import com.parcel.redesign.worker.NotificationListenerHealthWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** 开机/升级后恢复监听与小部件（移植自原项目） */
class BootReceiver : BroadcastReceiver() {
    private companion object {
        const val BOOT_REDRAW_DELAY_MS = 8_000L
        val bootRedrawScheduled = java.util.concurrent.atomic.AtomicBoolean(false)
    }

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
                        com.parcel.redesign.util.DataSyncManager.syncNow(context, "开机恢复")
                    } catch (_: Exception) {
                    } finally {
                        pendingBoot.finish()
                    }
                }
            } catch (_: Exception) {}

            // 开机/升级瞬间桌面还没完成小组件恢复，立即推送的外观（圆角/边距）可能被桌面默认样式覆盖；
            // 等桌面就绪后延迟补刷一次，确保不打开 app 也能按当前设置显示。
            if (bootRedrawScheduled.compareAndSet(false, true)) {
                Handler(Looper.getMainLooper()).postDelayed({
                    try {
                        com.parcel.redesign.widget.WidgetRefresher.redrawCached(context.applicationContext)
                    } catch (_: Exception) {
                    }
                }, BOOT_REDRAW_DELAY_MS)
            }

            if (!NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)) return

            // 开机/升级完成是系统豁免的前台服务启动时机，立即拉起保活服务保持进程存活
            if (LegacyData.getMainSwitch(context)) {
                com.parcel.redesign.service.ListenerKeepAliveService.start(context)
            }

            try {
                // 通知监听服务已不调用 startForeground（常驻通知由 ListenerKeepAliveService 持有），
                // 这里必须用 startService，否则 startForegroundService 会触发 ANR
                val i = Intent(context, ParcelNotificationListenerService::class.java)
                context.startService(i)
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
