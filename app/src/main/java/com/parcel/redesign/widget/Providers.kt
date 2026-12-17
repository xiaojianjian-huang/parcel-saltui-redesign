package com.parcel.redesign.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.parcel.redesign.util.ACTION_CUSTOM_SMS_ADDED

/** 2×2 小组件：响应系统更新与自定义短信广播 */
class ParcelWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        // 完成广播只由 4×2 Provider 处理，避免双 Provider 同时响应导致重复切换完成态
        when (intent.action) {
            ACTION_CUSTOM_SMS_ADDED -> WidgetRefresher.refreshAll(context)
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetRefresher.refresh(context, appWidgetManager, appWidgetIds, wide = false)
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    override fun onEnabled(context: Context) {
        WidgetRefresher.refreshAll(context)
        super.onEnabled(context)
    }
}

/** 4×2 小组件：左右结构，圆圈可点击标记完成 */
class ParcelWidget4x2 : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WidgetRefresher.ACTION_WIDGET_COMPLETE -> WidgetRefresher.handleComplete(context, intent)
            ACTION_CUSTOM_SMS_ADDED -> WidgetRefresher.refreshAll(context)
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetRefresher.refresh(context, appWidgetManager, appWidgetIds, wide = true)
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    override fun onEnabled(context: Context) {
        WidgetRefresher.refreshAll(context)
        super.onEnabled(context)
    }
}
