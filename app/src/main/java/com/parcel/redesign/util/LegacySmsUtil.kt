package com.parcel.redesign.util

import android.content.Context
import android.provider.Telephony

/** 原项目 SmsUtil 的补充能力（通知监听、自定义短信识别、格式化） */
object LegacySmsUtil {
    const val CUSTOM_SMS_PREFIX = "【自定义取件短信】"

    /** 收件箱近 windowMs 毫秒内是否存在正文完全相同的短信 */
    fun inboxContainsBodyRecent(context: Context, body: String, windowMs: Long = 60 * 60 * 1000L): Boolean {
        return try {
            val since = System.currentTimeMillis() - windowMs
            val cursor = context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf("_id"),
                "date >= ? AND body = ?",
                arrayOf(since.toString(), body),
                null
            )
            cursor?.use { it.count > 0 } ?: false
        } catch (_: Exception) { false }
    }

}
