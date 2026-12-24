package com.parcel.redesign.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.parcel.redesign.R
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.SmsModelJson
import com.parcel.redesign.data.ThirdPartyDefaults
import com.parcel.redesign.util.ACTION_CUSTOM_SMS_ADDED
import com.parcel.redesign.util.LegacySmsUtil
import com.parcel.redesign.util.SmsParser
import com.parcel.redesign.util.loadCustomRulesToParser
import com.parcel.redesign.widget.WidgetRefresher

/** 通知监听服务：从第三方 App 通知中提取取件码（移植自原项目） */
class ParcelNotificationListenerService : NotificationListenerService() {

    companion object {
        private val lock = Any()
        @Volatile private var lastContent: String? = null
        @Volatile private var lastTs: Long = 0L
        private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        val enabled = NotificationManagerCompat.getEnabledListenerPackages(applicationContext)
            .contains(applicationContext.packageName)
        if (enabled) requestRebind(ComponentName(this, ParcelNotificationListenerService::class.java))
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val channelId = "parcel_notify_channel"
            if (Build.VERSION.SDK_INT >= 26) {
                val mgr = getSystemService(NotificationManager::class.java)
                if (mgr?.getNotificationChannel(channelId) == null) {
                    val ch = NotificationChannel(channelId, "监听状态", NotificationManager.IMPORTANCE_MIN)
                    ch.setShowBadge(false); ch.enableLights(false); ch.enableVibration(false)
                    mgr?.createNotificationChannel(ch)
                }
            }
            val notif = NotificationCompat.Builder(this, channelId)
                .setOngoing(true)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("取件通知监听")
                .setContentText("监听已开启")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build()
            startForeground(1001, notif)
        } catch (_: Exception) {}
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

    private fun addNotificationAsCustomSms(context: Context, content: String) {
        val now = System.currentTimeMillis()
        LegacyData.addCustomSms(context, SmsModelJson(now.toString(), LegacySmsUtil.CUSTOM_SMS_PREFIX + content, now))
        try {
            // 后台来件（Activity 可能不在前台）时读一次数据并写入进程内缓存：先缓存再发广播，
            // 同时刷新小组件与实时更新通知（岛），前台收到广播可直接复用、不再重复读短信
            val result = com.parcel.redesign.data.Repository.loadProcessResult(context)
            WidgetRefresher.refreshFromResult(context, result)
            com.parcel.redesign.util.LiveUpdateManager.syncFromData(
                context, result.parcels, com.parcel.redesign.util.LiveUpdateManager.getSortMode(context)
            )
            context.sendBroadcast(Intent(ACTION_CUSTOM_SMS_ADDED).setPackage(context.packageName))
        } catch (e: Exception) {
            LegacyData.addLog(context, "通知广播失败: ${e.message}")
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
                addNotificationAsCustomSms(context, content)
                LegacyData.addLog(context, "通知保存为取件码（正文 ${content.length} 字，已脱敏）")
            } else {
                LegacyData.addLog(context, "通知文本已在短信箱，跳过保存（正文 ${content.length} 字，已脱敏）")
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
        try { stopForeground(Service.STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        super.onDestroy()
    }
}
