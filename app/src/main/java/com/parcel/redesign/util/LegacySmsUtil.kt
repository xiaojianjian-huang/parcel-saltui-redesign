package com.parcel.redesign.util

import android.content.Context
import android.provider.Telephony
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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

    fun isCustomSms(body: String): Boolean = body.startsWith(CUSTOM_SMS_PREFIX)

    fun formatPickupCode(code: String): String = code.split(",").joinToString(", ") { part ->
        val t = part.trim()
        val digits = t.filter { it.isDigit() }
        if (digits.length >= 8 && digits.length == t.length) digits.chunked(4).joinToString(" ") else t
    }

    fun dateTimeString(ts: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ts))

    fun isSameDay(a: Long, b: Long): Boolean {
        val c1 = Calendar.getInstance().apply { timeInMillis = a }
        val c2 = Calendar.getInstance().apply { timeInMillis = b }
        return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
                c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
    }
}
