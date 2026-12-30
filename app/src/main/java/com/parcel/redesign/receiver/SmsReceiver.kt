package com.parcel.redesign.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.util.DataSyncManager
import java.util.concurrent.Executors

/**
 * 实时短信广播接收器：直接 goAsync 在后台线程完成同步，不再拉起前台服务。
 * 旧版 startForegroundService 在 ColorOS 等 ROM 的后台场景易被拦且异常被静默吞掉，
 * 导致新短信已入库却没有任何刷新；goAsync 在广播窗口内完成读库+刷新，兼容性与可靠性更高。
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val pending = goAsync()
        LegacyData.addLog(context, "短信接收广播触发")
        executor.execute {
            try {
                DataSyncManager.syncNow(context.applicationContext, "短信广播")
            } catch (e: Exception) {
                LegacyData.addLog(context, "短信广播同步失败: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val executor = Executors.newSingleThreadExecutor()
    }
}
