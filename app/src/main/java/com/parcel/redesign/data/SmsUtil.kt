package com.parcel.redesign.data

import android.content.Context
import android.provider.Telephony
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SmsUtil {
    /** 读取收件箱全部短信（需 READ_SMS 权限） */
    fun readSms(context: Context): List<SmsModel> {
        val result = mutableListOf<SmsModel>()
        try {
            val cursor = context.contentResolver.query(
                // 只读收件箱：取件码短信都在 inbox，避免扫描已发送/草稿等无关短信
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf("_id", "body", "date"), null, null, "date DESC"
            )
            cursor?.use {
                if (it.moveToFirst()) {
                    do {
                        val id = it.getLong(it.getColumnIndexOrThrow("_id")).toString()
                        val body = it.getString(it.getColumnIndexOrThrow("body")) ?: ""
                        val ts = it.getLong(it.getColumnIndexOrThrow("date"))
                        result.add(SmsModel(id, body, ts))
                    } while (it.moveToNext())
                }
            }
        } catch (e: Exception) {
            try { Store.addLog(context, "读取短信失败: ${e.message}") } catch (_: Exception) {}
        }
        return result
    }
}

fun dateToString(ts: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

/** 滞留时长描述：给定时长得到「X 小时 / X 天」 */
fun stayDuration(ts: Long, now: Long = System.currentTimeMillis()): String {
    val mins = ((now - ts) / 60000).coerceAtLeast(0)
    return when {
        mins < 60 -> "$mins 分钟"
        mins < 60 * 24 -> "${mins / 60} 小时"
        else -> "${mins / (60 * 24)} 天"
    }
}

/** 取件码显示格式化：8 位以上纯数字按 4 位分隔 */
fun formatCode(code: String): String = code.split(",").joinToString(", ") { part ->
    val t = part.trim()
    val digits = t.filter { it.isDigit() }
    if (digits.length >= 8 && digits.length == t.length) digits.chunked(4).joinToString(" ") else t
}

/** 取件码 + 柜号显示文本：有柜机号时拼为「取件码·N柜」（直接显示 N柜，不显示 N号柜），小组件使用 */
fun formatCodeWithLocker(code: String, lockerNumber: String): String {
    val formatted = formatCode(code)
    val locker = lockerNumber.trim().removeSuffix("号柜").removeSuffix("柜").removeSuffix("号")
    return if (locker.isNotEmpty()) "$formatted·${locker}柜" else formatted
}
