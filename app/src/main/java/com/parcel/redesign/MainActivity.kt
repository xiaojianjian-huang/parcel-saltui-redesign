package com.parcel.redesign

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.parcel.redesign.data.*
import com.parcel.redesign.util.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.layout.WindowInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.lifecycle.lifecycleScope
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.dialog.BasicDialog
import com.moriafly.salt.ui.dialog.DialogTitle
import com.moriafly.salt.ui.dialog.YesNoDialog
import com.moriafly.salt.ui.popup.PopupActionMenu
import com.moriafly.salt.ui.popup.PopupMenuItem
import com.moriafly.salt.ui.popup.popupMenuAnchor
import com.moriafly.salt.ui.popup.rememberPopupMenuAnchor
import com.moriafly.salt.ui.screen.ScreenCard
import com.moriafly.salt.ui.icons.SaltIcons
import com.moriafly.salt.ui.icons.Back
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import com.parcel.redesign.ui.AddressEditField

class MainActivity : ComponentActivity() {
    // 用可变状态承载跳转意图，onNewIntent（singleTop 复用实例）时也能响应
    private val goAddState = mutableStateOf(false)

    // 权限申请器提升到 Activity：在 setContent 之前 launch，权限框直接盖在启动遮罩上，
    // 用户不会先看到一帧空首页（对齐原版 init() 的时序，解决"先看到申请权限界面"的卡顿体感）。
    // 授权/拒绝后都重载一次数据（拒绝时仍显示手动添加项）。
    private val smsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        Toast.makeText(
            this,
            if (granted) "已获得短信读取权限" else "未授权，将只显示手动添加的取件信息",
            Toast.LENGTH_SHORT
        ).show()
        loadData()
    }

    /** 供 Compose 页面（设置页入口等）主动触发权限请求 */
    fun requestSmsPermission() { smsPermissionLauncher.launch(Manifest.permission.READ_SMS) }

    // —— 数据加载状态提升到 Activity ——
    // 冷启动：IO 读取在 onCreate 即发起，与首帧 Compose 组合并行，不再等组合到 produceState 才起步；
    // 热启动：结果常驻内存，回前台只在数据确实可能变化时重载，避免每次点开都全量读短信。
    private val _result = MutableStateFlow(ProcessResult(emptyList(), emptyList(), emptyList()))
    val resultFlow: StateFlow<ProcessResult> = _result.asStateFlow()
    private var completedIdsSnapshot: Set<String> = emptySet()
    private var hasSmsPermSnapshot = false
    private var loadJob: kotlinx.coroutines.Job? = null
    /** 已写入 _result 的全量结果版本号，用于判断后台缓存是否更新 */
    var appliedResultVersion: Long = 0L
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        goAddState.value = intent.getBooleanExtra("go_add", false)
        intent.removeExtra("go_add")
        // 冷启动关键：先发起 IO，再 setContent，让读短信+解析与首帧组合并行。
        hasSmsPermSnapshot = checkSmsPermission(this)
        completedIdsSnapshot = Store.getSet(this, "completedIds").toSet()
        loadData()
        // 关键：在 setContent 之前请求权限，权限对话框盖在启动遮罩上，
        // 对齐原版 init() 的时序，避免先渲染一帧空首页（"初始化申请权限界面"体感）。
        if (!hasSmsPermSnapshot) requestSmsPermission()
        setContent { ParcelApp(context = this, goAddState = goAddState) }
    }

    /** 后台加载一次全量数据；重复调用会取消上一次，避免并发竞态。结果写回 StateFlow，compose 层订阅。 */
    fun loadData() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch(Dispatchers.IO) {
            val loaded = Repository.loadProcessResultWithVersion(applicationContext)
            withContext(Dispatchers.Main) {
                _result.value = loaded.result
                appliedResultVersion = loaded.version
                completedIdsSnapshot = Store.getSet(applicationContext, "completedIds").toSet()
                hasSmsPermSnapshot = checkSmsPermission(applicationContext)
            }
        }
    }

    /** 直接复用后台已加载的同源结果，避免前台再全量读一遍短信 */
    fun applyCachedResult(cached: com.parcel.redesign.data.Repository.CachedResult) {
        loadJob?.cancel()
        _result.value = cached.result
        appliedResultVersion = cached.version
        completedIdsSnapshot = Store.getSet(applicationContext, "completedIds").toSet()
        hasSmsPermSnapshot = checkSmsPermission(applicationContext)
    }

    override fun onResume() {
        super.onResume()
        // 条件触发：仅当「短信权限」或「已取件 id（小部件勾选）」变化时才重载，
        // 对齐原版策略——平时点开直接用内存里的数据，秒开。
        val permNow = checkSmsPermission(this)
        val idsNow = Store.getSet(this, "completedIds").toSet()
        if (permNow != hasSmsPermSnapshot || idsNow != completedIdsSnapshot) {
            hasSmsPermSnapshot = permNow
            completedIdsSnapshot = idsNow
            loadData()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("go_add", false)) {
            goAddState.value = true
            intent.removeExtra("go_add")
        }
    }

    // 声明 configChanges="uiMode" 后切深浅色不重建 Activity（导航栈不丢），
    // 但需手动重新同步边到边与状态栏图标配色；ParcelApplication 的广播会并行刷新小组件配色。
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge()
    }
}

/* ---------------- 主题：始终跟随系统 ---------------- */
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
            }
        }
    }
}

/* ---------------- 导航（带回退栈，支持系统返回逐层返回） ---------------- */
enum class Screen { Home, Settings, Add, Sms, Rules, Address, Log, About, Notification, AddRule, EcomEntry, Backup, HistoryStats, PickHistory, AnnualReport }

class NavController(initial: Screen = Screen.Home) {
    var current = mutableStateOf<Screen>(initial)
    private val stack = mutableStateListOf<Screen>()

    fun go(s: Screen) {
        if (current.value == s) return
        stack.add(current.value)
        current.value = s
    }

    /** 返回上一层，返回 false 表示已在首页 */
    fun back(): Boolean {
        return if (stack.isNotEmpty()) {
            current.value = stack.removeAt(stack.size - 1)
            true
        } else false
    }

    /** 供 BackHandler 判断是否需要接管系统返回键 */
    val canGoBack: Boolean get() = stack.isNotEmpty()
}

/* ---------------- 权限工具 ---------------- */
private fun checkSmsPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

val filterOptions = listOf("全部") + (1..7).map { "近 $it 天" } + listOf("仅未取件")

/* ---------------- 通用外部跳转 ---------------- */
private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        Toast.makeText(context, "无法打开浏览器", Toast.LENGTH_SHORT).show()
    }
}

