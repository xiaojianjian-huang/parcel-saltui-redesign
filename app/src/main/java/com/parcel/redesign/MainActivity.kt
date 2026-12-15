package com.parcel.redesign

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
        setContent { ParcelApp() }
    }
}

/* ---------------- 主题状态 ---------------- */
enum class AppThemeMode { LIGHT, DARK, SYSTEM }

@Composable
fun ParcelApp() {
    var themeMode by remember { mutableStateOf(AppThemeMode.SYSTEM) }
    var elderMode by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf("默认排序") }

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
                Screen.Home -> HomeScreen(nav = nav, baseText = baseText, subText = subText)
                Screen.Settings -> SettingsScreen(
                    nav = nav,
                    themeMode = themeMode, onThemeModeChange = { themeMode = it },
                    sortMode = sortMode, onSortModeChange = { sortMode = it },
                    elderMode = elderMode, onToggleElder = { elderMode = !elderMode },
                    baseText = baseText, subText = subText
                )
                Screen.Add -> AddScreen(nav)
                Screen.Sms -> SmsScreen(nav)
                Screen.Rules -> RulesScreen(nav)
                Screen.Address -> AddressScreen(nav)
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

/* ---------------- 数据 ---------------- */
data class CodeItem(val num: String, val time: String, val picked: Boolean, val stay: String? = null)
data class AddressGroup(val name: String, val codes: List<CodeItem>)

val demoGroups = listOf(
    AddressGroup("3号快递柜", listOf(
        CodeItem("21645037", "02-22 14:30", false, "3 小时"),
        CodeItem("56041959", "02-27 14:35", true),
        CodeItem("64151208", "02-24 19:33", false, "1 小时"),
        CodeItem("95941730", "02-22 14:12", true)
    )),
    AddressGroup("4号柜", listOf(
        CodeItem("16913365", "02-27 22:28", true),
        CodeItem("52602804", "02-24 19:29", false, "30 分钟")
    )),
    AddressGroup("5号柜", listOf(
        CodeItem("57391017", "02-25 13:01", false, "2 小时")
    )),
    AddressGroup("1号柜", listOf(
        CodeItem("44588456", "02-24 16:41", false, "4 小时")
    ))
)

val qrOptions = listOf("拼多多取件码", "拼多多身份码", "淘宝身份码")
val filterOptions = listOf("全部", "近 3 天", "近 7 天", "近 30 天", "仅未取件")

