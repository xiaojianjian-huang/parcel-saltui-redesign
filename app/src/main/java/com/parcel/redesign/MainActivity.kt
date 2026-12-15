package com.parcel.redesign

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.parcel.redesign.data.*
import com.parcel.redesign.util.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.popup.PopupActionMenu
import com.moriafly.salt.ui.popup.PopupMenuItem
import com.moriafly.salt.ui.popup.popupMenuAnchor
import com.moriafly.salt.ui.popup.rememberPopupMenuAnchor
import com.moriafly.salt.ui.screen.ScreenCard
import com.moriafly.salt.ui.icons.SaltIcons
import com.moriafly.salt.ui.icons.Check
import com.moriafly.salt.ui.icons.ArrowBack

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ParcelApp(context = this) }
    }
}

/* ---------------- 主题状态 ---------------- */
enum class AppThemeMode { LIGHT, DARK, SYSTEM }

@Composable
fun ParcelApp(context: Context) {
    var themeMode by remember {
        mutableStateOf(when (Store.getStr(context, "theme", "SYSTEM")) {
            "LIGHT" -> AppThemeMode.LIGHT; "DARK" -> AppThemeMode.DARK; else -> AppThemeMode.SYSTEM
        })
    }
    var elderMode by remember { mutableStateOf(Store.getBool(context, "elder", false)) }
    var sortMode by remember { mutableStateOf(Store.getStr(context, "sort", "默认排序")) }
    var cabinet by remember { mutableStateOf(Store.getBool(context, "prefer_locker", true)) }
    var slot by remember { mutableStateOf(Store.getBool(context, "show_compartment", true)) }
    var keepTime by remember { mutableStateOf(Store.getBool(context, "show_stay", true)) }

    var hasSmsPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasSmsPermission = granted
        Toast.makeText(context, if (granted) "已获得短信读取权限" else "未授权，将只显示手动添加的取件信息", Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(Unit) {
        if (!hasSmsPermission) permissionLauncher.launch(Manifest.permission.READ_SMS)
    }

    // 真实数据：版本计数触发刷新
    var dataVersion by remember { mutableIntStateOf(0) }
    val result = remember(dataVersion, hasSmsPermission) {
        Repository.loadProcessResult(context)
    }
    fun refresh() { dataVersion++ }
    if (dataVersion == 0 && result.parcels.isNotEmpty()) { /* 初次加载完成 */ }

    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
        AppThemeMode.SYSTEM -> systemDark
    }

    val baseText = if (elderMode) 20.sp else 16.sp
    val subText = if (elderMode) 15.sp else 12.sp

    SaltTheme(configs = SaltConfigs.default(isDarkTheme = isDark)) {
        val colors = SaltTheme.colors
        val nav = remember { NavController() }
        var current by nav.current

        Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
            when (current) {
                Screen.Home -> HomeScreen(
                    nav = nav, context = context, baseText = baseText, subText = subText,
                    result = result, sortMode = sortMode, showStay = keepTime,
                    showCompartment = slot, showCabinet = cabinet, onRefresh = { refresh() }
                )
                Screen.Settings -> SettingsScreen(
                    nav = nav, context = context,
                    themeMode = themeMode, onThemeModeChange = {
                        themeMode = it; Store.saveStr(context, "theme", it.name)
                    },
                    sortMode = sortMode, onSortModeChange = {
                        sortMode = it; Store.saveStr(context, "sort", it)
                    },
                    elderMode = elderMode, onToggleElder = {
                        elderMode = !elderMode; Store.saveBool(context, "elder", elderMode)
                    },
                    cabinet = cabinet, onCabinet = { cabinet = it; Store.saveBool(context, "prefer_locker", it) },
                    slot = slot, onSlot = { slot = it; Store.saveBool(context, "show_compartment", it) },
                    keepTime = keepTime, onKeepTime = { keepTime = it; Store.saveBool(context, "show_stay", it) },
                    hasPermission = hasSmsPermission,
                    onRequestPermission = { permissionLauncher.launch(Manifest.permission.READ_SMS) },
                    baseText = baseText, subText = subText
                )
                Screen.Add -> AddScreen(nav, context, onSaved = { refresh() })
                Screen.Sms -> SmsScreen(nav, result = result)
                Screen.Rules -> RulesScreen(nav, context, onChanged = { refresh() })
                Screen.Address -> AddressScreen(nav, context, result = result, onChanged = { refresh() })
                Screen.About -> AboutScreen(nav)
            }
        }
    }
}

