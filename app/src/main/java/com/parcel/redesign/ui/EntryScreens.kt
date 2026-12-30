package com.parcel.redesign.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.dialog.YesNoDialog
import com.moriafly.salt.ui.icons.Back
import com.moriafly.salt.ui.icons.SaltIcons
import com.moriafly.salt.ui.popup.PopupActionMenu
import com.moriafly.salt.ui.popup.popupMenuAnchor
import com.moriafly.salt.ui.popup.rememberPopupMenuAnchor
import com.moriafly.salt.ui.screen.ScreenCard
import com.parcel.redesign.data.*
import com.parcel.redesign.ui.AddressEditField
import com.parcel.redesign.util.*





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
            val ts = System.currentTimeMillis()
            val id = "custom_$ts"
            val code = editCode.trim()
            val address = editAddress.trim()
            val locker = editLocker.trim()
            val compartment = editCompartment.trim()
            // 仅填写取件码和地址、未粘贴短信原文时，生成一段可读的模拟短信正文，
            // 保证首页长按「查看原短信」有文字可看；解析结果仍由 saveEdit 按 id 覆盖
            val body = sms.trim().ifBlank {
                buildString {
                    append("取件地址：").append(address).append("；取件码：").append(code)
                    if (locker.isNotBlank()) append("，").append(locker).append("号柜")
                    if (compartment.isNotBlank()) append("，").append(compartment).append("格口")
                    append("。")
                }
            }
            Store.addCustomSms(context, SmsModelJson(id, body, ts))
            // 保存用户编辑后的解析结果，按短信 id 覆盖
            Store.saveEdit(context, id, ParseEdit(code, address, locker, compartment))
            Store.addLog(context, "手动添加取件码: $code")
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
            // 手工添加的短信 id 以 custom_ 开头，在解析成功列表中标注来源
            val tag = if (d.sms.id.startsWith("custom_")) "【手工添加】 " else ""
            SmsRecordRow(
                key = "s_${d.sms.id}_${d.sms.timestamp}",
                body = d.sms.body,
                meta = "$tag${d.address} · ${d.code} · ${dateToString(d.sms.timestamp)}",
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
                                else if (tab == 0) "授权短信权限后会自动解析取件短信" else "所有短信均解析成功",
                            arrowType = ItemArrowType.None)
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
        ItemOuterTitle(text = "解析规则")
        ScreenCard {
            Item(onClick = { onEditRule("", "", "") }, text = "添加解析规则", sub = "从短信中提取取件码/地址，生成解析规则")
        }
        ItemOuterTitle(text = "已添加的规则")
        ScreenCard {
            if (rules.isEmpty()) {
                Item(onClick = {}, text = "暂无已添加规则", sub = "点击上方「添加解析规则」生成", arrowType = ItemArrowType.None)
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
                Item(onClick = {}, text = "暂无忽略关键词", sub = null, arrowType = ItemArrowType.None)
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
        ItemOuterTitle(text = "地址列表")
        ScreenCard {
            if (allAddresses.isEmpty()) {
                Item(onClick = {}, text = "暂无地址", sub = "解析出取件码后会显示在这里", arrowType = ItemArrowType.None)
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
        // 软件图标：牛皮纸箱（与应用桌面图标一致），无底色，直接放大展示
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(com.parcel.redesign.R.drawable.ic_launcher_foreground_hara),
                contentDescription = "Parcel 图标",
                modifier = Modifier.size(144.dp)
            )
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
            // 行内「shareven/parcel」蓝色可点击并跳转到原项目仓库
            val intro = buildAnnotatedString {
                append("基于 ")
                pushStringAnnotation(tag = "URL", annotation = "https://github.com/shareven/parcel")
                withStyle(style = SpanStyle(color = colors.highlight)) {
                    append("shareven/parcel")
                }
                pop()
                append(" 重构，以 SaltUI 重新设计界面。本地自动解析取件短信、按地址聚合，取件码一目了然。")
            }
            ClickableText(
                text = intro,
                style = TextStyle(
                    fontSize = TypeScale.main,
                    color = colors.text.copy(alpha = 0.75f),
                    lineHeight = 26.sp
                ),
                onClick = { offset ->
                    intro.getStringAnnotations(tag = "URL", start = offset, end = offset)
                        .firstOrNull()?.let { openUrl(context, it.item) }
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "支持主题跟随、长辈模式与多种排序显示，提供桌面小组件与 Live Update 实况动态（小米超级岛、OPPO 流体云），及本地与 WebDAV 备份。数据仅在本机处理，免费、开源、无广告、不联网。",
                fontSize = TypeScale.main, color = colors.text.copy(alpha = 0.75f), lineHeight = 26.sp
            )
        }
        Spacer(modifier = Modifier.height(28.dp))
    }
}
