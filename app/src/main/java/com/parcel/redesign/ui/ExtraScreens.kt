package com.parcel.redesign.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.popup.PopupActionMenu
import com.moriafly.salt.ui.popup.popupMenuAnchor
import com.moriafly.salt.ui.popup.rememberPopupMenuAnchor
import com.moriafly.salt.ui.screen.ScreenCard
import com.parcel.redesign.NavController
import com.parcel.redesign.ClipboardPasteDialog
import com.parcel.redesign.ImeAwareInputDialog
import com.parcel.redesign.readClipboardText
import com.parcel.redesign.util.UiLog
import com.parcel.redesign.LabeledEdit
import com.parcel.redesign.LocalPageScrollState
import com.parcel.redesign.SingleLineItemEdit
import com.parcel.redesign.SubPage
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.Repository
import com.parcel.redesign.data.RuleForm
import com.parcel.redesign.data.Store
import java.util.regex.Pattern

/** 取件地址输入行：与「取件码」同字号的小标签 + 可编辑输入框 + 右侧下拉小箭头。
 *  点箭头弹出已有地址列表直接选择；输入框本身仍可手动输入。
 *  label/hint 对齐 SaltUI 的 LabeledEdit 排版，去掉多余说明文字。 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AddressEditField(
    context: Context,
    text: String,
    onChange: (String) -> Unit,
    hint: String = "",
    existingAddresses: List<String> = emptyList(),
    // 文案统一「换行」：换行键触发 onNewline（下一项/收键盘）
    focusRequester: FocusRequester? = null,
    onNewline: (() -> Unit)? = null,
    logTag: String = "取件地址"
) {
    val anchor = rememberPopupMenuAnchor()
    var expanded by remember { mutableStateOf(false) }
    val pageScroll = LocalPageScrollState.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val windowInfo = LocalWindowInfo.current
    // IME 高度是 @Composable 读取，用 rememberUpdatedState 让协程 lambda 拿到弹起后的最新值
    val imeBottomPx = rememberUpdatedState(WindowInsets.ime.getBottom(density))
    var fieldBottomPx by remember { mutableFloatStateOf(0f) }
    var isFocusedNow by remember { mutableStateOf(false) }
    // 竖向边距对齐 SaltUI 卡片内 Item 标准（subPadding=12dp），避免贴卡片上下边
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = SaltTheme.dimens.subPadding)) {
        Text(
            "取件地址",
            style = SaltTheme.textStyles.sub,
            color = SaltTheme.colors.subText,
            modifier = Modifier.padding(horizontal = SaltTheme.dimens.padding, vertical = 2.dp)
        )
        // 与输入框间距：label 底部 2dp + Spacer 6dp = 8dp（padding÷2），与 LabeledEdit 一致
        Spacer(modifier = Modifier.height(6.dp))
        // 输入框与 LabeledEdit 的 TintedItemEdit 完全同构：带背景色差把输入区框出来，
        // 内容起点与其它字段左右对齐；下拉箭头叠加在右侧并让出 40.dp 空间。
        Box(modifier = Modifier.fillMaxWidth()
            .padding(horizontal = SaltTheme.dimens.padding)
            .clip(SaltTheme.shapes.medium)
            // 对齐 SaltUI：不铺半透明 subBackground（避免嵌套卡片双层叠加发虚/丢失），1dp stroke 边框勾出输入区。
            .border(1.dp, SaltTheme.colors.stroke, SaltTheme.shapes.medium)) {
            SingleLineItemEdit(
                text = text,
                onChange = onChange,
                hint = hint,
                // 文案统一「换行」：换行键触发 onNewline
                onNewline = onNewline,
                logTag = logTag,
                modifier = Modifier.padding(end = 48.dp)
                    .onGloballyPositioned { fieldBottomPx = it.boundsInWindow().bottom }
                    .onFocusChanged { state ->
                        isFocusedNow = state.isFocused
                        UiLog.d("focus/$logTag", "isFocused=${state.isFocused} ime=${imeBottomPx.value} fieldBottom=${fieldBottomPx.toInt()}")
                        if (state.isFocused) {
                            // 聚焦瞬间键盘是否已弹起：
                            // - 未弹起 = 首次点击 → 等键盘弹起后手动补偿到 24dp；
                            // - 已弹起 = 换行切换下一项 → 焦点 bringIntoView 已由 LocalBringIntoViewSpec
                            //   一步滚到 24dp，此处若再补偿就会出现「先贴键盘再移开」两段动画，故跳过。
                            val keyboardAlreadyUp = imeBottomPx.value > 0
                            UiLog.d("focus/$logTag", "keyboardAlreadyUp=$keyboardAlreadyUp -> ${if (keyboardAlreadyUp) "跳过补偿(交给spec)" else "400ms后补偿"}")
                            if (!keyboardAlreadyUp) {
                                scope.launch {
                                    delay(400)
                                    // 竞态修复：400ms 内若焦点已切走，不能再补偿旧输入框，
                                    // 否则会把页面错误地拉回，表现为「页面自己往上跳」。
                                    if (!isFocusedNow) {
                                        UiLog.d("focus/$logTag", "补偿取消：等待期间已失焦")
                                        return@launch
                                    }
                                    val scroll = pageScroll ?: return@launch
                                    val imePx = imeBottomPx.value
                                    val viewportBottom = windowInfo.containerSize.height - imePx
                                    val gap = viewportBottom - fieldBottomPx
                                    val targetPx = with(density) { 24.dp.toPx() }
                                    val delta = targetPx - gap
                                    UiLog.d("focus/$logTag", "补偿测量 winH=${windowInfo.containerSize.height} ime=$imePx fieldBottom=${fieldBottomPx.toInt()} gap=${gap.toInt()} target=${targetPx.toInt()} delta=${delta.toInt()}")
                                    if (gap < targetPx) scroll.dispatchRawDelta(targetPx - gap)
                                }
                            }
                        }
                    }
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            )
            Box(
                // 箭头整体左移 8dp，与输入框右边界留一点空隙，避免按压 ripple 与输入框右侧黏住
                modifier = Modifier.align(Alignment.CenterEnd).size(40.dp).offset(x = (-8).dp)
                    .clip(SaltTheme.shapes.medium)
                    .popupMenuAnchor(anchor)
                    .clickable { anchor.open { expanded = true } },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.ArrowDropDown,
                    contentDescription = "选择已有地址",
                    tint = SaltTheme.colors.subText,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
    PopupActionMenu(
        expanded = expanded,
        onDismissRequest = { expanded = false },
        anchor = anchor
    ) {
        if (existingAddresses.isEmpty()) {
            radioItem(
                text = { Text("暂无已有地址，请手动输入", color = SaltTheme.colors.subText) },
                selected = false,
                onClick = { expanded = false }
            )
        } else {
            existingAddresses.forEach { addr ->
                // 显示优先用自定义地址标签；点击仍回填原始地址 addr，保证规则匹配数据不被标签污染
                val label = Store.displayAddress(context, addr)
                val shown = if (label != addr) "$label（$addr）" else addr
                radioItem(
                    text = { Text(shown, color = SaltTheme.colors.text) },
                    selected = text == addr,
                    onClick = { onChange(addr); expanded = false }
                )
            }
        }
    }
}

/** 添加/编辑解析规则页（移植自原项目 AddRuleScreen）
 *  editType 非空时为编辑模式：优先从表单快照完整回填原短信与原填写数据，在此基础上修改；
 *  没有快照的旧规则再用短信原文重新识别补全，并把原规则值预填回对应输入框。
 *  点「保存修改」先删旧规则再写入新规则；无论新增或编辑，都只在手动点击底部按钮时才真正写入。 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AddRuleScreen(
    nav: NavController, context: Context, message: String = "",
    editType: String = "", editValue: String = "",
    existingAddresses: List<String> = emptyList(),
    onAdded: () -> Unit
) {
    val isEdit = editType.isNotBlank()
    // 外显名称优先显示用户自定义地址标签，无映射时回退到保存时的解析地址
    val rawDisplayName = if (isEdit) Store.getRuleMeta(context, editType, editValue).second else ""
    val displayName = if (rawDisplayName.isNotBlank()) Store.displayAddress(context, rawDisplayName) else ""
    var sms by remember { mutableStateOf(message) }

    // 编辑模式：优先读表单快照，完整还原「原来填写的数据」；旧规则无快照则重新识别短信补全
    val restored = remember {
        if (isEdit) {
            val form = Store.getRuleForm(context, message)
            val parsed = try { Repository.buildParser(context).parseSms(message) } catch (_: Exception) { null }
            RuleForm(
                code = form?.code?.takeIf { it.isNotBlank() }
                    ?: parsed?.code?.takeIf { it.isNotBlank() }
                    ?: if (editType == "code") editValue else "",
                codeKeyword = form?.codeKeyword?.takeIf { it.isNotBlank() }
                    ?: if (editType == "codeKeyword") editValue else "",
                address = form?.address?.takeIf { it.isNotBlank() }
                    ?: parsed?.address?.takeIf { it.isNotBlank() }
                    ?: if (editType == "address") editValue else "",
                locker = form?.locker ?: parsed?.lockerNumber ?: "",
                compartment = form?.compartment ?: parsed?.compartmentNumber ?: "",
                ignore = form?.ignore?.takeIf { it.isNotBlank() }
                    ?: if (editType == "ignoreKeywords") editValue else ""
            )
        } else RuleForm()
    }
    var code by remember { mutableStateOf(restored.code) }
    var codeKeyword by remember { mutableStateOf(restored.codeKeyword) }
    var address by remember { mutableStateOf(restored.address) }
    var locker by remember { mutableStateOf(restored.locker) }
    var compartment by remember { mutableStateOf(restored.compartment) }
    var ignore by remember { mutableStateOf(restored.ignore) }

    // 新增模式进入页面时：若短信原文为空，读取剪贴板并询问是否粘贴
    var pasteCandidate by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (!isEdit && sms.isBlank()) pasteCandidate = readClipboardText(context)
    }
    pasteCandidate?.let { clip ->
        ClipboardPasteDialog(
            candidate = clip,
            onPaste = { sms = clip; pasteCandidate = null },
            onDismiss = { pasteCandidate = null }
        )
    }

    val canAdd = (address.isNotBlank() && (sms.contains(address) || isEdit)) ||
            (code.isNotBlank() && (sms.contains(code) || isEdit)) ||
            codeKeyword.isNotBlank() || ignore.isNotBlank()

    fun addRule(key: String, value: String) {
        LegacyData.addCustomList(context, key, value)
        Store.addToSet(context, key, value)
        // 外显名称：优先用短信解析出的地址，保证规则列表显示地址而非正则
        val parsedAddress = try {
            com.parcel.redesign.data.Repository.buildParser(context).parseSms(sms).address
        } catch (_: Exception) { "" }
        val display = parsedAddress.ifBlank { if (key == "address") value else "" }
        Store.saveRuleMeta(context, key, value, sms.trim(), display)
    }

    // 保存动作：右上角「添加/保存」按钮 与 末项键盘「完成」键共用同一逻辑
    val doSave: () -> Unit = {
        UiLog.d("action/Rule", "doSave 触发 canAdd=$canAdd isEdit=$isEdit sms=${sms.length}字")
        if (canAdd) {
            if (isEdit) {
                // 编辑模式：按短信原文整组删除旧规则（一次添加生成的多条一起移除），
                // 再按当前填写内容重新生成，避免旧规则残留导致列表重复
                if (message.isNotBlank()) {
                    Store.removeAllRulesBySms(context, message)
                } else {
                    Store.removeFromSet(context, editType, editValue)
                    LegacyData.removeFromCustomList(context, editType, editValue)
                    Store.removeRuleMeta(context, editType, editValue)
                }
            }
            if (address.isNotBlank() && (sms.contains(address) || isEdit)) addRule("address", address.trim())
            if (code.isNotBlank() && (sms.contains(code) || isEdit)) {
                // 编辑模式且内容未改动：原值已是正则，直接保留，避免二次套壳
                val regex = if (isEdit && code == editValue) code.trim() else {
                    val parts = sms.split(code, limit = 2)
                    if (parts.size == 2)
                        Pattern.quote(parts[0]) + """([\s\S]{2,})""" + Pattern.quote(parts[1])
                    else Pattern.quote(sms).replace(Pattern.quote(code), """([\s\S]{2,})""")
                }
                addRule("code", regex)
            }
            if (codeKeyword.isNotBlank()) addRule("codeKeyword", codeKeyword.trim())
            if (ignore.isNotBlank()) addRule("ignoreKeywords", ignore.trim())
            // 保存完整填写表单快照，再次编辑时原样回填全部数据（含柜机号/格口）
            if (sms.isNotBlank()) {
                Store.saveRuleForm(context, sms.trim(), RuleForm(
                    code = code.trim(), codeKeyword = codeKeyword.trim(),
                    address = address.trim(), locker = locker.trim(),
                    compartment = compartment.trim(), ignore = ignore.trim()
                ))
            }
            Toast.makeText(context, if (isEdit) "规则已更新" else "规则已添加", Toast.LENGTH_SHORT).show()
            onAdded()
            nav.back()
        } else {
            Toast.makeText(context, "请至少填写一项有效的规则内容", Toast.LENGTH_SHORT).show()
        }
    }

    // 键盘输入焦点链：短信原文(完成=收键盘看解析结果) → 用户再点取件码 → 关键词 → 地址 → 柜机号 → 格口 → 忽略关键词(末项 Done 保存)
    val focusManager = LocalFocusManager.current
    val smsFocus = remember { FocusRequester() }
    val codeFocus = remember { FocusRequester() }
    val codeKeywordFocus = remember { FocusRequester() }
    val addressFocus = remember { FocusRequester() }
    val lockerFocus = remember { FocusRequester() }
    val compartmentFocus = remember { FocusRequester() }
    val ignoreFocus = remember { FocusRequester() }
    val closeKeyboard = { focusManager.clearFocus() }
    UiLog.d("nav", "进入 ${if (isEdit) "编辑规则" else "添加规则"}")

    SubPage(if (isEdit) "编辑规则" else "添加规则", nav, actions = {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                .background(if (canAdd) SaltTheme.colors.highlight else SaltTheme.colors.subBackground)
                // 次按钮态补描边，浅色/深色下都看得清胶囊边界
                .border(1.dp, SaltTheme.colors.stroke, androidx.compose.foundation.shape.RoundedCornerShape(50))
                .clickable { doSave() }
                .padding(horizontal = 20.dp, vertical = 8.dp),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) {
            Text(
                if (isEdit) "保存" else "添加",
                style = SaltTheme.textStyles.main,
                color = if (canAdd) androidx.compose.ui.graphics.Color.White else SaltTheme.colors.subText
            )
        }
    }) {
        ItemOuterTip(text = if (isEdit)
            "已带入原短信原文与原来填写的数据，可在此基础上修改；点「保存修改」生效，点「取消」放弃。"
        else
            "短信原文自动带入，可粘贴短信识别或直接填写；只有点「添加规则」后才会写入。")
        ItemOuterTitle(text = "短信原文")
        ScreenCard {
            LabeledEdit(
                label = "短信原文",
                text = sms,
                onChange = { sms = it },
                hint = "粘贴短信，如【菜鸟驿站】您的包裹已到3号快递柜，取件码 5-3-8021，请及时取件。",
                focusRequester = smsFocus, onNewline = { UiLog.d("action/Rule", "短信原文换行=收键盘看解析"); closeKeyboard() },
                singleLine = false, logTag = "规则-短信原文"
            )
        }
        ItemOuterTitle(text = "规则内容（选填）" + if (isEdit && displayName.isNotBlank()) " · $displayName" else "")
        ScreenCard {
            LabeledEdit(label = "取件码", text = code, onChange = { code = it }, hint = "如 5-3-8021",
                focusRequester = codeFocus, onNewline = { UiLog.d("action/Rule", "取件码换行=下一项(关键词)"); codeKeywordFocus.requestFocus() })
            LabeledEdit(label = "取件码关键词", text = codeKeyword, onChange = { codeKeyword = it }, hint = "取件码前缀关键词",
                focusRequester = codeKeywordFocus, onNewline = { UiLog.d("action/Rule", "关键词换行=下一项(地址)"); addressFocus.requestFocus() })
            AddressEditField(context = context, text = address, onChange = { address = it }, hint = "如 3号快递柜", existingAddresses = existingAddresses,
                focusRequester = addressFocus, onNewline = { UiLog.d("action/Rule", "地址换行=下一项(柜机号)"); lockerFocus.requestFocus() },
                logTag = "规则-地址")
            LabeledEdit(label = "柜机号", text = locker, onChange = { locker = it }, hint = "选填",
                focusRequester = lockerFocus, onNewline = { UiLog.d("action/Rule", "柜机号换行=下一项(格口)"); compartmentFocus.requestFocus() })
            LabeledEdit(label = "格口", text = compartment, onChange = { compartment = it }, hint = "选填",
                focusRequester = compartmentFocus, onNewline = { UiLog.d("action/Rule", "格口换行=下一项(忽略关键词)"); ignoreFocus.requestFocus() })
            LabeledEdit(label = "忽略关键词", text = ignore, onChange = { ignore = it }, hint = "忽略关键词",
                focusRequester = ignoreFocus, onNewline = { UiLog.d("action/Rule", "忽略关键词换行=收键盘+保存"); closeKeyboard(); doSave() })
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

/** 取件码备注输入对话框（键盘友好弹窗，输入框随键盘上移不被遮挡） */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun NoteDialog(initial: String, preview: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var note by remember { mutableStateOf(initial) }
    ImeAwareInputDialog(
        onDismiss = onDismiss,
        onConfirm = { onSave(note.take(9)) },
        onChange = { note = it },
        title = "取件码备注（最多 9 字）",
        text = note,
        hint = preview.ifBlank { "输入备注" },
        cancelText = "取消",
        confirmText = "保存"
    )
}
