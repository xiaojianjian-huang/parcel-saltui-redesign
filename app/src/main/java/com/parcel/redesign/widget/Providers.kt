package com.parcel.redesign.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.parcel.redesign.util.ACTION_CUSTOM_SMS_ADDED

/** 唯一的桌面小组件（2×2）：响应系统更新与自定义短信广播 */
class ParcelWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WidgetRefresher.ACTION_WIDGET_COMPLETE -> WidgetRefresher.handleComplete(context, intent)
            ACTION_CUSTOM_SMS_ADDED -> WidgetRefresher.refreshAll(context)
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetRefresher.refresh(context, appWidgetManager, appWidgetIds)
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    override fun onEnabled(context: Context) {
        WidgetRefresher.refreshAll(context)
        super.onEnabled(context)
    }
}
