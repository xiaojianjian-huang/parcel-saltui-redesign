package com.parcel.redesign.util

import android.content.Context
import android.provider.Telephony
import com.parcel.redesign.data.SmsModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object SmsUtil {
    /** 读取收件箱短信（需 READ_SMS 权限），daysFilter<=0 表示全部 */
    fun readSms(context: Context, daysFilter: Int): List<SmsModel> {
        val result = mutableListOf<SmsModel>()
        var selection: String? = null
        var args: Array<String>? = null
        if (daysFilter > 0) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_YEAR, -(daysFilter - 1))
            }
            selection = "date >= ?"
            args = arrayOf(cal.timeInMillis.toString())
        }
        try {
            val cursor = context.contentResolver.query(
                // 只读收件箱：取件码短信都在 inbox，避免扫描已发送/草稿等无关短信
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf("_id", "body", "date"), selection, args, "date DESC"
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
            Store_log(context, "读取短信失败: ${e.message}")
        }
        return result
    }

    private fun Store_log(context: Context, text: String) {
        try { com.parcel.redesign.data.Store.addLog(context, text) } catch (_: Exception) {}
    }
}

fun isSameDay(a: Long, b: Long): Boolean {
    val c1 = Calendar.getInstance().apply { timeInMillis = a }
    val c2 = Calendar.getInstance().apply { timeInMillis = b }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
            c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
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
