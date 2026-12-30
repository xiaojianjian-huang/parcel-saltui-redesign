package com.parcel.redesign.worker

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.service.ParcelNotificationListenerService

/** 通知监听健康检查 Worker（移植自原项目） */
class NotificationListenerHealthWorker(
    ctx: Context, params: WorkerParameters
) : CoroutineWorker(ctx, params) {
    companion object { const val WORK_NAME = "notification_listener_health_check" }

    override suspend fun doWork(): Result {
        val context = applicationContext
        try {
            if (!NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)) return Result.success()
            if (!LegacyData.getMainSwitch(context)) return Result.success()

            val flat = try {
                Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
            } catch (_: Exception) { "" }
            val cn = ComponentName(context, ParcelNotificationListenerService::class.java)
            val fullName = cn.flattenToString()
            val shortName = "${context.packageName}/${ParcelNotificationListenerService::class.java.name}"
            val present = flat.contains(fullName) || flat.contains(shortName) ||
                    flat.contains(ParcelNotificationListenerService::class.java.name)

            if (!present) {
                LegacyData.addLog(context, "健康检查：监听服务未启用，尝试重启")
                try {
                    val pm = context.packageManager
                    pm.setComponentEnabledSetting(cn, 2, 1)
                    Thread.sleep(500)
                    pm.setComponentEnabledSetting(cn, 1, 1)
                } catch (_: Exception) {}
            }
            try {
                val i = Intent(context, ParcelNotificationListenerService::class.java)
                context.startService(i)
            } catch (_: Exception) {}
            // 与健康检查统一：连接正常则记录检查时间，未连接则按节流/僵尸绑定自救恢复监听
            com.parcel.redesign.service.ListenerKeepAliveService.requestRebindIfDisconnected(context, "健康检查")
        } catch (_: Exception) {}
        return Result.success()
    }
}
