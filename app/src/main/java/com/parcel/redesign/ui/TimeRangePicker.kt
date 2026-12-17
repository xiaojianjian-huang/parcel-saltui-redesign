package com.parcel.redesign.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.UnstableSaltUiApi

/**
 * 自定义显示时段选择器：底部弹出的时间选择面板，选开始/结束时间（24 小时制，精确到分钟）。
 *
 * 颜色方案：外层面板完全用 SaltUI 配色；两个 TimeInput 通过 MaterialTheme 把 primary
 * 映射为 SaltUI 的 highlight，让官方数字滚轮自动跟随 App 主题色。
 *
 * @param initialPeriod 初始时段字符串 HH:mm-HH:mm，用于回填滚轮
 * @param shortcuts 快捷时段列表
 * @param onDismiss 取消/点外部
 * @param onConfirm 保存，回调 HH:mm-HH:mm
 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun TimeRangePicker(
    initialPeriod: String,
    shortcuts: List<String> = listOf("08:00-18:00", "09:00-21:00", "22:00-08:00"),
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = SaltTheme.colors

    // 回填初始值：默认 08:30-18:00
    val parts = remember(initialPeriod) {
        val m = Regex("^(\\d{1,2}):(\\d{2})-(\\d{1,2}):(\\d{2})$").matchEntire(initialPeriod)
        if (m != null) intArrayOf(
            m.groupValues[1].toInt(), m.groupValues[2].toInt(),
            m.groupValues[3].toInt(), m.groupValues[4].toInt()
        ) else intArrayOf(8, 30, 18, 0)
    }
    val startState = rememberTimePickerState(parts[0], parts[1], true)
    val endState = rememberTimePickerState(parts[2], parts[3], true)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        // 底部面板：用 Box 撑满宽并贴底
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.BottomCenter
        ) {
            MaterialTheme(
                colorScheme = MaterialTheme.colorScheme.copy(primary = colors.highlight)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                        .background(colors.popup)
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    // 顶部小抓手
                    Box(
                        modifier = Modifier
                            .width(36.dp).height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(colors.subText.copy(alpha = 0.35f))
                            .align(Alignment.CenterHorizontally)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        "自定义显示时段",
                        color = colors.text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center
                    )
                    Text(
                        "选择每日开始与结束时间",
                        color = colors.subText,
                        fontSize = 12.sp,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    // 开始时间
                    SectionLabel("开始时间", colors.subText)
                    TimeInput(state = startState)
                    Text(
                        "上下滑动选择 · 24 小时制",
                        color = colors.subText.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // 结束时间
                    SectionLabel("结束时间", colors.subText)
                    TimeInput(state = endState)

                    Spacer(modifier = Modifier.height(16.dp))

                    // 快捷时段
                    SectionLabel("快捷时段", colors.subText)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        shortcuts.forEach { period ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(Dp.Hairline, colors.stroke, RoundedCornerShape(14.dp))
                                    .background(colors.subBackground)
                                    .clickable {
                                        val p = Regex("^(\\d{1,2}):(\\d{2})-(\\d{1,2}):(\\d{2})$").matchEntire(period)
                                        if (p != null) {
                                            startState.hour = p.groupValues[1].toInt()
                                            startState.minute = p.groupValues[2].toInt()
                                            endState.hour = p.groupValues[3].toInt()
                                            endState.minute = p.groupValues[4].toInt()
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(period, color = colors.subText, fontSize = 11.sp)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // 取消 / 保存
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f).height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.subBackground)
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("取消", color = colors.text, fontSize = 15.sp)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f).height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.highlight)
                                .clickable {
                                    val result = "%02d:%02d-%02d:%02d".format(
                                        startState.hour, startState.minute,
                                        endState.hour, endState.minute
                                    )
                                    onConfirm(result)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("保存", color = Color.White, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, color: Color) {
    Text(text, color = color, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
}
