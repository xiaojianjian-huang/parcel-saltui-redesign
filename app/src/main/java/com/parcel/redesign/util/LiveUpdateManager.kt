package com.parcel.redesign.util

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.parcel.redesign.MainActivity
import com.parcel.redesign.R
import com.parcel.redesign.data.ParcelData
import com.parcel.redesign.data.Repository
import com.parcel.redesign.data.Store
import com.parcel.redesign.receiver.LiveUpdateCancelReceiver
import com.parcel.redesign.receiver.LiveUpdateStartReceiver

/**
 * 安卓 Live Update（状态栏「岛」/灵动胶囊）取件码显示。
 * 依据 Android 16 Live Updates 规范：标准样式 + ongoing + requestPromotedOngoing，
 * 通过 setShortCriticalText 在岛(chip)上显示取件码，并可按用户设置的显示时长自动结束。
 */
object LiveUpdateManager {
    /**
     * 同步信号：任何影响岛显示的操作（开关、显示方式、显示时段、筛选、数据变更、回前台）
     * 都调用 requestSync() 递增；主页的同步 effect 收集此信号后，无条件按
     * 「实况开关 + 当前时段 + 是否有待取件」重新决定显示或取消，避免"改了设置却不上岛/不下岛"。
     */
    private val _syncTick = MutableStateFlow(0)
    val syncTick: StateFlow<Int> = _syncTick.asStateFlow()
    fun requestSync() { _syncTick.value++ }

    const val CHANNEL_ID = "parcel_live_update"
    const val CHANNEL_NAME = "取件码实时动态"
    const val NOTIFICATION_ID = 20251
    const val ACTION_CANCEL = "com.parcel.redesign.LIVE_UPDATE_CANCEL"
    const val ACTION_SHOW = "com.parcel.redesign.LIVE_UPDATE_SHOW"
    const val ACTION_PERIOD_END = "com.parcel.redesign.LIVE_UPDATE_PERIOD_END"
    // PendingIntent requestCode：SHOW / 用户关闭 / 到点结束必须互不相同，否则 set 会互相覆盖
    private const val REQ_SHOW = 302
    private const val REQ_CANCEL = 301
    private const val REQ_PERIOD_END = 303
    // 设置键
    const val KEY_ENABLED = "live_update_enabled"
    const val KEY_MODE = "live_update_mode"
    const val KEY_PERIOD = "live_update_period"
    // 显示方式
    const val MODE_ALWAYS = "有件常驻"
    const val MODE_DAILY = "每日定时"
    val MODE_OPTIONS = listOf(MODE_ALWAYS, MODE_DAILY)
    // 显示时段（每日定时）
    const val PERIOD_ALL_DAY = "全天"
    val PERIOD_OPTIONS = listOf("全天", "08:00-12:00", "12:00-18:00", "18:00-22:00", "22:00-08:00")

    fun isEnabled(context: Context): Boolean = Store.getBool(context, KEY_ENABLED, false)

    fun saveEnabled(context: Context, value: Boolean) = Store.saveBool(context, KEY_ENABLED, value)

    fun getMode(context: Context): String = Store.getStr(context, KEY_MODE, MODE_ALWAYS)

    fun saveMode(context: Context, mode: String) = Store.saveStr(context, KEY_MODE, mode)

    fun getPeriod(context: Context): String = Store.getStr(context, KEY_PERIOD, PERIOD_ALL_DAY)

