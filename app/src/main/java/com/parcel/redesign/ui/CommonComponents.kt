package com.parcel.redesign.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.dialog.BasicDialog
import com.moriafly.salt.ui.dialog.DialogTitle
import com.moriafly.salt.ui.dialog.YesNoDialog
import com.moriafly.salt.ui.icons.Back
import com.moriafly.salt.ui.icons.SaltIcons
import com.parcel.redesign.data.*
import com.parcel.redesign.util.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch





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

/* ---------------- 通用页面骨架 ---------------- */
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
