package com.parcel.redesign.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.dialog.BasicDialog
import com.moriafly.salt.ui.dialog.DialogTitle
import com.moriafly.salt.ui.popup.PopupActionMenu
import com.moriafly.salt.ui.popup.popupMenuAnchor
import com.moriafly.salt.ui.popup.rememberPopupMenuAnchor
import com.moriafly.salt.ui.screen.ScreenCard
import com.parcel.redesign.data.*
import com.parcel.redesign.util.*
import kotlinx.coroutines.launch





@OptIn(UnstableSaltUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    nav: NavController,
    context: Context,
    baseText: androidx.compose.ui.unit.TextUnit,
    subText: androidx.compose.ui.unit.TextUnit,
    result: ProcessResult,
    sortMode: String,
    timeDisplay: String,
    showCompartment: Boolean,
    showCabinet: Boolean,
    hideCompleted: String,
    layoutMode: String,
    showQrEntry: Boolean,
    enabledEcomKeys: Set<String>,
    ecomOrder: List<String>,
    onRefresh: () -> Unit
) {
    val colors = SaltTheme.colors
    var showQr by remember { mutableStateOf(false) }
    var showFilter by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(Store.getStr(context, "filter", "全部")) }
    var qrChoice by remember { mutableStateOf("拼多多取件码") }
    var noteTarget by remember { mutableStateOf<String?>(null) }
    var noteDraft by remember { mutableStateOf("") }
    // 长按取件码的迷你弹窗：当前目标取件码 + 锚点（每次长按由对应行上报，保证定位精确）
    var codeMenuTarget by remember { mutableStateOf<SmsData?>(null) }
    var codeMenuAnchor by remember { mutableStateOf<com.moriafly.salt.ui.popup.PopupMenuAnchor?>(null) }
    var codeMenuExpanded by remember { mutableStateOf(false) }
    // 查看原短信弹窗
    var smsViewTarget by remember { mutableStateOf<String?>(null) }
    // 长按地址 → 自定义显示名称弹窗（原始地址）
    var addressMappingTarget by remember { mutableStateOf<String?>(null) }
    val filterAnchor = rememberPopupMenuAnchor()
    val qrAnchor = rememberPopupMenuAnchor()

    // 权限申请器（首页与设置页共用同一权限，这里保留一份便于首页直接触发）
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Toast.makeText(context, if (granted) "已获得短信读取权限" else "未授权，将只显示手动添加的取件信息", Toast.LENGTH_SHORT).show()
        onRefresh()
    }

    // 应用筛选 + 排序 + 隐藏已取件（全部在内存完成，切换筛选零 IO）
    val completeTimes = remember(result) { Store.getCompleteTimes(context) }
    // 备注缓存：原先列表每条都调 Store.getNotes（内部解析 2 个 JSON），N 条=2N 次解析。
    // 提到外层随 result 读一次做成 Map；备注保存后 saveNote→onRefresh→result 重载，缓存自动失效。
    val notes = remember(result) { Store.getNotes(context) }
    // 「近 N 天」在内存按时间戳过滤，口径与旧版 SQL 一致：当天 00:00 往前推 (N-1) 天。
    // 数据加载层现在始终读取全部短信，筛选切换无需重新读短信/重新解析。
    val daysCutoff = remember(filter) {
        val days = Regex("近 (\\d+) 天").find(filter)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (days > 0) {
            java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
                add(java.util.Calendar.DAY_OF_YEAR, -(days - 1))
            }.timeInMillis
        } else 0L
    }
    // 实时未取件优先：地址分组顺序由 Repository.sortParcels 按「num>0 优先 + 排序方式」决定，
    // 取/恢复取件码后地址即时重排，未取件始终在前；排序方式按名称或按时间同时作用于地址分组与组内取件码。
    // 记录「操作前正在看的地址」：点击取/恢复码时写入，待 result 重载后由 effect 决定跟随或切换。
    var focusAddressBefore by remember { mutableStateOf<String?>(null) }
    // 缓存分组结果：仅当数据/筛选/排序/隐藏设置变化时重算，避免重组（含首帧、输入框、弹窗）时反复 map/filter/sort。
    val groups = remember(result, filter, sortMode, hideCompleted, daysCutoff, completeTimes) {
        val now = System.currentTimeMillis()
        val g = result.parcels.map { p ->
            var list = p.smsDataList.toList()
            if (daysCutoff > 0L) list = list.filter { it.sms.timestamp >= daysCutoff }
            if (filter == "仅未取件") list = list.filterNot { it.isCompleted }
            list = list.filterNot { d ->
                if (!d.isCompleted) false else when (hideCompleted) {
                    "立刻" -> true
                    "10 分钟后" -> now - (completeTimes[d.id] ?: 0L) >= 10 * 60 * 1000L
                    else -> false
                }
            }
            if (sortMode == "时间倒序") list = list.sortedByDescending { it.sms.timestamp }
            p.copy(smsDataList = list.toMutableList())
        }.filter { it.smsDataList.isNotEmpty() }
        // 地址分组按排序方式排列（未取件优先 + 按名称/按时间），取/恢复码后立即重排。
        val sorted = Repository.sortParcels(g, sortMode)
        if (filter == "仅未取件") sorted.filter { it.num > 0 } else sorted
    }

    val pendingAll = result.parcels.sumOf { p -> p.smsDataList.count { !it.isCompleted } }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            // 固定头部：标题 / 副文本 / 顶部三按钮，上滑时不随列表滚动
            Column(modifier = Modifier.background(colors.background)) {
                Column(modifier = Modifier.padding(start = SaltTheme.dimens.padding, end = SaltTheme.dimens.padding, top = 16.dp)) {
                    Text("取件码", style = SaltTheme.textStyles.largeTitle, color = colors.text)
                    Text(
                        "${groups.size} 个地址 · $pendingAll 条待取件 · 筛选：$filter",
                        fontSize = subText, color = colors.subText, modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50))
                            .popupMenuAnchor(filterAnchor)
                            .clickable { filterAnchor.open { showFilter = true } },
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.material3.Icon(AppIcons.Filter, "筛选", tint = colors.text, modifier = Modifier.size(24.dp))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (showQrEntry) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50))
                                .popupMenuAnchor(qrAnchor)
                                .clickable {
                                    // 只启用一个电商 APP 时直接跳转，不再弹选择窗；多个时弹窗让用户选
                                    if (enabledEcomKeys.size == 1) {
                                        com.parcel.redesign.util.IdentityCodeLauncher.launch(context, enabledEcomKeys.first())
                                    } else {
                                        qrAnchor.open { showQr = true }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.material3.Icon(AppIcons.QrCode, "取件二维码", tint = colors.text, modifier = Modifier.size(24.dp))
                        }
                    }
                    IconButton(icon = AppIcons.Settings, desc = "设置") { nav.go(Screen.Settings) }
                }
            }

            // 可滚动列表：地址卡片区域
            // 单个地址卡片：纵向布局与横向分页共用，捕获首页的局部状态
            val addressCard: @Composable (group: com.parcel.redesign.data.ParcelData, showHeader: Boolean) -> Unit = { group, showHeader ->
                ScreenCard(modifier = Modifier.padding(horizontal = 0.dp)) {
                    if (showHeader) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val pendingCount = group.smsDataList.count { !it.isCompleted }
                        // 最左侧加号：自绘矢量，笔画粗细锁定 2dp 不随字号变化，横竖长度随文字缩放（标准 12dp / 老年 15dp）
                        val plusLen = (baseText.value / 16f * 12f).dp
                        // 点击阴影区与最右侧勾选完全一致：图形仍按 plusLen 绘制保持原大小，仅放大可点击/水波纹范围
                        val checkSize = (baseText.value / 16f * 24f).dp
                        Canvas(
                            modifier = Modifier.size(checkSize + 8.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable { nav.go(Screen.Add) }
                        ) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val half = plusLen.toPx() / 2f
                            val stroke = 2.dp.toPx()
                            drawLine(colors.highlight, Offset(cx - half, cy), Offset(cx + half, cy), strokeWidth = stroke, cap = StrokeCap.Round)
                            drawLine(colors.highlight, Offset(cx, cy - half), Offset(cx, cy + half), strokeWidth = stroke, cap = StrokeCap.Round)
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        // 长按地址：弹出「自定义显示名称」弹窗（与设置页「自定义显示地址」同一入口）
                        // 按压阴影与横向地址标签一致：medium 圆角裁剪 + 相同四周留白（水平 14dp / 垂直 10dp），
                        // padding 位于 combinedClickable 之后，使 ripple 区域完整包住文字并留出等距边缘
                        Text(
                            group.address, fontWeight = FontWeight.Bold, fontSize = baseText,
                            color = colors.text,
                            modifier = Modifier.weight(1f).clip(SaltTheme.shapes.medium).combinedClickable(
                                onClick = {},
                                onLongClick = {
                                    addressMappingTarget = group.smsDataList.firstOrNull()?.address ?: group.address
                                }
                            ).padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                        // 未取件数量：字号与地址文字一致，保持灰色 subText
                        Text("$pendingCount", fontSize = baseText, color = colors.subText)
                        Spacer(modifier = Modifier.width(12.dp))
                        // 最右侧勾选：一键全取该地址所有未取件快递；固定 24dp（老年模式同比放大）
                        Box(
                            modifier = Modifier.size(checkSize + 8.dp).clip(RoundedCornerShape(50))
                                .clickable {
                                    val pending = group.smsDataList.filter { !it.isCompleted }.map { it.sms }
                                    if (pending.isNotEmpty()) {
                                        Repository.markAllCompleted(context, pending)
                                        Toast.makeText(context, "已取 ${pending.size} 件", Toast.LENGTH_SHORT).show()
                                        onRefresh()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.material3.Icon(
                                AppIcons.Check, "一键全取",
                                tint = if (pendingCount > 0) colors.highlight else colors.subText,
                                modifier = Modifier.size(checkSize)
                            )
                        }
                    }
                    } // end if (showHeader)
                    val sorted = group.smsDataList.sortedBy { it.isCompleted }
                    sorted.forEachIndexed { idx, data ->
                        if (idx > 0) {
                            // 官方 ItemDivider 厚度：Dp.Hairline（1 物理像素，随屏幕密度自适应）
                            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding)
                                .height((1f / LocalDensity.current.density).dp).background(colors.stroke))
                        }
                        // 「位置附文本」：柜号 + 格口，移到右侧原日期位置显示
                        // 对齐原项目：优先显示柜机号开启时柜号已用作地址，此处不再重复；关闭时才标注柜号
                        val locationNotes = mutableListOf<String>()
                        if (!showCabinet && data.lockerNumber.isNotBlank()) locationNotes.add("${data.lockerNumber}号柜")
                        if (showCompartment && data.compartmentNumber.isNotBlank()) locationNotes.add("格口 ${data.compartmentNumber}")
                        val note = notes[data.sms.id].orEmpty()
                        key(data.id) {
                        val rowAnchor = rememberPopupMenuAnchor()
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .popupMenuAnchor(rowAnchor)
                                .combinedClickable(
                                    onClick = {
                                        // 横向布局：记下操作前正在看的地址，待 result 重载、地址重排后，
                                        // 由 effect 决定跟随它到新位置（仍有未取件）或切到下一个有未取件的地址（已取空）。
                                        if (layoutMode == "横向布局") focusAddressBefore = group.address
                                        Repository.toggleCompleted(context, data.sms)
                                        onRefresh()
                                    },
                                    onLongClick = {
                                        // 长按弹出迷你菜单：锚点取当前行，保证菜单出现在长按位置
                                        codeMenuTarget = data
                                        codeMenuAnchor = rowAnchor
                                        rowAnchor.open { codeMenuExpanded = true }
                                    }
                                )
                                .padding(horizontal = SaltTheme.dimens.padding, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    formatCode(data.code), fontSize = 20.sp,
                                    fontWeight = if (data.isCompleted) FontWeight.Medium else FontWeight.ExtraBold,
                                    color = if (data.isCompleted) colors.subText else colors.text,
                                    textDecoration = if (data.isCompleted) TextDecoration.LineThrough else null
                                )
                                if (note.isNotBlank()) {
                                    Text("备注：$note", fontSize = subText, color = colors.highlight,
                                        modifier = Modifier.padding(top = 3.dp))
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            // 最右侧右对齐：柜机号/格口（原日期位置，字号比下方滞留时长稍大）+ 三选一时间信息
                            Column(horizontalAlignment = Alignment.End) {
                                if (locationNotes.isNotEmpty()) {
                                    Text(locationNotes.joinToString(" · "), fontSize = (baseText.value / 16f * 13f).sp,
                                        color = colors.subText)
                                }
                                // 三选一：滞留时长 / 到达时间 / 不显示（不再同时显示两者）
                                // 右侧仅有时间信息（无柜机号/格口）时字号增至 12.sp；有柜机号/格口时保持 11.sp
                                val timeFontSize = if (locationNotes.isEmpty()) 12.sp else 11.sp
                                val timeTop = if (locationNotes.isNotEmpty()) 2.dp else 0.dp
                                when (timeDisplay) {
                                    "滞留时长" -> {
                                        // 超过 1 小时才显示，避免刚到达就提示滞留；仅滞留超过 1 天才用橘黄色，否则淡灰色
                                        val age = System.currentTimeMillis() - data.sms.timestamp
                                        if (!data.isCompleted && age >= 60 * 60 * 1000L) {
                                            val overdue = age >= 24 * 60 * 60 * 1000L
                                            Text("已滞留 ${stayDuration(data.sms.timestamp)}", fontSize = timeFontSize,
                                                color = if (overdue) colors.warning else colors.subText,
                                                modifier = Modifier.padding(top = timeTop))
                                        }
                                    }
                                    "到达时间" -> Text(dateToString(data.sms.timestamp), fontSize = timeFontSize,
                                        color = colors.subText,
                                        modifier = Modifier.padding(top = timeTop))
                                }
                            }
                        }
                        } // end key(data.id)
                    }
                }
            }

            if (layoutMode == "横向布局" && groups.isNotEmpty()) {
                // 横向布局：顶部地址栏「+ 地址标签(可滑动/点击居中) ✓」+ HorizontalPager 按地址分页
                val pagerState = rememberPagerState(pageCount = { groups.size })
                val pagerScope = rememberCoroutineScope()
                // 地址数量减少导致当前页越界时的兜底。
                LaunchedEffect(groups.size) {
                    if (pagerState.currentPage >= groups.size && groups.isNotEmpty()) {
                        pagerState.animateScrollToPage(0)
                    }
                }
                // 实时未取件优先：地址会随取/恢复码即时重排。HorizontalPager 用稳定 key（见下）
                // 按地址身份复用页面，重排不串内容、不闪。此处在 result 重载后统一处理视线：
                //  - 操作前看的地址仍有未取件（如恢复码上浮）→ 平滑跟随到它的新位置；
                //  - 已取空或被过滤（如取完下沉）→ 平滑切到第一个还有未取件的地址。
                // 以 result 为 key，确保拿到重排后的最新 groups 再执行。
                LaunchedEffect(result) {
                    val addr = focusAddressBefore
                    if (addr != null) {
                        focusAddressBefore = null
                        val newIdx = groups.indexOfFirst { it.address == addr }
                        val target = if (newIdx in groups.indices && groups[newIdx].num > 0)
                            newIdx // 仍有未取件：跟随它到新位置
                        else
                            groups.indexOfFirst { it.num > 0 } // 已取空/被过滤：下一个有未取件的
                        if (target in groups.indices && target != pagerState.currentPage) {
                            pagerState.animateScrollToPage(target)
                        }
                    }
                }
                Column(modifier = Modifier.fillMaxSize().weight(1f)) {
                    // 顶部横向地址栏：最左加号 + 中间地址标签 + 最右勾选
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = SaltTheme.dimens.padding, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val plusLen = (baseText.value / 16f * 12f).dp
                        val checkSize = (baseText.value / 16f * 24f).dp
                        // 最左加号：添加取件信息
                        Canvas(
                            modifier = Modifier.size(checkSize + 8.dp).clip(RoundedCornerShape(50))
                                .clickable { nav.go(Screen.Add) }
                        ) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val half = plusLen.toPx() / 2f
                            val stroke = 2.dp.toPx()
                            drawLine(colors.highlight, Offset(cx - half, cy), Offset(cx + half, cy), strokeWidth = stroke, cap = StrokeCap.Round)
                            drawLine(colors.highlight, Offset(cx, cy - half), Offset(cx, cy + half), strokeWidth = stroke, cap = StrokeCap.Round)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        // 中间地址标签：横向可滑动，点击切页并自动居中；仅选中项显示「·未取件数」
                        val tabListState = rememberLazyListState()
                        val tabWidths = remember { mutableStateMapOf<Int, Int>() }
                        var stripWidth by remember { mutableIntStateOf(0) }
                        // 手势滑动/点击标签/地址重排这三条切页路径都会改 currentPage，
                        // 统一在此把当前地址标签滚到地址栏正中，避免当前地址被滑出可视范围。
                        // stripWidth=0 表示首次测量未完成，跳过以免算出错误偏移。
                        LaunchedEffect(pagerState.currentPage, stripWidth) {
                            val i = pagerState.currentPage
                            if (stripWidth <= 0) return@LaunchedEffect
                            val itemW = tabWidths[i] ?: 0
                            val offset = -((stripWidth - itemW) / 2f).toInt()
                            tabListState.animateScrollToItem(i, offset)
                        }
                        LazyRow(
                            state = tabListState,
                            modifier = Modifier.weight(1f).onSizeChanged { stripWidth = it.width },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            itemsIndexed(groups) { i, g ->
                                val selected = pagerState.currentPage == i
                                val pending = g.smsDataList.count { !it.isCompleted }
                                Text(
                                    text = if (selected && pending > 0) "${g.address}·$pending" else g.address,
                                    fontSize = baseText,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) colors.highlight else colors.subText,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .onSizeChanged { tabWidths[i] = it.width }
                                        .clip(SaltTheme.shapes.medium)
                                        .combinedClickable(
                                            onClick = {
                                                // 只负责切页；标签居中由上方 currentPage 联动 effect 统一处理
                                                pagerScope.launch { pagerState.animateScrollToPage(i) }
                                            },
                                            onLongClick = {
                                                addressMappingTarget = g.smsDataList.firstOrNull()?.address ?: g.address
                                            }
                                        )
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        // 最右勾选：一键全取当前页地址的所有未取件；取空后由蓝变灰，与纵向地址栏一致
                        val curPendingCount = groups.getOrNull(pagerState.currentPage)
                            ?.smsDataList?.count { !it.isCompleted } ?: 0
                        Box(
                            modifier = Modifier.size(checkSize + 8.dp).clip(RoundedCornerShape(50))
                                .clickable {
                                    val cur = groups.getOrNull(pagerState.currentPage)
                                    val pending = cur?.smsDataList?.filter { !it.isCompleted }?.map { it.sms } ?: emptyList()
                                    if (pending.isNotEmpty()) {
                                        focusAddressBefore = cur?.address
                                        Repository.markAllCompleted(context, pending)
                                        Toast.makeText(context, "已取 ${pending.size} 件", Toast.LENGTH_SHORT).show()
                                        onRefresh()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.material3.Icon(
                                AppIcons.Check, "一键全取",
                                tint = if (curPendingCount > 0) colors.highlight else colors.subText,
                                modifier = Modifier.size(checkSize)
                            )
                        }
                    }
                    HorizontalPager(
                        state = pagerState,
                        // 稳定 key：按地址身份复用页面，地址重排时不会按索引复用导致内容错乱/闪一下。
                        key = { groups[it].address },
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    ) { page ->
                        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            // 横向布局：地址栏已上移到顶部，卡片内不再重复显示
                            addressCard(groups[page], false)
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }
                }
            } else {
                // 纵向布局：所有地址卡片依次上下排列（默认）
                Column(modifier = Modifier.fillMaxSize().weight(1f).verticalScroll(rememberScrollState())) {
                    if (groups.isEmpty()) {
                        ItemOuterTip(text = "暂无取件码，授权短信权限或点右上角添加。")
                        ScreenCard {
                            Item(onClick = { permissionLauncher.launch(Manifest.permission.READ_SMS) },
                                text = "开启短信读取权限", sub = "点此授权后自动解析收件箱取件短信")
                            Item(onClick = { nav.go(Screen.Add) }, text = "添加取件码", sub = "粘贴短信自动识别")
                        }
                    }
                    groups.forEach { addressCard(it, true) }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }

        PopupActionMenu(
            expanded = showFilter,
            onDismissRequest = { showFilter = false },
            anchor = filterAnchor
        ) {
            filterOptions.forEach { opt ->
                radioItem(
                    text = { Text(opt, color = SaltTheme.colors.text) },
                    selected = filter == opt,
                    onClick = {
                        filter = opt
                        Store.saveStr(context, "filter", opt)
                        // 筛选已改为内存过滤，无需重新读短信；改 filter 会直接重组列表
                        showFilter = false
                    }
                )
            }
        }

        if (showQrEntry) {
            PopupActionMenu(
                expanded = showQr,
                onDismissRequest = { showQr = false },
                anchor = qrAnchor
            ) {
                val qrTargets = com.parcel.redesign.util.IdentityCodeLauncher.orderedEntries(ecomOrder)
                    .filter { it.key in enabledEcomKeys }
                qrTargets.forEach { entry ->
                    radioItem(
                        text = { Text(entry.label, color = SaltTheme.colors.text) },
                        selected = qrChoice == entry.label,
                        onClick = {
                            qrChoice = entry.label
                            showQr = false
                            com.parcel.redesign.util.IdentityCodeLauncher.launch(context, entry.key)
                        }
                    )
                }
            }
        }

        // 长按取件码的迷你弹窗（SaltUI PopupActionMenu，锚定在长按行）
        PopupActionMenu(
            expanded = codeMenuExpanded,
            onDismissRequest = { codeMenuExpanded = false },
            anchor = codeMenuAnchor
        ) {
            val target = codeMenuTarget
            if (target != null) {
                item(text = { Text("快件备注", color = SaltTheme.colors.text) }, onClick = {
                    codeMenuExpanded = false
                    noteTarget = target.sms.id
                    noteDraft = notes[target.sms.id].orEmpty()
                })
                item(text = { Text("分享该取件码", color = SaltTheme.colors.text) }, onClick = {
                    codeMenuExpanded = false
                    sharePlainText(context, buildShareText(context, listOf(target)))
                })
                item(text = { Text("分享所有未取件", color = SaltTheme.colors.text) }, onClick = {
                    codeMenuExpanded = false
                    val pending = result.parcels.flatMap { it.smsDataList }.filter { !it.isCompleted }
                    val text = buildShareText(context, pending)
                    if (text.isBlank()) Toast.makeText(context, "暂无未取件可分享", Toast.LENGTH_SHORT).show()
                    else sharePlainText(context, text)
                })
                item(text = { Text("查看原短信", color = SaltTheme.colors.text) }, onClick = {
                    codeMenuExpanded = false
                    smsViewTarget = target.sms.body
                })
            }
        }

        if (noteTarget != null) {
            com.parcel.redesign.ui.NoteDialog(
                initial = noteDraft,
                preview = "长按取件码添加备注，最多 9 字",
                onDismiss = { noteTarget = null },
                onSave = { text ->
                    Store.saveNote(context, noteTarget!!, text)
                    noteTarget = null
                    onRefresh()
                }
            )
        }

        // 查看原短信（只读弹窗，SaltUI 风格）
        if (smsViewTarget != null) {
            val body = smsViewTarget!!
            BasicDialog(onDismissRequest = { smsViewTarget = null }) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    DialogTitle("原短信")
                    Spacer(modifier = Modifier.height(12.dp))
                    Box(
                        modifier = Modifier.fillMaxWidth()
                            .clip(SaltTheme.shapes.medium)
                            .background(SaltTheme.colors.subBackground)
                            .border(Dp.Hairline, SaltTheme.colors.stroke, SaltTheme.shapes.medium)
                            .padding(12.dp)
                    ) {
                        Text(body, fontSize = 13.sp, color = SaltTheme.colors.text)
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        com.moriafly.salt.ui.Button(
                            onClick = { smsViewTarget = null },
                            appearance = com.moriafly.salt.ui.ButtonAppearance.Filled,
                            text = "关闭",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // 长按地址：自定义显示名称弹窗（与设置页「自定义显示地址」同一入口）
        if (addressMappingTarget != null) {
            key(addressMappingTarget) {
                AddressRenameDialog(
                    context = context,
                    target = addressMappingTarget!!,
                    onDismiss = { addressMappingTarget = null },
                    onSaved = onRefresh
                )
            }
        }
    }
}
private fun buildShareText(context: Context, items: List<SmsData>): String {
    // 按「地址 + 柜号/格口」分组，输出格式为「地址：取件码（3号柜D01格口）」
    data class Group(val addr: String, val location: String)
    val groups = LinkedHashMap<Group, MutableList<String>>()
    items.forEach { d ->
        val addr = Store.displayAddress(context, d.address)
        val cabinet = if (d.lockerNumber.isNotBlank()) "${d.lockerNumber}号柜" else ""
        val slot = if (d.compartmentNumber.isNotBlank()) "${d.compartmentNumber}格口" else ""
        // 地址已含柜号时不重复拼接（如柜机号优先模式下自定义标签本身带「N号柜」）
        val location = buildString {
            if (cabinet.isNotEmpty() && !addr.contains(cabinet)) append(cabinet)
            if (slot.isNotEmpty()) append(slot)
        }
        val codes = d.code.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        groups.getOrPut(Group(addr, location)) { mutableListOf() }.addAll(codes)
    }
    return groups.entries.joinToString("\n") { (group, codes) ->
        val codeText = codes.joinToString("、")
        if (group.location.isNotEmpty()) "${group.addr}：$codeText（${group.location}）"
        else "${group.addr}：$codeText"
    }
}

/** 纯文本系统分享（不保存、仅调用系统分享面板）。 */
private fun sharePlainText(context: Context, text: String) {
    if (text.isBlank()) return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "分享取件码"))
    } catch (e: Exception) {
        Toast.makeText(context, "分享失败：${e.localizedMessage ?: "未知错误"}", Toast.LENGTH_SHORT).show()
    }
}
