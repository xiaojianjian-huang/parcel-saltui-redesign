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

/** 添加解析规则页（移植自原项目 AddRuleScreen） */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun AddRuleScreen(nav: NavController, context: Context, message: String = "", onAdded: () -> Unit) {
    var sms by remember { mutableStateOf(message) }
    var code by remember { mutableStateOf("") }
    var codeKeyword by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var ignore by remember { mutableStateOf("") }

    val canAdd = (address.isNotBlank() && sms.contains(address)) ||
            (code.isNotBlank() && sms.contains(code)) ||
            codeKeyword.isNotBlank() || ignore.isNotBlank()

    fun addRule(key: String, value: String) {
        LegacyData.addCustomList(context, key, value)
        Store.addToSet(context, key, value)
    }

    SubPage("添加规则", nav) {
        ItemOuterTip(text = "短信原文已自动带入，再复制其中的取件码或地址填入生成解析规则；忽略关键词命中后将跳过该短信。")
        ItemOuterTitle(text = "短信原文")
        ScreenCard {
            LabeledEdit(
                label = "短信原文",
                text = sms,
                onChange = { sms = it },
                hint = "粘贴短信，如【菜鸟驿站】您的包裹已到3号快递柜，取件码 5-3-8021，请及时取件。"
            )
        }
        ItemOuterTitle(text = "规则内容（选填）")
        ScreenCard {
            LabeledEdit(label = "取件码", text = code, onChange = { code = it }, hint = "如 5-3-8021")
            LabeledEdit(label = "取件码关键词", text = codeKeyword, onChange = { codeKeyword = it }, hint = "取件码前缀关键词")
            LabeledEdit(label = "取件地址", text = address, onChange = { address = it }, hint = "如 3号快递柜")
            LabeledEdit(label = "忽略关键词", text = ignore, onChange = { ignore = it }, hint = "不解析关键词")
        }
        Spacer(modifier = Modifier.height(16.dp))
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding).height(48.dp)
                .clip(SaltTheme.shapes.medium).background(if (canAdd) SaltTheme.colors.highlight else SaltTheme.colors.subBackground)
                .clickable(enabled = canAdd) {
                    if (address.isNotBlank()) { addRule("address", address); address = "" }
                    if (code.isNotBlank()) {
                        val parts = sms.split(code, limit = 2)
                        val regex = if (parts.size == 2)
                            Pattern.quote(parts[0]) + """([\s\S]{2,})""" + Pattern.quote(parts[1])
                        else Pattern.quote(sms).replace(Pattern.quote(code), """([\s\S]{2,})""")
                        addRule("code", regex); code = ""
                    }
                    if (codeKeyword.isNotBlank()) { addRule("codeKeyword", codeKeyword); codeKeyword = "" }
                    if (ignore.isNotBlank()) { addRule("ignoreKeywords", ignore); ignore = "" }
                    Toast.makeText(context, "规则已添加", Toast.LENGTH_SHORT).show()
                    onAdded()
                    nav.back()
                },
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) { Text("添加规则", color = if (canAdd) androidx.compose.ui.graphics.Color.White else SaltTheme.colors.subText, style = SaltTheme.textStyles.main) }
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
