package com.parcel.redesign.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.moriafly.salt.ui.SaltColors
import com.moriafly.salt.ui.SaltConfigs
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.UnstableSaltUiApi
import com.parcel.redesign.NavController
import com.parcel.redesign.SubPage
import java.io.File
import java.util.Calendar
import java.util.GregorianCalendar

/* ============================================================================
 * 年度报告（历史统计 → 取件记录下方入口）
 * 数据完全复用 Activity 已加载的 result，一次遍历算出全部指标，零短信读取。
 * 分享：离屏渲染同一套报告卡片（与页面相同的 Composable + 主题），完整长图一次导出，
 *       不依赖当前滚动位置/可见区域；所见即所得（颜色/布局/字体/深浅模式原样），
 *       仅分享、不保存相册、零新依赖。
 * ============================================================================ */

/** 根据全年包裹数量分级的称谓与表情（段位严格递增，无语义倒挂） */
private data class ReportRank(val emoji: String, val title: String)

private fun rankOf(count: Int): ReportRank = when {
    count <= 0 -> ReportRank("🥱", "静候包裹")
    count < 10 -> ReportRank("🙂", "初次相遇")
    count < 30 -> ReportRank("😊", "驿站新客")
    count < 60 -> ReportRank("😄", "驿站常客")
    count < 100 -> ReportRank("😎", "取件达人")
    count < 200 -> ReportRank("🤩", "取件高手")
    count < 366 -> ReportRank("🥳", "包裹大户")
    else -> ReportRank("👑", "取件王者")
}

/** 年度报告一次性计算数据 */
internal data class AnnualReportData(
    val year: Int,
    val total: Int,                 // 全年包裹件数
    val activeDays: Int,            // 本年度收到包裹的天数
    val maxStreak: Int,             // 最长连续取件天数
    val topAddress: String,         // 最常去驿站
    val topAddressCount: Int,
    val happiestDay: String,        // "MM.DD" 单日取件最多那天
    val happiestCount: Int,
    val dayCounts: IntArray,        // 下标 = dayOfYear - 1
    val startOffset: Int,           // 1月1日距周一的天数偏移（周一=0）
    val daysInYear: Int,
    val emoji: String,
    val title: String,
    val summary: String             // 个性化总结
)

/** 单次遍历计算本年度全部指标 */
internal fun computeAnnualReport(year: Int, entries: List<HistoryEntry>): AnnualReportData {
    val daysInYear = if (GregorianCalendar().isLeapYear(year)) 366 else 365
    val cal = Calendar.getInstance().apply {
        clear()
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, Calendar.JANUARY)
        set(Calendar.DAY_OF_MONTH, 1)
        firstDayOfWeek = Calendar.MONDAY
    }
    val startOffset = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
    val dayCounts = IntArray(366)
    val addrCounter = HashMap<String, Int>()
    val yearDays = HashSet<Int>()
    entries.forEach { e ->
        if (e.year != year) return@forEach
        dayCounts[e.dayOfYear - 1]++
        yearDays.add(e.dayOfYear)
        val addr = e.address.ifBlank { "未知驿站" }
        addrCounter[addr] = (addrCounter[addr] ?: 0) + 1
    }
    val total = yearDays.sumOf { dayCounts[it - 1] }
    val activeDays = yearDays.size
    // 最长连续取件天数：按 dayOfYear 排序后找最长连续段
    val sortedDays = yearDays.sorted()
    var maxStreak = 0
    var cur = 0
    var prev = -2
    for (d in sortedDays) {
        cur = if (d == prev + 1) cur + 1 else 1
        if (cur > maxStreak) maxStreak = cur
        prev = d
    }
    val top = addrCounter.entries.maxByOrNull { it.value }
    val topAddress = top?.key ?: "驿站"
    val topAddressCount = top?.value ?: 0
    // 单日取件最多那天
    val bestIdx = (0 until daysInYear).maxByOrNull { dayCounts[it] } ?: 0
    val happiestCount = dayCounts.getOrElse(bestIdx) { 0 }
    val bestCal = Calendar.getInstance().apply {
        clear()
        set(Calendar.YEAR, year)
        set(Calendar.DAY_OF_YEAR, bestIdx + 1)
    }
    val happiestDay = "%02d.%02d".format(bestCal.get(Calendar.MONTH) + 1, bestCal.get(Calendar.DAY_OF_MONTH))
    val rank = rankOf(total)
    val summary = buildSummary(year, total, activeDays, maxStreak, topAddress, topAddressCount, happiestDay, happiestCount)
    return AnnualReportData(
        year = year, total = total, activeDays = activeDays, maxStreak = maxStreak,
        topAddress = topAddress, topAddressCount = topAddressCount,
        happiestDay = happiestDay, happiestCount = happiestCount,
        dayCounts = dayCounts, startOffset = startOffset, daysInYear = daysInYear,
        emoji = rank.emoji, title = rank.title, summary = summary
    )
}