    fun savePeriod(context: Context, period: String) = Store.saveStr(context, KEY_PERIOD, period)

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "在状态栏实时动态中显示取件码"
            }
            nm.createNotificationChannel(channel)
        }
    }

    /** 在岛上显示取件信息；title 为标题，codes 为展开后的取件码文本，chipText 为岛(chip)上的简短文字 */
    fun show(context: Context, title: String, codes: String, chipText: String) {
        if (!isEnabled(context)) return
        createChannel(context)

        val openApp = PendingIntent.getActivity(
            context, 300,
            Intent(context, MainActivity::class.java).apply { putExtra("from_live_update", true) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancel = PendingIntent.getBroadcast(
            context, REQ_CANCEL,
            Intent(context, LiveUpdateCancelReceiver::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.ifBlank { "待取件" })
            .setContentText(codes)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            // 关键：请求系统提升为 Live Update（岛/chip）
            .setRequestPromotedOngoing(true)
            .setStyle(NotificationCompat.BigTextStyle().bigText(codes))
            .addAction(NotificationCompat.Action.Builder(null, "查看", openApp).build())
            .addAction(NotificationCompat.Action.Builder(null, "关闭", cancel).build())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            builder.setShortCriticalText(chipText.take(7))
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(NOTIFICATION_ID, builder.build())
        } catch (_: Exception) {
        }

        schedulePeriodAlarms(context)
    }

    /**
     * 当前是否应在岛上显示：
     * - 有件常驻：始终显示
     * - 每日定时：仅当前时间落在设定时段内显示
     */
    fun shouldShowNow(context: Context): Boolean {
        if (getMode(context) == MODE_DAILY) return isWithinPeriod(context)
        return true
    }

    /** 兼容旧调用点：安排时段闹钟（现在同时排开始与结束，见 schedulePeriodAlarms） */
    fun scheduleCancel(context: Context) = schedulePeriodAlarms(context)

    /**
     * 按显示方式安排时段闹钟：
     * - 有件常驻 / 未开启：撤销所有闹钟。
     * - 每日定时：排两个闹钟——时段起点发 ACTION_SHOW 上岛、时段终点发 ACTION_CANCEL 下岛。
     *   两个闹钟都取「严格晚于当前时刻的最近边界」，避免广播触发后重排到过去时刻造成自激循环。
     */
    fun schedulePeriodAlarms(context: Context) {
        val am = try {
            context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        } catch (_: Exception) { return }

        // 非「每日定时」或「全天」（全天=一直显示，无上岛/下岛边界）：不需要闹钟，撤销掉
        if (!isEnabled(context) || getMode(context) != MODE_DAILY || getPeriod(context) == PERIOD_ALL_DAY) {
            try { am.cancel(showPI(context)); am.cancel(cancelPI(context)) } catch (_: Exception) {}
            return
        }

        try {
            setAlarm(am, nextBoundaryMillis(context, start = true), showPI(context))
            setAlarm(am, nextBoundaryMillis(context, start = false), cancelPI(context))
        } catch (_: Exception) {}
    }

    private fun showPI(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQ_SHOW,
        Intent(context, LiveUpdateStartReceiver::class.java).apply { action = ACTION_SHOW },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** 时段终点闹钟：发到 StartReceiver，由它统一「下岛 + 排下一天的闹钟」形成循环 */
    private fun cancelPI(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQ_PERIOD_END,
        Intent(context, LiveUpdateStartReceiver::class.java).apply { action = ACTION_PERIOD_END },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun setAlarm(am: AlarmManager, atMs: Long, pi: PendingIntent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        } else {
            am.set(AlarmManager.RTC_WAKEUP, atMs, pi)
        }
    }

    /**
     * 求时段边界中「严格晚于当前时刻」的最近时刻（毫秒）。
     * start=true 取时段起点，start=false 取时段终点。
     * - 普通时段(s<=e)：起点/终点都在同一天；
     * - 跨天时段(s>e)：终点落在次日；
     * - 全天：等价于 00:00 起点、次日 00:00 终点。
     * 必须严格 > now：若排在过去，setExact 会立即触发广播→同步里又重排同一个过去时刻→形成自激循环。
     */
    private fun nextBoundaryMillis(context: Context, start: Boolean): Long {
        val period = getPeriod(context)
        val (s, e) = if (period == PERIOD_ALL_DAY) 0 to 1440
                     else (parsePeriodMinutes(period) ?: return System.currentTimeMillis() + 60_000L)
        val crossDay = s > e
        val minute = if (start) s else e
        val now = System.currentTimeMillis()
        val cal = java.util.Calendar.getInstance()
        var best = Long.MAX_VALUE
        // 候选日：昨天/今天/明天/后天，足以覆盖跨天时段起点与次日终点
        for (dayOffset in -1..2) {
            val endDayOffset = if (!start && crossDay) dayOffset + 1 else dayOffset
            val t = boundaryAt(cal, endDayOffset, minute)
            if (t > now && t < best) best = t
        }
        return if (best == Long.MAX_VALUE) now + 86_400_000L else best
    }

    private fun boundaryAt(base: java.util.Calendar, dayOffset: Int, minuteOfDay: Int): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = base.timeInMillis
        cal.add(java.util.Calendar.DAY_OF_MONTH, dayOffset)
        cal.set(java.util.Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        cal.set(java.util.Calendar.MINUTE, minuteOfDay % 60)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /** 后台同步入口：加载当前待取件数据，按开关+时段+排序重算一次岛（请在 IO 线程调用） */
    fun syncFromRepository(context: Context) {
        val result = Repository.loadProcessResult(context)
        syncFromData(context, result.parcels, getSortMode(context))
    }

    fun getSortMode(context: Context): String =
        Store.getStr(context, "sort", "名称顺序").let { if (it == "默认排序") "名称顺序" else it }

    /**
     * 按「开关 + 当前时段 + 待取件 + 排序/地址规则」统一重算岛的显示或取消。
     * 主页 effect 与「开始闹钟」接收器共用这一份，避免两处逻辑分叉。
     */
    fun syncFromData(context: Context, parcels: List<ParcelData>, sortMode: String) {
        if (!isEnabled(context)) { cancel(context); return }
        if (!shouldShowNow(context)) {
            // 当前不在时段：先移除通知，但要为下一个时段起点排好「开始闹钟」，并安排本次时段结束的「取消闹钟」
            cancelNotification(context)
            schedulePeriodAlarms(context)
            return
        }
        val pending = parcels.flatMap { group ->
            val notDone = group.smsDataList.filterNot { it.isCompleted }
            if (sortMode == "时间倒序") notDone.sortedByDescending { it.sms.timestamp } else notDone
        }
        // 时段内但无待取件：下岛但保留闹钟，等待下一边界自动重算（保持每日循环）
        if (pending.isEmpty()) { cancelNotification(context); schedulePeriodAlarms(context); return }

        val mappings = Store.getAddressMappings(context)
        fun shortAddr(original: String): String {
            val tag = mappings[original]?.takeIf { it.isNotBlank() }
            val s = tag ?: original
            return if (s.length > 6) s.take(6) + "…" else s
        }
        // 显示宽度：中日韩全角按 2、其余按 1。按「宽度单位」而非字符数预算，避免两列总宽超过
        // 通知正文可用宽度而被 TextView 软换行成第 3 行（Live Update 是系统模板、纯文本，无法用 maxLines 强制）。
        fun dispWidth(s: String): Int =
            s.fold(0) { acc, c -> acc + if (c.code in 0x2E80..0xFFFF) 2 else 1 }

        // A 方式：每列预算 16 宽度单位（两列 + 4 空格 gap ≈ 36，低于正文可用宽度 → 永不软换行 → 固定两行）。
        val colBudget = 16
        fun ellipsize(s: String, budget: Int): String {
            if (dispWidth(s) <= budget) return s
            val sb = StringBuilder()
            var w = 0
            // 预留 1 个全角(2 宽度)给省略号
            for (c in s) {
                val cw = if (c.code in 0x2E80..0xFFFF) 2 else 1
                if (w + cw > budget - 2) break
                sb.append(c); w += cw
            }
            return sb.toString().trimEnd() + "…"
        }

        val gap = " ".repeat(4)
        fun twoCols(items: List<String>): String {
            if (items.isEmpty()) return ""
            // 每项再按列预算兜底截断，保证任何情况下每行都不超宽
            val fitted = items.map { ellipsize(it, colBudget) }
            val colWidth = fitted.maxOf { dispWidth(it) }
            return fitted.chunked(2).joinToString("\n") { row ->
                if (row.size == 2) {
                    val pad = " ".repeat((colWidth - dispWidth(row[0])).coerceAtLeast(0))
                    row[0] + pad + gap + row[1]
                } else row[0]
            }
        }
        val shown = pending.take(4)
        val allAddrs = shown.map { shortAddr(it.address) }
        val singleAddr = allAddrs.distinct().size <= 1
        val title: String
        val codes: String
        if (singleAddr) {
            title = "${pending.size} 件待取 · ${allAddrs.first()}"
            // 纯取件码：整串保头截断（数字在前，砍尾部）
            codes = twoCols(shown.map { com.parcel.redesign.util.formatCode(it.code) })
        } else {
            title = "${pending.size} 件待取"
            // 多地址：取件码·地址。保住取件码，把地址压到剩余预算内，超长地址被二次截断加 …
            codes = twoCols(shown.map { item ->
                val code = com.parcel.redesign.util.formatCode(item.code)
                val addr = shortAddr(item.address)
                val codeW = dispWidth(code)
                val addrBudget = colBudget - codeW - 1 // 1 给分隔符「·」
                if (addrBudget < 3) {
                    // 剩余预算放不下「一个字+省略号」：取件码优先，地址连同分隔符一起舍弃
                    code
                } else {
                    code + "·" + ellipsize(addr, addrBudget)
                }
            })
        }
        show(context, title, codes, "${pending.size}件待取")
    }

    /** 当前时间是否落在设定时段内（分钟级，支持自定义 HH:mm-HH:mm） */
    private fun isWithinPeriod(context: Context): Boolean {
        val period = getPeriod(context)
        if (period == PERIOD_ALL_DAY) return true
        val (s, e) = parsePeriodMinutes(period) ?: return true
        val cal = java.util.Calendar.getInstance()
        val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        return if (s <= e) nowMin in s until e else nowMin >= s || nowMin < e
    }

    /** 当前时段的结束时刻（毫秒），精确到分钟 */
    private fun periodEndMillis(context: Context): Long {
        val period = getPeriod(context)
        // 全天：次日 00:00 结束
        if (period == PERIOD_ALL_DAY) {
            val cal = java.util.Calendar.getInstance()
            cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
            cal.set(java.util.Calendar.MINUTE, 0)
            cal.set(java.util.Calendar.SECOND, 0)
            cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
            return cal.timeInMillis
        }
        val endMin = parsePeriodMinutes(period)?.second ?: return System.currentTimeMillis() + 60_000L
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, endMin / 60)
        cal.set(java.util.Calendar.MINUTE, endMin % 60)
        cal.set(java.util.Calendar.SECOND, 0)
        // 结束时刻已过（含跨天时段当前已过午夜）：顺延到次日
        if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        return cal.timeInMillis
    }

    /** 解析时段为「当天分钟数」对，如 08:30-18:00 → (510, 1080) */
    private fun parsePeriodMinutes(period: String): Pair<Int, Int>? {
        val m = Regex("^(\\d{1,2}):(\\d{2})-(\\d{1,2}):(\\d{2})$").matchEntire(period) ?: return null
        val sh = m.groupValues[1].toInt(); val sm = m.groupValues[2].toInt()
        val eh = m.groupValues[3].toInt(); val em = m.groupValues[4].toInt()
        if (sh !in 0..23 || sm !in 0..59 || eh !in 0..23 || em !in 0..59) return null
        return (sh * 60 + sm) to (eh * 60 + em)
    }

    /** 解析时段为 (起始小时, 起始分钟, 结束小时, 结束分钟)，供 UI 回填选择器；解析失败返回 null */
    fun parsePeriodParts(period: String): IntArray? {
        val m = Regex("^(\\d{1,2}):(\\d{2})-(\\d{1,2}):(\\d{2})$").matchEntire(period) ?: return null
        return intArrayOf(
            m.groupValues[1].toInt(), m.groupValues[2].toInt(),
            m.groupValues[3].toInt(), m.groupValues[4].toInt()
        )
    }

    /** 由时/分组装时段字符串 HH:mm-HH:mm */
    fun formatPeriod(sh: Int, sm: Int, eh: Int, em: Int): String =
        "%02d:%02d-%02d:%02d".format(sh, sm, eh, em)

    /** 判断一个时段字符串是否为自定义（不在预设列表且非全天） */
    fun isCustomPeriod(period: String): Boolean =
        period != PERIOD_ALL_DAY && period !in PERIOD_OPTIONS

    /** 只移除通知，不触碰时段闹钟（用于「当前不在时段」分支：通知要下掉，但闹钟要留着到点上岛） */
    fun cancelNotification(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {}
    }

    /** 移除通知并撤销所有时段闹钟（开始 + 结束） */
    fun cancel(context: Context) {
        cancelNotification(context)
        try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(showPI(context))
            am.cancel(cancelPI(context))
        } catch (_: Exception) {}
    }

    /** 系统是否允许用户发布 Live Update（用于设置页提示/跳转） */
    fun canPostPromoted(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.canPostPromotedNotifications()
        } else true
    } catch (_: Exception) {
        true
    }
}