/* ---------------- 首页 ---------------- */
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
                        Text(
                            group.address, fontWeight = FontWeight.Bold, fontSize = baseText,
                            color = colors.text,
                            modifier = Modifier.weight(1f).combinedClickable(
                                onClick = {},
                                onLongClick = {
                                    addressMappingTarget = group.smsDataList.firstOrNull()?.address ?: group.address
                                }
                            )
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
                                        // 超过 1 小时才显示，避免刚到达就提示滞留；仅滞留超过 2 天才用橘黄色，否则淡灰色
                                        val age = System.currentTimeMillis() - data.sms.timestamp
                                        if (!data.isCompleted && age >= 60 * 60 * 1000L) {
                                            val overdue = age >= 2L * 24 * 60 * 60 * 1000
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
                val qrTargets = com.parcel.redesign.util.IdentityCodeLauncher.entries.filter { it.key in enabledEcomKeys }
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

/** 生成取件码分享文本：按地址分组，每行「地址(含柜号格口)：码1、码2」，多地址分行。 */
private fun buildShareText(context: Context, items: List<SmsData>): String {
    val groups = LinkedHashMap<String, MutableList<String>>()
    items.forEach { d ->
        val addr = Store.displayAddress(context, d.address)
        val cabinet = if (d.lockerNumber.isNotBlank()) "${d.lockerNumber}号柜" else ""
        val slot = if (d.compartmentNumber.isNotBlank()) "${d.compartmentNumber}格口" else ""
        // 地址已含柜号时不重复拼接（如柜机号优先模式下自定义标签本身带「N号柜」）
        val prefix = buildString {
            append(addr)
            if (cabinet.isNotEmpty() && !addr.contains(cabinet)) append(cabinet)
            if (slot.isNotEmpty()) append(slot)
        }
        val codes = d.code.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        groups.getOrPut(prefix) { mutableListOf() }.addAll(codes)
    }
    return groups.entries.joinToString("\n") { (prefix, codes) ->
        "$prefix：${codes.joinToString("、")}"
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

/** 为地址设置自定义显示名称的弹窗（首页长按地址与「自定义显示地址」页共用）。 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AddressRenameDialog(
    context: Context,
    target: String,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    var tagInput by remember {
        mutableStateOf(Store.displayAddress(context, target).let { if (it == target) "" else it })
    }
    ImeAwareInputDialog(
        onDismiss = onDismiss,
        onConfirm = {
            val t = tagInput.trim()
            if (t.isBlank()) Store.removeAddressMapping(context, target)
            else Store.saveAddressMapping(context, target, t)
            onDismiss()
            onSaved()
        },
        onChange = { tagInput = it },
        title = "为「$target」设置显示名称",
        text = tagInput,
        hint = "留空则恢复原地址",
        cancelText = "取消",
        confirmText = "保存"
    )
}

/* ---------------- 设置页（分组） ---------------- */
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
                ItemSwitcher(state = cabinet, onChange = onCabinet, text = "柜机号优先", sub = "优先把「N号柜」识别为取件地址")
                ItemSwitcher(state = slot, onChange = onSlot, text = "格口显示", sub = "在取件码右侧显示存放格口编号")
                ItemDropdown(text = "地址显示方式", value = layoutMode, sub = "取件码列表的排列方向") {
                    listOf("纵向布局", "横向布局").forEach { opt ->
                        PopupMenuItem(onClick = { onLayoutMode(opt); state.dismiss() }, selected = layoutMode == opt, text = opt)
                    }
                }
                Item(onClick = { nav.go(Screen.Address) }, text = "自定义显示地址", sub = "重命名地址，合并相同地址的取件码")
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
            com.parcel.redesign.ui.TimeRangePicker(
                visible = showTimePicker,
                initialPeriod = if (com.parcel.redesign.util.LiveUpdateManager.isCustomPeriod(livePeriod))
                    livePeriod else "08:30-18:00",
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

/* ---------------- 通用页面骨架 ---------------- */
/** 页面滚动状态：输入框聚焦时借它额外上滚，让输入框停在键盘上方一段距离（而非贴着键盘）。 */
val LocalPageScrollState = compositionLocalOf<ScrollState?> { null }

/**
 * 当前聚焦输入框需要为下方内容额外让出的底部距离（px），如规则页「添加关键词」按钮区。
 * 输入框聚焦时写入，页面的 LocalBringIntoViewSpec 读取，使「焦点自动滚动」与「手动补偿」
 * 用同一个目标距离，避免两套机制互相覆盖导致下方按钮被键盘遮住。
 * 用可变对象而非 State：修改不需要触发重组，spec 直接读最新值即可。
 */
class FocusExtraBottomState { var extraPx: Float = 0f }
val LocalFocusExtraBottom = compositionLocalOf { FocusExtraBottomState() }

/* ---------------- 二级页：电商物流取码 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun EcomEntryScreen(
    nav: NavController,
    context: Context,
    ecomHome: Boolean,
    onEcomHome: (Boolean) -> Unit,
    enabledKeys: Set<String>,
    onToggleKey: (String) -> Unit
) {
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
            com.parcel.redesign.util.IdentityCodeLauncher.entries.forEach { entry ->
                ItemSwitcher(
                    state = entry.key in enabledKeys,
                    onChange = { onToggleKey(entry.key) },
                    // 联动：总开关（首页快捷入口）关闭时，分开关禁用不可操作
                    enabled = ecomHome,
                    text = entry.label, sub = entry.sub
                )
            }
        }
    }
}

/**
 * 字号体系：对齐 SaltUI（Salt Music APK）现行规范。
 * - main 16sp / sub 12sp / largeTitle 24sp SemiBold；
 * - 移动端标题栏标题 17sp Medium（iOS 用 SemiBold）；
 * - 项目内 baseText(16/20) 与 subText(12/15) 已分别对应 main/sub（老年模式放大），保持不变。
 * 作用：把散落的硬编码字号收敛到统一入口，新增文案优先引用这里。
 */
object TypeScale {
    val main = 16.sp
    val sub = 12.sp
    val largeTitle = 24.sp
    val titleBar = 17.sp
}

@OptIn(UnstableSaltUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SubPage(
    title: String, nav: NavController,
    actions: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    contentModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = SaltTheme.colors
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    // 焦点切换（换行键→下一项）时 Compose 焦点系统会自动 bringIntoView，默认把输入框滚到「贴键盘」，
    // 随后 onFocusChanged 的补偿再移开 24dp，形成「先贴键盘再移开」两段动画、且与首次点击观感不一致。
    // 这里让焦点 bringIntoView 一步滚到「距键盘 24dp」，与首次点击的最终位置统一：动画合并为一次到位。
    val focusGapPx = with(density) { 24.dp.toPx() }
    // 当前聚焦输入框额外让出的底部距离（规则页「添加关键词」按钮区用），由输入框聚焦时写入，
    // spec 与手动补偿读同一个来源，避免两套机制目标不一致互相覆盖。
    val focusExtraBottom = remember { FocusExtraBottomState() }
    // 小于该高度的滚动容器视为「输入框内部容器」，不套用焦点留白逻辑（防止文字持续上移）
    val minFocusContainerPx = with(density) { 200.dp.toPx() }
    val focusScrollSpec = remember(focusGapPx, minFocusContainerPx) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                // 关键修复：LocalBringIntoViewSpec 会被 BasicTextField 内部的小滚动容器继承。
                // 若对它套用「距键盘 24dp」逻辑，聚焦时它会反复滚动，
                // 表现为输入框文字像滚动字幕一样自己往上走。这里只对页面主滚动容器生效，小容器不干预。
                if (containerSize < minFocusContainerPx) {
                    return 0f
                }
                val leadingEdge = offset
                val trailingEdge = offset + size
                // 目标底边 = 容器底 - 基础24dp - 当前输入框额外底部距离（如下方按钮区），
                // 与 TintedItemEdit 补偿协程用同一来源，保证切换到该项时一步到位不被拉回。
                val gapPx = focusGapPx + focusExtraBottom.extraPx
                val targetBottom = containerSize - gapPx
                val result = when {
                    // 完全可视且底部留白已达标，不滚
                    leadingEdge >= 0f && trailingEdge <= targetBottom -> 0f
                    // 元素比可视区还大，不强行滚动
                    leadingEdge < 0f && trailingEdge > targetBottom -> 0f
                    // 更靠近顶部则对齐顶部，否则滚到「底边距键盘 24dp」
                    kotlin.math.abs(leadingEdge) < kotlin.math.abs(trailingEdge - targetBottom) -> leadingEdge
                    else -> trailingEdge - targetBottom
                }
                return result
            }
        }
    }
    // imePadding：键盘弹起时整页底部抬升，键盘关闭时为 0，视觉与原来完全一致。
    CompositionLocalProvider(
        LocalPageScrollState provides scrollState,
        LocalFocusExtraBottom provides focusExtraBottom,
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides focusScrollSpec
    ) {
        Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
            // 内容区：铺满；顶部 56dp 让出标题栏空间。
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding()
            ) {
                Spacer(modifier = Modifier.height(56.dp))
                // 底部留白统一为 24.dp（与设置页最末尾到屏幕边的距离一致）：
                // 1) 内容可上下滚动并保留系统回弹；
                // 2) 让最后一个输入框聚焦时能滚到键盘上方并留出约 24.dp 空隙（见输入框聚焦时的额外滚动）。
                val bottomGap = 24.dp
                if (bottomBar != null) {
                    Column(modifier = contentModifier.weight(1f).fillMaxWidth().verticalScroll(scrollState)) {
                        content()
                        Spacer(modifier = Modifier.height(bottomGap))
                    }
                    Column(modifier = Modifier.fillMaxWidth().background(colors.background)) { bottomBar() }
                } else {
                    Column(modifier = contentModifier.fillMaxSize().verticalScroll(scrollState)) {
                        content()
                        Spacer(modifier = Modifier.height(bottomGap))
                    }
                }
            }

            // 标题栏：叠加在内容之上。居中标题 + 左右按钮。
            Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                Box(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    // 返回按钮：左侧，40dp 点击区，图标 25dp，与设置页完全一致（普通文字色、不用蓝色，无常显圆圈背景，仅按压 ripple）
                    Box(
                        modifier = Modifier.padding(start = 8.dp).size(40.dp).clip(RoundedCornerShape(50))
                            .clickable { nav.back() }
                            .align(Alignment.CenterStart),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.material3.Icon(SaltIcons.Back, "返回", modifier = Modifier.size(25.dp), tint = colors.text)
                    }
                    // 标题：绝对居中，左右各留 56dp 避让两侧按钮（对齐官方 TitleBar 规格）
                    Text(
                        title,
                        modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 56.dp),
                        fontSize = TypeScale.titleBar,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.text,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1
                    )
                    // 右上角操作按钮
                    Box(modifier = Modifier.padding(end = 8.dp).align(Alignment.CenterEnd)) {
                        actions?.invoke()
                    }
                }
            }
        }
    }
}