/** 根据各项数据生成个性化总结 */
private fun buildSummary(
    year: Int, total: Int, activeDays: Int, maxStreak: Int,
    topAddress: String, topAddressCount: Int, happiestDay: String, happiestCount: Int
): String {
    if (total <= 0) return "$year 年还没有取件记录，新的一年，愿第一份期待早点到来。"
    val sb = StringBuilder()
    sb.append("这一年，你一共接收了 $total 份期待，有 $activeDays 天收到了包裹。")
    if (topAddressCount > 0) sb.append("「$topAddress」是你最熟悉的驿站，去了 $topAddressCount 次。")
    if (happiestCount > 0) sb.append("$happiestDay 那天最热闹，你一口气取了 $happiestCount 件。")
    if (maxStreak >= 2) sb.append("还曾连续 $maxStreak 天与包裹相遇。")
    val closing = when {
        total < 10 -> "不慌不忙，每一份小期待都值得被好好收下。"
        total < 30 -> "日子被一个个取件码串起，恰恰好。"
        total < 100 -> "驿站的风里，也渐渐有了你熟悉的节奏。"
        total < 200 -> "包裹来来去去，你把平常日子过成了收件季。"
        else -> "全年无休的期待，你大概是驿站最牵挂的老朋友。"
    }
    sb.append(closing)
    return sb.toString()
}

/** 热力图格子等级：与历史统计页一致 */
private fun heatLevel(count: Int): Int = when {
    count == 0 -> 0
    count == 1 -> 1
    count <= 3 -> 2
    count <= 5 -> 3
    else -> 4
}

