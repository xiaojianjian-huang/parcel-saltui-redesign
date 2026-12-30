package com.parcel.redesign.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.core.content.ContextCompat
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.icons.Back
import com.moriafly.salt.ui.icons.SaltIcons
import com.moriafly.salt.ui.popup.PopupMenuItem
import com.moriafly.salt.ui.screen.ScreenCard
import com.parcel.redesign.data.*
import com.parcel.redesign.util.*





@OptIn(UnstableSaltUiApi::class)
@Composable
fun SettingsScreen(
    nav: NavController,
    context: Context,
    sortMode: String,
    onSortModeChange: (String) -> Unit,
    elderMode: Boolean,
    onToggleElder: () -> Unit,
    cabinet: Boolean,
    onCabinet: (Boolean) -> Unit,
    slot: Boolean,
    onSlot: (Boolean) -> Unit,
    timeDisplay: String,
    onTimeDisplay: (String) -> Unit,
    layoutMode: String,
    onLayoutMode: (String) -> Unit,
    hideCompleted: String,
    onHideCompleted: (String) -> Unit,
    onRequestPermission: () -> Unit,
    baseText: androidx.compose.ui.unit.TextUnit,
    subText: androidx.compose.ui.unit.TextUnit,
    scrollState: androidx.compose.foundation.ScrollState
) {
    val colors = SaltTheme.colors
    val hasPermission = checkSmsPermission(context)

    // 实况动态设置状态（直接持久化到 Store）
    var liveEnabled by remember {
        mutableStateOf(com.parcel.redesign.util.LiveUpdateManager.isEnabled(context))
    }
    var liveMode by remember {
        mutableStateOf(com.parcel.redesign.util.LiveUpdateManager.getMode(context))
    }
    var livePeriod by remember {
        mutableStateOf(com.parcel.redesign.util.LiveUpdateManager.getPeriod(context))
    }
    // 自定义时段选择弹窗开关
    var showTimePicker by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            // 顶部 56dp 让出标题栏空间
            Spacer(modifier = Modifier.height(56.dp))

            // 可滚动内容
            Column(modifier = Modifier.fillMaxSize().weight(1f).verticalScroll(scrollState)) {
            ItemOuterTitle(text = "显示与布局")
            ScreenCard {
                Item(onClick = { nav.go(Screen.EcomEntry) }, text = "电商物流取码", sub = "首页快捷入口与电商APP跳转")
                ItemDropdown(text = "地址显示方式", value = layoutMode, sub = "取件码列表的排列方向") {
                    listOf("纵向布局", "横向布局").forEach { opt ->
                        PopupMenuItem(onClick = { onLayoutMode(opt); state.dismiss() }, selected = layoutMode == opt, text = opt)
                    }
                }
                Item(onClick = { nav.go(Screen.Address) }, text = "自定义显示地址", sub = "重命名地址，合并相同地址的取件码")
                ItemSwitcher(state = cabinet, onChange = onCabinet, text = "柜机号优先", sub = "优先把「N号柜」识别为取件地址")
                ItemSwitcher(state = slot, onChange = onSlot, text = "格口显示", sub = "在取件码右侧显示存放格口编号")
                ItemDropdown(text = "排序方式", value = when (sortMode) { "时间倒序" -> "按时间"; else -> "按名称" }, sub = "首页取件码与地址的排列顺序") {
                    // 显示文案改为「按名称/按时间」，存储值仍为「名称顺序/时间倒序」，保证排序逻辑与老数据兼容
                    listOf("按名称" to "名称顺序", "按时间" to "时间倒序").forEach { (label, stored) ->
                        PopupMenuItem(onClick = { onSortModeChange(stored); state.dismiss() }, selected = sortMode == stored, text = label)
                    }
                }
                ItemDropdown(text = "自动隐藏已取件", value = hideCompleted, sub = "已取件后多久从列表移除") {
                    listOf("从不", "立刻", "10 分钟后").forEach { opt ->
                        PopupMenuItem(onClick = { onHideCompleted(opt); state.dismiss() }, selected = hideCompleted == opt, text = opt)
                    }
                }
                ItemDropdown(text = "快件存放时长", value = timeDisplay,
                    sub = "选择右侧显示滞留时长、到达时间，或不显示") {
                    listOf("滞留时长", "到达时间", "不显示").forEach { opt ->
                        PopupMenuItem(onClick = { onTimeDisplay(opt); state.dismiss() }, selected = timeDisplay == opt, text = opt)
                    }
                }
                Item(onClick = { nav.go(Screen.WidgetSettings) }, text = "小组件设置", sub = "样式预设与一键添加到桌面")
                ItemSwitcher(state = elderMode, onChange = { onToggleElder() }, text = "长辈模式", sub = "字体更大、动画更简单")
            }

            ItemOuterTitle(text = "来源与规则")
            ScreenCard {
                Item(
                    onClick = onRequestPermission,
                    text = if (hasPermission) "短信读取权限" else "开启短信读取权限",
                    sub = if (hasPermission) "已授权，自动解析收件箱取件短信" else "授权后自动解析取件短信"
                )
                Item(onClick = { nav.go(Screen.Add) }, text = "添加取件码", sub = "粘贴短信自动识别")
                Item(onClick = { nav.go(Screen.Sms) }, text = "识别记录", sub = "查看解析成功与失败的短信")
                Item(onClick = { nav.go(Screen.Rules) }, text = "解析规则", sub = "添加规则、管理忽略关键词")
                Item(onClick = { nav.go(Screen.Notification) }, text = "通知取件码", sub = "从购物、社交 App 通知中提取")
            }

            ItemOuterTitle(text = "实况动态")
            ScreenCard {
                ItemSwitcher(
                    state = liveEnabled,
                    onChange = { v ->
                        liveEnabled = v
                        com.parcel.redesign.util.LiveUpdateManager.saveEnabled(context, v)
                        // 通知实况同步：关闭时 effect 会重算并 cancel；打开时 effect 会按当前时段/待取件显示
                        com.parcel.redesign.util.LiveUpdateManager.requestSync()
                        if (!v) {
                            com.parcel.redesign.util.LiveUpdateManager.cancel(context)
                        } else {
                            // Android 13+ 需通知权限；Android 16+ 需允许「实时动态/推广通知」
                            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                                androidx.core.content.ContextCompat.checkSelfPermission(
                                    context, android.Manifest.permission.POST_NOTIFICATIONS
                                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                            ) {
                                androidx.core.app.ActivityCompat.requestPermissions(
                                    context as android.app.Activity,
                                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                                    2001
                                )
                            }
                            if (!com.parcel.redesign.util.LiveUpdateManager.canPostPromoted(context)) {
                                try {
                                    val intent = android.content.Intent(
                                        android.provider.Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS
                                    ).apply {
                                        putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    Toast.makeText(context, "请在系统设置中允许本应用的实时动态通知", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    text = "岛上显示取件码",
                    sub = "以实时动态在状态栏岛/胶囊显示取件码"
                )
                ItemDropdown(text = "显示方式", value = liveMode, sub = "选择岛上取件码的显示方式") {
                    com.parcel.redesign.util.LiveUpdateManager.MODE_OPTIONS.forEach { opt ->
                        PopupMenuItem(
                            onClick = {
                                liveMode = opt
                                com.parcel.redesign.util.LiveUpdateManager.saveMode(context, opt)
                                com.parcel.redesign.util.LiveUpdateManager.scheduleCancel(context)
                                // 切换「有件常驻/每日定时」后立即按新方式重算：定时时段外应下岛
                                com.parcel.redesign.util.LiveUpdateManager.requestSync()
                                state.dismiss()
                            },
                            selected = liveMode == opt,
                            text = opt
                        )
                    }
                }
                if (liveMode == com.parcel.redesign.util.LiveUpdateManager.MODE_DAILY) {
                    // 直接以跳转箭头进入滑条页；value 显示当前时段
                    val liveValueLabel = if (com.parcel.redesign.util.LiveUpdateManager.isCustomPeriod(livePeriod))
                        "自定义 $livePeriod" else livePeriod
                    Item(
                        onClick = { showTimePicker = true },
                        text = "显示时段",
                        sub = "自定义上岛时段",
                        tag = liveValueLabel
                    )
                }
            }

            ItemOuterTitle(text = "数据与统计")
            ScreenCard {
                Item(onClick = { nav.go(Screen.Backup) }, text = "数据备份与恢复", sub = "本地备份与 WebDAV 云端备份")
                Item(onClick = { nav.go(Screen.HistoryStats) }, text = "历史统计", sub = "月/年取件码统计、热力图与取件历史")
            }

            ItemOuterTitle(text = "关于")
            ScreenCard {
                Item(onClick = { nav.go(Screen.Log) }, text = "运行日志", sub = "查看解析与运行记录")
                Item(onClick = { nav.go(Screen.About) }, text = "项目简介", sub = "自动解析聚合取件码，桌面小组件与实时通知")
                Item(onClick = { openUrl(context, "https://github.com/xiaojianjian-huang/parcel-saltui-redesign") }, text = "开源地址", sub = "github.com/xiaojianjian-huang/parcel-saltui-redesign")
            }
            Spacer(modifier = Modifier.height(24.dp))
            }

            // 自定义显示时段选择弹窗（SaltUI 官方 Sheet，常驻组合以播完退出动画）
            // 直接传当前保存的时段（含预设时段），保证每次打开滑条都回显当前选择；仅「全天」无边界时由选择器回退默认
            com.parcel.redesign.ui.TimeRangePicker(
                visible = showTimePicker,
                initialPeriod = livePeriod,
                onDismiss = { showTimePicker = false },
                onConfirm = { period ->
                    livePeriod = period
                    com.parcel.redesign.util.LiveUpdateManager.savePeriod(context, period)
                    com.parcel.redesign.util.LiveUpdateManager.scheduleCancel(context)
                    // 时段变更后立即按新时段判断在岛内/岛外
                    com.parcel.redesign.util.LiveUpdateManager.requestSync()
                    showTimePicker = false
                }
            )

        }
        // 居中标题栏：叠加在内容之上，"设置"标题 + 左侧返回
        Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
            Box(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Box(
                    modifier = Modifier.padding(start = 8.dp).size(40.dp).clip(RoundedCornerShape(50))
                        .clickable { nav.back() }
                        .align(Alignment.CenterStart),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.Icon(SaltIcons.Back, "返回", modifier = Modifier.size(25.dp), tint = colors.text)
                }
                Text(
                    "设置",
                    modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 56.dp),
                    fontSize = TypeScale.titleBar,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.text,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(UnstableSaltUiApi::class)
@Composable
fun EcomEntryScreen(
    nav: NavController,
    context: Context,
    ecomHome: Boolean,
    onEcomHome: (Boolean) -> Unit,
    enabledKeys: Set<String>,
    ecomOrder: List<String>,
    onReorder: (List<String>) -> Unit,
    onToggleKey: (String) -> Unit
) {
    // 本地顺序草稿：拖动中实时交换，松手才调用 onReorder 持久化（避免每帧写 SP）
    var order by remember { mutableStateOf(ecomOrder) }
    // 外部顺序变化（如恢复/同步）时对齐本地草稿
    LaunchedEffect(ecomOrder) { if (ecomOrder != order) order = ecomOrder }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    // 被拖项相对其当前布局槽位的实时跟手位移（px），始终贴合手指
    var dragOffsetY by remember { mutableStateOf(0f) }
    // 记录每行高度，用于把纵向拖动距离换算成跨越的行数
    val rowHeights = remember { mutableMapOf<String, Float>() }
    val entries = com.parcel.redesign.util.IdentityCodeLauncher.orderedEntries(order)

    SubPage("电商物流取码", nav) {
        ItemOuterTitle(text = "总开关")
        ScreenCard {
            ItemSwitcher(
                state = ecomHome, onChange = onEcomHome,
                text = "首页快捷入口", sub = "在首页顶部显示电商物流快捷入口"
            )
        }
        ItemOuterTitle(text = "电商APP跳转")
        ScreenCard {
            entries.forEach { entry ->
                val itemKey = entry.key
                // key 稳住节点身份，交换顺序时拖拽手势不中断（否则只能拖一格就断）
                key(itemKey) {
                    val isDragging = draggingKey == itemKey
                    // pointerInput 只在 key 变化时重启，用 rememberUpdatedState 始终读到最新顺序
                    val latestOrder = rememberUpdatedState(order)
                    ItemSwitcher(
                        state = itemKey in enabledKeys,
                        onChange = { onToggleKey(itemKey) },
                        // 联动：总开关（首页快捷入口）关闭时，分开关禁用不可操作
                        enabled = ecomHome,
                        text = entry.label, sub = entry.sub,
                        modifier = Modifier
                            .onGloballyPositioned { rowHeights[itemKey] = it.size.height.toFloat() }
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer(
                                scaleX = if (isDragging) 1.04f else 1f,
                                scaleY = if (isDragging) 1.04f else 1f
                            )
                            .offset { IntOffset(0, if (isDragging) dragOffsetY.roundToInt() else 0) }
                            .pointerInput(itemKey) {
                                var totalDragY = 0f
                                var startIdx = 0
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingKey = itemKey
                                        dragOffsetY = 0f
                                        totalDragY = 0f
                                        startIdx = latestOrder.value.indexOf(itemKey)
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val step = rowHeights[itemKey] ?: return@detectDragGesturesAfterLongPress
                                        val lastIdx = latestOrder.value.lastIndex
                                        // 绝对手指位移，两端留 0.3 行阻尼，回拖立即响应、无死区
                                        totalDragY = (totalDragY + dragAmount.y).coerceIn(
                                            -startIdx * step - step * 0.3f,
                                            (lastIdx - startIdx) * step + step * 0.3f
                                        )
                                        val targetIdx = (startIdx + (totalDragY / step).roundToInt()).coerceIn(0, lastIdx)
                                        val curIdx = latestOrder.value.indexOf(itemKey)
                                        if (targetIdx != curIdx) {
                                            order = latestOrder.value.toMutableList().also { list ->
                                                list.removeAt(curIdx)
                                                list.add(targetIdx, itemKey)
                                            }
                                        }
                                        // 被拖项视觉位置 = 当前槽位 + 相对位移，始终贴合手指
                                        dragOffsetY = totalDragY - (targetIdx - startIdx) * step
                                    },
                                    onDragEnd = {
                                        draggingKey = null
                                        dragOffsetY = 0f
                                        onReorder(order)
                                    },
                                    onDragCancel = {
                                        draggingKey = null
                                        dragOffsetY = 0f
                                        onReorder(order)
                                    }
                                )
                            }
                    )
                }
            }
        }
        ItemOuterTip(text = "长按任一项上下拖动可调整顺序，点击开关可启用/禁用")
    }
}
