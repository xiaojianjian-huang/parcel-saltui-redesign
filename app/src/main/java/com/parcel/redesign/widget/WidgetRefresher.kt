package com.parcel.redesign.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.parcel.redesign.MainActivity
import com.parcel.redesign.R
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.ProcessResult
import com.parcel.redesign.data.Repository
import com.parcel.redesign.data.SmsModel
import com.parcel.redesign.util.formatCode

/** 桌面小部件统一刷新器：2×2 上下结构 / 3×2 左右结构，数据源与主页同源 */
object WidgetRefresher {

    const val ACTION_WIDGET_COMPLETE = "com.parcel.redesign.WIDGET_COMPLETE"
    const val EXTRA_SMS_ID = "sms_id"
    const val EXTRA_SMS_TS = "sms_ts"

    /** 一条待取件（含完成所需的短信标识） */
    private data class Item(val address: String, val code: String, val smsId: String, val ts: Long)

    /** 主页数据加载完成后直接推送，避免重复读短信（修复刷新不及时的核心） */
    fun refreshFromResult(context: Context, result: ProcessResult) {
        val items = buildItems(context, result)
        applyAll(context, items)
    }

    /** 广播/系统/开机/深浅色切换触发：自行加载数据后刷新两种尺寸 */
    fun refreshAll(context: Context) {
        try {
            val result = Repository.loadProcessResult(context)
            applyAll(context, buildItems(context, result))
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "refreshAll: ${e.message}")
        }
    }

    /** Provider onUpdate：按传入的 widget id 与尺寸刷新 */
    fun refresh(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray, wide: Boolean) {
        val items = try {
            buildItems(context, Repository.loadProcessResult(context))
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "load: ${e.message}")
            emptyList()
        }
        appWidgetIds.forEach { id -> populate(context, mgr, id, wide, items) }
    }

    /** 把主页同源数据整理为待取件列表：地址分组顺序与组内取件码顺序均跟随主页排序设置 */
    private fun buildItems(context: Context, result: ProcessResult): List<Item> {
        val sortMode = com.parcel.redesign.util.LiveUpdateManager.getSortMode(context)
        val list = mutableListOf<Item>()
        result.parcels.forEach { parcel ->
            var pending = parcel.smsDataList.filterNot { it.isCompleted }
            if (pending.isEmpty()) return@forEach
            // 与首页 groups 一致：选「按时间」时组内按时间倒序，否则保持默认（柜号/取件码）顺序
            if (sortMode == "时间倒序") pending = pending.sortedByDescending { it.sms.timestamp }
            val address = parcel.address.trim()
            pending.forEach { d -> list.add(Item(address, d.code, d.sms.id, d.sms.timestamp)) }
        }
        return list
    }

    /** 刷新桌面上所有 2×2 与 3×2 实例 */
    private fun applyAll(context: Context, items: List<Item>) {
        try {
            val mgr = AppWidgetManager.getInstance(context)
            val idsSmall = mgr.getAppWidgetIds(ComponentName(context, ParcelWidget::class.java))
            val idsWide = mgr.getAppWidgetIds(ComponentName(context, ParcelWidget3x2::class.java))
            idsSmall.forEach { populate(context, mgr, it, false, items) }
            idsWide.forEach { populate(context, mgr, it, true, items) }
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "applyAll: ${e.message}")
        }
    }

    private fun populate(
        context: Context, mgr: AppWidgetManager, id: Int, wide: Boolean, items: List<Item>
    ) {
        try {
            if (wide) populate3x2(context, mgr, id, items)
            else populate2x2(context, mgr, id, items)
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "populate: ${e.message}")
        }
    }

    /* ---------------- 通用：当前深浅色下的颜色（每次刷新都重新解析，保证反色同步） ---------------- */
    private data class Palette(val accent: Int, val sub: Int, val code: Int)

    private fun palette(context: Context): Palette = Palette(
        accent = ContextCompat.getColor(context, R.color.widget_accent),
        sub = ContextCompat.getColor(context, R.color.widget_sub),
        code = ContextCompat.getColor(context, R.color.widget_code)
    )

    /* ---------------- 2×2 ---------------- */
    private fun populate2x2(context: Context, mgr: AppWidgetManager, id: Int, items: List<Item>) {
        val scale = if (LegacyData.getSeniorMode(context)) 2.0f else 1.0f
        val p = palette(context)

        val views = RemoteViews(context.packageName, R.layout.widget_layout)
        views.setViewVisibility(R.id.widget_content_all, View.VISIBLE)

        val dm = context.resources.displayMetrics
        val numPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 24f * scale, dm).toInt()
        val unitPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, dm).toInt()
        val addrPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, dm).toInt()
        val codePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f * scale, dm).toInt()

        val numSpan = SpannableStringBuilder()
        val span = SpannableStringBuilder()
        fun appendStyled(sb: SpannableStringBuilder, text: String, color: Int, sizePx: Int) {
            val start = sb.length
            sb.append(text)
            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(AbsoluteSizeSpan(sizePx), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        // 数量行始终保留（空态时为「0 件待取」），单独渲染，与明细间距由布局 3dp 控制
        appendStyled(numSpan, items.size.toString(), p.accent, numPx)
        appendStyled(numSpan, " 件待取", p.sub, unitPx)
        views.setTextViewText(R.id.widget_num_line, numSpan)

        if (items.isEmpty()) {
            // 空态：数量行保留，提示语在剩余空间居中
            views.setViewVisibility(R.id.empty_2x2, View.VISIBLE)
            views.setTextColor(R.id.empty_2x2, p.sub)
        } else {
            views.setViewVisibility(R.id.empty_2x2, View.GONE)
            // 地址与取件码：相同地址只显示一次，明细内换行间距由 lineSpacingExtra=2dp 统一控制；
            // 首行（第一个地址）前不额外加换行，间距交给数量行与明细之间的 3dp
            var lastAddress: String? = null
            var firstLine = true
            items.forEach { item ->
                if (item.address != lastAddress) {
                    if (!firstLine) span.append("\n")
                    appendStyled(span, item.address, p.sub, addrPx)
                    lastAddress = item.address
                    firstLine = false
                }
                span.append("\n")
                appendStyled(span, formatCode(item.code), p.code, codePx)
                firstLine = false
            }
        }
        views.setTextViewText(R.id.widget_content_all, span)
        views.setOnClickPendingIntent(R.id.widget_container, openApp(context))
        mgr.updateAppWidget(id, views)
    }

    /* ---------------- 3×2 ---------------- */
    /** 3×2 的展示行：地址行（无方框、顶格）或取件码行（带方框、可点击） */
    private data class WideRow(val isAddress: Boolean, val text: String, val item: Item?)

    private fun populate3x2(context: Context, mgr: AppWidgetManager, id: Int, items: List<Item>) {
        val p = palette(context)
        val views = RemoteViews(context.packageName, R.layout.widget_layout_3x2)
        views.setTextViewText(R.id.parcel_num_3x2, items.size.toString())
        views.setTextColor(R.id.parcel_num_3x2, p.accent)

        val rowIds = intArrayOf(
            R.id.row3x2_1, R.id.row3x2_2, R.id.row3x2_3,
            R.id.row3x2_4, R.id.row3x2_5, R.id.row3x2_6
        )
        val boxIds = intArrayOf(
            R.id.dot3x2_1, R.id.dot3x2_2, R.id.dot3x2_3,
            R.id.dot3x2_4, R.id.dot3x2_5, R.id.dot3x2_6
        )
        val textIds = intArrayOf(
            R.id.text3x2_1, R.id.text3x2_2, R.id.text3x2_3,
            R.id.text3x2_4, R.id.text3x2_5, R.id.text3x2_6
        )

        // 构建展示行：地址在上、取件码在下，相同地址只出现一次（与 2×2 一致）
        val rows = mutableListOf<WideRow>()
        var lastAddress: String? = null
        items.forEach { item ->
            if (item.address != lastAddress) {
                rows.add(WideRow(true, item.address, null))
                lastAddress = item.address
            }
            rows.add(WideRow(false, formatCode(item.code), item))
        }

        if (rows.isEmpty()) {
            views.setViewVisibility(R.id.empty3x2, View.VISIBLE)
            views.setTextColor(R.id.empty3x2, p.sub)
            rowIds.forEach { views.setViewVisibility(it, View.GONE) }
        } else {
            views.setViewVisibility(R.id.empty3x2, View.GONE)
            for (i in rowIds.indices) {
                if (i < rows.size) {
                    val row = rows[i]
                    views.setViewVisibility(rowIds[i], View.VISIBLE)
                    views.setTextViewText(textIds[i], row.text)
                    if (row.isAddress) {
                        // 地址行：隐藏方框，文本顶格（与下方方框左对齐）；字号 14sp
                        views.setViewVisibility(boxIds[i], View.GONE)
                        views.setTextColor(textIds[i], p.sub)
                        views.setTextViewTextSize(textIds[i], TypedValue.COMPLEX_UNIT_SP, 14f)
                        views.setOnClickPendingIntent(rowIds[i], openApp(context))
                    } else {
                        // 取件码行：方框可见（14dp）与文字同高；点击「方框+取件码」整行标记完成；字号 18sp
                        views.setViewVisibility(boxIds[i], View.VISIBLE)
                        views.setImageViewResource(boxIds[i], R.drawable.widget_box_hollow)
                        views.setTextColor(textIds[i], p.code)
                        views.setTextViewTextSize(textIds[i], TypedValue.COMPLEX_UNIT_SP, 18f)
                        // 点击范围绑定整行（含方框与取件码文本），不再局限于方框
                        views.setOnClickPendingIntent(rowIds[i], completeIntent(context, row.item!!, 200 + i))
                    }
                } else {
                    views.setViewVisibility(rowIds[i], View.GONE)
                }
            }
        }
        views.setOnClickPendingIntent(R.id.widget_container_3x2, openApp(context))
        mgr.updateAppWidget(id, views)
    }

    /** 兼容标记完成入口 */
    fun handleComplete(context: Context, intent: Intent) {
        val sid = intent.getStringExtra(EXTRA_SMS_ID) ?: return
        val ts = intent.getLongExtra(EXTRA_SMS_TS, 0L)
        Repository.toggleCompleted(context, SmsModel(sid, "", ts))
        refreshAll(context)
    }

    private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(context, 100, Intent(context, MainActivity::class.java), flags())

    private fun completeIntent(context: Context, item: Item, requestCode: Int): PendingIntent {
        val intent = Intent(context, ParcelWidget3x2::class.java).apply {
            action = ACTION_WIDGET_COMPLETE
            putExtra(EXTRA_SMS_ID, item.smsId)
            putExtra(EXTRA_SMS_TS, item.ts)
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags())
    }
}
