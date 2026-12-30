package com.parcel.redesign

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.*
import com.parcel.redesign.data.*
import com.parcel.redesign.ui.*
import com.parcel.redesign.util.*





@Composable
fun ParcelApp(context: Context, goAddState: MutableState<Boolean> = mutableStateOf(false)) {
    // 所有偏好统一在本层持有并持久化，保证二级页修改后首页立即生效
    var elderMode by remember { mutableStateOf(Store.getBool(context, "elder", false)) }
    // 初始安装默认「按时间」；兼容旧数据：旧版本「默认排序」仍映射到「名称顺序」，不改动老用户既有设置
    var sortMode by remember {
        mutableStateOf(Store.getStr(context, "sort", "时间倒序").let { if (it == "默认排序") "名称顺序" else it })
    }
    var cabinet by remember { mutableStateOf(Store.getBool(context, "prefer_locker", false)) }
    var slot by remember { mutableStateOf(Store.getBool(context, "show_compartment", true)) }
    // 快件存放时长显示方式：三选一（滞留时长 / 到达时间 / 不显示），兼容旧 show_stay 布尔开关
    var timeDisplay by remember {
        mutableStateOf(
            Store.getStr(context, "time_display").ifBlank {
                if (Store.getBool(context, "show_stay", true)) "滞留时长" else "不显示"
            }
        )
    }
    var ecomHome by remember { mutableStateOf(Store.getBool(context, "ecom_home", true)) }
    // 电商快捷入口启用项：默认全开（Store 无记录时启用全部）；存的是逗号分隔的 key 串
    val allEcomKeys = com.parcel.redesign.util.IdentityCodeLauncher.entries.map { it.key }
    var enabledEcomKeys by remember {
        val saved = Store.getStr(context, "ecom_enabled", allEcomKeys.joinToString(","))
        mutableStateOf(saved.split(",").filter { it.isNotBlank() }.toSet())
    }
    // 电商入口显示顺序：设置页长按拖拽排序后持久化为逗号分隔 key 串；空串时按默认顺序
    var ecomOrder by remember {
        val saved = Store.getStr(context, "ecom_order", "").split(",").filter { it.isNotBlank() }
        mutableStateOf(if (saved.isEmpty()) allEcomKeys else saved)
    }
    var layout by remember { mutableStateOf(Store.getStr(context, "layout", "纵向布局")) }
    var hide by remember { mutableStateOf(Store.getStr(context, "hide_completed", "10 分钟后")) }

    // 权限请求已提升到 Activity.onCreate（setContent 之前 launch），首帧不再先渲染空首页。
    // 各页面内"开启权限"入口统一走 activity.requestSmsPermission()。

    // 结果来自 Activity：Activity 在 onCreate 即发起加载（冷启动 IO 提前），
    // 回前台按条件触发重载（热启动不再全量重读）。collectAsState 保留上一次 value，加载中不闪空列表。
    val activity = context as MainActivity
    val result by activity.resultFlow.collectAsState()
    fun refresh() { activity.loadData() }
    var ruleMessage by remember { mutableStateOf("") }
    var ruleEditType by remember { mutableStateOf("") }
    var ruleEditValue by remember { mutableStateOf("") }

    // 主页数据每次加载完成（含冷启动首次、筛选切换、权限授予、增删改、回前台）都主动同步桌面小组件。
    // 这是修复「小组件刷新不及时」的核心：widget 数据源与主页同源，直接复用已加载结果，避免重复读短信。
    LaunchedEffect(result) {
        // 跳过冷启动空占位，避免首帧对 widget 做一次无意义的空刷新
        if (result.parcels.isEmpty() && result.successful.isEmpty() && result.failed.isEmpty()) return@LaunchedEffect
        com.parcel.redesign.widget.WidgetRefresher.refreshFromResult(context, result)
    }

    // 实况同步信号：开关/显示方式/时段/筛选/数据变更等任何相关操作都会递增，
    // 触发下方 effect 无条件按「开关 + 时段 + 是否有待取」重算显示或取消
    val liveSyncTick by com.parcel.redesign.util.LiveUpdateManager.syncTick.collectAsState()

    // 数据或同步信号变化时同步 Live Update（岛）：
    // 统一走 LiveUpdateManager.syncFromData，与「每日定时」到点闹钟的后台接收器共用同一份逻辑，
    // 避免主页与后台两处岛内容/排序/时段判断分叉。
    LaunchedEffect(result, sortMode, liveSyncTick) {
        try {
            com.parcel.redesign.util.LiveUpdateManager.syncFromData(context, result.parcels, sortMode)
        } catch (_: Exception) {}
    }

    // 监听「自定义短信已添加」广播（通知监听服务/短信同步服务发出）与页面回到前台，自动刷新列表
    DisposableEffect(Unit) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
                // 后台服务发广播前已把同源结果写入进程内缓存：版本更新则直接复用，避免前台再全量读一遍短信
                val cached = com.parcel.redesign.data.Repository.lastCached()
                if (cached != null && cached.version > activity.appliedResultVersion) {
                    activity.applyCachedResult(cached)
                }
            }
        }
        val filter = android.content.IntentFilter(com.parcel.redesign.util.ACTION_CUSTOM_SMS_ADDED)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
        } catch (_: Exception) {}
        val lifecycle = context as? androidx.lifecycle.LifecycleOwner
        var firstResume = true
        val observer = object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onResume(owner: androidx.lifecycle.LifecycleOwner) {
                // 跳过 observer 刚注册时立刻回调的首次 onResume
                if (firstResume) { firstResume = false; return }
                // 回前台只通知实况重算（轻量，覆盖「去系统实时动态设置授权后返回」「每日定时跨界」等
                // 无数据变更、但岛应显示/消失的场景）。数据重载已由 Activity.onResume 按条件触发，
                // 平时点开直接用内存数据，不再全量重读短信。
                com.parcel.redesign.util.LiveUpdateManager.requestSync()
            }
        }
        lifecycle?.lifecycle?.addObserver(observer)
        onDispose {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
            lifecycle?.lifecycle?.removeObserver(observer)
        }
    }

    // 主题模式固定为跟随系统
    val isDark = isSystemInDarkTheme()

    val baseText = if (elderMode) 20.sp else 16.sp
    val subText = if (elderMode) 15.sp else 12.sp

    SaltTheme(configs = SaltConfigs.default(isDarkTheme = isDark)) {
        val colors = SaltTheme.colors
        val nav = remember { NavController() }
        // 小组件加号 / onNewIntent 触发的跳转：响应一次后清除标志
        LaunchedEffect(goAddState.value) {
            if (goAddState.value) {
                nav.go(Screen.Add)
                goAddState.value = false
            }
        }
        // 设置页滚动状态提升到本层持有：进入二级页再返回时保留原来的滚动位置
        val settingsScroll = rememberScrollState()
        // 历史统计 / 取件历史共享的选中年份：从统计页进入取件历史页时保持同一年
        var statsYear by remember { mutableIntStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)) }
        // 三个统计页面共用同一份历史条目：只遍历一次、只读一次地址映射，切页不再重复计算
        val historyEntries = com.parcel.redesign.ui.rememberHistoryEntries(context, result)

        // 系统返回键：仅在有上级页面时逐层返回；首页时交给系统默认行为（关闭弹窗/退出）
        BackHandler(enabled = nav.canGoBack) { nav.back() }

        Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
            when (nav.current.value) {
                Screen.Home -> HomeScreen(
                    nav = nav, context = context, baseText = baseText, subText = subText,
                    result = result, sortMode = sortMode, timeDisplay = timeDisplay,
                    showCompartment = slot, showCabinet = cabinet,
                    hideCompleted = hide, layoutMode = layout,
                    showQrEntry = ecomHome && enabledEcomKeys.isNotEmpty(),
                    enabledEcomKeys = enabledEcomKeys,
                    ecomOrder = ecomOrder,
                    onRefresh = { refresh() }
                )
                Screen.Settings -> SettingsScreen(
                    nav = nav, context = context,
                    sortMode = sortMode, onSortModeChange = {
                        sortMode = it; Store.saveStr(context, "sort", it)
                        // 切排序后立即让小组件跟随重排，不必等下次数据变化
                        com.parcel.redesign.widget.WidgetRefresher.refreshFromResult(context, result)
                    },
                    elderMode = elderMode, onToggleElder = {
                        elderMode = !elderMode; Store.saveBool(context, "elder", elderMode)
                    },
                    cabinet = cabinet, onCabinet = { cabinet = it; Store.saveBool(context, "prefer_locker", it); refresh() },
                    slot = slot, onSlot = { slot = it; Store.saveBool(context, "show_compartment", it) },
                    timeDisplay = timeDisplay, onTimeDisplay = {
                        timeDisplay = it; Store.saveStr(context, "time_display", it)
                    },
                    layoutMode = layout, onLayoutMode = { layout = it; Store.saveStr(context, "layout", it) },
                    hideCompleted = hide, onHideCompleted = { hide = it; Store.saveStr(context, "hide_completed", it) },
                    onRequestPermission = { activity.requestSmsPermission() },
                    baseText = baseText, subText = subText,
                    scrollState = settingsScroll
                )
                Screen.Add -> AddScreen(nav, context, existingAddresses = result.successful.map { it.address }.distinct().sorted(), onSaved = { refresh() })
                Screen.Sms -> SmsScreen(nav, result = result, onAddRule = { msg ->
                    ruleMessage = msg; ruleEditType = ""; ruleEditValue = ""; nav.go(Screen.AddRule)
                })
                Screen.Rules -> RulesScreen(nav, context, onChanged = { refresh() },
                    onEditRule = { type, value, sms ->
                        ruleEditType = type; ruleEditValue = value; ruleMessage = sms; nav.go(Screen.AddRule)
                    })
                Screen.Address -> AddressScreen(nav, context, result = result, onChanged = { refresh() })
                Screen.EcomEntry -> EcomEntryScreen(
                    nav = nav, context = context,
                    ecomHome = ecomHome, onEcomHome = { ecomHome = it; Store.saveBool(context, "ecom_home", it) },
                    enabledKeys = enabledEcomKeys,
                    ecomOrder = ecomOrder,
                    onReorder = { keys ->
                        ecomOrder = keys
                        Store.saveStr(context, "ecom_order", keys.joinToString(","))
                    },
                    onToggleKey = { key ->
                        enabledEcomKeys = if (key in enabledEcomKeys) enabledEcomKeys - key else enabledEcomKeys + key
                        Store.saveStr(context, "ecom_enabled", enabledEcomKeys.joinToString(","))
                        // 联动：关掉最后一个分开关时，总开关（首页快捷入口）也自动关闭
                        if (enabledEcomKeys.isEmpty() && ecomHome) {
                            ecomHome = false
                            Store.saveBool(context, "ecom_home", false)
                        }
                    }
                )
                Screen.Log -> LogScreen(nav, context)
                Screen.About -> AboutScreen(nav, context)
                Screen.Notification -> com.parcel.redesign.ui.NotificationScreen(nav, context)
                Screen.Backup -> com.parcel.redesign.ui.BackupScreen(nav, context, onDataChanged = { refresh() })
                Screen.HistoryStats -> com.parcel.redesign.ui.HistoryStatsScreen(
                    nav = nav, entries = historyEntries, year = statsYear,
                    onYearChange = { statsYear = it }
                )
                Screen.PickHistory -> com.parcel.redesign.ui.PickHistoryScreen(
                    nav = nav, entries = historyEntries, year = statsYear,
                    onYearChange = { statsYear = it }
                )
                Screen.AnnualReport -> com.parcel.redesign.ui.AnnualReportScreen(
                    nav = nav, context = context, entries = historyEntries, year = statsYear,
                    onYearChange = { statsYear = it }
                )
                Screen.AddRule -> com.parcel.redesign.ui.AddRuleScreen(nav, context, ruleMessage,
                    editType = ruleEditType, editValue = ruleEditValue,
                    existingAddresses = result.successful.map { it.address }.distinct().sorted(),
                    onAdded = { refresh() })
                Screen.WidgetSettings -> com.parcel.redesign.ui.WidgetSettingsScreen(nav, context)
            }
        }
    }
}