/** 读取剪贴板中的纯文本（无内容/非文本返回 null） */
fun readClipboardText(context: Context): String? = try {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = cm?.primaryClip
    if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString()?.trim()?.takeIf { it.isNotBlank() }
    else null
} catch (_: Exception) { null }

/** 进入页面时询问是否把剪贴板内容粘贴到短信原文（SaltUI 官方 YesNoDialog，风格与全 App 一致）。 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun ClipboardPasteDialog(candidate: String, onPaste: () -> Unit, onDismiss: () -> Unit) {
    YesNoDialog(
        onDismissRequest = onDismiss,
        onConfirm = onPaste,
        title = "粘贴剪贴板内容",
        content = "检测到剪贴板中有内容，是否粘贴到短信原文输入框？\n\n${candidate.take(120)}",
        cancelText = "取消",
        confirmText = "粘贴"
    )
}

/** 键盘友好的输入弹窗：外观用 SaltUI 的 DialogTitle / BasicDialog 保持风格一致。
 *  不加 imePadding()，避免键盘弹起时把弹窗内容底部撑高一大片空白、弹窗被拉长；
 *  BasicDialog 底层为 adjustResize 窗口，键盘弹起时弹窗在可视区自然居中，
 *  再配合输入框聚焦时的 bringIntoView 保证不被遮挡。 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun ImeAwareInputDialog(
    title: String,
    text: String,
    hint: String? = null,
    cancelText: String = "取消",
    confirmText: String = "保存",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onChange: (String) -> Unit
) {
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    BasicDialog(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            DialogTitle(title)
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier.fillMaxWidth()
                    // 对齐 SaltUI 官方 RoundedColumn（ItemOuterEdit/InputDialog 的输入框容器）：
                    // subBackground 色差 + Dp.Hairline 极细边框 + medium 圆角，与官方输入框观感一致。
                    .clip(SaltTheme.shapes.medium)
                    .background(SaltTheme.colors.subBackground)
                    .border(Dp.Hairline, SaltTheme.colors.stroke, SaltTheme.shapes.medium)
                    .bringIntoViewRequester(bringIntoViewRequester)
            ) {
                SingleLineItemEdit(
                    text = text,
                    onChange = onChange,
                    hint = hint,
                    // 文案统一「换行」：弹窗内换行键触发保存
                    onNewline = onConfirm,
                    logTag = "弹窗:$title",
                    modifier = Modifier.onFocusChanged { state ->
                        if (state.isFocused) {
                            scope.launch {
                                delay(150)
                                bringIntoViewRequester.bringIntoView()
                            }
                        }
                    }
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            // 取消 Subtle / 确认 Filled：官方 Button 48dp 胶囊、无描边、onHighlight 字色，外层 BasicDialog+DialogTitle 为键盘适配保留
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onDismiss,
                    appearance = ButtonAppearance.Subtle,
                    text = cancelText,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onConfirm,
                    appearance = ButtonAppearance.Filled,
                    text = confirmText,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/* ---------------- 输入框（外观与 SaltUI ItemEdit 完全一致，可控 singleLine） ---------------- */
