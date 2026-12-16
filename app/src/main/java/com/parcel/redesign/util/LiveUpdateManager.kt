package com.parcel.redesign.util

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.parcel.redesign.MainActivity
import com.parcel.redesign.R
import com.parcel.redesign.data.Store
import com.parcel.redesign.receiver.LiveUpdateCancelReceiver

/**
 * 安卓 Live Update（状态栏「岛」/灵动胶囊）取件码显示。
 * 依据 Android 16 Live Updates 规范：标准样式 + ongoing + requestPromotedOngoing，
 * 通过 setShortCriticalText 在岛(chip)上显示取件码，并可按用户设置的显示时长自动结束。
 */
object LiveUpdateManager {
    const val CHANNEL_ID = "parcel_live_update"
    const val CHANNEL_NAME = "取件码实时动态"
    const val NOTIFICATION_ID = 20251
    const val ACTION_CANCEL = "com.parcel.redesign.LIVE_UPDATE_CANCEL"
    // 设置键
    const val KEY_ENABLED = "live_update_enabled"
    const val KEY_MODE = "live_update_mode"
    const val KEY_PERIOD = "live_update_period"
    // 显示方式
    const val MODE_ALWAYS = "有件常驻"
    const val MODE_DAILY = "每日定时"
    val MODE_OPTIONS = listOf(MODE_ALWAYS, MODE_DAILY)
    // 显示时段（每日定时）
    const val PERIOD_ALL_DAY = "全天"
    val PERIOD_OPTIONS = listOf("全天", "08:00-12:00", "12:00-18:00", "18:00-22:00", "22:00-08:00")

    fun isEnabled(context: Context): Boolean = Store.getBool(context, KEY_ENABLED, false)

    fun saveEnabled(context: Context, value: Boolean) = Store.saveBool(context, KEY_ENABLED, value)

    fun getMode(context: Context): String = Store.getStr(context, KEY_MODE, MODE_ALWAYS)

    fun saveMode(context: Context, mode: String) = Store.saveStr(context, KEY_MODE, mode)

    fun getPeriod(context: Context): String = Store.getStr(context, KEY_PERIOD, PERIOD_ALL_DAY)

    fun savePeriod(context: Context, period: String) = Store.saveStr(context, KEY_PERIOD, period)

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "在状态栏实时动态中显示取件码"
            }
            nm.createNotificationChannel(channel)
        }
    }

    /** 在岛上显示取件码；title 为地址，codes 为取件码文本，chipText 为岛上的简短取件码 */
    fun show(context: Context, title: String, codes: String, chipText: String) {
        if (!isEnabled(context)) return
        createChannel(context)

        val openApp = PendingIntent.getActivity(
            context, 300,
            Intent(context, MainActivity::class.java).apply { putExtra("from_live_update", true) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancel = PendingIntent.getBroadcast(
            context, 301,
            Intent(context, LiveUpdateCancelReceiver::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.ifBlank { "待取件" })
            .setContentText(codes)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            // 关键：请求系统提升为 Live Update（岛/chip）
            .setRequestPromotedOngoing(true)
            .setStyle(NotificationCompat.BigTextStyle().bigText(codes))
            .addAction(NotificationCompat.Action.Builder(null, "查看", openApp).build())
            .addAction(NotificationCompat.Action.Builder(null, "关闭", cancel).build())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            builder.setShortCriticalText(chipText.take(7))
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(NOTIFICATION_ID, builder.build())
        } catch (_: Exception) {
        }

        scheduleCancel(context)
    }

    /**
     * 当前是否应在岛上显示：
     * - 有件常驻：始终显示
     * - 每日定时：仅当前时间落在设定时段内显示
     */
    fun shouldShowNow(context: Context): Boolean {
        if (getMode(context) == MODE_DAILY) return isWithinPeriod(context)
        return true
    }

    /** 按显示方式安排自动结束：有件常驻不自动结束；每日定时在时段结束时结束 */
    fun scheduleCancel(context: Context) {
        val cancel = PendingIntent.getBroadcast(
            context, 301,
            Intent(context, LiveUpdateCancelReceiver::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // 有件常驻：取消任何已排定的自动结束
        if (getMode(context) != MODE_DAILY) {
            try {
                (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(cancel)
            } catch (_: Exception) {}
            return
        }
        // 每日定时：计算当前时段的结束时刻；全天则次日 00:00 结束
        val endMs = periodEndMillis(context)
        val triggerAt = if (endMs > System.currentTimeMillis()) endMs else System.currentTimeMillis() + 60_000L
        try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, cancel)
            } else {
                am.set(AlarmManager.RTC_WAKEUP, triggerAt, cancel)
            }
        } catch (_: Exception) {
        }
    }

    /** 当前时间是否落在设定时段内 */
    private fun isWithinPeriod(context: Context): Boolean {
        val period = getPeriod(context)
        if (period == PERIOD_ALL_DAY) return true
        val (startH, endH) = parsePeriod(period) ?: return true
        val cal = java.util.Calendar.getInstance()
        val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val s = startH * 60
        val e = endH * 60
        return if (s <= e) nowMin in s until e else nowMin >= s || nowMin < e
    }

    /** 当前时段的结束时刻（毫秒） */
    private fun periodEndMillis(context: Context): Long {
        val period = getPeriod(context)
        val endH = if (period == PERIOD_ALL_DAY) 24 else (parsePeriod(period)?.second ?: 24)
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, if (endH == 24) 0 else endH)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        if (endH == 24) cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        // 跨天时段（如 22:00-08:00）且当前已过午夜：结束时刻取今天 endH
        if (endH != 24 && cal.timeInMillis < System.currentTimeMillis()) cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        return cal.timeInMillis
    }

    private fun parsePeriod(period: String): Pair<Int, Int>? {
        val m = Regex("(\\d{1,2}):\\d{2}-(\\d{1,2}):\\d{2}").matchEntire(period) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    fun cancel(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID)
            val cancel = PendingIntent.getBroadcast(
                context, 301,
                Intent(context, LiveUpdateCancelReceiver::class.java).apply { action = ACTION_CANCEL },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(cancel)
        } catch (_: Exception) {
        }
    }

    /** 系统是否允许用户发布 Live Update（用于设置页提示/跳转） */
    fun canPostPromoted(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.canPostPromotedNotifications()
        } else true
    } catch (_: Exception) {
        true
    }
}
