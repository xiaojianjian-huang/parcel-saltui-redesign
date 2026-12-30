package com.parcel.redesign.widget

import android.appwidget.AppWidgetManager
import android.content.Context

/** 普通 2×1 小组件：应用图标 + 纯取件码，接入按类型外观自定义 */
class ParcelWidget2x1 : BaseWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAsync(context, appWidgetIds) { ctx, mgr, ids ->
            WidgetRefresher.refresh2x1(ctx, mgr, ids)
        }
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }
}

/** 普通 2×2 小组件：响应系统更新 */
class ParcelWidget : BaseWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAsync(context, appWidgetIds) { ctx, mgr, ids ->
            WidgetRefresher.refresh(ctx, mgr, ids, wide = false)
        }
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }
}

/** OPPO 3×2 小组件（原 3×2）：字体稍大，为 OPPO 桌面裁剪设置；左右结构，取件码行可点击标记完成 */
class ParcelWidget3x2 : BaseWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAsync(context, appWidgetIds) { ctx, mgr, ids ->
            WidgetRefresher.refresh(ctx, mgr, ids, wide = true)
        }
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }
}

/** 标准 3×2 小组件：字号对齐 2×2、四周边距同 OPPO 3×2，无 OPPO 裁剪放大需求 */
class ParcelWidget3x2Std : BaseWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAsync(context, appWidgetIds) { ctx, mgr, ids ->
            WidgetRefresher.refresh3x2Std(ctx, mgr, ids)
        }
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }
}

/** 4×2 小组件：在 3×2 基础上于最右侧显示每条取件码的滞留时长 */
class ParcelWidget4x2 : BaseWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAsync(context, appWidgetIds) { ctx, mgr, ids ->
            WidgetRefresher.refresh4x2(ctx, mgr, ids)
        }
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }
}