/** SaltUI 的 ItemEdit 内部 BasicTextField 未设 singleLine（默认多行）。这里按其源码 1:1 复刻外观
 *  （textStyle/cursorBrush/decorationBox/padding 全部一致），通过 [singleLine] 控制是否单行：
 *  - 普通字段：singleLine=true，让键盘右下角按 imeAction 显示「下一项/发送」并触发对应动作；
 *  - 短信原文：singleLine=false，长文本自动换行撑开。
 *  hint 显式套用 SaltTheme.textStyles.main，保持与 SaltUI 原版一致的字号（此前未指定被继承改小）。 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun SingleLineItemEdit(
    text: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    hintColor: Color = SaltTheme.colors.subText,
    singleLine: Boolean = true,
    // 文案统一「换行」：所有输入框用 ImeAction.None。按换行键只会插入一个 \n，
    // 这里识别出来后转成对应功能回调（下一项/确认/收键盘），不把换行写进文本。
    onNewline: (() -> Unit)? = null,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    actionContent: (@Composable () -> Unit)? = null,
    logTag: String = "?"
) {
    // 复刻 SaltUI innerPaddingValues = SaltPaddingValues(horizontal = padding, vertical = subPadding)
    val hPad = SaltTheme.dimens.padding
    val vPad = SaltTheme.dimens.subPadding
    val mainStyle = SaltTheme.textStyles.main
    // 换行键兜底去重：部分输入法（如 OPPO）在空输入框按换行时吞掉 \n，只回调一次相同内容。
    // 用时间戳避免 composition 过程中的重复空回调被误判为连续换行。
    var lastNewlineAt by remember { mutableLongStateOf(0L) }
    BasicTextField(
        value = text,
        onValueChange = { newValue ->
            // 输入法按「换行」键会提交一个 \n。识别「相对旧文本只多了一个换行符」即视为按下换行键，
            // 此时触发功能回调且不把换行写进文本；粘贴的多行文本则按字段类型处理。
            val newlineIndex = newValue.indexOf('\n')
            val onlyAddedNewline = newlineIndex >= 0 &&
                newValue.length == text.length + 1 &&
                newValue.removeRange(newlineIndex, newlineIndex + 1) == text
            // 兜底：OPPO 等输入法在空输入框按换行会把 \n 吞掉，只回调「内容未变」(newValue==text)。
            // 失灵只发生在空输入框；有内容时换行 \n 拦截均正常。故仅在空输入框启用此兜底，
            // 避免中文输入法打字过程中出现相同值回调时误触发「下一项」。
            val valueUnchanged = text.isEmpty() && newValue.isEmpty()
            val now = System.currentTimeMillis()
            val isNewline = (onlyAddedNewline || valueUnchanged) && onNewline != null && now - lastNewlineAt > 100L
            if (isNewline) {
                lastNewlineAt = now
                onNewline()
            } else {
                // 粘贴进来的多行文本：短信原文保留换行，单行字段去掉换行
                onChange(if (singleLine) newValue.replace("\n", "") else newValue)
            }
        },
        modifier = modifier,
        // 关键：singleLine=false + maxLines 不限制，输入法才会走「换行」键并把 \n 提交到 onValueChange，
        // 上面的换行拦截才能生效（若 maxLines=1，Compose 会吞掉 \n，换行键就完全没有功能）。
        // 单行字段因 onChange 里已把 \n 过滤掉、文本始终不含换行，故视觉仍是单行，不会撑高。
        singleLine = false,
        maxLines = Int.MAX_VALUE,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.None),
        textStyle = mainStyle.copy(color = SaltTheme.colors.text),
        visualTransformation = visualTransformation,
        cursorBrush = SolidColor(SaltTheme.colors.highlight),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = SaltTheme.dimens.item)
                    .padding(start = hPad),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f).padding(top = vPad, bottom = vPad)) {
                    innerTextField()
                    if (hint != null && text.isEmpty()) {
                        Text(text = hint, style = mainStyle, color = hintColor)
                    }
                }
                if (actionContent != null) actionContent() else Spacer(modifier = Modifier.width(hPad))
            }
        }
    )
}

/* ---------------- 二级页：添加取件信息 ---------------- */
/** 带背景色差的输入框：与首页备注弹窗同理，用底色 + hairline 描边 + 圆角把输入区框出来，
 *  让人一眼看出这是可输入区域。输入框底色与备注弹窗同为 subBackground（半透明叠在卡片上再提亮一档）+ hairline 描边，深浅色主题均成立。 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun TintedItemEdit(
    text: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    actionContent: (@Composable () -> Unit)? = null,
    // 文案统一「换行」：换行键触发 onNewline（下一项/确认/收键盘），末项不传则不保存
    focusRequester: FocusRequester? = null,
    onNewline: (() -> Unit)? = null,
    singleLine: Boolean = true,
    logTag: String = "?",
    // 输入框底部下方还有多少内容需要在键盘弹起时一并露出（规则页「添加关键词」按钮用）
    imeExtraBottom: Dp = 0.dp
) {
    val pageScroll = LocalPageScrollState.current
    val focusExtra = LocalFocusExtraBottom.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val windowInfo = LocalWindowInfo.current
    // IME 高度是 @Composable 读取，用 rememberUpdatedState 让协程 lambda 拿到弹起后的最新值
    val imeBottomPx = rememberUpdatedState(WindowInsets.ime.getBottom(density))
    var fieldBottomPx by remember { mutableFloatStateOf(0f) }
    var isFocusedNow by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SaltTheme.dimens.padding)
            // 对齐 SaltUI 官方 RoundedColumn：subBackground 色差 + Dp.Hairline 极细边框 + medium 圆角。
            .clip(SaltTheme.shapes.medium)
            .background(SaltTheme.colors.subBackground)
            .border(Dp.Hairline, SaltTheme.colors.stroke, SaltTheme.shapes.medium)
    ) {
        SingleLineItemEdit(
            text = text,
            onChange = onChange,
            hint = hint,
            singleLine = singleLine,
            actionContent = actionContent,
            onNewline = onNewline,
            logTag = logTag,
            modifier = Modifier
                .onGloballyPositioned { fieldBottomPx = it.boundsInWindow().bottom }
                .onFocusChanged { state ->
                    isFocusedNow = state.isFocused
                    // 把本输入框需要的额外底部距离写进页面 spec，使焦点自动滚动与手动补偿目标一致。
                    // 失焦时清零，避免残留到下一个输入框（尤其切到无额外距离的 AddressEditField）。
                    focusExtra.extraPx = if (state.isFocused) with(density) { imeExtraBottom.toPx() } else 0f
                    if (state.isFocused) {
                        // 聚焦瞬间键盘是否已弹起：
                        // - 未弹起 = 首次点击 → 键盘弹起会挤到输入框，需等键盘稳定后手动补偿到 24dp；
                        // - 已弹起 = 换行切换下一项 → 焦点 bringIntoView 已由 LocalBringIntoViewSpec
                        //   一步滚到 24dp，此处若再补偿就会形成「先贴键盘再移开」两段动画，故跳过。
                        val keyboardAlreadyUp = imeBottomPx.value > 0
                        if (!keyboardAlreadyUp) {
                            scope.launch {
                                delay(400) // 等键盘弹起、布局稳定后再测量
                                // 竞态修复：400ms 内若焦点已切走（旧输入框失焦），不能再补偿旧输入框，
                                // 否则会把页面错误地拉回，表现为「页面自己往上跳」。
                                if (!isFocusedNow) {
                                    return@launch
                                }
                                val scroll = pageScroll ?: return@launch
                                val imePx = imeBottomPx.value
                                val viewportBottom = windowInfo.containerSize.height - imePx
                                val gap = viewportBottom - fieldBottomPx
                                val targetPx = with(density) { (24.dp + imeExtraBottom).toPx() }
                                val delta = targetPx - gap
                                if (gap < targetPx) scroll.dispatchRawDelta(targetPx - gap)
                            }
                        }
                    }
                }
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        )
    }
}

/** 带常驻说明文字的输入项：label 始终显示，hint 仅作占位示例 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun LabeledEdit(
    label: String, text: String, onChange: (String) -> Unit, hint: String = "",
    focusRequester: FocusRequester? = null,
    onNewline: (() -> Unit)? = null,
    singleLine: Boolean = true,
    logTag: String = label
) {
    // 竖向边距对齐 SaltUI 卡片内 Item 标准（innerPaddingValues.vertical = subPadding = 12dp），
    // 避免首项 label 贴卡片上边、末项输入框贴卡片下边
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = SaltTheme.dimens.subPadding)) {
        Text(
            label,
            style = SaltTheme.textStyles.sub,
            color = SaltTheme.colors.subText,
            modifier = Modifier.padding(horizontal = SaltTheme.dimens.padding, vertical = 2.dp)
        )
        // 与输入框间距：label 底部 2dp + Spacer 6dp = 8dp（padding÷2），松紧适中
        Spacer(modifier = Modifier.height(6.dp))
        TintedItemEdit(
            text = text, onChange = onChange, hint = hint,
            focusRequester = focusRequester, onNewline = onNewline, singleLine = singleLine,
            logTag = logTag
        )
    }
}

@OptIn(UnstableSaltUiApi::class)
@Composable
fun AddScreen(nav: NavController, context: Context, existingAddresses: List<String> = emptyList(), onSaved: () -> Unit) {
    val colors = SaltTheme.colors
    var sms by remember { mutableStateOf("") }
    // 可编辑的识别结果（识别出来后可直接修改）
    var editCode by remember { mutableStateOf("") }
    var editAddress by remember { mutableStateOf("") }
    var editLocker by remember { mutableStateOf("") }
    var editCompartment by remember { mutableStateOf("") }
    var recognized by remember { mutableStateOf(false) }

    // 进入页面时：若短信原文为空，读取剪贴板并询问是否粘贴
    var pasteCandidate by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (sms.isBlank()) pasteCandidate = readClipboardText(context)
    }
    pasteCandidate?.let { clip ->
        ClipboardPasteDialog(
            candidate = clip,
            onPaste = { sms = clip; pasteCandidate = null },
            onDismiss = { pasteCandidate = null }
        )
    }

    val parser = remember { Repository.buildParser(context) }
    // 短信变化时自动填入识别结果；用户改动后不会再被覆盖
    LaunchedEffect(sms) {
        if (sms.isNotBlank()) {
            val r = parser.parseSms(sms)
            editCode = r.code
            editAddress = r.address
            editLocker = r.lockerNumber
            editCompartment = r.compartmentNumber
            recognized = r.success
        } else {
            recognized = false
        }
    }
    val canSave = editCode.isNotBlank() && editAddress.isNotBlank()

    // 保存动作：右上角「保存」按钮 与 末项键盘「完成」键共用同一逻辑
    val doSave: () -> Unit = {
        if (canSave) {
            val id = "custom_${System.currentTimeMillis()}"
            Store.addCustomSms(context, SmsModelJson(id, sms.trim(), System.currentTimeMillis()))
            // 保存用户编辑后的解析结果，按短信 id 覆盖
            Store.saveEdit(
                context, id,
                com.parcel.redesign.data.ParseEdit(
                    editCode.trim(), editAddress.trim(), editLocker.trim(), editCompartment.trim()
                )
            )
            Store.addLog(context, "手动添加取件码: ${editCode.trim()}")
            onSaved()
            nav.back()
            Toast.makeText(context, "已添加取件码", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "请填写取件码与取件地址", Toast.LENGTH_SHORT).show()
        }
    }

    // 键盘输入焦点链：短信原文(完成=收键盘看解析结果) → 用户再点取件码 → 地址 → 柜机号 → 格口(末项 Done 保存)
    val focusManager = LocalFocusManager.current
    val smsFocus = remember { FocusRequester() }
    val codeFocus = remember { FocusRequester() }
    val addressFocus = remember { FocusRequester() }
    val lockerFocus = remember { FocusRequester() }
    val compartmentFocus = remember { FocusRequester() }
    val closeKeyboard = { focusManager.clearFocus() }

    SubPage("添加取件码", nav, actions = {
        // 高度与胶囊大小保持不变（对齐左侧 40dp 返回键）；仅按官方 Filled 按钮对齐配色、去掉 1dp 描边：
        // 可用态 highlight + onHighlight，禁用态 subBackground + subText*0.55，均无描边。
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(if (canSave) colors.highlight else colors.subBackground)
                .clickable { doSave() }
                .padding(horizontal = 20.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "保存",
                style = SaltTheme.textStyles.main,
                color = if (canSave) colors.onHighlight
                else colors.subText.copy(alpha = colors.subText.alpha * 0.55f)
            )
        }
    }) {
        ItemOuterTip(text = "根据内置规则提取短信中的取件码与地址，识别结果可手动更改。")
        ItemOuterTitle(text = "取件信息")
        ScreenCard {
            LabeledEdit(
                label = "短信原文",
                text = sms,
                onChange = { sms = it },
                hint = "粘贴短信，如【菜鸟驿站】您的包裹已到3号快递柜，取件码 5-3-8021，请及时取件。",
                focusRequester = smsFocus, onNewline = { closeKeyboard() },
                singleLine = false, logTag = "取件信息-短信原文"
            )
        }
        ItemOuterTitle(text = if (recognized) "识别结果（已识别）" else "识别结果")
        ScreenCard {
            LabeledEdit(
                label = "取件码", text = editCode, onChange = { editCode = it }, hint = "如 5-3-8021",
                focusRequester = codeFocus, onNewline = { addressFocus.requestFocus() }
            )
            // 取件地址：与「取件码」同字号的小标签 + 输入框 + 右侧下拉小箭头，去掉多余说明文字
            AddressEditField(
                context = context,
                text = editAddress,
                onChange = { editAddress = it },
                hint = "如菜鸟驿站",
                existingAddresses = existingAddresses,
                focusRequester = addressFocus, onNewline = { lockerFocus.requestFocus() },
                logTag = "取件信息-地址"
            )
            LabeledEdit(
                label = "柜机号", text = editLocker, onChange = { editLocker = it }, hint = "选填",
                focusRequester = lockerFocus, onNewline = { compartmentFocus.requestFocus() }
            )
            LabeledEdit(
                label = "格口", text = editCompartment, onChange = { editCompartment = it }, hint = "选填",
                focusRequester = compartmentFocus, onNewline = { closeKeyboard(); doSave() }
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

/* ---------------- 二级页：短信识别记录 ---------------- */

