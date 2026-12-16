package com.parcel.redesign.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.dialog.InputDialog
import com.moriafly.salt.ui.screen.ScreenCard
import com.parcel.redesign.NavController
import com.parcel.redesign.LabeledEdit
import com.parcel.redesign.SubPage
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.Store
import java.util.regex.Pattern

/** 添加/编辑解析规则页（移植自原项目 AddRuleScreen）
 *  editType 非空时为编辑模式：带入原规则值，点「保存修改」先删旧规则再写入新规则。
 *  无论新增或编辑，都只在手动点击底部按钮时才真正写入，点「取消」直接返回不写入。 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AddRuleScreen(
    nav: NavController, context: Context, message: String = "",
    editType: String = "", editValue: String = "", onAdded: () -> Unit
) {
    val isEdit = editType.isNotBlank()
    val displayName = if (isEdit) Store.getRuleMeta(context, editType, editValue).second else ""
    var sms by remember { mutableStateOf(message) }
    // 编辑模式：把原规则值预填回对应输入框，方便修改
    var code by remember { mutableStateOf(if (editType == "code") editValue else "") }
    var codeKeyword by remember { mutableStateOf(if (editType == "codeKeyword") editValue else "") }
    var address by remember { mutableStateOf(if (editType == "address") editValue else "") }
    var ignore by remember { mutableStateOf(if (editType == "ignoreKeywords") editValue else "") }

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

    SubPage(if (isEdit) "编辑规则" else "添加规则", nav) {
        ItemOuterTip(text = if (isEdit)
            "已带入该规则对应的短信原文，修改规则内容后点「保存修改」生效；点「取消」放弃本次修改。"
        else
            "短信原文自动带入，复制其中的取件码或地址填入生成解析规则；只有点「添加规则」后才会写入。")
        ItemOuterTitle(text = "短信原文")
        ScreenCard {
            LabeledEdit(
                label = "短信原文",
                text = sms,
                onChange = { sms = it },
                hint = "粘贴短信，如【菜鸟驿站】您的包裹已到3号快递柜，取件码 5-3-8021，请及时取件。"
            )
        }
        ItemOuterTitle(text = "规则内容（选填）" + if (isEdit && displayName.isNotBlank()) " · $displayName" else "")
        ScreenCard {
            LabeledEdit(label = "取件码", text = code, onChange = { code = it }, hint = "如 5-3-8021")
            LabeledEdit(label = "取件码关键词", text = codeKeyword, onChange = { codeKeyword = it }, hint = "取件码前缀关键词")
            LabeledEdit(label = "取件地址", text = address, onChange = { address = it }, hint = "如 3号快递柜")
            LabeledEdit(label = "忽略关键词", text = ignore, onChange = { ignore = it }, hint = "不解析关键词")
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 取消：直接返回，不写入任何规则
            Box(
                modifier = Modifier.weight(1f).height(48.dp).clip(SaltTheme.shapes.medium)
                    .background(SaltTheme.colors.subBackground).clickable { nav.back() },
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) { Text("取消", color = SaltTheme.colors.text, style = SaltTheme.textStyles.main) }

            // 添加/保存：仅此处手动点击才真正写入
            Box(
                modifier = Modifier.weight(1f).height(48.dp).clip(SaltTheme.shapes.medium)
                    .background(if (canAdd) SaltTheme.colors.highlight else SaltTheme.colors.subBackground)
                    .clickable(enabled = canAdd) {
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
                        Toast.makeText(context, if (isEdit) "规则已更新" else "规则已添加", Toast.LENGTH_SHORT).show()
                        onAdded()
                        nav.back()
                    },
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                Text(
                    if (isEdit) "保存修改" else "添加规则",
                    color = if (canAdd) androidx.compose.ui.graphics.Color.White else SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.main
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/** 备注输入对话框（恢复 v2.2 版本：SaltUI 官方 InputDialog） */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun NoteDialog(initial: String, preview: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var note by remember { mutableStateOf(initial) }
    InputDialog(
        onDismissRequest = onDismiss,
        onConfirm = { onSave(note.take(9)) },
        onChange = { note = it },
        title = "取件码备注（最多 9 字）",
        text = note,
        hint = preview.ifBlank { "输入备注" },
        cancelText = "取消",
        confirmText = "保存"
    )
}