/* ---------------- 首页 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun HomeScreen(
    nav: NavController,
    baseText: androidx.compose.ui.unit.TextUnit,
    subText: androidx.compose.ui.unit.TextUnit
) {
    val colors = SaltTheme.colors
    var showQr by remember { mutableStateOf(false) }
    var showFilter by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("全部") }
    var qrChoice by remember { mutableStateOf("拼多多取件码") }
    val filterAnchor = rememberPopupMenuAnchor()
    val qrAnchor = rememberPopupMenuAnchor()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
        ) {
            // 大标题 + 副标题（图标移到其下方）
            Column(modifier = Modifier.padding(start = SaltTheme.dimens.padding, end = SaltTheme.dimens.padding, top = 16.dp)) {
                Text("取件码", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = colors.text)
                val pending = demoGroups.sumOf { g -> g.codes.count { !it.picked } }
                Text(
                    "${demoGroups.size} 个地址 · $pending 条待取件 · 筛选：$filter",
                    fontSize = subText, color = colors.subText, modifier = Modifier.padding(top = 6.dp)
                )
            }

            // 三个图标：左筛选，右二维码 + 设置（位于标题下方）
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

            demoGroups.forEach { group ->
                ScreenCard(modifier = Modifier.padding(horizontal = 0.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { }
                            .padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(26.dp).clip(RoundedCornerShape(50)).background(colors.subBackground),
                            contentAlignment = Alignment.Center
                        ) { Text("+", color = colors.text, fontSize = 18.sp) }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(group.name, fontWeight = FontWeight.Bold, fontSize = baseText, color = colors.text, modifier = Modifier.weight(1f))
                        Text("${group.codes.size}", fontSize = subText, color = colors.subText)
                        Spacer(modifier = Modifier.width(10.dp))
                        androidx.compose.material3.Icon(SaltIcons.Check, "标记已取件", tint = colors.subText, modifier = Modifier.size(22.dp))
                    }
                    val sorted = group.codes.sortedBy { it.picked }
                    sorted.forEachIndexed { idx, code ->
                        if (idx > 0) {
                            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding)
                                .height(1.dp).background(colors.stroke))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { }
                                .padding(horizontal = SaltTheme.dimens.padding, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                code.num, fontSize = 20.sp,
                                fontWeight = if (code.picked) FontWeight.Medium else FontWeight.ExtraBold,
                                color = if (code.picked) colors.subText else colors.text,
                                textDecoration = if (code.picked) TextDecoration.LineThrough else null
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(code.time, fontSize = subText, color = colors.subText)
                                if (!code.picked && code.stay != null) {
                                    Text("已滞留 ${code.stay}", fontSize = 11.sp, color = colors.warning, modifier = Modifier.padding(top = 3.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }

        // 首页筛选：迷你弹窗
        PopupActionMenu(
            expanded = showFilter,
            onDismissRequest = { showFilter = false },
            anchor = filterAnchor
        ) {
            filterOptions.forEach { opt ->
                radioItem(
                    text = { Text(opt, color = SaltTheme.colors.text) },
                    selected = filter == opt,
                    onClick = { filter = opt; showFilter = false }
                )
            }
        }

        // 电商取件码：迷你弹窗（替换原底部 sheet）
        PopupActionMenu(
            expanded = showQr,
            onDismissRequest = { showQr = false },
            anchor = qrAnchor
        ) {
            qrOptions.forEach { opt ->
                radioItem(
                    text = { Text(opt, color = SaltTheme.colors.text) },
                    selected = qrChoice == opt,
                    onClick = { qrChoice = opt; showQr = false }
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
    themeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit,
    sortMode: String,
    onSortModeChange: (String) -> Unit,
    elderMode: Boolean,
    onToggleElder: () -> Unit,
    baseText: androidx.compose.ui.unit.TextUnit,
    subText: androidx.compose.ui.unit.TextUnit
) {
    val colors = SaltTheme.colors
    var cabinet by remember { mutableStateOf(true) }
    var slot by remember { mutableStateOf(false) }
    var keepTime by remember { mutableStateOf(true) }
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
                ItemSwitcher(state = cabinet, onChange = { cabinet = it }, text = "优先显示柜号", sub = "地址栏优先显示快递柜编号，如「1号柜」")
                ItemSwitcher(state = slot, onChange = { slot = it }, text = "格口显示", sub = "单独显示存放格口编号")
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
                ItemSwitcher(state = keepTime, onChange = { keepTime = it }, text = "快件滞留时间", sub = "以小时为单位显示快件已到达时长")
                ItemSwitcher(state = elderMode, onChange = { onToggleElder() }, text = "长辈模式", sub = "放大字体、简化动画，方便长辈使用")
            }

            ItemOuterTitle(text = "来源与规则")
            ScreenCard {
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
                Item(onClick = { nav.go(Screen.About) }, text = "项目简介", sub = "版本 1.0.71 · 免费开源无广告")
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
fun AddScreen(nav: NavController) {
    val colors = SaltTheme.colors
    var sms by remember { mutableStateOf(TextFieldValue("")) }
    val codeMatch = Regex("(\\d{4,}[-—]?\\d*)").find(sms.text)
    val parsedCode = codeMatch?.value ?: "—"
    val parsedAddr = if (sms.text.contains("快递柜")) "快递柜" else if (sms.text.contains("驿站")) "驿站" else "—"
    var saved by remember { mutableStateOf(false) }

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
        ItemOuterTitle(text = "解析结果（可手动修改）")
        ScreenCard {
            ItemValue(text = "取件码", sub = parsedCode)
            ItemValue(text = "取件地址", sub = parsedAddr)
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
                    .background(if (saved) colors.subBackground else colors.highlight).clickable { if (sms.text.isNotBlank()) { saved = true } },
                contentAlignment = Alignment.Center
            ) { Text(if (saved) "已保存 ✓" else "保存", color = if (saved) colors.text else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/* ---------------- 二级页：短信识别记录 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun SmsScreen(nav: NavController) {
    val colors = SaltTheme.colors
    var tab by remember { mutableStateOf(0) }
    val okList = listOf(
        "【菜鸟驿站】取件码 5-3-8021，3号快递柜" to "今天 14:30",
        "【丰巢】取件码 56041959，4号柜" to "昨天 19:35",
        "【菜鸟驿站】取件码 64151208，3号快递柜" to "02-24 19:33"
    )
    val badList = listOf(
        "【营销活动】全场五折，快来抢购" to "今天 10:12",
        "【验证码】您的验证码为 8823" to "昨天 08:20"
    )
    SubPage("短信识别记录", nav) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp)) {
            listOf("解析成功 12", "解析失败 2").forEachIndexed { idx, label ->
                Box(
                    modifier = Modifier.weight(1f).height(40.dp)
                        .clip(RoundedCornerShape(if (idx == 0) 12.dp else 12.dp))
                        .background(if (tab == idx) colors.highlight else colors.subBackground)
                        .clickable { tab = idx },
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (tab == idx) Color.White else colors.subText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        val list = if (tab == 0) okList else badList
        ItemOuterTitle(text = if (tab == 0) "成功解析" else "未能解析")
        ScreenCard {
            list.forEachIndexed { idx, (text, time) ->
                if (idx > 0) Box(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding).height(1.dp).background(colors.stroke))
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp)) {
                    Text(text, fontSize = 14.sp, color = colors.text, maxLines = 2)
                    Text(time, fontSize = 12.sp, color = colors.subText, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/* ---------------- 二级页：规则列表 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun RulesScreen(nav: NavController) {
    val colors = SaltTheme.colors
    var r1 by remember { mutableStateOf(true) }
    var r2 by remember { mutableStateOf(true) }
    var r3 by remember { mutableStateOf(true) }
    var keyword by remember { mutableStateOf(TextFieldValue("")) }
    var keywords by remember { mutableStateOf(listOf("营销活动")) }
    SubPage("规则列表", nav) {
        ItemOuterTitle(text = "我的规则")
        ScreenCard {
            ItemSwitcher(state = r1, onChange = { r1 = it }, text = "取件码纯数字（8 位）", sub = "匹配「取件码 12345678」")
            ItemSwitcher(state = r2, onChange = { r2 = it }, text = "柜号-格口格式", sub = "匹配「5-3-8021」")
            ItemSwitcher(state = r3, onChange = { r3 = it }, text = "拼多多身份码", sub = "匹配拼多多取件通知")
        }
        ItemOuterTitle(text = "忽略关键词")
        ScreenCard {
            keywords.forEach { Item(onClick = {}, text = it, sub = "含该关键词的短信不解析") }
            TextField(
                value = keyword, onValueChange = { keyword = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 8.dp),
                singleLine = true,
                placeholder = { Text("输入关键词后点右侧添加", color = colors.subText, fontSize = 14.sp) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.subBackground, unfocusedContainerColor = colors.subBackground,
                    focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                    cursorColor = colors.highlight, focusedIndicatorColor = colors.highlight, unfocusedIndicatorColor = colors.stroke
                )
            )
            Item(onClick = { if (keyword.text.isNotBlank()) { keywords = keywords + keyword.text; keyword = TextFieldValue("") } }, text = "＋ 添加关键词", sub = null)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/* ---------------- 二级页：地址显示自定义 ---------------- */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AddressScreen(nav: NavController) {
    val colors = SaltTheme.colors
    SubPage("地址显示自定义", nav) {
        ItemOuterTip(text = "重命名地址，或把多个地址归入同一标签统一显示。")
        ItemOuterTitle(text = "地址列表")
        ScreenCard {
            Item(onClick = {}, text = "3号快递柜", sub = "2 条取件码")
            Item(onClick = {}, text = "4号柜", sub = "1 条取件码")
            Item(onClick = {}, text = "5号柜", sub = "1 条取件码")
            Item(onClick = {}, text = "1号柜", sub = "1 条取件码")
        }
        ItemOuterTitle(text = "合并地址")
        ScreenCard {
            Item(onClick = {}, text = "合并为「小区驿站」", sub = "将 5号柜、1号柜 归入同一标签")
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
            Text("v1.0.71", fontSize = 12.sp, color = colors.subText, modifier = Modifier.padding(top = 4.dp))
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