/** 年度报告页 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AnnualReportScreen(
    nav: NavController, context: Context, entries: List<HistoryEntry>, year: Int,
    onYearChange: (Int) -> Unit
) {
    val colors = SaltTheme.colors
    val data = remember(entries, year) { computeAnnualReport(year, entries) }
    val dayBuckets = remember(entries, year) { entries.filter { it.year == year }.groupBy { it.dayOfYear } }
    var cardWidthPx by remember { mutableIntStateOf(0) }
    var selectedDay by remember { mutableStateOf<Int?>(null) }
    var sharing by remember { mutableStateOf(false) }
    val curYear = Calendar.getInstance().get(Calendar.YEAR)

    // 页面任意处左右滑动切换年度报告年份（保持入口简洁，不加年份箭头）；
    // 仅消费水平手势，纵向滚动交给 SubPage 的 verticalScroll。
    val swipeModifier = Modifier.pointerInput(curYear, year) {
        var total = 0f
        var fired = false
        detectHorizontalDragGestures(
            onDragStart = { total = 0f; fired = false },
            onHorizontalDrag = { change, dragAmount ->
                change.consume()
                total += dragAmount
            },
            onDragEnd = {
                if (fired) return@detectHorizontalDragGestures
                val threshold = 60f
                if (total < -threshold && year < curYear) { fired = true; onYearChange(year + 1) }
                else if (total > threshold && year > 2000) { fired = true; onYearChange(year - 1) }
            }
        )
    }

    SubPage(
        title = "$year 年度总结",
        nav = nav,
        contentModifier = swipeModifier,
        actions = {
            // 右上角分享按钮：40dp 圆形点击区（与主页图标按压反馈一致）；生成期间禁用防连点
            Box(
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50))
                    .clickable(enabled = !sharing) {
                        sharing = true
                        shareAnnualReport(context, data, cardWidthPx) { sharing = false }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Share, "分享年度报告",
                    modifier = Modifier.size(22.dp), tint = colors.text
                )
            }
        }
    ) {
        // 与上一版一致：报告卡片左右保留 SaltUI 标准边距，不与屏幕贴边
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding)) {
            Spacer(modifier = Modifier.height(12.dp))
            ReportCard(data, onWidth = { cardWidthPx = it }, onDayClick = { selectedDay = it })
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "左右滑动切换年份",
                fontSize = 10.sp, color = colors.subText,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }

    // 点击热力图某天：查看当天取件明细
    DayDetailDialog(
        year = year, dayOfYear = selectedDay,
        items = selectedDay?.let { dayBuckets[it] }.orEmpty(),
        onDismiss = { selectedDay = null }
    )
}

/** 报告主卡：头部 + 四宫格 + 上下半年热力图 + 总结（页面与离屏分享共用同一套合成） */
@Composable
private fun ReportCard(
    data: AnnualReportData,
    onWidth: ((Int) -> Unit)? = null,
    onDayClick: ((Int) -> Unit)? = null,
    cardBackground: Color? = null
) {
    val colors = SaltTheme.colors
    val highlight = colors.highlight
    val empty = colors.subBackground
    val stroke = colors.stroke
    val text = colors.text
    val subText = colors.subText
    val background = cardBackground ?: colors.background
    Column(
        modifier = Modifier.fillMaxWidth().clip(SaltTheme.shapes.medium)
            .background(background)
            .border(Dp.Hairline, stroke, SaltTheme.shapes.medium)
            .padding(horizontal = 16.dp, vertical = 18.dp)
            .then(if (onWidth != null) Modifier.onGloballyPositioned { onWidth(it.size.width) } else Modifier)
    ) {
        // 头部：头像 + 称谓 + 陪伴表达 + 年度总结斜标
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(50))
                    .background(highlight.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Text(data.emoji, fontSize = 26.sp)
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(data.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = text)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    "这一年，有 ${data.activeDays} 天收到了包裹",
                    fontSize = 11.sp, color = subText
                )
            }
            Box(
                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                    .background(highlight)
                    .rotate(8f)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Text("年度总结", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
        DashedDivider(stroke)
        // 四宫格：全年包裹 / 最常去驿站 / 开箱最快乐的一天 / 最长连续取件
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ReportCell("全年包裹", "${data.total} 件", null, Modifier.weight(1f), subText, highlight)
                ReportCell(
                    "最常去驿站", data.topAddress,
                    if (data.topAddressCount > 0) "/${data.topAddressCount}次" else null,
                    Modifier.weight(1f), subText, highlight
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ReportCell(
                    "开箱最快乐的一天", data.happiestDay,
                    if (data.happiestCount > 0) "/${data.happiestCount}件" else null,
                    Modifier.weight(1f), subText, highlight
                )
                ReportCell(
                    "最长连续取件", "${data.maxStreak} 天", null,
                    Modifier.weight(1f), subText, highlight
                )
            }
        }
        DashedDivider(stroke)
        // 热力图标题
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("取件热力地图", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = text)
            Spacer(modifier = Modifier.weight(1f))
            Text("${data.daysInYear} 天的生活节奏", fontSize = 10.sp, color = subText)
        }
        Spacer(modifier = Modifier.height(10.dp))
        // 上 / 下半年热力图各套一层卡片，保留半年标题；无月/星期小字标注
        // 以 6/30 所在周列分割，且全年周列被两段完整覆盖，下半年不会丢年底格子
        val weeks = (data.startOffset + data.daysInYear + 6) / 7
        val junEndIndex = if (GregorianCalendar().isLeapYear(data.year)) 181 else 180 // 6/30 的 dayOfYear-1
        val splitCol = ((data.startOffset + junEndIndex) / 7 + 1).coerceIn(1, weeks)
        Column(
            modifier = Modifier.fillMaxWidth().clip(SaltTheme.shapes.medium)
                .background(empty)
                .border(Dp.Hairline, stroke, SaltTheme.shapes.medium)
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Text("${data.year} 上半年（JAN – JUN）", fontSize = 10.sp, color = subText)
            Spacer(modifier = Modifier.height(6.dp))
            HeatmapHalf(data, firstCol = 0, cols = splitCol, highlight = highlight, empty = empty, onDayClick = onDayClick)
        }
        Spacer(modifier = Modifier.height(10.dp))
        Column(
            modifier = Modifier.fillMaxWidth().clip(SaltTheme.shapes.medium)
                .background(empty)
                .border(Dp.Hairline, stroke, SaltTheme.shapes.medium)
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Text("${data.year} 下半年（JUL – DEC）", fontSize = 10.sp, color = subText)
            Spacer(modifier = Modifier.height(6.dp))
            HeatmapHalf(data, firstCol = splitCol, cols = weeks - splitCol, highlight = highlight, empty = empty, onDayClick = onDayClick)
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.weight(1f))
                Text("少", fontSize = 10.sp, color = subText)
                Spacer(modifier = Modifier.width(4.dp))
                for (lv in 0..4) {
                    Box(
                        modifier = Modifier.size(10.dp).clip(RoundedCornerShape(2.dp))
                            .background(heatColor(lv, highlight, empty))
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                }
                Text("多", fontSize = 10.sp, color = subText)
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        // 总结卡片：开头与结尾引号对称
        Column(
            modifier = Modifier.fillMaxWidth().clip(SaltTheme.shapes.medium)
                .background(empty)
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Text("“", fontSize = 22.sp, color = highlight, lineHeight = 12.sp)
            Text(data.summary, fontSize = 12.sp, lineHeight = 20.sp, color = text)
            Text("”", fontSize = 22.sp, color = highlight, lineHeight = 12.sp, modifier = Modifier.align(Alignment.End))
        }
    }
}

