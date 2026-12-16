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
import com.parcel.redesign.data.Repository
import com.parcel.redesign.data.SmsData
import com.parcel.redesign.data.SmsModel
import com.parcel.redesign.util.formatCode

/** 桌面小部件统一刷新器：2×2 显示「待取件数量 + 按地址分组的取件码」，无圆圈、无加号 */
object WidgetRefresher {

    const val ACTION_WIDGET_COMPLETE = "com.parcel.redesign.WIDGET_COMPLETE"
    const val EXTRA_SMS_ID = "sms_id"
    const val EXTRA_SMS_TS = "sms_ts"

    fun refreshAll(context: Context) {
        try {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ParcelWidget::class.java))
            if (ids.isNotEmpty()) refresh(context, mgr, ids)
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "refreshAll: ${e.message}")
        }
    }

    fun refresh(
        context: Context,
        mgr: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        // 数据源统一走 Repository：系统短信 + 手动添加 + 编辑覆盖 + 归类 + 完成态（与 App 内一致）
        val parcels = try {
            Repository.loadProcessResult(context).parcels
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "load: ${e.message}")
            emptyList()
        }
        val pending = parcels.flatMap { it.smsDataList }.filterNot { it.isCompleted }
        // 按地址分组：每个地址一行标题，其下所有取件码依次列出
        val pendingSet = pending.map { it.id }.toSet()
        val groups = parcels.mapNotNull { parcel ->
            val items = parcel.smsDataList.filter { !it.isCompleted && it.id in pendingSet }
            if (items.isEmpty()) null else parcel.address.trim() to items
        }
        appWidgetIds.forEach { id -> populate(context, mgr, id, pending.size, groups) }
    }

    private fun populate(
        context: Context,
        mgr: AppWidgetManager,
        id: Int,
        pendingCount: Int,
        groups: List<Pair<String, List<SmsData>>>
    ) {
        try {
            val scale = if (LegacyData.getSeniorMode(context)) 2.0f else 1.0f
            // 跟随系统深浅色：ContextCompat.getColor 按当前 uiMode 自动取 values / values-night 颜色，
            // 主动 setTextColor 覆盖可避免部分 launcher 不刷新布局内的颜色引用
            val cAccent = ContextCompat.getColor(context, R.color.widget_accent)
            val cSub = ContextCompat.getColor(context, R.color.widget_sub)
            val cCode = ContextCompat.getColor(context, R.color.widget_code)

            // 简单布局：数量在上，下方按「地址 / 该地址下所有取件码」分组显示
            val views = RemoteViews(context.packageName, R.layout.widget_layout)
            // 背景圆角由 @drawable/widget_background 提供，深色版本见 drawable-night，随系统 uiMode 切换
            views.setTextViewText(R.id.parcel_num, pendingCount.toString())
            views.setTextViewTextSize(R.id.parcel_num, TypedValue.COMPLEX_UNIT_SP, 24f * scale)
            views.setTextColor(R.id.parcel_num, cAccent)
            views.setTextColor(R.id.parcel_unit, cSub)

            // 地址行用与「件待取」完全相同的样式（widget_sub 灰、12sp）；取件码仍是 widget_code、16sp。
            // 用 Spannable 在同一 TextView 内分行设样式，保持「地址/码」分组交错布局。
            val dm = context.resources.displayMetrics
            val addrPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, dm).toInt()
            val codePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f * scale, dm).toInt()
            val span = SpannableStringBuilder()
            var needNewline = false
            fun appendStyled(text: String, color: Int, sizePx: Int) {
                if (needNewline) span.append("\n")
                val start = span.length
                span.append(text)
                span.setSpan(ForegroundColorSpan(color), start, span.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                span.setSpan(AbsoluteSizeSpan(sizePx), start, span.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                needNewline = true
            }
            groups.forEach { (address, items) ->
                if (address.isNotEmpty()) appendStyled(address, cSub, addrPx)
                items.forEach { d -> appendStyled(formatCode(d.code), cCode, codePx) }
            }
            views.setTextViewText(R.id.widget_codes_all, span)
            // 兜底字号/颜色（Spannable 内每段已各自指定；老年模式取件码同比放大）
            views.setTextViewTextSize(R.id.widget_codes_all, TypedValue.COMPLEX_UNIT_SP, 16f * scale)
            views.setTextColor(R.id.widget_codes_all, cCode)
            // 整卡点击打开应用
            views.setOnClickPendingIntent(R.id.widget_container, openApp(context))
            mgr.updateAppWidget(id, views)
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "populate: ${e.message}")
        }
    }

    /** 兼容旧广播：保留标记完成入口，实际界面已不再提供圆圈点击 */
    fun handleComplete(context: Context, intent: Intent) {
        val sid = intent.getStringExtra(EXTRA_SMS_ID) ?: return
        val ts = intent.getLongExtra(EXTRA_SMS_TS, 0L)
        Repository.toggleCompleted(context, SmsModel(sid, "", ts))
        refreshAll(context)
    }

    private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(context, 100, Intent(context, MainActivity::class.java), flags())
}
