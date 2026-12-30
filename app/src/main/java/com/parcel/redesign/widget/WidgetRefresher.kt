package com.parcel.redesign.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.parcel.redesign.MainActivity
import com.parcel.redesign.R
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.ProcessResult
import com.parcel.redesign.data.Repository
import com.parcel.redesign.data.SmsModel
import com.parcel.redesign.data.formatCodeWithLocker
import com.parcel.redesign.data.stayDuration
import com.parcel.redesign.util.ACTION_CUSTOM_SMS_ADDED
import java.util.concurrent.ConcurrentHashMap

/**
 * 桌面小部件统一刷新器：覆盖普通 2×1 / 2×2、OPPO 3×2、标准 3×2、4×2 与 HyperOS 澎湃 2×1 / 2×2 / 4×2，
 * 其中 2×1、2×2 的普通与澎湃共用一套布局与渲染（仅外观自定义开关不同）。数据源与主页同源。所有颜色均走 XML 资源引用
 * （values / values-night），代码只填文本/可见性/字号/点击，不写死任何具体色值，
 * 从而兼容「回调重绘」（OPPO 等）与「缓存重建」（小米 HyperOS 等）两类深色切换机制。
 */
object WidgetRefresher {

    const val ACTION_WIDGET_COMPLETE = "com.parcel.redesign.WIDGET_COMPLETE"
    const val EXTRA_SMS_ID = "sms_id"
    const val EXTRA_SMS_TS = "sms_ts"

    /**
     * 单行行高系数：略高于中文 Noto 字体单行实际高度（约 1.2em），取 1.25 留足防裁半行余量。
     * 旧版 1.3 又每条叠加 2dp，把一条「地址+码」预算抬到 40dp+，使主流机型只够放 1 条，
     * maxRows 恒为 2，再配合单根 weight gap 吃掉全部剩余高度 → 固定三行、间距巨大、没填满组件。
     */
    private const val LINE_HEIGHT_FACTOR = 1.25f
    /** 数量行头部高度系数：取接近真实的 1.2，尽量多留行区可用高度 */
    private const val HEADER_FACTOR = 1.2f
    /** 2×2「N 件待取」数量行与首行地址之间的间距（dp），与首槽 marginTop 对应 */
    private const val HEADER_CONTENT_GAP_DP = 4f
    /** 槽位数量（2×2 / 3×2 均为 6 行） */
    private const val SLOT_COUNT = 6

    /** 一条待取件；displayCode 在 buildItems 时一次性算好，避免每个实例渲染重复格式化 */
    private data class Item(
        val address: String, val displayCode: String, val smsId: String, val ts: Long
    )

    /** 进程内缓存最近一次待取件列表，供纯重绘（深浅色/定时/勾选）复用，避免重复读短信 */
    @Volatile private var cachedItems: List<Item>? = null

    /**
     * 每个桌面实例最后一次推送的内容签名：数据/外观/尺寸/长辈模式均未变化却再次触发 onUpdate
     * （系统定时、澎湃曝光刷新等）时跳过 updateAppWidget，减少 IPC 与桌面重绘。
     */
    private val lastSignatures = ConcurrentHashMap<Int, String>()

    /** 组件实例被移除时清理其签名缓存，避免长期累积失效条目 */
    fun forgetInstances(ids: IntArray) {
        ids.forEach { lastSignatures.remove(it) }
    }

    /** 主页数据加载完成后直接推送，避免重复读短信（修复刷新不及时的核心） */
    fun refreshFromResult(context: Context, result: ProcessResult) {
        val items = buildItems(context, result)
        cachedItems = items
        applyAll(context, items, force = true)
    }

    /** 全量读一次短信并更新缓存，返回待取件列表 */
    private fun loadFreshItems(context: Context): List<Item> =
        buildItems(context, Repository.loadProcessResult(context)).also { cachedItems = it }

