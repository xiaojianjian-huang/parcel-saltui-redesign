package com.parcel.redesign.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.parcel.redesign.util.LiveUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 每日定时时段边界闹钟的接收器：
 * - ACTION_SHOW：时段开始，后台加载待取件并重算上岛；
 * - ACTION_PERIOD_END：时段结束，下岛并为下一天重新排好开始/结束闹钟（保持每日循环）。
 *
 * 两者都走同一份 syncFromRepository，保证与主页 effect 逻辑一致。
 * 用 goAsync + IO 线程，避免读系统短信阻塞主线程导致 ANR。
 */
class LiveUpdateStartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != LiveUpdateManager.ACTION_SHOW &&
            intent.action != LiveUpdateManager.ACTION_PERIOD_END) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // 始终先按开关判断：关闭状态下要么彻底取消、要么不处理
                if (!LiveUpdateManager.isEnabled(context)) {
                    LiveUpdateManager.cancel(context)
                    return@launch
                }
                // 重新加载数据 + 按开关/时段/排序统一重算岛与闹钟
                LiveUpdateManager.syncFromRepository(context)
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
