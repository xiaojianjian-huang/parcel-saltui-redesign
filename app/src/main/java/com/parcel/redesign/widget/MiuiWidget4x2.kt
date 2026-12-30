package com.parcel.redesign.widget

import android.appwidget.AppWidgetManager
import android.content.Context

/**
 * HyperOS 澎湃小部件（4×2）：官方规范手机支持 2×2 / 4×2 / 4×4（不支持 3×2），
 * 通过 miuiWidget=true 标识、曝光刷新（由 BaseMiuiWidgetProvider 统一分发）。
 * 与普通 4×2 共用布局与渲染逻辑，字体/边距均为普通版（非 OPPO 放大版），
 * 仅不接外观自定义（写死默认 8dp 圆角与默认边距）。
 */
class MiuiWidget4x2 : BaseMiuiWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAsync(context, appWidgetIds) { ctx, mgr, ids ->
            WidgetRefresher.refreshMiui4x2(ctx, mgr, ids)
        }
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }
}
