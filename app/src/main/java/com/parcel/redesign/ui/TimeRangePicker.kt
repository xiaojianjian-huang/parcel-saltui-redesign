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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.UnstableSaltUiApi
import com.moriafly.salt.ui.dialog.BottomSheetDialog
import com.moriafly.salt.ui.dialog.BottomSheetDialogProperties
import com.moriafly.salt.ui.dialog.NavigationBarProperties
import kotlin.math.roundToInt

/**
 * 自定义显示时段选择器。
 *
 * 组件全部取自 SaltUI 3.1.0 官方实现：
 * - 弹窗：com.moriafly.salt.ui.dialog.BottomSheetDialog（贴底、深色 sheet、拖拽关闭）；
 * - 滑条：官方 Slider.kt 中的 RangeSlider（已本地化到同包，24 小时双端拖动）。
 *
 * 视觉规范（与全 App 一致）：
 * - 字号两档：16sp（主文本：标题/数值/保存按钮）+ 12sp（副文本：说明/标签/刻度/快捷项），
 *   与设置页 Item 的 text(16sp)/sub(12sp) 完全对齐；
 * - 卡片为 subBackground 底色 + hairline 描边 + medium 圆角（与输入框一致）。
 *
 * @param initialPeriod 初始时段 HH:mm-HH:mm
 * @param shortcuts 快捷时段
 * @param onDismiss 取消
 * @param onConfirm 保存回调 HH:mm-HH:mm
 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun TimeRangePicker(
    initialPeriod: String,
    shortcuts: List<String> = listOf("08:00-18:00", "09:00-21:00", "18:00-23:00"),
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = SaltTheme.colors

    // 官方 RangeSlider 两端不可交叉，跨天历史值归一化到当日区间。
    val initial = remember(initialPeriod) { parsePeriod(initialPeriod) }
    var startMin by remember(initialPeriod) { mutableIntStateOf(initial.first) }
    var endMin by remember(initialPeriod) { mutableIntStateOf(initial.second) }

    BottomSheetDialog(
        onDismissRequest = onDismiss,
        properties = BottomSheetDialogProperties(
            dismissWithAnimation = true,
            enableEdgeToEdge = true,
            navigationBarProperties = NavigationBarProperties(color = colors.popup)
        )
    ) {
        // 顶部圆角对齐备注弹窗（官方 dialog 圆角 ≈ 28dp）；背景铺满含底部手势区，实现沉浸小白条
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(colors.popup)
                .navigationBarsPadding()
                .padding(horizontal = SaltTheme.dimens.padding, vertical = 16.dp)
        ) {
            // 顶部小抓手
            Box(
                modifier = Modifier
                    .width(36.dp).height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.subText.copy(alpha = 0.35f))
                    .align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                "自定义显示时段", color = colors.text,
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "拖动两端滑块选择每日显示时段", color = colors.subText, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(SaltTheme.dimens.subPadding))

            // 时段卡片（色差输入框方案）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SaltTheme.shapes.medium)
                    .background(colors.subBackground)
                    .border(Dp.Hairline, colors.stroke, SaltTheme.shapes.medium)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("显示时段", color = colors.subText, fontSize = 12.sp)
                        Text(
                            "${fmtTime(startMin)} — ${fmtTime(endMin)}",
                            color = colors.highlight, fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    RangeSlider(
                        value = startMin.toFloat()..endMin.toFloat(),
                        onValueChange = { range ->
                            startMin = range.start.roundToInt()
                            endMin = range.endInclusive.roundToInt()
                        },
                        valueRange = 0f..1439f,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("0:00", "6:00", "12:00", "18:00", "24:00").forEach {
                            Text(it, color = colors.subText, fontSize = 12.sp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(SaltTheme.dimens.subPadding))
            Text("快捷时段", color = colors.subText, fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                shortcuts.forEach { period ->
                    val p = parsePeriod(period)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .border(Dp.Hairline, colors.stroke, RoundedCornerShape(14.dp))
                            .background(colors.subBackground)
                            .clickable {
                                startMin = p.first
                                endMin = p.second
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(period, color = colors.subText, fontSize = 12.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.highlight)
                    .clickable { onConfirm(formatPeriod(startMin, endMin)) },
                contentAlignment = Alignment.Center
            ) {
                Text("保存", color = colors.onHighlight, fontSize = 16.sp)
            }
        }
    }
}

private fun parsePeriod(period: String): Pair<Int, Int> {
    val m = Regex("^(\\d{1,2}):(\\d{2})-(\\d{1,2}):(\\d{2})$").matchEntire(period)
    return if (m != null) {
        var s = m.groupValues[1].toInt().coerceIn(0, 23) * 60 + m.groupValues[2].toInt().coerceIn(0, 59)
        var e = m.groupValues[3].toInt().coerceIn(0, 23) * 60 + m.groupValues[4].toInt().coerceIn(0, 59)
        // 归一化到当日区间，升序排列（官方 RangeSlider 不允许两端交叉）
        if (s > e) { val t = s; s = e; e = t }
        s to e
    } else 510 to 1080 // 08:30-18:00
}

private fun fmtTime(min: Int): String = "%02d:%02d".format(min / 60, min % 60)

private fun formatPeriod(start: Int, end: Int): String =
    "%02d:%02d-%02d:%02d".format(start / 60, start % 60, end / 60, end % 60)