@Composable
private fun DashedDivider(color: Color) {
    Spacer(modifier = Modifier.height(14.dp))
    Box(modifier = Modifier.fillMaxWidth().height(Dp.Hairline).background(color.copy(alpha = 0.5f)))
    Spacer(modifier = Modifier.height(14.dp))
}

@Composable
private fun ReportCell(
    label: String, value: String, sub: String?, modifier: Modifier = Modifier,
    subText: Color, highlight: Color
) {
    // 地点/日期与件数/次数同一行；后缀 /N次、/N件 与灰色小标题同为 11.sp
    val mainSize = if (value.length > 6) 14.sp else 18.sp
    Column(modifier = modifier) {
        Text(label, fontSize = 11.sp, color = subText)
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
            Text(
                value, fontSize = mainSize,
                fontWeight = FontWeight.Bold, color = highlight,
                maxLines = 1
            )
            if (sub != null) {
                Text(sub, fontSize = 11.sp, color = subText, maxLines = 1)
            }
        }
    }
}

/** 半年热力图：按周列区间 [firstCol, firstCol + cols) × 7 行，格子自适应宽度 */
@Composable
private fun HeatmapHalf(
    data: AnnualReportData, firstCol: Int, cols: Int, highlight: Color, empty: Color,
    onDayClick: ((Int) -> Unit)? = null
) {
    if (cols <= 0) return
    val gap = 2.dp
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        for (c in 0 until cols) {
            val w = firstCol + c
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap)) {
                for (r in 0..6) {
                    val idx = w * 7 + r
                    val dayOfYear = idx - data.startOffset
                    val inYear = dayOfYear in 0 until data.daysInYear
                    val count = if (inYear) data.dayCounts.getOrElse(dayOfYear) { 0 } else 0
                    val level = if (inYear) heatLevel(count) else -1
                    Box(
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (level < 0) Color.Transparent else heatColor(level, highlight, empty))
                            .then(
                                if (onDayClick != null && inYear && count > 0)
                                    Modifier.clickable { onDayClick(dayOfYear + 1) }
                                else Modifier
                            )
                    )
                }
            }
        }
    }
}

