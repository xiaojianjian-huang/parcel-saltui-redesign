package com.parcel.redesign.widget

import android.appwidget.AppWidgetManager
import android.content.Context

/**
 * HyperOS 澎湃小部件（2×1）：仅桌面使用，应用图标 + 纯取件码（不显示地址）。
 * 通过 miuiWidget=true 标识，曝光刷新由 BaseMiuiWidgetProvider 统一分发。
 */
class MiuiWidget2x1 : BaseMiuiWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAsync(context, appWidgetIds) { ctx, mgr, ids ->
            WidgetRefresher.refreshMiui2x1(ctx, mgr, ids)
        }
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }
}
