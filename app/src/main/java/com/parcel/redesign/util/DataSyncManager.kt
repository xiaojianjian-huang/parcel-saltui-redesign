package com.parcel.redesign.util

import android.content.Context
import android.content.Intent
import com.parcel.redesign.data.Repository
import com.parcel.redesign.data.Store
import com.parcel.redesign.widget.WidgetRefresher

/**
 * 统一数据同步入口：全量读系统短信 + 自定义短信 → 写进程内缓存 → 刷新小组件 → 同步岛 → 通知前台。
 * 供短信广播、系统短信库 ContentObserver、通知监听服务共用，避免多条后台链路各自分叉或漏刷新。
 *
 * 去重：一次短信入库会触发多条链路（SMS_RECEIVED / 两个 URI 的 ContentObserver / 通知监听 /
 * 轮询 / 前台检测），且同一条短信在 ContentObserver 里可能连续多次 onChange。
 * 这里以「系统短信箱指纹 + 自定义短信 + 已取件状态 + 地址映射/编辑」组成内容签名，
 * 签名未变化直接跳过，避免重复全量读库、重复推岛与刷屏式运行日志。
 */
object DataSyncManager {
    private val lock = Any()
    @Volatile private var lastSignature: String? = null

    fun syncNow(context: Context, tag: String) {
        val app = context.applicationContext
        synchronized(lock) {
            // 轻量签名：只查收件箱 _id/date 与本地 SharedPreferences，不做全量短信解析
            val signature = buildSignature(app)
            if (signature == lastSignature) return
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
            lastSignature = signature
        }
    }

    private fun buildSignature(app: Context): String = buildString {
        append(SmsFingerprint.snapshot(app))
        append("|c|")
        Store.getCustomSms(app).joinTo(this, ";") { "${it.id}:${it.timestamp}" }
        append("|d|")
        Store.getSet(app, "completedIds").sorted().joinTo(this, ",")
        append("|m|")
        append(Store.getAddressMappings(app))
        append("|e|")
        append(Store.getEdits(app))
    }
}
