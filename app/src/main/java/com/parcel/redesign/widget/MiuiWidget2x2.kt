package com.parcel.redesign.widget

import android.appwidget.AppWidgetManager
import android.content.Context

/**
 * HyperOS 澎湃小部件（2×2）：与原生 2×2 独立注册，通过 miuiWidget=true 标识。
 * 曝光刷新由 BaseMiuiWidgetProvider 统一分发，内容渲染与普通 2×2 共用同一套布局与刷新器。
 */
class MiuiWidget2x2 : BaseMiuiWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAsync(context, appWidgetIds) { ctx, mgr, ids ->
            WidgetRefresher.refreshMiui(ctx, mgr, ids)
        }
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }
}
