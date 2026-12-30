package com.parcel.redesign.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.SmsModelJson
import com.parcel.redesign.data.ThirdPartyDefaults
import com.parcel.redesign.data.LegacySmsUtil
import com.parcel.redesign.data.SmsParser
import com.parcel.redesign.data.Store
import com.parcel.redesign.data.loadCustomRulesToParser
import com.parcel.redesign.receiver.RebindTriggerReceiver
import java.util.concurrent.atomic.AtomicLong

/**
 * 通知监听服务：从第三方 App 通知中提取取件码（移植自原项目）。
 * 本服务不调用 startForeground：常驻通知由 ListenerKeepAliveService（specialUse）持有，
 * 避免 Android 15+ 对 dataSync 前台服务的 6 小时后台超时导致进程被杀、监听断开。
 */
class ParcelNotificationListenerService : NotificationListenerService() {

    companion object {
        private val lock = Any()
        @Volatile private var lastContent: String? = null
        @Volatile private var lastTs: Long = 0L
        private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

        /** 当前是否已连接到系统通知监听，供保活服务与健康检查判断是否需要重连 */
        @Volatile var isConnected: Boolean = false
            private set

        /** 当前服务实例，供应用回到前台时触发通知栏补扫 */
        @Volatile private var instance: ParcelNotificationListenerService? = null

        /** 正在重放通知栏里的历史通知 */
        @Volatile private var isReplaying: Boolean = false

        /** 部分系统一次绑定会回调两次 onListenerConnected，2 秒内只记一条日志 */
        @Volatile private var lastConnectedLogAt: Long = 0L

        /** 回前台补扫的节流：onResume 可能短时间连续触发 */
        @Volatile private var lastRescanAt: Long = 0L
        private const val RESCAN_THROTTLE_MS = 60_000L

        /** 距最近一次重绑请求超过这个时间才记"重连耗时"，避免把无关的重连算到旧请求上 */
        private const val RECONNECT_COST_WINDOW_MS = 10 * 60_000L

        /** 补处理窗口：最少 30 分钟；若上次连接在更早之前，则补到上次连接为止，最多 12 小时 */
        private const val REPLAY_MIN_WINDOW_MS = 30 * 60_000L
        private const val REPLAY_MAX_WINDOW_MS = 12 * 60 * 60_000L

        // 进程被杀后部分系统（如 ColorOS 关闭自启动）不会再重新绑定监听：AMS 里监听的 ServiceRecord
        // 挂着但没有进程，requestRebind 返回 "already bound"。此时自己 bindService 把监听服务在
        // 本进程拉起来，系统会把 binder 重新发布给那条挂着的连接，从而触发 onListenerConnected。
        // 若连挂着的连接都没了，再由 triggerSystemRebind 让系统重新走绑定流程。
        @Volatile private var selfBinding: ServiceConnection? = null
        @Volatile private var selfBindingContext: Context? = null
        private val selfBindingHandler = Handler(Looper.getMainLooper())
        private const val SELF_BINDING_MAX_MS = 10_000L
        private const val SYSTEM_REBIND_DELAY_MS = 1_500L
        private const val SYSTEM_REBIND_THROTTLE_MS = 10 * 60_000L
        private val lastSystemRebindAt = AtomicLong(0L)

        fun kickStartBinding(context: Context) {
            if (isConnected || selfBinding != null) return
            val appContext = context.applicationContext
            // 自绑定后 1.5 秒还没连上，说明通知服务没有挂在监听的 ServiceRecord 上，改让系统重新走绑定流程
            selfBindingHandler.postDelayed({
                if (!isConnected) triggerSystemRebind(appContext)
            }, SYSTEM_REBIND_DELAY_MS)
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) {}
                override fun onServiceDisconnected(name: ComponentName) {}
            }
            val bound = try {
                appContext.bindService(
                    Intent(appContext, ParcelNotificationListenerService::class.java),
                    conn,
                    Context.BIND_AUTO_CREATE
                )
            } catch (_: Throwable) {
                false
            }
            if (!bound) return
            selfBinding = conn
            selfBindingContext = appContext
            selfBindingHandler.postDelayed({ releaseSelfBinding() }, SELF_BINDING_MAX_MS)
        }

        private fun releaseSelfBinding() {
            val conn = selfBinding ?: return
            val ctx = selfBindingContext
            selfBinding = null
            selfBindingContext = null
            if (ctx != null) {
                try { ctx.unbindService(conn) } catch (_: Throwable) {}
            }
        }

        // 监听器没有主动解绑过时 requestRebind 是空操作，系统也不会自行重绑。
        // 切换自身一个空组件的启用状态会广播 PACKAGE_CHANGED，通知服务收到后 rebindServices 重新绑定所有已授权监听器，
        // 等效于用户在通知栏把「取件码」磁贴关一下再开。
        private fun triggerSystemRebind(context: Context) {
            if (isConnected) return
            val now = System.currentTimeMillis()
            val last = lastSystemRebindAt.get()
            if (now - last < SYSTEM_REBIND_THROTTLE_MS) return
            if (!lastSystemRebindAt.compareAndSet(last, now)) return
            try {
                val pm = context.packageManager
                val comp = ComponentName(context, RebindTriggerReceiver::class.java)
                val enabled = pm.getComponentEnabledSetting(comp) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                pm.setComponentEnabledSetting(
                    comp,
                    if (enabled) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
                Store.addLog(context, "通知监听未连接，已让系统重新绑定")
            } catch (e: Throwable) {
                Store.addLog(context, "让系统重新绑定失败: ${e.message}")
            }
        }

        /** 应用回到前台时无条件扫一遍通知栏：进程被冻结时绑定还在、但通知回调可能没送达 */
        fun rescanNotifications() {
            val service = instance ?: return
            if (!isConnected) return
            val now = System.currentTimeMillis()
            if (now - lastRescanAt < RESCAN_THROTTLE_MS) return
            lastRescanAt = now
            service.replayRecentNotifications()
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
        val context = applicationContext
        val now = System.currentTimeMillis()
        val lastConnected = Store.getLong(context, "listener_last_connected_at")
        val duration = if (lastConnected > 0 && now >= lastConnected) {
            "（本次连接持续 ${Store.formatDuration(now - lastConnected)}）"
        } else ""
        val enabled = NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
        // 断开往往伴随进程被系统回收，日志同步落盘，避免异步写入丢失
        Store.addLog(
            context,
            if (enabled) "通知监听已断开$duration，请求重新绑定" else "通知监听已断开$duration（通知使用权已关闭）",
            sync = true
        )
        if (enabled) ListenerKeepAliveService.requestRebindNow(context)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        releaseSelfBinding()
        val context = applicationContext
        val now = System.currentTimeMillis()
        if (now - lastConnectedLogAt > 2_000L) {
            lastConnectedLogAt = now
            val requestedAt = ListenerKeepAliveService.lastRebindAtMillis()
            val cost = if (requestedAt > 0 && now - requestedAt in 1_000..RECONNECT_COST_WINDOW_MS) {
                "（重连耗时 ${Store.formatDuration(now - requestedAt)}）"
            } else ""
            Store.addLog(context, "通知监听已连接$cost")
        }
        // 拉起保活前台服务，降低进程被系统回收导致监听断开的概率
        if (LegacyData.getMainSwitch(context)) ListenerKeepAliveService.start(context)
        replayRecentNotifications()
        Store.saveLong(context, "listener_last_connected_at", now)
    }

    /** 重连后补处理断开期间仍在通知栏的通知：窗口从上次连接算起（最少 30 分钟、最多 12 小时） */
    private fun replayRecentNotifications() {
        try {
            isReplaying = true
            val now = System.currentTimeMillis()
            val lastConnected = Store.getLong(applicationContext, "listener_last_connected_at")
            val cutoff = if (lastConnected > 0) {
                maxOf(now - REPLAY_MAX_WINDOW_MS, minOf(now - REPLAY_MIN_WINDOW_MS, lastConnected))
            } else {
                now - REPLAY_MIN_WINDOW_MS
            }
            activeNotifications
                ?.filter { it.postTime >= cutoff }
                ?.forEach { onNotificationPosted(it) }
        } catch (_: Throwable) {
        } finally {
            isReplaying = false
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val context = applicationContext
        try {
            val pkg = sbn.packageName ?: return
            if (!LegacyData.isMainSwitchEnabled(context)) return
            val extras = sbn.notification.extras
            val title = extras.getString(Notification.EXTRA_TITLE) ?: ""
            val conversationTitle = extras.getString(Notification.EXTRA_CONVERSATION_TITLE) ?: ""
            val subText = extras.getString(Notification.EXTRA_SUB_TEXT) ?: ""
            val text = extractNotificationText(extras)
            when (pkg) {
                ThirdPartyDefaults.PDD_PACKAGE, ThirdPartyDefaults.DOUYIN_PACKAGE, ThirdPartyDefaults.XHS_PACKAGE -> {
                    // 多个标题：任一命中即可。用户没填任何标题时才回退到默认标题。
                    if (LegacyData.isAppSwitchEnabled(context, pkg)) {
                        val saved = LegacyData.getTitlesForPackage(context, pkg, 5, ThirdPartyDefaults.defaultTitleFor(pkg))
                            .flatMap { LegacyData.splitTitles(it) }.filter { it.isNotBlank() }
                        if (saved.isNotEmpty() && saved.any { it == title.trim() }) {
                            LegacyData.addLog(context, "$pkg 通知命中标题（正文 ${text.length} 字，已脱敏）")
                            addNotificationAsCustomSmsIfNotInInboxDelayed(context, text)
                        }
                    }
                }
                ThirdPartyDefaults.WECHAT_PACKAGE -> {
                    // 微信按会话名匹配，支持多个联系人；不再注入默认名字，没填则不监听。
                    if (LegacyData.isAppSwitchEnabled(context, pkg)) {
                        val titles = LegacyData.getTitlesForPackage(context, pkg, 5)
                        val saved = titles.flatMap { LegacyData.splitTitles(it) }.filter { it.isNotBlank() }
                        val candidates = listOf(title, conversationTitle, subText, sbn.notification.tickerText?.toString() ?: "")
                            .map { it.trim() }.filter { it.isNotEmpty() }
                        val matched = saved.isNotEmpty() && candidates.any { cand -> saved.any { it == cand } }
                        if (matched && text.isNotBlank() && shouldSaveBasedOnParse(context, text)) {
                            addNotificationAsCustomSmsIfNotInInboxDelayed(context, text)
                        }
                    }
                }
                else -> {
                    if (sbn.isOngoing) return
                    if (pkg == context.packageName) return
                    if (LegacyData.getSystemSmsNotifySwitch(context) && LegacyData.getSystemSmsPackages(context).contains(pkg)) {
                        if (text.isNotBlank()) {
                            LegacyData.addLog(context, "短信 App 通知命中（正文 ${text.length} 字，已脱敏）")
                            addNotificationAsCustomSmsIfNotInInboxDelayed(context, text)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("ParcelNotifyService", "通知处理出错: ${e.message}")
            LegacyData.addLog(context, "通知处理出错: ${e.message}")
        }
    }

    private fun addNotificationAsCustomSmsIfNotInInboxDelayed(context: Context, content: String) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val prev = lastContent
            if (prev != null && prev == content && (now - lastTs) < 2000L) return
            lastContent = content; lastTs = now
        }
        executor.execute {
            try { Thread.sleep(1000L) } catch (_: Exception) {}
            val exists = try { LegacySmsUtil.inboxContainsBodyRecent(context, content, 12 * 60 * 60 * 1000L) } catch (_: Exception) { false }
            if (!exists) {
                val now = System.currentTimeMillis()
                LegacyData.addCustomSms(context, SmsModelJson(now.toString(), LegacySmsUtil.CUSTOM_SMS_PREFIX + content, now))
                if (!isReplaying) LegacyData.addLog(context, "通知保存为取件码（正文 ${content.length} 字，已脱敏）")
            } else if (!isReplaying) {
                LegacyData.addLog(context, "通知文本已在短信箱，跳过保存（正文 ${content.length} 字，已脱敏）")
            }
            // 关键：无论是否写入 custom_sms，都必须同步一次系统短信箱。
            // 短信已入库时只跳过「重复保存」，不能跳过刷新——否则当 SMS_RECEIVED 被 ROM 拦截时，
            // 新取件码已经躺在系统短信箱里，首页/小组件/岛却永远不会更新。
            try {
                com.parcel.redesign.util.DataSyncManager.syncNow(context, "通知监听")
            } catch (e: Exception) {
                LegacyData.addLog(context, "通知同步失败: ${e.message}")
            }
        }
    }

    private fun shouldSaveBasedOnParse(context: Context, content: String): Boolean {
        if (content.isBlank()) return false
        return try {
            val parser = SmsParser()
            loadCustomRulesToParser(context, parser)
            parser.parseSms(content).success
        } catch (e: Exception) {
            LegacyData.addLog(context, "通知解析出错: ${e.message}")
            false
        }
    }

    private fun extractNotificationText(extras: Bundle): String {
        val main = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence("android.text"))?.toString()
        if (!main.isNullOrBlank()) return main
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?: extras.getCharSequenceArray("android.textLines")
        val fromLines = lines?.mapNotNull { it?.toString() }?.lastOrNull { it.isNotBlank() }
        if (!fromLines.isNullOrBlank()) return fromLines
        val messages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArray("android.messages", Bundle::class.java)
        } else {
            @Suppress("DEPRECATION") extras.getParcelableArray("android.messages")
        }
        val lastMsgText = messages?.lastOrNull()?.let { it as? Bundle }?.getCharSequence("text")?.toString()
        if (!lastMsgText.isNullOrBlank()) return lastMsgText
        return ""
    }

    override fun onDestroy() {
        isConnected = false
        if (instance === this) instance = null
        super.onDestroy()
    }
}
