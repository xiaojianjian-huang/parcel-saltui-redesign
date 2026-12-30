package com.parcel.redesign.service

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.ApplicationExitInfo
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.parcel.redesign.R
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.Store
import com.parcel.redesign.receiver.KeepAliveAlarmReceiver
import java.util.concurrent.atomic.AtomicLong

/**
 * 常驻前台保活服务：保持进程存活，并定期检查/恢复通知监听连接（移植自原项目）。
 *
 * 关键点：
 * - 使用 foregroundServiceType="specialUse"：Android 15+ 对 dataSync 前台服务有 6 小时后台超时，
 *   超时不 stopSelf 会被系统杀死；通知监听服务本身不再调用 startForeground，改由本服务持有常驻通知。
 * - 5 分钟 setAndAllowWhileIdle 兜底闹钟：进程被杀后系统偶尔不自动拉起服务，闹钟到点续命。
 * - 亮屏检查、僵尸绑定自救、重连补扫、进程退出归因，均写日志便于定位 ColorOS 后台行为。
 */
class ListenerKeepAliveService : Service() {

    private val handler = Handler(Looper.getMainLooper())

    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_ON) {
                requestRebindIfDisconnected(applicationContext, "亮屏检查")
            }
        }
    }

    private val checkRunnable = object : Runnable {
        override fun run() {
            requestRebindIfDisconnected(applicationContext, "保活检查")
            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Store.addLog(applicationContext, "保活服务启动（进程 ${Process.myPid()}）", sync = true)
        logLastProcessExit(applicationContext)
        createChannel()
        // ACTION_SCREEN_ON 为受保护系统广播，只能动态注册
        try {
            registerReceiver(screenOnReceiver, IntentFilter(Intent.ACTION_SCREEN_ON))
        } catch (_: Throwable) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!LegacyData.getMainSwitch(applicationContext)) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, buildNotification())
        } catch (_: Throwable) {
        }
        // intent 为 null 表示 START_STICKY 在进程被杀后的自动重启，而非代码主动启动
        if (intent == null) {
            Store.addLog(applicationContext, "保活服务被系统重新拉起：进程曾被系统回收", sync = true)
        }
        handler.removeCallbacks(checkRunnable)
        // 首次检查延迟，给系统绑定通知监听留出时间
        handler.postDelayed(checkRunnable, FIRST_CHECK_DELAY_MS)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(checkRunnable)
        try {
            unregisterReceiver(screenOnReceiver)
        } catch (_: Throwable) {
        }
        Store.addLog(applicationContext, "保活服务被停止", sync = true)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setOngoing(true)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("取件通知监听")
            .setContentText("监听已开启")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val mgr = getSystemService(NotificationManager::class.java)
            if (mgr?.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(CHANNEL_ID, "监听状态", NotificationManager.IMPORTANCE_MIN)
                ch.setShowBadge(false)
                ch.enableLights(false)
                ch.enableVibration(false)
                mgr?.createNotificationChannel(ch)
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "parcel_notify_channel"
        // 与原通知监听服务的常驻通知同 ID，升级后直接替换原通知，不新增第二条
        private const val NOTIFICATION_ID = 1001
        private const val FIRST_CHECK_DELAY_MS = 30_000L
        private const val CHECK_INTERVAL_MS = 15 * 60_000L
        private const val REBIND_THROTTLE_MS = 10 * 60_000L
        private const val ALARM_INTERVAL_MS = 5 * 60_000L
        // 请求重绑后的复查时间点（相对请求时刻）：系统延迟或丢弃请求时能尽快补发
        private val FAST_RETRY_AT_MS = longArrayOf(15_000L, 30_000L, 60_000L, 120_000L, 240_000L)

        private val lastRebindAt = AtomicLong(0L)
        private val fastRetryHandler = Handler(Looper.getMainLooper())
        @Volatile private var appContext: Context? = null
        @Volatile private var fastRetryStartAt: Long = 0L

        /** 前台或系统豁免场景（开机、升级完成、开启总开关、监听已连接）调用；后台启动被拒时由其他时机兜底 */
        fun start(context: Context) {
            appContext = context.applicationContext
            scheduleAlarm(context)
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, ListenerKeepAliveService::class.java)
                )
            } catch (_: Throwable) {
            }
        }

        /** 关闭总开关时停止保活服务并取消兜底闹钟 */
        fun stop(context: Context) {
            try { context.stopService(Intent(context, ListenerKeepAliveService::class.java)) } catch (_: Throwable) {}
            try {
                val am = context.getSystemService(AlarmManager::class.java) ?: return
                val pi = PendingIntent.getBroadcast(
                    context, 0, Intent(context, KeepAliveAlarmReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.cancel(pi)
            } catch (_: Throwable) {
            }
        }

        /** 最近一次请求重绑的时间，供监听连上时计算重连耗时 */
        fun lastRebindAtMillis(): Long = lastRebindAt.get()

        /** 监听刚断开时立即请求重绑（不受节流限制），并启动快速复查 */
        fun requestRebindNow(context: Context) {
            appContext = context.applicationContext
            lastRebindAt.set(System.currentTimeMillis())
            scheduleFastRetry()
            doRequestRebind(context)
        }

        /**
         * 监听未连接时请求系统重新绑定，10 分钟内不重复请求，避免刷日志；
         * 日志带上距上次连接/上次检查正常的时间，用于估算断开时长。
         */
        fun requestRebindIfDisconnected(context: Context, reason: String) {
            if (ParcelNotificationListenerService.isConnected) {
                Store.saveLong(context, "listener_last_check_ok_at", System.currentTimeMillis())
                return
            }
            if (!LegacyData.getMainSwitch(context)) return
            if (!isListenerEnabled(context)) return
            val now = System.currentTimeMillis()
            val last = lastRebindAt.get()
            if (now - last < REBIND_THROTTLE_MS) {
                // 节流期内不再请求系统，但僵尸绑定只能靠自救解除，每次检查都拉起一次监听服务
                ParcelNotificationListenerService.kickStartBinding(context)
                return
            }
            if (!lastRebindAt.compareAndSet(last, now)) return
            val detail = listOfNotNull(
                Store.getLong(context, "listener_last_connected_at").takeIf { it > 0 }
                    ?.let { "上次连接 ${Store.formatDuration(now - it)}前" },
                Store.getLong(context, "listener_last_check_ok_at").takeIf { it > 0 }
                    ?.let { "上次检查正常 ${Store.formatDuration(now - it)}前" }
            ).joinToString("，")
            Store.addLog(
                context,
                "${reason}: 通知监听未连接，请求重新绑定" + if (detail.isEmpty()) "" else "（$detail）"
            )
            scheduleFastRetry()
            doRequestRebind(context)
        }

        /** 读取系统记录的最近一次进程退出原因（Android 11+），进程被杀后重新启动时记一条日志 */
        private fun logLastProcessExit(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            try {
                val am = context.getSystemService(ActivityManager::class.java) ?: return
                val info = am.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() ?: return
                if (info.pid == Process.myPid()) return
                val loggedAt = Store.getLong(context, "listener_last_exit_logged_at")
                if (info.timestamp <= loggedAt) return
                Store.saveLong(context, "listener_last_exit_logged_at", info.timestamp)
                val desc = info.description?.takeIf { it.isNotBlank() }?.let { "，描述=$it" } ?: ""
                Store.addLog(
                    context,
                    "上次进程退出：${exitReasonName(info.reason)}$desc（${Store.formatDuration(System.currentTimeMillis() - info.timestamp)}前，pid ${info.pid}，退出时状态=${info.importance}）",
                    sync = true
                )
            } catch (_: Throwable) {
            }
        }

        private fun exitReasonName(reason: Int): String = when (reason) {
            ApplicationExitInfo.REASON_EXIT_SELF -> "自行退出"
            ApplicationExitInfo.REASON_SIGNALED -> "被信号杀死（通常是系统或厂商后台清理）"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "内存不足被回收"
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "应用崩溃"
            ApplicationExitInfo.REASON_ANR -> "应用无响应(ANR)"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "资源占用过高被结束"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "用户主动结束（划掉任务或强行停止）"
            ApplicationExitInfo.REASON_USER_STOPPED -> "用户停止"
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "依赖的进程退出"
            ApplicationExitInfo.REASON_OTHER -> "其他"
            else -> "未知($reason)"
        }

        /** 5 分钟不精确闹钟兜底：待机时也能触发；每次 start 都续期 */
        private fun scheduleAlarm(context: Context) {
            try {
                val am = context.getSystemService(AlarmManager::class.java) ?: return
                val pi = PendingIntent.getBroadcast(
                    context, 0, Intent(context, KeepAliveAlarmReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + ALARM_INTERVAL_MS,
                    pi
                )
            } catch (_: Throwable) {
            }
        }

        private fun isListenerEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        private fun doRequestRebind(context: Context) {
            try {
                NotificationListenerService.requestRebind(
                    ComponentName(context, ParcelNotificationListenerService::class.java)
                )
            } catch (_: Throwable) {
            }
            // 系统在进程被杀后可能不再重绑且 requestRebind 无效，自己把监听服务拉起来兜底
            ParcelNotificationListenerService.kickStartBinding(context)
        }

        private fun scheduleFastRetry() {
            fastRetryStartAt = System.currentTimeMillis()
            fastRetryHandler.removeCallbacks(fastRetryRunnable)
            fastRetryHandler.postDelayed(fastRetryRunnable, FAST_RETRY_AT_MS.first())
        }

        private val fastRetryRunnable = object : Runnable {
            override fun run() {
                val context = appContext ?: return
                val startedAt = fastRetryStartAt
                if (startedAt == 0L) return
                val elapsed = System.currentTimeMillis() - startedAt
                val next = FAST_RETRY_AT_MS.firstOrNull { it > elapsed + 1_000L } ?: return
                if (ParcelNotificationListenerService.isConnected) return
                if (LegacyData.getMainSwitch(context) && isListenerEnabled(context)) {
                    Store.addLog(context, "快速复查: 请求重绑 ${Store.formatDuration(elapsed)}后仍未连接，再次请求")
                    doRequestRebind(context)
                }
                fastRetryHandler.postDelayed(this, next - elapsed)
            }
        }
    }
}
