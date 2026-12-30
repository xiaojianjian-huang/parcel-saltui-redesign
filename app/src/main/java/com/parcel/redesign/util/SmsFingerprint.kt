package com.parcel.redesign.util

import android.content.Context
import android.provider.Telephony

/**
 * 系统短信收件箱轻量指纹：只查 _id + date 两列，用于低成本判断短信箱是否有新增/删改。
 * ColorOS 等 ROM 可能不向第三方发 SMS_RECEIVED、也不通知 content://sms/inbox 的 ContentObserver，
 * 因此进程存活时的定时轮询与前台回前台比对都依赖本指纹做兜底，避免每次都全量读库解析。
 */
object SmsFingerprint {
    private val lock = Any()
    @Volatile private var last: String? = null

    fun snapshot(context: Context): String {
        val sb = StringBuilder(128)
        val cursor = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf("_id", "date"), null, null, "date DESC"
        ) ?: return "empty"
        cursor.use {
            while (it.moveToNext()) {
                sb.append(it.getLong(0)).append(':').append(it.getLong(1)).append('|')
            }
        }
        return sb.toString()
    }

    /** 进程启动时建立基线，不视为变化 */
    fun init(context: Context) = synchronized(lock) {
        if (last == null) last = safeSnapshot(context)
    }

    /** 与最近一次基线不同则更新基线并返回 true */
    fun consumeChange(context: Context): Boolean = synchronized(lock) {
        val snap = safeSnapshot(context)
        if (snap == null || snap == last) false else { last = snap; true }
    }

    /** 同步完成后刷新基线 */
    fun mark(context: Context) = synchronized(lock) {
        last = safeSnapshot(context)
    }

    private fun safeSnapshot(context: Context): String? =
        try { snapshot(context) } catch (_: Exception) { null }
}
