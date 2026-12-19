package com.parcel.redesign.util

import android.content.Context
import com.parcel.redesign.data.Store
import java.util.concurrent.ConcurrentHashMap

/**
 * UI 操作调试日志：统一写入本地「运行日志」（[Store]），供 LogScreen 查看 / 导出。
 *
 * 仅在需要定位输入框滚动 / 键盘交互问题时使用。
 * [minIntervalMs] 用于对高频调用（滚动计算、位置变化）节流，避免刷屏与 SharedPreferences 频繁写。
 */
object UiLog {
    private var appCtx: Context? = null
    fun init(ctx: Context) { appCtx = ctx.applicationContext }

    private val lastAt = ConcurrentHashMap<String, Long>()

    /**
     * @param tag 事件标签，例如 "focus/取件码"、"newline/格口"、"scrollSpec"
     * @param msg 事件详情（不要写入短信正文等隐私内容）
     * @param minIntervalMs 同一 tag 的最小写入间隔，0 表示不节流（重要的低频操作全记）
     */
    fun d(tag: String, msg: String, minIntervalMs: Long = 0L) {
        val ctx = appCtx ?: return
        if (minIntervalMs > 0) {
            val now = System.currentTimeMillis()
            val last = lastAt[tag] ?: 0L
            if (now - last < minIntervalMs) return
            lastAt[tag] = now
        }
        try { Store.addLog(ctx, "[$tag] $msg") } catch (_: Exception) {}
    }
}