/** 识别记录列表的统一行模型：解析成功/失败两种数据映射成同一结构，供 LazyColumn 复用。 */
private data class SmsRecordRow(val key: String, val body: String, val meta: String, val smsBody: String)

/** 识别记录页：独立布局（顶部标题栏 + Tab 固定，列表区 LazyColumn 懒加载）。
 *  1000+ 条短信只用 forEach 全量组合会卡首帧，LazyColumn 按需组合可见项、滚动复用，秒开且流畅。
 *  右上角搜索为纯内存过滤（数据已全在内存），搜多久之前的记录都能瞬间命中。 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun SmsScreen(nav: NavController, result: ProcessResult, onAddRule: (String) -> Unit = {}) {
    val colors = SaltTheme.colors
    var tab by remember { mutableStateOf(0) }
    var searchActive by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()

    // 去重/映射只在 result 变化时做一次；搜索是纯内存过滤，不重读短信、不重新解析。
    val successRows = remember(result) {
        val seen = mutableSetOf<String>()
        result.successful.filter { seen.add(it.sms.id) }.map { d ->
            SmsRecordRow(
                key = "s_${d.sms.id}_${d.sms.timestamp}",
                body = d.sms.body,
                meta = "${d.address} · ${d.code} · ${dateToString(d.sms.timestamp)}",
                smsBody = d.sms.body
            )
        }
    }
    val failedRows = remember(result) {
        result.failed.map { sms ->
            SmsRecordRow(
                key = "f_${sms.id}_${sms.timestamp}",
                body = sms.body,
                meta = dateToString(sms.timestamp),
                smsBody = sms.body
            )
        }
    }
    val q = query.trim()
    val rows = remember(successRows, failedRows, tab, q) {
        val src = if (tab == 0) successRows else failedRows
        if (q.isBlank()) src else src.filter { it.body.contains(q, true) || it.meta.contains(q, true) }
    }

    // 进入搜索态自动聚焦；切换 Tab 或改搜索词回到顶部
    LaunchedEffect(searchActive) { if (searchActive) focusRequester.requestFocus() }
    LaunchedEffect(tab, q) { if (rows.isNotEmpty()) listState.scrollToItem(0) }

    Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            // 标题栏 56dp：左侧返回键（与设置页一致）+ 居中标题/搜索框 + 右上角搜索按钮/取消
            Box(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Box(
                    modifier = Modifier.padding(start = 8.dp).size(40.dp).clip(RoundedCornerShape(50))
                        .clickable {
                            if (searchActive) { searchActive = false; query = ""; focusManager.clearFocus() }
                            else nav.back()
                        }.align(Alignment.CenterStart),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.Icon(SaltIcons.Back, "返回", modifier = Modifier.size(25.dp), tint = colors.text)
                }
                if (searchActive) {
                    // 搜索输入框：对齐官方 RoundedColumn——subBackground 色差 + Dp.Hairline 极细边框 + medium 圆角
                    Box(modifier = Modifier.align(Alignment.Center).fillMaxWidth()
                        .padding(start = 56.dp, end = 68.dp)
                        .clip(SaltTheme.shapes.medium)
                        .background(colors.subBackground)
                        .border(Dp.Hairline, colors.stroke, SaltTheme.shapes.medium)) {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth().height(40.dp).focusRequester(focusRequester),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = colors.text),
                            cursorBrush = SolidColor(colors.highlight),
                            decorationBox = { inner ->
                                Box(modifier = Modifier.fillMaxHeight().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                                    inner()
                                    if (query.isEmpty()) Text("搜索地址 / 取件码 / 短信内容", fontSize = 14.sp, color = colors.subText)
                                }
                            }
                        )
                    }
                    Text("取消",
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp)
                            .clip(RoundedCornerShape(50)).clickable {
                                searchActive = false; query = ""; focusManager.clearFocus()
                            }.padding(horizontal = 8.dp, vertical = 8.dp),
                        color = colors.highlight, fontSize = 14.sp)
                } else {
                    Text("识别记录",
                        modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 56.dp),
                        fontSize = TypeScale.titleBar, fontWeight = FontWeight.SemiBold, color = colors.text,
                        textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, maxLines = 1)
                    Box(modifier = Modifier.padding(end = 8.dp).size(40.dp).clip(RoundedCornerShape(50))
                        .clickable { searchActive = true }.align(Alignment.CenterEnd), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.Icon(AppIcons.Search, "搜索", modifier = Modifier.size(24.dp), tint = colors.text)
                    }
                }
            }
            // Tab 行：固定在顶部，不随列表滚动；选中走官方 Filled、未选中走官方 Subtle，48dp 胶囊、无描边、16sp main
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("解析成功 ${result.successful.size}", "解析失败 ${result.failed.size}").forEachIndexed { idx, label ->
                    Button(
                        onClick = { tab = idx },
                        appearance = if (tab == idx) ButtonAppearance.Filled else ButtonAppearance.Subtle,
                        text = label,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            // 列表区：LazyColumn 承载条目，视觉沿用 ScreenCard（subBackground + medium 圆角 + hairline 描边）
            // Tab 大胶囊已显示「解析成功/失败 N」，此处不再重复小字标题
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (rows.isEmpty()) {
                    ScreenCard {
                        Item(onClick = {},
                            text = if (q.isNotBlank()) "无匹配记录" else if (tab == 0) "暂无记录" else "暂无失败记录",
                            sub = if (q.isNotBlank()) "换个关键词试试"
                                else if (tab == 0) "授权短信权限后会自动解析取件短信" else "所有短信均解析成功")
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth()
                            .padding(horizontal = SaltTheme.dimens.padding)
                            .clip(SaltTheme.shapes.medium)
                            .background(colors.subBackground)
                            .border(Dp.Hairline, colors.stroke, SaltTheme.shapes.medium),
                        state = listState
                    ) {
                        itemsIndexed(rows, key = { _, row -> row.key }) { idx, row ->
                            if (idx > 0) Box(modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = SaltTheme.dimens.padding)
                                .height((1f / LocalDensity.current.density).dp).background(colors.stroke))
                            Column(modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp)) {
                                Text(row.body, fontSize = 14.sp, color = colors.text, maxLines = 2)
                                Text(row.meta, fontSize = 12.sp, color = colors.subText, modifier = Modifier.padding(top = 4.dp))
                                Text(if (tab == 0) "＋ 修改规则" else "＋ 添加规则", fontSize = 13.sp, color = colors.highlight,
                                    modifier = Modifier.clip(SaltTheme.shapes.small).clickable { onAddRule(row.smsBody) }
                                        .padding(horizontal = 6.dp, vertical = 6.dp))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

/* ---------------- 二级页：规则列表 ---------------- */

/** 一条已添加的解析规则（type 为持久化 key，label 为显示名，value 为规则内容） */
data class RuleEntry(val type: String, val label: String, val value: String, val sms: String, val display: String)

/** 从两个数据源合并加载全部已添加规则（AddRule 会同时写两个源，需去重）
 *  外显名称与短信原文从 rule_meta 读取，保证列表显示地址而非正则。
 *  一次添加会按填写字段生成 address/code/codeKeyword 多条规则、共用同一短信原文，
 *  这里按短信原文分组，同组只显示一条，避免「添加一个规则显示三个」。 */
private fun loadRuleEntries(context: Context): List<RuleEntry> {
    val kinds = mapOf(
        "address" to "取件地址规则",
        "code" to "取件码规则",
        "codeKeyword" to "取件码关键词"
    )
    // 收集所有仍然存在的规则 value（两数据源合并去重）
    val aliveKeys = kinds.keys.flatMap { key ->
        (LegacyData.getCustomList(context, key) + Store.getSet(context, key))
            .filter { it.isNotBlank() }.distinct().map { "$key|$it" }
    }.toSet()

    // 按短信原文分组；无短信原文的旧规则各自独立成组
    val groups = LinkedHashMap<String, MutableList<Triple<String, String, String>>>()
    Store.getRuleMetaEntries(context).forEach { (key, sms, display) ->
        if (key !in aliveKeys) return@forEach
        val type = key.substringBefore("|")
        if (type !in kinds) return@forEach
        val groupKey = sms.ifBlank { key }
        groups.getOrPut(groupKey) { mutableListOf() }.add(Triple(key, sms, display))
    }
    // 兼容没有元信息的旧规则：按 aliveKeys 中未被覆盖的补一条
    groups.keys.toSet().let { covered ->
        aliveKeys.forEach { key ->
            if (groups.values.flatten().none { it.first == key }) {
                val type = key.substringBefore("|")
                val value = key.substringAfter("|")
                groups.getOrPut("legacy|$key") { mutableListOf() }
                    .add(Triple(key, "", if (type == "address") value else ""))
            }
        }
    }

    return groups.values.mapNotNull { items ->
        val first = items.firstOrNull() ?: return@mapNotNull null
        val type = first.first.substringBefore("|")
        val value = first.first.substringAfter("|")
        val sms = items.firstOrNull { it.second.isNotBlank() }?.second ?: ""
        val display = items.firstOrNull { it.third.isNotBlank() }?.third
            ?: if (type == "address") value else kinds[type] ?: "规则"
        RuleEntry(type, kinds[type] ?: "规则", value, sms, display)
    }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.display })
}