/* ---------------- 导航 ---------------- */
enum class Screen { Home, Settings, Add, Sms, Rules, Address, About }

class NavController {
    var current = mutableStateOf<Screen>(Screen.Home)
    fun go(s: Screen) { current.value = s }
    fun back() { current.value = Screen.Home }
}

val qrOptions = listOf("拼多多取件码", "拼多多身份码", "淘宝身份码")
val filterOptions = listOf("全部", "近 3 天", "近 7 天", "近 30 天", "仅未取件")

/* ---------------- 首页 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun HomeScreen(
    nav: NavController,
    context: Context,
    baseText: androidx.compose.ui.unit.TextUnit,
    subText: androidx.compose.ui.unit.TextUnit,
    result: ProcessResult,
    sortMode: String,
    showStay: Boolean,
    showCompartment: Boolean,
    showCabinet: Boolean,
    onRefresh: () -> Unit
) {
    val colors = SaltTheme.colors
    var showQr by remember { mutableStateOf(false) }
    var showFilter by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(Store.getStr(context, "filter", "全部")) }
    var qrChoice by remember { mutableStateOf("拼多多取件码") }
    val filterAnchor = rememberPopupMenuAnchor()
    val qrAnchor = rememberPopupMenuAnchor()

    // 应用筛选 + 排序
    var groups = result.parcels.map { p ->
        var list = p.smsDataList.toList()
        if (filter == "仅未取件") list = list.filterNot { it.isCompleted }
        if (sortMode == "时间倒序") list = list.sortedByDescending { it.sms.timestamp }
        p.copy(smsDataList = list.toMutableList())
    }.filter { it.smsDataList.isNotEmpty() }
    if (filter == "仅未取件") groups = groups.filter { it.num > 0 }

    val pendingAll = result.parcels.sumOf { p -> p.smsDataList.count { !it.isCompleted } }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
        ) {
            Column(modifier = Modifier.padding(start = SaltTheme.dimens.padding, end = SaltTheme.dimens.padding, top = 16.dp)) {
                Text("取件码", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = colors.text)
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
                Box(
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50))
                        .popupMenuAnchor(qrAnchor)
                        .clickable { qrAnchor.open { showQr = true } },
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.Icon(AppIcons.QrCode, "电商取件码", tint = colors.text, modifier = Modifier.size(24.dp))
                }
                IconButton(icon = AppIcons.Settings, desc = "设置") { nav.go(Screen.Settings) }
            }

            if (groups.isEmpty()) {
                ItemOuterTip(text = "暂无取件码。授权短信读取权限后会自动解析取件短信，也可到「设置 → 添加取件信息」手动添加。")
            }

            groups.forEach { group ->
                ScreenCard(modifier = Modifier.padding(horizontal = 0.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(26.dp).clip(RoundedCornerShape(50)).background(colors.subBackground),
                            contentAlignment = Alignment.Center
                        ) { Text("+", color = colors.text, fontSize = 18.sp) }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(group.address, fontWeight = FontWeight.Bold, fontSize = baseText, color = colors.text, modifier = Modifier.weight(1f))
                        Text("${group.smsDataList.size}", fontSize = subText, color = colors.subText)
                    }
                    val sorted = group.smsDataList.sortedBy { it.isCompleted }
                    sorted.forEachIndexed { idx, data ->
                        if (idx > 0) {
                            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding)
                                .height(1.dp).background(colors.stroke))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    Repository.toggleCompleted(context, data.sms)
                                    Store.saveNote(context, data.sms.id, "")
                                    onRefresh()
                                }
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
                                if (showCompartment && data.compartmentNumber.isNotBlank()) {
                                    Text("格口 ${data.compartmentNumber}", fontSize = subText, color = colors.subText)
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(dateToString(data.sms.timestamp), fontSize = subText, color = colors.subText)
                                if (!data.isCompleted && showStay) {
                                    Text("已滞留 ${stayDuration(data.sms.timestamp)}", fontSize = 11.sp, color = colors.warning, modifier = Modifier.padding(top = 3.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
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
                        showFilter = false
                        onRefresh()
                    }
                )
            }
        }

        // 电商取件码入口：迷你弹窗（跳转第三方 App）
        PopupActionMenu(
            expanded = showQr,
            onDismissRequest = { showQr = false },
            anchor = qrAnchor
        ) {
            val qrTargets = listOf("拼多多取件码" to "com.xunmeng.pinduoduo", "拼多多身份码" to "com.xunmeng.pinduoduo", "淘宝身份码" to "com.taobao.taobao")
            qrTargets.indices.forEach { i ->
                val label = qrTargets[i].first
                val pkg = qrTargets[i].second
                radioItem(
                    text = { Text(label, color = SaltTheme.colors.text) },
                    selected = qrChoice == label,
                    onClick = {
                        qrChoice = label; showQr = false
                        try {
                            val intent = context.packageManager.getLaunchIntentForPackage(pkg)
                            if (intent != null) context.startActivity(intent)
                            else Toast.makeText(context, "未安装 $pkg", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            Toast.makeText(context, "打开失败: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }
}

/* ---------------- 设置页（分组） ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun SettingsScreen(
    nav: NavController,
    context: Context,
    themeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit,
    sortMode: String,
    onSortModeChange: (String) -> Unit,
    elderMode: Boolean,
    onToggleElder: () -> Unit,
    cabinet: Boolean,
    onCabinet: (Boolean) -> Unit,
    slot: Boolean,
    onSlot: (Boolean) -> Unit,
    keepTime: Boolean,
    onKeepTime: (Boolean) -> Unit,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    baseText: androidx.compose.ui.unit.TextUnit,
    subText: androidx.compose.ui.unit.TextUnit
) {
    val colors = SaltTheme.colors
    var ecomHome by remember { mutableStateOf(true) }
    var layout by remember { mutableStateOf("纵向布局") }
    var hide by remember { mutableStateOf("10 分钟后") }

    val themeModes = listOf(
        AppThemeMode.DARK to "深色模式",
        AppThemeMode.LIGHT to "浅色模式",
        AppThemeMode.SYSTEM to "跟随系统"
    )
    val themeValue = themeModes.first { it.first == themeMode }.second

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable { nav.back() }, contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(SaltIcons.ArrowBack, "返回", tint = colors.text)
                }
                Text("设置", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.text, modifier = Modifier.padding(start = 8.dp))
            }

            ItemOuterTitle(text = "显示与布局")
            ScreenCard {
                ItemDropdown(text = "主题模式", value = themeValue, sub = "浅色、深色或跟随系统") {
                    themeModes.forEach { (mode, label) ->
                        PopupMenuItem(onClick = { onThemeModeChange(mode); state.dismiss() }, selected = themeMode == mode, text = label)
                    }
                }
                ItemSwitcher(state = cabinet, onChange = onCabinet, text = "优先显示柜号", sub = "地址栏优先显示快递柜编号，如「1号柜」")
                ItemSwitcher(state = slot, onChange = onSlot, text = "格口显示", sub = "单独显示存放格口编号")
                ItemDropdown(text = "地址显示方式", value = layout, sub = "取件码列表的排列方向") {
                    listOf("纵向布局", "横向布局").forEach { opt ->
                        PopupMenuItem(onClick = { layout = opt; state.dismiss() }, selected = layout == opt, text = opt)
                    }
                }
                Item(onClick = { nav.go(Screen.Address) }, text = "地址显示自定义", sub = "重命名地址，合并相同地址的取件码")
                ItemDropdown(text = "取件码排序方式", value = sortMode, sub = "首页取件码的排列顺序") {
                    listOf("默认排序", "时间倒序").forEach { opt ->
                        PopupMenuItem(onClick = { onSortModeChange(opt); state.dismiss() }, selected = sortMode == opt, text = opt)
                    }
                }
                ItemDropdown(text = "隐藏已取件记录", value = hide, sub = "已取件后多久从列表移除") {
                    listOf("从不", "立刻", "10 分钟后").forEach { opt ->
                        PopupMenuItem(onClick = { hide = opt; state.dismiss() }, selected = hide == opt, text = opt)
                    }
                }
                ItemSwitcher(state = keepTime, onChange = onKeepTime, text = "快件滞留时间", sub = "以小时为单位显示快件已到达时长")
                ItemSwitcher(state = elderMode, onChange = { onToggleElder() }, text = "长辈模式", sub = "放大字体、简化动画，方便长辈使用")
            }

            ItemOuterTitle(text = "来源与规则")
            ScreenCard {
                Item(
                    onClick = { if (!hasPermission) onRequestPermission() },
                    text = if (hasPermission) "短信读取权限" else "开启短信读取权限",
                    sub = if (hasPermission) "已授权 · 自动解析收件箱取件短信" else "未授权 · 点此授权后可自动解析取件短信"
                )
                Item(onClick = { nav.go(Screen.Add) }, text = "添加取件信息", sub = "粘贴短信，自动解析取件码与地址")
                Item(onClick = { nav.go(Screen.Sms) }, text = "短信识别记录", sub = "查看解析成功与失败的短信")
                Item(onClick = { nav.go(Screen.Rules) }, text = "规则列表", sub = "添加解析规则、管理忽略关键词")
                Item(onClick = { }, text = "第三方 App 信息监听", sub = "监听通知，自动保存取件码")
            }

            ItemOuterTitle(text = "电商取件码")
            ScreenCard {
                ItemSwitcher(state = ecomHome, onChange = { ecomHome = it }, text = "首页显示入口", sub = "在首页顶部显示二维码快捷入口")
                Item(onClick = { }, text = "淘宝身份码", sub = "打开淘宝出示身份码")
                Item(onClick = { }, text = "拼多多身份码", sub = "打开拼多多出示身份码")
                Item(onClick = { }, text = "拼多多取件码", sub = "打开拼多多查看取件码")
            }

            ItemOuterTitle(text = "关于")
            ScreenCard {
                Item(onClick = { nav.go(Screen.Sms) }, text = "运行日志", sub = "查看解析与运行记录")
                Item(onClick = { nav.go(Screen.About) }, text = "项目简介", sub = "版本 1.0 功能版 · 免费开源无广告")
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/* ---------------- 通用页面骨架 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun SubPage(title: String, nav: NavController, actions: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = SaltTheme.colors
    Column(modifier = Modifier.fillMaxSize().background(colors.background).statusBarsPadding()) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable { nav.back() }, contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(SaltIcons.ArrowBack, "返回", tint = colors.text)
            }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.text, modifier = Modifier.padding(start = 8.dp))
            Spacer(modifier = Modifier.weight(1f))
            actions?.invoke()
        }
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), content = content)
    }
}

/* ---------------- 二级页：添加取件信息 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AddScreen(nav: NavController, context: Context, onSaved: () -> Unit) {
    val colors = SaltTheme.colors
    var sms by remember { mutableStateOf(TextFieldValue("")) }
    var saved by remember { mutableStateOf(false) }

    val parser = remember { Repository.buildParser(context) }
    val parseResult = remember(sms.text) { if (sms.text.isNotBlank()) parser.parseSms(sms.text) else null }
    val parsedCode = parseResult?.code?.takeIf { it.isNotBlank() } ?: "—"
    val parsedAddr = parseResult?.address?.takeIf { it.isNotBlank() } ?: "—"

    SubPage("添加取件信息", nav) {
        ItemOuterTip(text = "粘贴取件短信后，实时查看解析结果，确认无误再保存。")
        ItemOuterTitle(text = "取件信息")
        ScreenCard {
            TextField(
                value = sms, onValueChange = { sms = it; saved = false },
                modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp),
                minLines = 4,
                placeholder = { Text("【菜鸟驿站】您的取件码 5-3-8021，地址：3号快递柜，请及时取件", color = colors.subText, fontSize = 14.sp) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.subBackground, unfocusedContainerColor = colors.subBackground,
                    focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                    cursorColor = colors.highlight, focusedIndicatorColor = colors.highlight,
                    unfocusedIndicatorColor = colors.stroke
                )
            )
        }
        ItemOuterTitle(text = "解析结果（实时）")
        ScreenCard {
            ItemValue(text = "取件码", sub = parsedCode)
            ItemValue(text = "取件地址", sub = parsedAddr)
            ItemValue(text = "柜号 / 格口", sub = listOfNotNull(
                parseResult?.lockerNumber?.takeIf { it.isNotBlank() },
                parseResult?.compartmentNumber?.takeIf { it.isNotBlank() }
            ).joinToString(" / ").ifBlank { "—" })
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(16.dp))
                    .background(colors.subBackground).clickable { nav.back() },
                contentAlignment = Alignment.Center
            ) { Text("取消", color = colors.text, fontSize = 16.sp) }
            Box(
                modifier = Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (saved) colors.subBackground else colors.highlight)
                    .clickable {
                        if (parseResult?.success == true && !saved) {
                            Store.addCustomSms(
                                context,
                                SmsModelJson("custom_${System.currentTimeMillis()}", sms.text.trim(), System.currentTimeMillis())
                            )
                            Store.addLog(context, "手动添加取件码: ${parseResult.code}")
                            saved = true
                            onSaved()
                        } else if (sms.text.isNotBlank() && parseResult?.success != true) {
                            Toast.makeText(context, "未能解析出取件码与地址，请检查短信内容", Toast.LENGTH_SHORT).show()
                        }
                    },
                contentAlignment = Alignment.Center
            ) { Text(if (saved) "已保存 ✓" else "保存", color = if (saved) colors.text else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/* ---------------- 二级页：短信识别记录 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun SmsScreen(nav: NavController, context: Context? = null, result: ProcessResult) {
    val colors = SaltTheme.colors
    var tab by remember { mutableStateOf(0) }
    SubPage("短信识别记录", nav) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp)) {
            listOf("解析成功 ${result.successful.size}", "解析失败 ${result.failed.size}").forEachIndexed { idx, label ->
                Box(
                    modifier = Modifier.weight(1f).height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (tab == idx) colors.highlight else colors.subBackground)
                        .clickable { tab = idx },
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (tab == idx) Color.White else colors.subText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        if (tab == 0) {
            ItemOuterTitle(text = "成功解析")
            ScreenCard {
                val seen = mutableSetOf<String>()
                val items = result.successful.filter { seen.add(it.sms.id) }.take(30)
                if (items.isEmpty()) {
                    Item(onClick = {}, text = "暂无记录", sub = "授权短信权限后会自动解析取件短信")
                }
                items.forEachIndexed { idx, d ->
                    if (idx > 0) Box(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding).height(1.dp).background(colors.stroke))
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp)) {
                        Text(d.sms.body, fontSize = 14.sp, color = colors.text, maxLines = 2)
                        Text("${d.address} · ${d.code} · ${dateToString(d.sms.timestamp)}", fontSize = 12.sp, color = colors.subText, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        } else {
            ItemOuterTitle(text = "未能解析")
            ScreenCard {
                val items = result.failed.take(30)
                if (items.isEmpty()) {
                    Item(onClick = {}, text = "暂无记录", sub = "所有短信都已成功解析")
                }
                items.forEachIndexed { idx, sms ->
                    if (idx > 0) Box(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding).height(1.dp).background(colors.stroke))
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp)) {
                        Text(sms.body, fontSize = 14.sp, color = colors.text, maxLines = 2)
                        Text(dateToString(sms.timestamp), fontSize = 12.sp, color = colors.subText, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/* ---------------- 二级页：规则列表 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun RulesScreen(nav: NavController, context: Context, onChanged: () -> Unit) {
    val colors = SaltTheme.colors
    var preferLocker by remember { mutableStateOf(Store.getBool(context, "prefer_locker", true)) }
    var keyword by remember { mutableStateOf(TextFieldValue("")) }
    var keywords by remember { mutableStateOf(Store.getSet(context, "ignoreKeywords").toList().sorted()) }
    var codeKeyword by remember { mutableStateOf(TextFieldValue("")) }

    SubPage("规则列表", nav) {
        ItemOuterTip(text = "内置规则可解析常见快递柜、驿站取件短信；忽略关键词命中后将跳过该短信。")
        ItemOuterTitle(text = "内置规则开关")
        ScreenCard {
            ItemSwitcher(
                state = preferLocker,
                onChange = {
                    preferLocker = it
                    Store.saveBool(context, "prefer_locker", it)
                    onChanged()
                },
                text = "优先匹配快递柜地址",
                sub = "优先把「N号柜」识别为取件地址"
            )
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
            TextField(
                value = keyword, onValueChange = { keyword = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 8.dp),
                singleLine = true,
                placeholder = { Text("如「营销活动」，输入后点下方添加", color = colors.subText, fontSize = 14.sp) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.subBackground, unfocusedContainerColor = colors.subBackground,
                    focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                    cursorColor = colors.highlight, focusedIndicatorColor = colors.highlight, unfocusedIndicatorColor = colors.stroke
                )
            )
            Item(onClick = {
                if (keyword.text.isNotBlank()) {
                    Store.addToSet(context, "ignoreKeywords", keyword.text.trim())
                    keywords = Store.getSet(context, "ignoreKeywords").toList().sorted()
                    keyword = TextFieldValue("")
                    onChanged()
                }
            }, text = "＋ 添加关键词", sub = null)
        }
        ItemOuterTitle(text = "自定义取件码关键词")
        ScreenCard {
            ItemOuterTip(text = "当内置规则识别不出时，可添加短信里的关键词（如「取件口令」）辅助解析。")
            TextField(
                value = codeKeyword, onValueChange = { codeKeyword = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 8.dp),
                singleLine = true,
                placeholder = { Text("输入自定义关键词", color = colors.subText, fontSize = 14.sp) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.subBackground, unfocusedContainerColor = colors.subBackground,
                    focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                    cursorColor = colors.highlight, focusedIndicatorColor = colors.highlight, unfocusedIndicatorColor = colors.stroke
                )
            )
            Item(onClick = {
                if (codeKeyword.text.isNotBlank()) {
                    Store.addToSet(context, "codeKeyword", codeKeyword.text.trim())
                    codeKeyword = TextFieldValue("")
                    Toast.makeText(context, "已添加关键词", Toast.LENGTH_SHORT).show()
                    onChanged()
                }
            }, text = "＋ 添加关键词", sub = null)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/* ---------------- 二级页：地址显示自定义 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AddressScreen(nav: NavController, context: Context, result: ProcessResult, onChanged: () -> Unit) {
    val colors = SaltTheme.colors
    var mappingTarget by remember { mutableStateOf<String?>(null) }
    var tagInput by remember { mutableStateOf(TextFieldValue("")) }

    // 所有出现的原始地址
    val allAddresses = remember(result) {
        result.successful.map { it.address }.distinct().sorted()
    }
    val mappings = remember { Store.getAddressMappings(context).toMutableMap() }

    SubPage("地址显示自定义", nav) {
        ItemOuterTip(text = "给地址起一个易记的标签，多个地址填同一标签即可合并显示。")
        ItemOuterTitle(text = "地址列表")
        ScreenCard {
            if (allAddresses.isEmpty()) {
                Item(onClick = {}, text = "暂无地址", sub = "解析出取件码后会显示在这里")
            }
            allAddresses.forEach { addr ->
                val tag = mappings[addr]
                Item(
                    onClick = { mappingTarget = addr; tagInput = TextFieldValue(tag ?: "") },
                    text = addr,
                    sub = if (tag.isNullOrBlank()) "点击设置显示标签" else "显示为：$tag（点击修改）"
                )
            }
        }

        if (mappingTarget != null) {
            ItemOuterTitle(text = "为「$mappingTarget」设置标签")
            ScreenCard {
                TextField(
                    value = tagInput, onValueChange = { tagInput = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 8.dp),
                    singleLine = true,
                    placeholder = { Text("输入显示名称，留空则恢复原地址", color = colors.subText, fontSize = 14.sp) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = colors.subBackground, unfocusedContainerColor = colors.subBackground,
                        focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                        cursorColor = colors.highlight, focusedIndicatorColor = colors.highlight, unfocusedIndicatorColor = colors.stroke
                    )
                )
                Item(onClick = {
                    val t = tagInput.text.trim()
                    if (t.isBlank()) Store.removeAddressMapping(context, mappingTarget!!)
                    else Store.saveAddressMapping(context, mappingTarget!!, t)
                    mappingTarget = null
                    onChanged()
                }, text = "保存标签", sub = null)
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/* ---------------- 二级页：关于 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AboutScreen(nav: NavController) {
    val colors = SaltTheme.colors
    SubPage("关于", nav) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(modifier = Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)).background(colors.highlight), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(AppIcons.QrCode, "Parcel", tint = Color.White, modifier = Modifier.size(44.dp))
            }
            Text("Parcel 取件码", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.text, modifier = Modifier.padding(top = 14.dp))
            Text("v1.0 功能版", fontSize = 12.sp, color = colors.subText, modifier = Modifier.padding(top = 4.dp))
        }
        ItemOuterTitle(text = "项目信息")
        ScreenCard {
            Item(onClick = {}, text = "项目简介", sub = "免费、开源、无广告、不联网，不收集任何个人信息")
            Item(onClick = {}, text = "开源地址", sub = "github.com/shareven/parcel")
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/* ---------------- 通用图标按钮 ---------------- */
@Composable
fun IconButton(icon: ImageVector, desc: String, filled: Boolean = false, onClick: () -> Unit) {
    val colors = SaltTheme.colors
    Box(modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable { onClick() }, contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(imageVector = icon, contentDescription = desc, tint = colors.text, modifier = Modifier.size(24.dp))
    }
}

