package com.parcel.redesign.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch

/**
 * 独立完成广播接收器：统一承接所有尺寸组件取件码行的点击完成动作。
 * 此前由 ParcelWidget3x2 代收，导致普通 2×2 / 澎湃 2×2 的完成动作耦合到 3×2 Provider；
 * 现在各 Provider 均不承担该 action，这里后台处理一次，避免重复切换完成态。
 */
class WidgetCompleteReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WidgetRefresher.ACTION_WIDGET_COMPLETE) return
        val pending = goAsync()
        BaseWidgetProvider.WidgetIoScope.launch {
            try {
                WidgetRefresher.handleComplete(context, intent)
            } catch (e: Exception) {
                android.util.Log.e("WidgetCompleteReceiver", "handleComplete: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }
}