/** 单条规则项：外显地址不显示正则；右侧三点图标点击弹「编辑/删除」迷你弹窗。
 *  编辑跳转到添加/编辑规则页（带入短信原文与原规则值），删除同步两个数据源。 */
@OptIn(UnstableSaltUiApi::class)
@Composable
private fun RuleEntryRow(
    entry: RuleEntry, context: Context,
    onEdit: (type: String, value: String, sms: String) -> Unit,
    onChanged: () -> Unit
) {
    val colors = SaltTheme.colors
    val anchor = rememberPopupMenuAnchor()
    var expanded by remember { mutableStateOf(false) }
    // 外显：优先显示用户自定义地址标签，无映射时回退到元信息里的解析地址；
    // 地址规则的值本身就是地址可直接显示；其余显示类型名，绝不显示正则原文
    val display = when {
        entry.display.isNotBlank() -> com.parcel.redesign.data.Store.displayAddress(context, entry.display)
        entry.type == "address" -> com.parcel.redesign.data.Store.displayAddress(context, entry.value)
        else -> entry.label
    }

    Row(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = SaltTheme.dimens.padding, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(display, style = SaltTheme.textStyles.main, color = colors.text, maxLines = 1)
            Text(entry.label, style = SaltTheme.textStyles.sub, color = colors.subText)
        }
        Spacer(modifier = Modifier.width(10.dp))
        // 右侧三个点：Material Design 标准 MoreVert 图标（竖排三点），作为菜单锚点
        Box(
            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                .popupMenuAnchor(anchor)
                .clickable { anchor.open { expanded = true } },
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Icon(
                Icons.Default.MoreVert,
                contentDescription = "更多操作",
                tint = colors.subText,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    PopupActionMenu(
        expanded = expanded,
        onDismissRequest = { expanded = false },
        anchor = anchor
    ) {
        radioItem(
            text = { Text("编辑规则", color = colors.text) },
            selected = false,
            onClick = {
                expanded = false
                onEdit(entry.type, entry.value, entry.sms)
            }
        )
        radioItem(
            text = { Text("删除规则", color = colors.text) },
            selected = false,
            onClick = {
                expanded = false
                // 按短信原文整组删除（一次添加生成的多条规则一起移除）；旧规则无原文则单条删
                if (entry.sms.isNotBlank()) {
                    Store.removeAllRulesBySms(context, entry.sms)
                } else {
                    Store.removeFromSet(context, entry.type, entry.value)
                    LegacyData.removeFromCustomList(context, entry.type, entry.value)
                    Store.removeRuleMeta(context, entry.type, entry.value)
                }
                Toast.makeText(context, "规则已删除", Toast.LENGTH_SHORT).show()
                onChanged()
            }
        )
    }
}

@OptIn(UnstableSaltUiApi::class)
@Composable
fun RulesScreen(
    nav: NavController, context: Context, onChanged: () -> Unit,
    onEditRule: (type: String, value: String, sms: String) -> Unit = { _, _, _ -> }
) {
    val colors = SaltTheme.colors
    val keywordFocusManager = LocalFocusManager.current
    var keyword by remember { mutableStateOf("") }
    var keywords by remember { mutableStateOf(Store.getSet(context, "ignoreKeywords").toList().sorted()) }
    var rules by remember { mutableStateOf(loadRuleEntries(context)) }
    val reloadRules: () -> Unit = {
        rules = loadRuleEntries(context)
        onChanged()
    }

    SubPage("解析规则", nav) {
        ItemOuterTip(text = "内置规则可解析常见快递柜、驿站取件短信；忽略关键词命中后将跳过该短信。")
        ItemOuterTitle(text = "解析规则")
        ScreenCard {
            Item(onClick = { onEditRule("", "", "") }, text = "添加解析规则", sub = "从短信中提取取件码/地址，生成解析规则")
        }
        ItemOuterTitle(text = "已添加的规则")
        ScreenCard {
            if (rules.isEmpty()) {
                Item(onClick = {}, text = "暂无已添加规则", sub = "点击上方「添加解析规则」生成")
            } else {
                rules.forEach { entry ->
                    RuleEntryRow(entry, context,
                        onEdit = { t, v, sms -> onEditRule(t, v, sms) },
                        onChanged = reloadRules
                    )
                }
            }
        }
        ItemOuterTitle(text = "忽略关键词")
        ScreenCard {
            if (keywords.isEmpty()) {
                Item(onClick = {}, text = "暂无忽略关键词", sub = null)
            }
            keywords.forEach {
                Item(onClick = {
                    Store.removeFromSet(context, "ignoreKeywords", it)
                    keywords = Store.getSet(context, "ignoreKeywords").toList().sorted()
                    onChanged()
                }, text = it, sub = "点击删除 · 含该词的短信不解析")
            }
            TintedItemEdit(
                text = keyword, onChange = { keyword = it }, hint = "如「营销活动」，输入后点下方添加",
                onNewline = { keywordFocusManager.clearFocus() },
                logTag = "忽略关键词",
                // 输入框下方还有「添加关键词」按钮区（12+48+14=74dp），补偿时一并让出，
                // 使按钮底部离键盘与其他页面末项一致（24dp），不被键盘遮住。
                imeExtraBottom = 74.dp
            )
            Spacer(modifier = Modifier.height(12.dp))
            // 按钮明确内缩在卡片内；官方 Button 48dp 胶囊、Filled、无描边、onHighlight 字色，禁用态自动变灰
            Button(
                onClick = {
                    Store.addToSet(context, "ignoreKeywords", keyword.trim())
                    keywords = Store.getSet(context, "ignoreKeywords").toList().sorted()
                    keyword = ""
                    onChanged()
                },
                enabled = keyword.isNotBlank(),
                text = "添加关键词",
                modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding)
            )
            // 卡片底部延展：按钮与大卡片底边保持一段距离（按用户示意向下留白）
            Spacer(modifier = Modifier.height(14.dp))
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/* ---------------- 二级页：地址显示自定义 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AddressScreen(nav: NavController, context: Context, result: ProcessResult, onChanged: () -> Unit) {
    var mappingTarget by remember { mutableStateOf<String?>(null) }

    val allAddresses = remember(result) {
        result.successful.map { it.address }.distinct().sorted()
    }
    var mappings by remember { mutableStateOf(Store.getAddressMappings(context).toMutableMap()) }

    SubPage("自定义显示地址", nav) {
        ItemOuterTip(text = "自定义设置地址显示名称，相同显示名称的取件码可合并显示。")
        ItemOuterTitle(text = "地址列表")
        ScreenCard {
            if (allAddresses.isEmpty()) {
                Item(onClick = {}, text = "暂无地址", sub = "解析出取件码后会显示在这里")
            }
            allAddresses.forEach { addr ->
                val tag = mappings[addr]
                Item(
                    onClick = { mappingTarget = addr },
                    text = addr,
                    sub = if (tag.isNullOrBlank()) "点击设置显示名称" else "显示为：$tag（点击修改）"
                )
            }
        }

        // 点击地址弹出输入框（与首页长按地址共用同一弹窗）
        if (mappingTarget != null) {
            key(mappingTarget) {
                AddressRenameDialog(
                    context = context,
                    target = mappingTarget!!,
                    onDismiss = { mappingTarget = null },
                    onSaved = {
                        mappings = Store.getAddressMappings(context).toMutableMap()
                        onChanged()
                    }
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/* ---------------- 二级页：运行日志 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun LogScreen(nav: NavController, context: Context) {
    val colors = SaltTheme.colors
    var logs by remember { mutableStateOf(Store.getLogs(context)) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val menuAnchor = rememberPopupMenuAnchor()
    var menuExpanded by remember { mutableStateOf(false) }
    SubPage(
        title = "运行日志",
        nav = nav,
        actions = {
            // 右上角三个点：收纳「清除日志 / 导出日志」，风格与其它页面图标按钮一致（40dp 点击区 + 23dp 图标）
            Box(
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50))
                    .popupMenuAnchor(menuAnchor)
                    .clickable { menuAnchor.open { menuExpanded = true } },
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.material3.Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "更多操作",
                    tint = colors.text,
                    modifier = Modifier.size(23.dp)
                )
            }
        }
    ) {
        ItemOuterTip(text = "记录短信与通知解析、取件码同步、服务状态及异常等运行过程；短信与通知正文不写入日志（只记长度），最多保留最近 500 条，仅存本机。遇到问题时点右上角三个点导出日志发给开发者，便于精确定位。")
        ItemOuterTitle(text = "日志列表")
        ScreenCard {
            if (logs.isEmpty()) {
                Item(onClick = {}, text = "暂无日志", sub = null, arrowType = ItemArrowType.None)
            } else {
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                logs.forEachIndexed { i, entry ->
                    if (i > 0) Box(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding)
                        .height((1f / LocalDensity.current.density).dp).background(colors.stroke))
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 10.dp)) {
                        Text(
                            "${if (entry.version.isNotBlank()) "[v${entry.version}] " else ""}${fmt.format(java.util.Date(entry.t))}",
                            fontSize = 11.sp, color = colors.subText
                        )
                        Text(entry.text, fontSize = 14.sp, color = colors.text, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
    PopupActionMenu(
        expanded = menuExpanded,
        onDismissRequest = { menuExpanded = false },
        anchor = menuAnchor
    ) {
        radioItem(
            text = { Text("清除日志", color = colors.text) },
            selected = false,
            onClick = {
                menuExpanded = false
                showClearConfirm = true
            }
        )
        radioItem(
            text = { Text("导出日志", color = colors.text) },
            selected = false,
            onClick = {
                menuExpanded = false
                val text = Store.exportLogsText(context)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Parcel 运行日志")
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                try {
                    context.startActivity(Intent.createChooser(intent, "分享运行日志"))
                } catch (e: Exception) {
                    Toast.makeText(context, "分享失败：${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
    if (showClearConfirm) {
        YesNoDialog(
            onDismissRequest = { showClearConfirm = false },
            onConfirm = {
                Store.clearLogs(context)
                logs = Store.getLogs(context)
                showClearConfirm = false
            },
            title = "清空全部日志",
            content = "清空后无法恢复，建议先点右上角三个点导出留存。",
            cancelText = "取消",
            confirmText = "清空"
        )
    }
}

/* ---------------- 二级页：关于 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AboutScreen(nav: NavController, context: Context) {
    val colors = SaltTheme.colors
    val version = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (_: Exception) { "" }
    SubPage("项目简介", nav) {
        // 软件图标：牛皮纸箱（与应用桌面图标一致），白底圆角块承载
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(22.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(com.parcel.redesign.R.drawable.ic_launcher_foreground_hara),
                    contentDescription = "Parcel 图标",
                    modifier = Modifier.size(96.dp)
                )
            }
            Text(
                "Parcel 取件码",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = colors.text,
                modifier = Modifier.padding(top = 18.dp)
            )
            Text(
                "SaltUI 重构版 · $version",
                fontSize = 14.sp,
                color = colors.subText,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        // 正文：字号 + 舒适行距。左右边距 = 卡片距屏幕 16dp + 卡片内文字距边 16dp = 两个 padding 累加，
        // 与其它页面 ScreenCard 内的输入框/文字左边缘对齐（屏幕边缘 → 32dp）。
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding * 2)) {
            Text(
                "一款本地取件码工具，基于 shareven/parcel 重构，以 SaltUI 设计语言重新设计界面。自动读取取件短信、解析并按地址聚合，取件码一目了然，结果可直接编辑。",
                fontSize = TypeScale.main, color = colors.text.copy(alpha = 0.75f), lineHeight = 26.sp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text("功能一览", fontSize = 13.sp, color = colors.subText)
            Text(
                "解析与聚合：短信自动解析、自定义规则与忽略关键词、地址重命名与合并、手动粘贴添加、第三方通知提取取件码。\n" +
                    "取件与分享：点击标记已取件、长按取件码备注或分享、查看原短信、电商 App 取件码直达。\n" +
                    "桌面与实况：2×2 / 3×2 桌面小组件、状态栏实况动态（灵动岛）、后台收件实时刷新。\n" +
                    "统计与备份：本地与 WebDAV 云端备份、历史统计、全年热力图、年度总结与长图分享。",
                fontSize = TypeScale.main, color = colors.text.copy(alpha = 0.75f), lineHeight = 26.sp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "支持主题跟随系统、长辈模式与多种排序/显示方式。全部数据仅在本机处理，免费、开源、无广告、不联网，不收集任何个人信息。",
                fontSize = TypeScale.main, color = colors.text.copy(alpha = 0.75f), lineHeight = 26.sp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text("原项目 · 基于其重构（MIT 协议）", fontSize = 13.sp, color = colors.subText)
            Text(
                "github.com/shareven/parcel",
                fontSize = TypeScale.main, color = colors.highlight, lineHeight = 22.sp,
                modifier = Modifier.clickable { openUrl(context, "https://github.com/shareven/parcel") }
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text("本项目", fontSize = 13.sp, color = colors.subText)
            Text(
                "github.com/xiaojianjian-huang/parcel-saltui-redesign",
                fontSize = TypeScale.main, color = colors.highlight, lineHeight = 22.sp,
                modifier = Modifier.clickable { openUrl(context, "https://github.com/xiaojianjian-huang/parcel-saltui-redesign") }
            )
        }
        Spacer(modifier = Modifier.height(28.dp))
    }
}

/* ---------------- 通用图标按钮 ---------------- */
@Composable
fun IconButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    val colors = SaltTheme.colors
    Box(modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable { onClick() }, contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(imageVector = icon, contentDescription = desc, tint = colors.text, modifier = Modifier.size(24.dp))
    }
}

/* ---------------- 图标（参考 SaltUI / Material 面性风格，24dp 填充） ---------------- */
object AppIcons {
    /** 向下箭头：用于迷你弹窗入口 */
    val ArrowDown: ImageVector by lazy {
        ImageVector.Builder("ArrowDown", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(5f, 9f)
                lineTo(6.41f, 10.41f)
                lineTo(12f, 16f)
                lineTo(17.59f, 10.41f)
                lineTo(19f, 9f)
                lineTo(17.59f, 7.59f)
                lineTo(12f, 13.17f)
                lineTo(6.41f, 7.59f)
                close()
            }
        }.build()
    }

    /** 筛选：与设置齿轮一致的三横线面性图标 */
    val Filter: ImageVector by lazy {
        ImageVector.Builder("Filter", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(3f, 5f); lineTo(21f, 5f); lineTo(21f, 7f); lineTo(3f, 7f); close()
                moveTo(6f, 11f); lineTo(18f, 11f); lineTo(18f, 13f); lineTo(6f, 13f); close()
                moveTo(10f, 17f); lineTo(14f, 17f); lineTo(14f, 19f); lineTo(10f, 19f); close()
            }
        }.build()
    }

    /** 二维码：Google Material Icons 官方 qr_code（面性 24px），与设置/筛选图标同源 */
    val QrCode: ImageVector by lazy {
        ImageVector.Builder("QrCode", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                // 三个定位框（外 + 内反向形成镂空）
                moveTo(3f, 11f); lineTo(11f, 11f); lineTo(11f, 3f); lineTo(3f, 3f); close()
                moveTo(5f, 5f); lineTo(9f, 5f); lineTo(9f, 9f); lineTo(5f, 9f); close()
                moveTo(3f, 21f); lineTo(11f, 21f); lineTo(11f, 13f); lineTo(3f, 13f); close()
                moveTo(5f, 15f); lineTo(9f, 15f); lineTo(9f, 19f); lineTo(5f, 19f); close()
                moveTo(13f, 3f); lineTo(13f, 11f); lineTo(21f, 11f); lineTo(21f, 3f); close()
                moveTo(15f, 5f); lineTo(19f, 5f); lineTo(19f, 9f); lineTo(15f, 9f); close()
                // 右下点阵（官方 8 个 2×2 数据块）
                moveTo(19f, 19f); lineTo(21f, 19f); lineTo(21f, 21f); lineTo(19f, 21f); close()
                moveTo(13f, 13f); lineTo(15f, 13f); lineTo(15f, 15f); lineTo(13f, 15f); close()
                moveTo(15f, 15f); lineTo(17f, 15f); lineTo(17f, 17f); lineTo(15f, 17f); close()
                moveTo(13f, 17f); lineTo(15f, 17f); lineTo(15f, 19f); lineTo(13f, 19f); close()
                moveTo(15f, 19f); lineTo(17f, 19f); lineTo(17f, 21f); lineTo(15f, 21f); close()
                moveTo(17f, 17f); lineTo(19f, 17f); lineTo(19f, 19f); lineTo(17f, 19f); close()
                moveTo(17f, 13f); lineTo(19f, 13f); lineTo(19f, 15f); lineTo(17f, 15f); close()
                moveTo(19f, 15f); lineTo(21f, 15f); lineTo(21f, 17f); lineTo(19f, 17f); close()
            }
        }.build()
    }

    /** 勾选（一键全取）：Material 风格面性对勾，与筛选/设置图标风格统一 */
    val Check: ImageVector by lazy {
        ImageVector.Builder("Check", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(9f, 16.17f)
                lineTo(4.83f, 12f)
                lineTo(3.41f, 13.41f)
                lineTo(9f, 19f)
                lineTo(21f, 7f)
                lineTo(19.59f, 5.59f)
                close()
            }
        }.build()
    }

    /** 搜索：Material 风格面性放大镜，与筛选/设置图标风格统一 */
    val Search: ImageVector by lazy {
        ImageVector.Builder("Search", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                // 圆环 + 手柄（用 even-odd 的环：外圆顺时针、内圆逆时针形成镂空）
                moveTo(15.5f, 14f)
                lineTo(14.71f, 14f)
                lineTo(14.43f, 13.72f)
                curveTo(15.36f, 12.62f, 16f, 11.15f, 16f, 9.5f)
                curveTo(16f, 5.91f, 13.09f, 3f, 9.5f, 3f)
                curveTo(5.91f, 3f, 3f, 5.91f, 3f, 9.5f)
                curveTo(3f, 13.09f, 5.91f, 16f, 9.5f, 16f)
                curveTo(11.15f, 16f, 12.62f, 15.36f, 13.72f, 14.43f)
                lineTo(14f, 14.71f)
                lineTo(14f, 15.5f)
                lineTo(20f, 21.49f)
                lineTo(21.49f, 20f)
                lineTo(15.5f, 14f)
                close()
                moveTo(9.5f, 14f)
                curveTo(6.46f, 14f, 4f, 11.54f, 4f, 9.5f)
                curveTo(4f, 7.46f, 6.46f, 5f, 9.5f, 5f)
                curveTo(12.54f, 5f, 15f, 7.46f, 15f, 9.5f)
                curveTo(15f, 11.54f, 12.54f, 14f, 9.5f, 14f)
                close()
            }
        }.build()
    }

    /** 分享：Material 风格面性图标（三个节点 + 连线），与搜索/筛选风格统一 */
    val Share: ImageVector by lazy {
        ImageVector.Builder("Share", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(18f, 16.08f)
                curveTo(17.31f, 16.08f, 16.71f, 16.35f, 16.26f, 16.77f)
                lineTo(8.91f, 12.27f)
                curveTo(8.96f, 12.02f, 9f, 11.76f, 9f, 11.5f)
                curveTo(9f, 11.24f, 8.96f, 10.98f, 8.91f, 10.73f)
                lineTo(16.26f, 6.23f)
                curveTo(16.71f, 6.65f, 17.31f, 6.92f, 18f, 6.92f)
                curveTo(19.66f, 6.92f, 21f, 5.58f, 21f, 3.92f)
                curveTo(21f, 2.26f, 19.66f, 0.92f, 18f, 0.92f)
                curveTo(16.34f, 0.92f, 15f, 2.26f, 15f, 3.92f)
                curveTo(15f, 4.18f, 15.04f, 4.44f, 15.09f, 4.69f)
                lineTo(7.74f, 9.19f)
                curveTo(7.29f, 8.77f, 6.69f, 8.5f, 6f, 8.5f)
                curveTo(4.34f, 8.5f, 3f, 9.84f, 3f, 11.5f)
                curveTo(3f, 13.16f, 4.34f, 14.5f, 6f, 14.5f)
                curveTo(6.69f, 14.5f, 7.29f, 14.23f, 7.74f, 13.81f)
                lineTo(15.09f, 18.31f)
                curveTo(15.04f, 18.56f, 15f, 18.82f, 15f, 19.08f)
                curveTo(15f, 20.74f, 16.34f, 22.08f, 18f, 22.08f)
                curveTo(19.66f, 22.08f, 21f, 20.74f, 21f, 19.08f)
                curveTo(21f, 17.42f, 19.66f, 16.08f, 18f, 16.08f)
                close()
            }
        }.build()
    }

    /** 删除/清空：Material 风格面性垃圾桶，与搜索/筛选风格统一 */
    val Delete: ImageVector by lazy {
        ImageVector.Builder("Delete", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 19f)
                curveTo(6f, 20.1f, 6.9f, 21f, 8f, 21f)
                lineTo(16f, 21f)
                curveTo(17.1f, 21f, 18f, 20.1f, 18f, 19f)
                lineTo(18f, 7f)
                lineTo(6f, 7f)
                lineTo(6f, 19f)
                close()
                moveTo(19f, 4f)
                lineTo(15.5f, 4f)
                lineTo(14.5f, 3f)
                lineTo(9.5f, 3f)
                lineTo(8.5f, 4f)
                lineTo(5f, 4f)
                lineTo(5f, 6f)
                lineTo(19f, 6f)
                lineTo(19f, 4f)
                close()
            }
        }.build()
    }

    val Settings: ImageVector by lazy {
        ImageVector.Builder("Settings", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(19.14f, 12.94f); curveTo(19.18f, 12.64f, 19.2f, 12.33f, 19.2f, 12f)
                curveTo(19.2f, 11.68f, 19.18f, 11.37f, 19.13f, 11.06f); lineTo(21.16f, 9.48f)
                curveTo(21.34f, 9.34f, 21.39f, 9.07f, 21.28f, 8.87f); lineTo(19.36f, 5.55f)
                curveTo(19.24f, 5.33f, 18.99f, 5.26f, 18.77f, 5.34f); lineTo(16.38f, 6.3f)
                curveTo(15.88f, 5.92f, 15.35f, 5.6f, 14.76f, 5.36f); lineTo(14.4f, 2.82f)
                curveTo(14.36f, 2.58f, 14.16f, 2.41f, 13.92f, 2.41f); lineTo(10.08f, 2.41f)
                curveTo(9.84f, 2.41f, 9.65f, 2.58f, 9.61f, 2.82f); lineTo(9.25f, 5.36f)
                curveTo(8.66f, 5.6f, 8.13f, 5.92f, 7.63f, 6.3f); lineTo(5.24f, 5.34f)
                curveTo(5.02f, 5.26f, 4.77f, 5.33f, 4.65f, 5.55f); lineTo(2.73f, 8.87f)
                curveTo(2.62f, 9.07f, 2.67f, 9.34f, 2.85f, 9.48f); lineTo(4.88f, 11.06f)
                curveTo(4.83f, 11.37f, 4.8f, 11.68f, 4.8f, 12f); curveTo(4.8f, 12.32f, 4.83f, 12.63f, 4.88f, 12.94f)
                lineTo(2.85f, 14.52f); curveTo(2.67f, 14.66f, 2.62f, 14.93f, 2.73f, 15.13f); lineTo(4.65f, 18.45f)
                curveTo(4.77f, 18.67f, 5.02f, 18.74f, 5.24f, 18.66f); lineTo(7.63f, 17.7f)
                curveTo(8.13f, 18.08f, 8.66f, 18.4f, 9.25f, 18.64f); lineTo(9.61f, 21.18f)
                curveTo(9.65f, 21.42f, 9.84f, 21.59f, 10.08f, 21.59f); lineTo(13.92f, 21.59f)
                curveTo(14.16f, 21.59f, 14.36f, 21.42f, 14.4f, 21.18f); lineTo(14.76f, 18.64f)
                curveTo(15.35f, 18.4f, 15.88f, 18.08f, 16.38f, 17.7f); lineTo(18.77f, 18.66f)
                curveTo(18.99f, 18.74f, 19.24f, 18.67f, 19.36f, 18.45f); lineTo(21.28f, 15.13f)
                curveTo(21.39f, 14.93f, 21.34f, 14.66f, 21.16f, 14.52f); close()
                moveTo(12f, 15.6f); curveTo(10.02f, 15.6f, 8.4f, 13.98f, 8.4f, 12f)
                curveTo(8.4f, 10.02f, 10.02f, 8.4f, 12f, 8.4f); curveTo(13.98f, 8.4f, 15.6f, 10.02f, 15.6f, 12f)
                curveTo(15.6f, 13.98f, 13.98f, 15.6f, 12f, 15.6f); close()
            }
        }.build()
    }
}