/* ---------------- 图标（SaltUI 风格 24dp 填充） ---------------- */
private fun ImageVector.Builder.qrRect(x: Float, y: Float, w: Float, h: Float) {
    path(fill = SolidColor(Color.Black)) {
        moveTo(x, y); lineTo(x + w, y); lineTo(x + w, y + h); lineTo(x, y + h); close()
    }
}

object AppIcons {
    val Filter: ImageVector by lazy {
        ImageVector.Builder("Filter", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(3f, 5f); lineTo(21f, 5f); lineTo(21f, 7f); lineTo(3f, 7f); close()
                moveTo(6f, 11f); lineTo(18f, 11f); lineTo(18f, 13f); lineTo(6f, 13f); close()
                moveTo(10f, 17f); lineTo(14f, 17f); lineTo(14f, 19f); lineTo(10f, 19f); close()
            }
        }.build()
    }

    val QrCode: ImageVector by lazy {
        ImageVector.Builder("QrCode", 24.dp, 24.dp, 24f, 24f).apply {
            fun finder(x: Float, y: Float) {
                qrRect(x, y, 7f, 1f); qrRect(x, y + 6f, 7f, 1f)
                qrRect(x, y, 1f, 7f); qrRect(x + 6f, y, 1f, 7f)
                qrRect(x + 2f, y + 2f, 3f, 3f)
            }
            finder(2f, 2f); finder(15f, 2f); finder(2f, 15f)
            qrRect(11f, 2f, 2f, 2f); qrRect(11f, 6f, 2f, 2f); qrRect(13f, 9f, 2f, 2f)
            qrRect(10f, 11f, 2f, 2f); qrRect(15f, 11f, 2f, 2f); qrRect(19f, 11f, 2f, 2f)
            qrRect(11f, 15f, 2f, 2f); qrRect(15f, 15f, 2f, 2f); qrRect(19f, 15f, 2f, 2f)
            qrRect(11f, 19f, 2f, 2f); qrRect(16f, 19f, 2f, 2f); qrRect(20f, 19f, 2f, 2f)
            qrRect(6f, 11f, 2f, 2f); qrRect(6f, 15f, 2f, 2f)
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
