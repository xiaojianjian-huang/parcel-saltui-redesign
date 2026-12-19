package com.parcel.redesign

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import com.parcel.redesign.widget.WidgetRefresher
import com.parcel.redesign.util.UiLog

/**
 * 监听系统配置变化（尤其是深浅色切换）。
 * AppWidget 的文字颜色在 RemoteViews 中是具体色值、背景走资源引用，二者更新时机不一致，
 * 导致切换深浅色时「反色不同步」。这里在夜间模式变化时主动重新推送小组件，
 * 让文字与背景都以当前配置重新解析，从而及时同步。
 */
class ParcelApplication : Application() {
    private var lastNight: Int = -1
    private var configReceiver: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        UiLog.init(this)
        UiLog.d("app", "Parcel 启动 versionCode=${try { packageManager.getPackageInfo(packageName, 0).versionCode } catch (_: Exception) { -1 }}")
        lastNight = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val night = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                if (night != lastNight) {
                    lastNight = night
                    // 配置已更新，用当前资源重新解析文字/背景颜色，保证反色同步
                    WidgetRefresher.refreshAll(ctx.applicationContext)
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
    }

    override fun onTerminate() {
        configReceiver?.let { receiver ->
            try { unregisterReceiver(receiver) } catch (_: Exception) {}
        }
        super.onTerminate()
    }
}
