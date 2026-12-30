package com.parcel.redesign.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent

/**
 * HyperOS 澎湃小部件 Provider 公共基类：统一处理曝光刷新广播 miui.appwidget.action.APPWIDGET_UPDATE，
 * 各尺寸子类只需实现 onUpdate 指定刷新入口。普通 Android 小组件不继承此类，不响应 miui 私有 action。
 */
abstract class BaseMiuiWidgetProvider : BaseWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_MIUI_UPDATE) {
            val ids = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS) ?: return
            onUpdate(context, AppWidgetManager.getInstance(context), ids)
        } else {
            super.onReceive(context, intent)
        }
    }

    private companion object {
        const val ACTION_MIUI_UPDATE = "miui.appwidget.action.APPWIDGET_UPDATE"
    }
}