    /** 自行加载数据后刷新所有组件（缓存为空或需要强制重读时使用） */
    fun refreshAll(context: Context) {
        try {
            applyAll(context, loadFreshItems(context), force = true)
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "refreshAll: ${e.message}")
        }
    }

    /** 仅用缓存 items 与当前配色重绘，不读短信；缓存为空时回退到全量刷新。强制推送以触发桌面重新解析配色 */
    fun redrawCached(context: Context) {
        val items = cachedItems ?: run { refreshAll(context); return }
        applyAll(context, items, force = true)
    }

    /** 取当前待取件列表：优先进程内缓存，缓存为空时读一次短信（各 Provider onUpdate 共用） */
    private fun currentItems(context: Context, tag: String): List<Item> =
        cachedItems ?: try {
            loadFreshItems(context)
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "$tag: ${e.message}")
            emptyList()
        }

    /** 普通 2×2 / OPPO 3×2 Provider onUpdate：复用缓存，内容无变化时跳过重绘 */
    fun refresh(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray, wide: Boolean) {
        val items = currentItems(context, "load")
        updateGroup(
            context, mgr, appWidgetIds, items,
            appearanceType = if (wide) WidgetAppearancePrefs.TYPE_3X2 else WidgetAppearancePrefs.TYPE_2X2,
            force = false
        ) { minH, maxH ->
            if (wide) build3x2Views(context, minH, maxH, items)
            else build2x2Views(context, minH, maxH, items, WidgetAppearancePrefs.TYPE_2X2)
        }
    }

    /** 标准 3×2 Provider onUpdate：字号对齐 2×2、边距同 OPPO 3×2，独立外观预设 */
    fun refresh3x2Std(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray) {
        val items = currentItems(context, "load3x2Std")
        updateGroup(
            context, mgr, appWidgetIds, items,
            appearanceType = WidgetAppearancePrefs.TYPE_3X2_STD, force = false
        ) { minH, maxH -> build3x2StdViews(context, minH, maxH, items) }
    }

    /**
     * 4×2 Provider onUpdate：滞留时长随时间推移变化（即使取件码数据未变），故强制重绘，
     * 由系统 updatePeriodMillis 定时驱动刷新时长；数据仍复用缓存，不重读短信。
     */
    fun refresh4x2(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray) {
        val items = currentItems(context, "load4x2")
        updateGroup(
            context, mgr, appWidgetIds, items,
            appearanceType = WidgetAppearancePrefs.TYPE_4X2, force = true
        ) { minH, maxH -> build4x2Views(context, minH, maxH, items) }
    }

    /** 澎湃 2×2 onUpdate（含曝光刷新）：与普通 2×2 共用布局与内容，仅不接外观自定义 */
    fun refreshMiui(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray) {
        val items = currentItems(context, "loadMiui")
        updateGroup(context, mgr, appWidgetIds, items, appearanceType = null, force = false) { minH, maxH ->
            build2x2Views(context, minH, maxH, items, appearanceType = null)
        }
    }

    /** 普通 2×1 onUpdate：仅桌面、应用图标 + 纯取件码，接入按类型外观自定义 */
    fun refresh2x1(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray) {
        val items = currentItems(context, "load2x1")
        updateGroup(
            context, mgr, appWidgetIds, items,
            appearanceType = WidgetAppearancePrefs.TYPE_2X1, force = false
        ) { _, _ -> build2x1Views(context, items, WidgetAppearancePrefs.TYPE_2X1) }
    }

    /** 澎湃 2×1 onUpdate（含曝光刷新）：仅桌面、应用图标 + 纯取件码，不接外观自定义 */
    fun refreshMiui2x1(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray) {
        val items = currentItems(context, "loadMiui2x1")
        updateGroup(context, mgr, appWidgetIds, items, appearanceType = null, force = false) { _, _ ->
            build2x1Views(context, items, appearanceType = null)
        }
    }

    /**
     * 澎湃 4×2 onUpdate（含曝光刷新）：与普通 4×2 共用布局与内容（字号/边距均为普通版），
     * 仅不接外观自定义。滞留时长随时间变化且签名不含时间，故强制重绘，由曝光刷新驱动。
     */
    fun refreshMiui4x2(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray) {
        val items = currentItems(context, "loadMiui4x2")
        updateGroup(context, mgr, appWidgetIds, items, appearanceType = null, force = true) { minH, maxH ->
            build4x2Views(context, minH, maxH, items, appearanceType = null)
        }
    }

    /** 把主页同源数据整理为待取件列表：地址分组顺序与组内取件码顺序均跟随主页排序设置 */
    private fun buildItems(context: Context, result: ProcessResult): List<Item> {
        val sortMode = com.parcel.redesign.util.LiveUpdateManager.getSortMode(context)
        // 与首页、实况岛共用同一份待取件收集口径（分组排序 + 未取件过滤 + 组内时间倒序）
        val list = mutableListOf<Item>()
        Repository.pendingParcels(result.parcels, sortMode).forEach { parcel ->
            val address = parcel.address.trim()
            parcel.smsDataList.forEach { d ->
                list.add(Item(address, formatCodeWithLocker(d.code, d.lockerNumber), d.sms.id, d.sms.timestamp))
            }
        }
        return list
    }

    /** 刷新桌面上所有普通 2×1 / 2×2、OPPO 3×2、标准 3×2、4×2 与 HyperOS 澎湃 2×1 / 2×2 / 4×2 实例 */
    private fun applyAll(context: Context, items: List<Item>, force: Boolean) {
        try {
            val mgr = AppWidgetManager.getInstance(context)
            val ids2x1 = mgr.getAppWidgetIds(ComponentName(context, ParcelWidget2x1::class.java))
            val idsSmall = mgr.getAppWidgetIds(ComponentName(context, ParcelWidget::class.java))
            val idsWide = mgr.getAppWidgetIds(ComponentName(context, ParcelWidget3x2::class.java))
            val idsWideStd = mgr.getAppWidgetIds(ComponentName(context, ParcelWidget3x2Std::class.java))
            val ids4x2 = mgr.getAppWidgetIds(ComponentName(context, ParcelWidget4x2::class.java))
            val idsMiui = mgr.getAppWidgetIds(ComponentName(context, MiuiWidget2x2::class.java))
            val idsMiui4x2 = mgr.getAppWidgetIds(ComponentName(context, MiuiWidget4x2::class.java))
            val idsMiui2x1 = mgr.getAppWidgetIds(ComponentName(context, MiuiWidget2x1::class.java))
            updateGroup(
                context, mgr, ids2x1, items, WidgetAppearancePrefs.TYPE_2X1, force
            ) { _, _ -> build2x1Views(context, items, WidgetAppearancePrefs.TYPE_2X1) }
            updateGroup(
                context, mgr, idsSmall, items, WidgetAppearancePrefs.TYPE_2X2, force
            ) { minH, maxH -> build2x2Views(context, minH, maxH, items, WidgetAppearancePrefs.TYPE_2X2) }
            updateGroup(
                context, mgr, idsWide, items, WidgetAppearancePrefs.TYPE_3X2, force
            ) { minH, maxH -> build3x2Views(context, minH, maxH, items) }
            updateGroup(
                context, mgr, idsWideStd, items, WidgetAppearancePrefs.TYPE_3X2_STD, force
            ) { minH, maxH -> build3x2StdViews(context, minH, maxH, items) }
            updateGroup(
                context, mgr, ids4x2, items, WidgetAppearancePrefs.TYPE_4X2, force
            ) { minH, maxH -> build4x2Views(context, minH, maxH, items) }
            updateGroup(
                context, mgr, idsMiui, items, appearanceType = null, force
            ) { minH, maxH -> build2x2Views(context, minH, maxH, items, appearanceType = null) }
            updateGroup(
                context, mgr, idsMiui4x2, items, appearanceType = null, force
            ) { minH, maxH -> build4x2Views(context, minH, maxH, items, appearanceType = null) }
            updateGroup(
                context, mgr, idsMiui2x1, items, appearanceType = null, force
            ) { _, _ -> build2x1Views(context, items, appearanceType = null) }
        } catch (e: Exception) {
            Log.e("WidgetRefresher", "applyAll: ${e.message}")
        }
    }

    /** 应用按组件类型保存的外观：圆角档位走 XML 静态 drawable（不写死色值），上下外边距走外层 padding */
    private fun applyAppearance(
        views: RemoteViews, context: Context, type: String, bgId: Int, outerId: Int
    ) {
        val radius = WidgetAppearancePrefs.cornerRadius(context, type)
        views.setInt(bgId, "setBackgroundResource", WidgetAppearancePrefs.cornerRes(radius))
        val density = context.resources.displayMetrics.density
        val topPx = (WidgetAppearancePrefs.marginTop(context, type) * density).toInt()
        val bottomPx = (WidgetAppearancePrefs.marginBottom(context, type) * density).toInt()
        views.setViewPadding(outerId, 0, topPx, 0, bottomPx)
    }

    /** 展示行：地址行（灰字、无点击）或取件码行（黑字、点击直接标记取件完成） */
    private data class WideRow(val isAddress: Boolean, val text: String, val item: Item?)

    /** 按地址聚合为「地址在上、取件码在下」的交替行，相同地址只出现一次（顺序跟随主页排序） */
    private fun buildRows(items: List<Item>): List<WideRow> {
        val rows = mutableListOf<WideRow>()
        var lastAddress: String? = null
        items.forEach { item ->
            if (item.address != lastAddress) {
                rows.add(WideRow(true, item.address, null))
                lastAddress = item.address
            }
            rows.add(WideRow(false, item.displayCode, item))
        }
        return rows
    }

    /** 读取组件 options 的高度（dp），用于签名与可用高度预算 */
    private fun optionsHeight(mgr: AppWidgetManager, id: Int): Pair<Int, Int> {
        val opts = try { mgr.getAppWidgetOptions(id) } catch (e: Exception) { null }
        return (opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0) to
            (opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0)
    }

    /**
     * 取组件实际可用高度（dp）：来自系统 OPTION_APPWIDGET_MIN/MAX_HEIGHT，取较小值保守估计，
     * 避免按分配上限高估行数、配合空格补齐强行铺满后末行被底边裁掉一半（V130 口径，不裁切）；
     * 某些 ROM 未返回时回退到声明的 110dp。再扣除外层上下边距、容器上下内边距与头部占用。
     */
    private fun availableHeightDp(
        minH: Int, maxH: Int, outerMarginDp: Int, fixedPaddingDp: Float, headerDp: Float
    ): Float {
        val total = when {
            minH > 0 && maxH > 0 -> minOf(minH, maxH).toFloat()
            minH > 0 -> minH.toFloat()
            maxH > 0 -> maxH.toFloat()
            else -> 110f
        }
        return (total - outerMarginDp - fixedPaddingDp - headerDp).coerceAtLeast(0f)
    }

    /**
     * 按可用高度裁剪展示行：以「可选地址行 + 取件码行」为一条完整记录做预算，
     * 只要剩余高度放不下完整一条就停止，宁可留白也不让最后一行被组件底边裁掉一半。
     */
    private fun limitRows(
        rows: List<WideRow>, availableDp: Float, addrLineDp: Float, codeLineDp: Float
    ): List<WideRow> {
        val out = mutableListOf<WideRow>()
        var used = 0f
        var i = 0
        while (i < rows.size) {
            val start = i
            var need = 0f
            if (i < rows.size && rows[i].isAddress) {
                need += addrLineDp
                i++
            }
            if (i < rows.size && !rows[i].isAddress) {
                need += codeLineDp
                i++
            }
            if (i == start) break
            if (used + need > availableDp) break
            used += need
            out.addAll(rows.subList(start, i))
        }
        return out
    }

    /**
     * 当前可用高度下最多能完整显示的行数：用足量的「地址行 + 取件码行」交替序列探测，
     * 与 limitRows 共用同一套预算，保证「满 / 不满」判定与裁剪口径完全一致。
     */
    private fun maxVisibleRows(availableDp: Float, addrLineDp: Float, codeLineDp: Float): Int {
        val probe = ArrayList<WideRow>(SLOT_COUNT * 2)
        repeat(SLOT_COUNT) {
            probe.add(WideRow(true, "", null))
            probe.add(WideRow(false, "", null))
        }
        return limitRows(probe, availableDp, addrLineDp, codeLineDp).size.coerceAtMost(SLOT_COUNT)
    }

    /**
     * 显示前 rows-1 个 layout_weight=1 弹性占位，其余 GONE（普通 2×2 / 澎湃 2×2 / 3×2 共用）。
     * 配合行区始终保留 rows 个等高行槽（真实记录不足时用空格行补齐），行槽数与占位组数在所有
     * 记录数下都相同，于是系统 measure 时按该机型真实可用高度与真实字体行高均分出的间距恒等于
     * 「满载间距」，全程不依赖理论行高系数计算间距；ColorOS「对齐图标」等比缩放时同比例缩放。
     */
    private fun showFullLoadGaps(views: RemoteViews, gapIds: IntArray, slotRows: Int) {
        val visibleGaps = minOf(slotRows - 1, gapIds.size)
        for (i in gapIds.indices) {
            views.setViewVisibility(gapIds[i], if (i < visibleGaps) View.VISIBLE else View.GONE)
        }
    }

    /**
     * 计算每个行槽的补齐类型（长度恒为 SLOT_COUNT）：null=隐藏，true=地址空行，false=取件码空行。
     * 真实行不足 maxRows 时用等高空格行补齐到 maxRows，使行槽总高与占位数量在所有记录数下一致，
     * 间距恒等于系统 measure 的满载真实间距；2×2 / 3×2 / 4×2 共用，保证三处口径完全一致。
     */
    private fun blankSlotKinds(rows: List<WideRow>, maxRows: Int): List<Boolean?> {
        val pairs = maxRows / 2
        var addrBlank = pairs - rows.count { it.isAddress }
        var codeBlank = pairs - rows.count { !it.isAddress }
        return List(SLOT_COUNT) { i ->
            if (i < rows.size) null
            else if (i < maxRows) {
                val asAddr = if (addrBlank > 0 && codeBlank > 0)
                    (i - rows.size) % 2 == 0 else addrBlank > 0
                if (asAddr) addrBlank-- else codeBlank--
                asAddr
            } else null
        }
    }

    /** 内容签名中与实例尺寸无关的部分：每个刷新批次只算一次，避免逐实例重复拼接 items 与读偏好 */
    private fun signaturePrefix(
        context: Context, items: List<Item>, appearanceType: String?
    ): String {
        val sb = StringBuilder(64)
        sb.append(if (LegacyData.getSeniorMode(context)) 2 else 1).append('|')
        if (appearanceType != null) {
            sb.append(WidgetAppearancePrefs.cornerRadius(context, appearanceType)).append(',')
                .append(WidgetAppearancePrefs.marginTop(context, appearanceType)).append(',')
                .append(WidgetAppearancePrefs.marginBottom(context, appearanceType))
        }
        sb.append('|')
        for (it in items) sb.append(it.smsId).append(':').append(it.ts).append(';')
        return sb.toString()
    }

    /**
     * 批量推送同一组实例：签名未变则跳过；签名相同的实例共用一份 RemoteViews 并一次 IPC 批量更新，
     * 避免多实例重复构造与重复 IPC（同类型组件声明了固定 targetCell + resizeMode=none，尺寸一致），
     * 同时不依赖已废弃的 RemoteViews.clone()。每个实例的高度只读取一次并随签名分组复用给渲染函数。
     */
    private fun updateGroup(
        context: Context, mgr: AppWidgetManager, ids: IntArray, items: List<Item>,
        appearanceType: String?, force: Boolean, build: (Int, Int) -> RemoteViews
    ) {
        if (ids.isEmpty()) return
        val prefix = signaturePrefix(context, items, appearanceType)
        val groups = LinkedHashMap<String, MutableList<Int>>()
        val heights = HashMap<Int, Pair<Int, Int>>(ids.size)
        for (id in ids) {
            try {
                val (minH, maxH) = optionsHeight(mgr, id)
                heights[id] = minH to maxH
                val sig = "$minH x $maxH | $prefix"
                if (!force && lastSignatures[id] == sig) continue
                groups.getOrPut(sig) { mutableListOf() }.add(id)
            } catch (e: Exception) {
                Log.e("WidgetRefresher", "updateGroup($id): ${e.message}")
            }
        }
        for ((sig, groupIds) in groups) {
            try {
                val (minH, maxH) = heights[groupIds[0]] ?: (0 to 0)
                val views = build(minH, maxH)
                mgr.updateAppWidget(groupIds.toIntArray(), views)
                groupIds.forEach { lastSignatures[it] = sig }
            } catch (e: Exception) {
                Log.e("WidgetRefresher", "updateGroup: ${e.message}")
            }
        }
    }

    /* ---------------- 2×2 共用渲染（普通 2×2 与 HyperOS 澎湃 2×2） ----------------
       所有颜色由布局的 @color/widget_*（values / values-night）决定，代码不写死色值；
       按行平铺保留 数量紫 / 地址灰 / 取件码黑 三色层次，每条取件码行点击直接标记完成。
       appearanceType 非空时应用按类型保存的自定义圆角与外边距；澎湃传 null 保持写死 8dp 与默认边距。 */
    private fun build2x2Views(
        context: Context, minH: Int, maxH: Int,
        items: List<Item>, appearanceType: String?
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_layout)
        val scale = if (LegacyData.getSeniorMode(context)) 2.0f else 1.0f
        if (appearanceType != null) {
            applyAppearance(views, context, appearanceType, R.id.widget_container, R.id.widget_outer)
        }
        views.setTextViewText(R.id.widget_num, items.size.toString())
        views.setTextViewTextSize(R.id.widget_num, TypedValue.COMPLEX_UNIT_SP, 24f * scale)

        val outerMarginDp = if (appearanceType != null)
            WidgetAppearancePrefs.marginTop(context, appearanceType) +
                WidgetAppearancePrefs.marginBottom(context, appearanceType)
        else 0
        val available = availableHeightDp(
            minH, maxH, outerMarginDp, 16f, 24f * scale * HEADER_FACTOR + HEADER_CONTENT_GAP_DP
        )
        val addrLineDp = 12f * scale * LINE_HEIGHT_FACTOR
        val codeLineDp = 16f * scale * LINE_HEIGHT_FACTOR
        val maxRows = maxVisibleRows(available, addrLineDp, codeLineDp)
        // 行槽总数恒为 maxRows、gap 恒为 maxRows-1：真实行过多时截断，过少时用等高空格补齐，
        // 使行槽总高与占位数量在所有记录数下一致，间距恒等于系统 measure 的满载真实间距
        val rows = limitRows(buildRows(items), available, addrLineDp, codeLineDp).take(maxRows)
        val addrIds = intArrayOf(
            R.id.widget_addr_1, R.id.widget_addr_2, R.id.widget_addr_3,
            R.id.widget_addr_4, R.id.widget_addr_5, R.id.widget_addr_6
        )
        val codeIds = intArrayOf(
            R.id.widget_code_1, R.id.widget_code_2, R.id.widget_code_3,
            R.id.widget_code_4, R.id.widget_code_5, R.id.widget_code_6
        )
        val gapIds = intArrayOf(
            R.id.widget_gap_1, R.id.widget_gap_2, R.id.widget_gap_3,
            R.id.widget_gap_4, R.id.widget_gap_5
        )
        if (items.isEmpty()) {
            views.setViewVisibility(R.id.empty_2x2, View.VISIBLE)
            addrIds.forEach { views.setViewVisibility(it, View.GONE) }
            codeIds.forEach { views.setViewVisibility(it, View.GONE) }
        } else {
            views.setViewVisibility(R.id.empty_2x2, View.GONE)
            val blanks = blankSlotKinds(rows, maxRows)
            for (i in addrIds.indices) {
                if (i < rows.size) {
                    val row = rows[i]
                    if (row.isAddress) {
                        views.setViewVisibility(addrIds[i], View.VISIBLE)
                        views.setTextViewText(addrIds[i], row.text)
                        views.setViewVisibility(codeIds[i], View.GONE)
                    } else {
                        views.setViewVisibility(addrIds[i], View.GONE)
                        views.setViewVisibility(codeIds[i], View.VISIBLE)
                        views.setTextViewText(codeIds[i], row.text)
                        views.setTextViewTextSize(codeIds[i], TypedValue.COMPLEX_UNIT_SP, 16f * scale)
                        views.setOnClickPendingIntent(
                            codeIds[i], completeIntent(context, row.item!!, 300 + i)
                        )
                    }
                } else when (blanks[i]) {
                    true -> {
                        views.setViewVisibility(addrIds[i], View.VISIBLE)
                        views.setTextViewText(addrIds[i], " ")
                        views.setViewVisibility(codeIds[i], View.GONE)
                    }
                    false -> {
                        views.setViewVisibility(addrIds[i], View.GONE)
                        views.setViewVisibility(codeIds[i], View.VISIBLE)
                        views.setTextViewText(codeIds[i], " ")
                        views.setTextViewTextSize(codeIds[i], TypedValue.COMPLEX_UNIT_SP, 16f * scale)
                    }
                    null -> {
                        views.setViewVisibility(addrIds[i], View.GONE)
                        views.setViewVisibility(codeIds[i], View.GONE)
                    }
                }
            }
            showFullLoadGaps(views, gapIds, maxRows)
        }
        views.setOnClickPendingIntent(R.id.widget_container, openApp(context))
        return views
    }

    /**
     * 2×1（普通 2×1 与 HyperOS 澎湃 2×1 共用）：仅一行高度，固定展示应用图标 + 第一条纯取件码（不显示地址）。
     * 取件码行点击直接标记取件完成，其余区域点击打开应用；空态显示「暂无待取件」。
     * 颜色全部由 XML 的 @color/widget_* 决定，不写死色值；字号固定不随长辈模式放大，避免 40dp 高度裁切。
     * appearanceType 非空时应用按类型保存的自定义圆角与外边距；澎湃传 null 保持写死 8dp 与默认边距。
     */
    private fun build2x1Views(
        context: Context, items: List<Item>, appearanceType: String?
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_layout_2x1)
        if (appearanceType != null) {
            applyAppearance(views, context, appearanceType, R.id.widget_2x1_container, R.id.widget_2x1_outer)
        }
        val first = items.firstOrNull()
        if (first == null) {
            views.setViewVisibility(R.id.empty_2x1, View.VISIBLE)
            views.setViewVisibility(R.id.widget_2x1_code, View.GONE)
        } else {
            views.setViewVisibility(R.id.empty_2x1, View.GONE)
            views.setViewVisibility(R.id.widget_2x1_code, View.VISIBLE)
            views.setTextViewText(R.id.widget_2x1_code, first.displayCode)
            views.setOnClickPendingIntent(R.id.widget_2x1_code, completeIntent(context, first, 500))
        }
        views.setOnClickPendingIntent(R.id.widget_2x1_container, openApp(context))
        return views
    }

    /** 标准 3×2：字号对齐 2×2、外观独立，其余边距/结构与 OPPO 3×2 共用 */
    private fun build3x2StdViews(
        context: Context, minH: Int, maxH: Int, items: List<Item>
    ): RemoteViews = build3x2Views(
        context, minH, maxH, items,
        layoutRes = R.layout.widget_layout_3x2_std,
        appearanceType = WidgetAppearancePrefs.TYPE_3X2_STD,
        addrSp = 12f, codeSp = 16f
    )

    /* ---------------- 3×2（OPPO 3×2 与标准 3×2 共用渲染，仅布局字号/外观类型/行高预算不同） ---------------- */
    private fun build3x2Views(
        context: Context, minH: Int, maxH: Int, items: List<Item>,
        layoutRes: Int = R.layout.widget_layout_3x2,
        appearanceType: String = WidgetAppearancePrefs.TYPE_3X2,
        addrSp: Float = 14f, codeSp: Float = 18f
    ): RemoteViews {
        val views = RemoteViews(context.packageName, layoutRes)
        applyAppearance(views, context, appearanceType, R.id.widget_container_3x2, R.id.widget_outer_3x2)
        views.setTextViewText(R.id.parcel_num_3x2, items.size.toString())

        val addrIds = intArrayOf(
            R.id.addr3x2_1, R.id.addr3x2_2, R.id.addr3x2_3,
            R.id.addr3x2_4, R.id.addr3x2_5, R.id.addr3x2_6
        )
        val codeRowIds = intArrayOf(
            R.id.code_row3x2_1, R.id.code_row3x2_2, R.id.code_row3x2_3,
            R.id.code_row3x2_4, R.id.code_row3x2_5, R.id.code_row3x2_6
        )
        val boxIds = intArrayOf(
            R.id.dot3x2_1, R.id.dot3x2_2, R.id.dot3x2_3,
            R.id.dot3x2_4, R.id.dot3x2_5, R.id.dot3x2_6
        )
        val codeIds = intArrayOf(
            R.id.code3x2_1, R.id.code3x2_2, R.id.code3x2_3,
            R.id.code3x2_4, R.id.code3x2_5, R.id.code3x2_6
        )
        val gapIds = intArrayOf(
            R.id.gap3x2_1, R.id.gap3x2_2, R.id.gap3x2_3,
            R.id.gap3x2_4, R.id.gap3x2_5
        )

        // 右列可用高度 = 组件高度 - 外层上下边距 - 容器 8dp×2 - 右列 12dp×2
        val outerMarginDp = WidgetAppearancePrefs.marginTop(context, appearanceType) +
            WidgetAppearancePrefs.marginBottom(context, appearanceType)
        val available = availableHeightDp(minH, maxH, outerMarginDp, 40f, 0f)
        val addrLineDp = addrSp * LINE_HEIGHT_FACTOR
        val codeLineDp = codeSp * LINE_HEIGHT_FACTOR
        val maxRows = maxVisibleRows(available, addrLineDp, codeLineDp)
        // 行槽总数恒为 maxRows、gap 恒为 maxRows-1，与 2×2 同理保证间距恒为满载真实间距
        val rows = limitRows(buildRows(items), available, addrLineDp, codeLineDp).take(maxRows)
        if (items.isEmpty()) {
            views.setViewVisibility(R.id.empty3x2, View.VISIBLE)
            addrIds.forEach { views.setViewVisibility(it, View.GONE) }
            codeRowIds.forEach { views.setViewVisibility(it, View.GONE) }
        } else {
            views.setViewVisibility(R.id.empty3x2, View.GONE)
            val blanks = blankSlotKinds(rows, maxRows)
            for (i in addrIds.indices) {
                if (i < rows.size) {
                    val row = rows[i]
                    if (row.isAddress) {
                        // 地址行：显示灰字，隐藏取件码行（无方框）；颜色/字号由 XML 静态定义
                        views.setViewVisibility(addrIds[i], View.VISIBLE)
                        views.setTextViewText(addrIds[i], row.text)
                        views.setViewVisibility(codeRowIds[i], View.GONE)
                        views.setOnClickPendingIntent(addrIds[i], openApp(context))
                    } else {
                        // 取件码行：显示黑字 + 方框（点击整行标记完成）；颜色/字号由 XML 静态定义
                        views.setViewVisibility(addrIds[i], View.GONE)
                        views.setViewVisibility(codeRowIds[i], View.VISIBLE)
                        views.setTextViewText(codeIds[i], row.text)
                        views.setViewVisibility(boxIds[i], View.VISIBLE)
                        views.setImageViewResource(boxIds[i], R.drawable.widget_box_hollow)
                        views.setOnClickPendingIntent(codeRowIds[i], completeIntent(context, row.item!!, 200 + i))
                    }
                } else when (blanks[i]) {
                    true -> {
                        views.setViewVisibility(addrIds[i], View.VISIBLE)
                        views.setTextViewText(addrIds[i], " ")
                        views.setViewVisibility(codeRowIds[i], View.GONE)
                    }
                    false -> {
                        views.setViewVisibility(addrIds[i], View.GONE)
                        views.setViewVisibility(codeRowIds[i], View.VISIBLE)
                        views.setTextViewText(codeIds[i], " ")
                        views.setViewVisibility(boxIds[i], View.GONE)
                    }
                    null -> {
                        views.setViewVisibility(addrIds[i], View.GONE)
                        views.setViewVisibility(codeRowIds[i], View.GONE)
                    }
                }
            }
            showFullLoadGaps(views, gapIds, maxRows)
        }
        views.setOnClickPendingIntent(R.id.add3x2, addCodeIntent(context))
        views.setOnClickPendingIntent(R.id.widget_container_3x2, openApp(context))
        return views
    }

    /* ---------------- 4×2（普通 4×2 与 HyperOS 澎湃 4×2 共用布局与渲染，仅外观自定义有无不同） ---------------- */
    private fun build4x2Views(
        context: Context, minH: Int, maxH: Int, items: List<Item>,
        appearanceType: String? = WidgetAppearancePrefs.TYPE_4X2
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_layout_4x2)
        if (appearanceType != null) {
            applyAppearance(views, context, appearanceType, R.id.widget_container_4x2, R.id.widget_outer_4x2)
        }
        views.setTextViewText(R.id.parcel_num_4x2, items.size.toString())

        val addrRowIds = intArrayOf(
            R.id.addr_row4x2_1, R.id.addr_row4x2_2, R.id.addr_row4x2_3,
            R.id.addr_row4x2_4, R.id.addr_row4x2_5, R.id.addr_row4x2_6
        )
        val addrIds = intArrayOf(
            R.id.addr4x2_1, R.id.addr4x2_2, R.id.addr4x2_3,
            R.id.addr4x2_4, R.id.addr4x2_5, R.id.addr4x2_6
        )
        val codeRowIds = intArrayOf(
            R.id.code_row4x2_1, R.id.code_row4x2_2, R.id.code_row4x2_3,
            R.id.code_row4x2_4, R.id.code_row4x2_5, R.id.code_row4x2_6
        )
        val boxIds = intArrayOf(
            R.id.dot4x2_1, R.id.dot4x2_2, R.id.dot4x2_3,
            R.id.dot4x2_4, R.id.dot4x2_5, R.id.dot4x2_6
        )
        val codeIds = intArrayOf(
            R.id.code4x2_1, R.id.code4x2_2, R.id.code4x2_3,
            R.id.code4x2_4, R.id.code4x2_5, R.id.code4x2_6
        )
        val stayIds = intArrayOf(
            R.id.stay4x2_1, R.id.stay4x2_2, R.id.stay4x2_3,
            R.id.stay4x2_4, R.id.stay4x2_5, R.id.stay4x2_6
        )
        val stayOverIds = intArrayOf(
            R.id.stay_over4x2_1, R.id.stay_over4x2_2, R.id.stay_over4x2_3,
            R.id.stay_over4x2_4, R.id.stay_over4x2_5, R.id.stay_over4x2_6
        )
        val gapIds = intArrayOf(
            R.id.gap4x2_1, R.id.gap4x2_2, R.id.gap4x2_3,
            R.id.gap4x2_4, R.id.gap4x2_5
        )

        // 右区可用高度与 3×2 右列相同：外层上下边距 - 容器 8dp×2 - 右区 12dp×2
        val outerMarginDp = if (appearanceType != null)
            WidgetAppearancePrefs.marginTop(context, appearanceType) +
                WidgetAppearancePrefs.marginBottom(context, appearanceType)
        else 0
        val available = availableHeightDp(minH, maxH, outerMarginDp, 40f, 0f)
        val addrLineDp = 12f * LINE_HEIGHT_FACTOR
        val codeLineDp = 16f * LINE_HEIGHT_FACTOR
        val maxRows = maxVisibleRows(available, addrLineDp, codeLineDp)
        val rows = limitRows(buildRows(items), available, addrLineDp, codeLineDp).take(maxRows)
        if (items.isEmpty()) {
            views.setViewVisibility(R.id.empty4x2, View.VISIBLE)
            addrRowIds.forEach { views.setViewVisibility(it, View.GONE) }
            codeRowIds.forEach { views.setViewVisibility(it, View.GONE) }
        } else {
            views.setViewVisibility(R.id.empty4x2, View.GONE)
            val blanks = blankSlotKinds(rows, maxRows)
            val now = System.currentTimeMillis()
            for (i in addrRowIds.indices) {
                if (i < rows.size) {
                    val row = rows[i]
                    if (row.isAddress) {
                        views.setViewVisibility(addrRowIds[i], View.VISIBLE)
                        views.setTextViewText(addrIds[i], row.text)
                        views.setViewVisibility(codeRowIds[i], View.GONE)
                        views.setOnClickPendingIntent(addrRowIds[i], openApp(context))
                    } else {
                        views.setViewVisibility(addrRowIds[i], View.GONE)
                        views.setViewVisibility(codeRowIds[i], View.VISIBLE)
                        views.setTextViewText(codeIds[i], row.text)
                        views.setViewVisibility(boxIds[i], View.VISIBLE)
                        views.setImageViewResource(boxIds[i], R.drawable.widget_box_hollow)
                        views.setOnClickPendingIntent(codeRowIds[i], completeIntent(context, row.item!!, 400 + i))
                        val (stay, overdue) = stayTextOf(row.item.ts, now)
                        views.setTextViewText(stayIds[i], stay)
                        views.setTextViewText(stayOverIds[i], stay)
                        views.setViewVisibility(stayIds[i], if (overdue) View.GONE else View.VISIBLE)
                        views.setViewVisibility(stayOverIds[i], if (overdue) View.VISIBLE else View.GONE)
                    }
                } else when (blanks[i]) {
                    true -> {
                        views.setViewVisibility(addrRowIds[i], View.VISIBLE)
                        views.setTextViewText(addrIds[i], " ")
                        views.setViewVisibility(codeRowIds[i], View.GONE)
                    }
                    false -> {
                        views.setViewVisibility(addrRowIds[i], View.GONE)
                        views.setViewVisibility(codeRowIds[i], View.VISIBLE)
                        views.setTextViewText(codeIds[i], " ")
                        views.setViewVisibility(boxIds[i], View.GONE)
                        views.setViewVisibility(stayIds[i], View.GONE)
                        views.setViewVisibility(stayOverIds[i], View.GONE)
                    }
                    null -> {
                        views.setViewVisibility(addrRowIds[i], View.GONE)
                        views.setViewVisibility(codeRowIds[i], View.GONE)
                    }
                }
            }
            showFullLoadGaps(views, gapIds, maxRows)
        }
        views.setOnClickPendingIntent(R.id.add4x2, addCodeIntent(context))
        views.setOnClickPendingIntent(R.id.widget_container_4x2, openApp(context))
        return views
    }

    /** 兼容标记完成入口：由 BaseWidgetProvider 统一在后台线程调用 */
    fun handleComplete(context: Context, intent: Intent) {
        val sid = intent.getStringExtra(EXTRA_SMS_ID) ?: return
        val ts = intent.getLongExtra(EXTRA_SMS_TS, 0L)
        Repository.toggleCompleted(context, SmsModel(sid, "", ts))
        // 读一次数据并递增 Repository 缓存版本号，使前台收到广播后能按版本增量刷新；
        // 同时以同源 result 重建 cachedItems，保证组件与主页完成态严格一致
        val result = Repository.loadProcessResultWithVersion(context).result
        val items = buildItems(context, result)
        cachedItems = items
        applyAll(context, items, force = true)
        context.sendBroadcast(Intent(ACTION_CUSTOM_SMS_ADDED).setPackage(context.packageName))
    }

    private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(context, 100, Intent(context, MainActivity::class.java), flags())

    /** 4×2 滞留时长文本：与首页同口径，超过 1 小时才显示，去空格压缩以适配窄列；超 1 天标警示色 */
    private fun stayTextOf(ts: Long, now: Long): Pair<String, Boolean> {
        val age = now - ts
        if (age < 60 * 60 * 1000L) return "" to false
        return stayDuration(ts, now).replace(" ", "") to (age >= 24 * 60 * 60 * 1000L)
    }

    /** 3×2 左上角加号：直达「添加取件码」页，singleTop 下复用实例并走 onNewIntent */
    private fun addCodeIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 101,
            Intent(context, MainActivity::class.java).apply {
                putExtra("go_add", true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            flags()
        )

    private fun completeIntent(context: Context, item: Item, requestCode: Int): PendingIntent {
        val intent = Intent(context, WidgetCompleteReceiver::class.java).apply {
            action = ACTION_WIDGET_COMPLETE
            putExtra(EXTRA_SMS_ID, item.smsId)
            putExtra(EXTRA_SMS_TS, item.ts)
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags())
    }
}