/* ============================================================================
 * 分享：离屏 ComposeView 渲染完整报告卡片 → 缓存 → FileProvider → 系统分享
 * 与页面共用同一套 ReportCard 合成 + 同一 SaltTheme，完整长图一次导出，
 * 不依赖当前滚动位置/可见区域；所见即所得，仅分享、不保存相册、零新依赖。
 * ============================================================================ */

/** 分享图内容：顶部留白 +「年度总结」标题 + 报告卡片，仅用于离屏导出，页面不显示 */
@Composable
private fun ShareReportContent(data: AnnualReportData) {
    val colors = SaltTheme.colors
    // 左右各留 SaltUI 标准边距，卡片不与分享图边缘贴边
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding)) {
        Spacer(modifier = Modifier.height(28.dp))
        Text(
            "${data.year} 年度总结",
            fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.text,
            modifier = Modifier.fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(modifier = Modifier.height(18.dp))
        // 分享图里卡片用 popup 色（浅色纯白 / 深色深灰），与 pageBg（background）在深浅色下都有明确色差
        ReportCard(data, cardBackground = colors.popup)
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@OptIn(UnstableSaltUiApi::class)
private fun shareAnnualReport(
    context: Context, data: AnnualReportData, cardWidthPx: Int, onDone: () -> Unit
) {
    val activity = context as? Activity ?: run { onDone(); return }
    val decor = activity.window.decorView as? ViewGroup ?: run { onDone(); return }
    // 画布宽度 = 卡片宽 + 左右各 16dp 留白，使卡片尺寸与页面 1:1 一致、不被压缩
    val padPx = (16 * context.resources.displayMetrics.density).toInt()
    val cardWidth = cardWidthPx.takeIf { it > 0 } ?: (decor.width - padPx * 2).coerceAtLeast(1)
    val width = (cardWidth + padPx * 2).coerceAtMost(decor.width)
    val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val pageBg = (if (isDark) SaltColors.defaultDark() else SaltColors.defaultLight()).background

    val offscreen = ComposeView(context).apply {
        // decorView 已由 ComponentActivity 挂载 ViewTreeLifecycleOwner / SavedState / OnBackPressedDispatcher
        // 放到屏幕外，不影响当前页面显示与触摸
        layoutParams = FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = -width * 2
        }
        setContent {
            SaltTheme(configs = SaltConfigs.default(isDarkTheme = isDark)) {
                ShareReportContent(data)
            }
        }
    }
    decor.addView(offscreen)

    // 等首次合成/测量稳定再取完整高度并绘制；高度就绪后再多等一帧，避免截到空白首帧。
    fun cleanup() { (offscreen.parent as? ViewGroup)?.removeView(offscreen) }
    fun fail(msg: String) {
        cleanup()
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        onDone()
    }
    fun drawAndShare(retry: Int, settled: Boolean) {
        try {
            offscreen.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val height = offscreen.measuredHeight
            if (height <= 0) {
                if (retry < 20) offscreen.post { drawAndShare(retry + 1, false) }
                else fail("生成图片失败，请重试")
                return
            }
            if (!settled) {
                offscreen.post { drawAndShare(retry, true) }
                return
            }
            // 手动布局为自身坐标系 (0,0,width,height)，再整体绘制到 bitmap；
            // 整个流程在同一帧内完成并立即移除，不会闪现（leftMargin 保证系统布局时它在屏幕外）
            offscreen.layout(0, 0, width, height)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(pageBg.toArgb())
            offscreen.draw(canvas)
            cleanup()
            doShare(context, data.year, bitmap)
            onDone()
        } catch (e: Exception) {
            fail("分享失败：${e.localizedMessage ?: "未知错误"}")
        }
    }
    offscreen.post { offscreen.post { drawAndShare(0, false) } }
}

private fun doShare(context: Context, year: Int, bmp: Bitmap) {
    try {
        val dir = File(context.cacheDir, "shared_images").apply { mkdirs() }
        val file = File(dir, "annual_report_$year.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$year 年度总结")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享年度报告"))
    } catch (e: Exception) {
        Toast.makeText(context, "分享失败：${e.localizedMessage ?: "未知错误"}", Toast.LENGTH_SHORT).show()
    }
}
