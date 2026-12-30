package com.parcel.redesign.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 桌面小组件 Provider（普通 2×1 / 2×2 / OPPO 3×2 / 标准 3×2 / 4×2 / 澎湃 2×1 / 2×2 / 4×2）的公共基类：
 * - 首次添加时统一用缓存重绘；
 * - onUpdate 统一走 goAsync + IO 线程，避免广播在主线程同步读短信/构建 RemoteViews 触发 ANR。
 */
abstract class BaseWidgetProvider : AppWidgetProvider() {

    /** 所有小组件广播共享的 IO 协程作用域，避免每次 onReceive 都新建 Scope；SupervisorJob 隔离单次失败 */
    companion object {
        internal val WidgetIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    override fun onEnabled(context: Context) {
        WidgetRefresher.redrawCached(context)
        super.onEnabled(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        WidgetRefresher.forgetInstances(appWidgetIds)
        super.onDeleted(context, appWidgetIds)
    }

    /** 在后台线程执行刷新，并返回 PendingResult 给系统，避免 onReceive 超时 */
    protected fun updateAsync(
        context: Context, appWidgetIds: IntArray,
        block: (Context, AppWidgetManager, IntArray) -> Unit
    ) {
        val pending = goAsync()
        WidgetIoScope.launch {
            try {
                val mgr = AppWidgetManager.getInstance(context)
                block(context, mgr, appWidgetIds)
            } catch (e: Exception) {
                Log.e("BaseWidgetProvider", "updateAsync: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }
}
