package com.parcel.redesign.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.SpannableStringBuilder
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.parcel.redesign.MainActivity
import com.parcel.redesign.R
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.ProcessResult
import com.parcel.redesign.data.Repository
import com.parcel.redesign.data.SmsData
import com.parcel.redesign.data.SmsModel
import com.parcel.redesign.util.formatCode

/** 桌面小部件统一刷新器：2×2 上下结构 / 4×2 左右结构，数据源与主页同源 */
object WidgetRefresher {

    const val ACTION_WIDGET_COMPLETE = "com.parcel.redesign.WIDGET_COMPLETE"
    const val EXTRA_SMS_ID = "sms_id"
    const val EXTRA_SMS_TS = "sms_ts"

    /** 一条待取件（含完成所需的短信标识） */
    private data class Item(val address: String, val code: String, val smsId: String, val ts: Long)

    /** 主页数据加载完成后直接推送，避免重复读短信（修复刷新不及时的核心） */
    fun refreshFromResult(context: Context, result: ProcessResult) {
        val items = buildItems(result)
        applyAll(context, items, pendingCountOverride = items.size)
    }

    /** 广播/系统/开机触发：自行加载数据后刷新两种尺寸 */
    fun refreshAll(context: Context) {
        try {
            val result = Repository.loadProcessResult(context)
            val items = buildItems(result)
            applyAll(context, items, pendingCountOverride = items.size)
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "refreshAll: ${e.message}")
        }
    }

    /** Provider onUpdate：按传入的 widget id 与尺寸刷新 */
    fun refresh(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray, wide: Boolean) {
        val items = try {
            buildItems(Repository.loadProcessResult(context))
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "load: ${e.message}")
            emptyList()
        }
        appWidgetIds.forEach { id -> populate(context, mgr, id, wide, items, items.size) }
    }

    /** 把主页同源数据整理为待取件列表，按地址分组顺序（地址行 + 其下取件码） */
    private fun buildItems(result: ProcessResult): List<Item> {
        val groups = result.parcels.mapNotNull { parcel ->
            val pending = parcel.smsDataList.filterNot { it.isCompleted }
            if (pending.isEmpty()) null else parcel.address.trim() to pending
        }
        val list = mutableListOf<Item>()
        groups.forEach { (address, smsList) ->
            smsList.forEach { d ->
                list.add(Item(address, d.code, d.sms.id, d.sms.timestamp))
            }
        }
        return list
    }

    /** 刷新桌面上所有 2×2 与 4×2 实例 */
    private fun applyAll(context: Context, items: List<Item>, pendingCountOverride: Int) {
        try {
            val mgr = AppWidgetManager.getInstance(context)
            val idsSmall = mgr.getAppWidgetIds(ComponentName(context, ParcelWidget::class.java))
            val idsWide = mgr.getAppWidgetIds(ComponentName(context, ParcelWidget4x2::class.java))
            idsSmall.forEach { populate(context, mgr, it, false, items, pendingCountOverride) }
            idsWide.forEach { populate(context, mgr, it, true, items, pendingCountOverride) }
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "applyAll: ${e.message}")
        }
    }

    private fun populate(
        context: Context,
        mgr: AppWidgetManager,
        id: Int,
        wide: Boolean,
        items: List<Item>,
        pendingCount: Int
    ) {
        try {
            if (wide) populate4x2(context, mgr, id, items, pendingCount)
            else populate2x2(context, mgr, id, items, pendingCount)
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "populate: ${e.message}")
        }
    }

    /* ---------------- 2×2 ---------------- */
    private fun populate2x2(
        context: Context, mgr: AppWidgetManager, id: Int, items: List<Item>, pendingCount: Int
    ) {
        val scale = if (LegacyData.getSeniorMode(context)) 2.0f else 1.0f
        val cAccent = ContextCompat.getColor(context, R.color.widget_accent)
        val cSub = ContextCompat.getColor(context, R.color.widget_sub)
        val cCode = ContextCompat.getColor(context, R.color.widget_code)

        val views = RemoteViews(context.packageName, R.layout.widget_layout)
        views.setTextViewText(R.id.parcel_num, pendingCount.toString())
        views.setTextViewTextSize(R.id.parcel_num, TypedValue.COMPLEX_UNIT_SP, 24f * scale)
        views.setTextColor(R.id.parcel_num, cAccent)
        views.setTextColor(R.id.parcel_unit, cSub)

        if (items.isEmpty()) {
            views.setViewVisibility(R.id.widget_codes_all, android.view.View.GONE)
            views.setViewVisibility(R.id.empty_2x2, android.view.View.VISIBLE)
            views.setTextColor(R.id.empty_2x2, cSub)
        } else {
            views.setViewVisibility(R.id.widget_codes_all, android.view.View.VISIBLE)
            views.setViewVisibility(R.id.empty_2x2, android.view.View.GONE)
            val dm = context.resources.displayMetrics
            val addrPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, dm).toInt()
            val codePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f * scale, dm).toInt()
            val span = SpannableStringBuilder()
            var lastAddress = ""
            var needNewline = false
            fun appendStyled(text: String, color: Int, sizePx: Int) {
                if (needNewline) span.append("\n")
                val start = span.length
                span.append(text)
                span.setSpan(ForegroundColorSpan(color), start, span.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                span.setSpan(AbsoluteSizeSpan(sizePx), start, span.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                needNewline = true
            }
            items.forEach { item ->
                if (item.address != lastAddress) {
                    if (item.address.isNotEmpty()) appendStyled(item.address, cSub, addrPx)
                    lastAddress = item.address
                }
                appendStyled(formatCode(item.code), cCode, codePx)
            }
            views.setTextViewText(R.id.widget_codes_all, span)
            views.setTextViewTextSize(R.id.widget_codes_all, TypedValue.COMPLEX_UNIT_SP, 16f * scale)
            views.setTextColor(R.id.widget_codes_all, cCode)
        }
        views.setOnClickPendingIntent(R.id.widget_container, openApp(context))
        mgr.updateAppWidget(id, views)
    }

    /* ---------------- 4×2 ---------------- */
    private fun populate4x2(
        context: Context, mgr: AppWidgetManager, id: Int, items: List<Item>, pendingCount: Int
    ) {
        val cAccent = ContextCompat.getColor(context, R.color.widget_accent)
        val cSub = ContextCompat.getColor(context, R.color.widget_sub)
        val views = RemoteViews(context.packageName, R.layout.widget_layout_4x2)
        views.setTextViewText(R.id.parcel_num_4x2, pendingCount.toString())
        views.setTextColor(R.id.parcel_num_4x2, cAccent)

        val rowIds = intArrayOf(R.id.row4x2_1, R.id.row4x2_2, R.id.row4x2_3, R.id.row4x2_4)
        val dotIds = intArrayOf(R.id.dot4x2_1, R.id.dot4x2_2, R.id.dot4x2_3, R.id.dot4x2_4)
        val codeIds = intArrayOf(R.id.code4x2_1, R.id.code4x2_2, R.id.code4x2_3, R.id.code4x2_4)
        val addrIds = intArrayOf(R.id.addr4x2_1, R.id.addr4x2_2, R.id.addr4x2_3, R.id.addr4x2_4)

        if (items.isEmpty()) {
            views.setViewVisibility(R.id.empty4x2, android.view.View.VISIBLE)
            views.setTextColor(R.id.empty4x2, cSub)
            rowIds.forEach { views.setViewVisibility(it, android.view.View.GONE) }
        } else {
            views.setViewVisibility(R.id.empty4x2, android.view.View.GONE)
            for (i in rowIds.indices) {
                if (i < items.size) {
                    val item = items[i]
                    views.setViewVisibility(rowIds[i], android.view.View.VISIBLE)
                    views.setTextViewText(codeIds[i], formatCode(item.code))
                    views.setTextViewText(addrIds[i], item.address)
                    views.setTextColor(codeIds[i], ContextCompat.getColor(context, R.color.widget_code))
                    views.setTextColor(addrIds[i], cSub)
                    // 圆圈初始空心；点击后标记完成（广播携带 id/ts），刷新后该项移除
                    views.setImageViewResource(dotIds[i], R.drawable.widget_dot_hollow)
                    views.setOnClickPendingIntent(dotIds[i], completeIntent(context, item, 200 + i))
                } else {
                    views.setViewVisibility(rowIds[i], android.view.View.GONE)
                }
            }
        }
        views.setOnClickPendingIntent(R.id.widget_container_4x2, openApp(context))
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
        val intent = Intent(context, ParcelWidget4x2::class.java).apply {
            action = ACTION_WIDGET_COMPLETE
            putExtra(EXTRA_SMS_ID, item.smsId)
            putExtra(EXTRA_SMS_TS, item.ts)
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags())
    }
}
