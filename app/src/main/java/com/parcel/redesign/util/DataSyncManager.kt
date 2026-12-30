package com.parcel.redesign.util

import android.content.Context
import android.content.Intent
import com.parcel.redesign.data.Repository
import com.parcel.redesign.data.Store
import com.parcel.redesign.widget.WidgetRefresher

/**
 * 统一数据同步入口：全量读系统短信 + 自定义短信 → 写进程内缓存 → 刷新小组件 → 同步岛 → 通知前台。
 * 供短信广播、系统短信库 ContentObserver、通知监听服务共用，避免多条后台链路各自分叉或漏刷新。
 * 小组件刷新器自带内容签名去重，重复触发不会产生多余 IPC。
 */
object DataSyncManager {
    fun syncNow(context: Context, tag: String) {
        val app = context.applicationContext
        val cached = Repository.loadProcessResultWithVersion(app)
        val result = cached.result
        WidgetRefresher.refreshFromResult(app, result)
        LiveUpdateManager.syncFromData(
            app, result.parcels, LiveUpdateManager.getSortMode(app)
        )
        app.sendBroadcast(Intent(ACTION_CUSTOM_SMS_ADDED).setPackage(app.packageName))
        Store.addLog(app, "$tag 同步完成（成功 ${result.successful.size} 条，待取 ${result.parcels.sumOf { it.num }} 件）")
        // 同步完成后刷新短信箱指纹基线，避免下一次轮询/前台检测重复触发
        SmsFingerprint.mark(app)
    }
}
