package com.parcel.redesign

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.provider.Telephony
import android.util.Log
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.util.DataSyncManager
import com.parcel.redesign.util.SmsFingerprint
import com.parcel.redesign.widget.WidgetRefresher

/**
 * 进程级监听：
 * 1. 深浅色切换：主动重推小组件，让文字与背景以当前配置重新解析，保证反色同步；
 * 2. 系统短信库变化：ContentObserver 快速响应 + 定时指纹轮询兜底。
 *    ColorOS 等 ROM 可能不给第三方 App 发 SMS_RECEIVED，也可能不通知 content://sms/inbox 的
 *    ContentObserver；只要进程存活，两条兜底链路都能发现短信箱变化并同步首页/小组件/岛。
 */
class ParcelApplication : Application() {
    private var lastNight: Int = -1
    private var configReceiver: BroadcastReceiver? = null
    private var smsObservers: MutableList<ContentObserver> = mutableListOf()
    private var smsHandlerThread: HandlerThread? = null
    private var smsHandler: Handler? = null

    override fun onCreate() {
        super.onCreate()
        lastNight = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val night = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                if (night != lastNight) {
                    lastNight = night
                    // 配置已更新，用缓存 items + 当前资源重新解析文字/背景颜色，保证反色同步且不读短信
                    WidgetRefresher.redrawCached(ctx.applicationContext)
                }
            }
        }
        try {
            val filter = IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(receiver, filter)
            }
            configReceiver = receiver
        } catch (e: Exception) {
            Log.e("ParcelApplication", "register configReceiver: ${e.message}")
        }
        registerSmsObserver()
        // 主开关开启时拉起常驻保活服务，保持进程存活与通知监听连接；
        // 后台启动被系统拒绝时由开机/亮屏/5 分钟闹钟/回前台补扫等时机兜底。
        if (LegacyData.getMainSwitch(applicationContext)) {
            com.parcel.redesign.service.ListenerKeepAliveService.start(applicationContext)
        }
    }

    private fun registerSmsObserver() {
        try {
            val thread = HandlerThread("parcel_sms_observer").apply { start() }
            val handler = Handler(thread.looper)
            smsHandler = handler
            val syncRunnable = Runnable {
                try {
                    DataSyncManager.syncNow(applicationContext, "短信库变更")
                } catch (e: Exception) {
                    LegacyData.addLog(applicationContext, "短信库同步失败: ${e.message}")
                }
            }
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    super.onChange(selfChange)
                    // 1500ms 合并同一条短信入库引发的多次 onChange（部分 ROM 会连续间隔 1~2 秒通知）
                    handler.removeCallbacks(syncRunnable)
                    handler.postDelayed(syncRunnable, 1500L)
                }
            }
            // 同时监听 content://sms 与 content://sms/inbox：
            // 部分 ROM 短信入库只通知父 URI，只监听 inbox 会漏掉 onChange。
            val uris = listOf(Telephony.Sms.CONTENT_URI, Telephony.Sms.Inbox.CONTENT_URI)
            for (uri in uris) {
                contentResolver.registerContentObserver(uri, true, observer)
            }
            smsObservers.add(observer)
            smsHandlerThread = thread

            // 进程启动建立短信箱指纹基线，并启动 60 秒一次的低开销轮询作为兜底。
            SmsFingerprint.init(applicationContext)
            LegacyData.addLog(applicationContext, "进程启动：短信库监听已就绪")
            val pollRunnable = object : Runnable {
                override fun run() {
                    try {
                        if (SmsFingerprint.consumeChange(applicationContext)) {
                            DataSyncManager.syncNow(applicationContext, "短信库轮询")
                        }
                    } catch (e: Exception) {
                        LegacyData.addLog(applicationContext, "短信库轮询失败: ${e.message}")
                    } finally {
                        handler.postDelayed(this, POLL_INTERVAL_MS)
                    }
                }
            }
            handler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
        } catch (e: Exception) {
            Log.e("ParcelApplication", "register smsObserver: ${e.message}")
        }
    }

    override fun onTerminate() {
        // 同一个 observer 实例注册了多个 URI，注销一次即可
        smsObservers.firstOrNull()?.let { observer ->
            try { contentResolver.unregisterContentObserver(observer) } catch (_: Exception) {}
        }
        smsObservers.clear()
        smsHandler?.removeCallbacksAndMessages(null)
        try { smsHandlerThread?.quitSafely() } catch (_: Exception) {}
        configReceiver?.let { receiver ->
            try { unregisterReceiver(receiver) } catch (_: Exception) {}
        }
        super.onTerminate()
    }

    private companion object {
        const val POLL_INTERVAL_MS = 60_000L
    }
}
