package com.parcel.redesign.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.UnstableSaltUiApi
import com.moriafly.salt.ui.sheet.Sheet
import kotlin.math.roundToInt

/**
 * 自定义显示时段选择器，全部采用 SaltUI 3.1.0 官方组件：
 * - 弹窗：com.moriafly.salt.ui.sheet.Sheet（自带抓手、标题栏、关闭按钮、圆角与自适应展示模式）；
 * - 底部保存：com.moriafly.salt.ui.Button（官方胶囊、48dp、16sp、Filled 主色）；
 * - 滑条：官方 Slider.kt 中的 RangeSlider（已本地化到同包，24 小时双端拖动）。
 *
 * 注意：Sheet 需常驻组合以播完退出动画，故用 visible 参数而非条件包裹。
 *
 * @param visible 是否显示
 * @param initialPeriod 初始时段 HH:mm-HH:mm
 * @param shortcuts 快捷时段
 * @param onDismiss 取消
 * @param onConfirm 保存回调 HH:mm-HH:mm
 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun TimeRangePicker(
    visible: Boolean,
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

    // 每次打开时按当前时段重置，避免上次未保存的拖动值残留
    LaunchedEffect(visible) {
        if (visible) {
            startMin = initial.first
            endMin = initial.second
        }
    }

    Sheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = "自定义显示时段",
        actions = {
            Button(
                onClick = { onConfirm(formatPeriod(startMin, endMin)) },
                text = "保存",
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding)
                .padding(horizontal = SaltTheme.dimens.padding)
        ) {
            Text(
                "拖动两端滑块选择每日显示时段", color = colors.subText, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(SaltTheme.dimens.subPadding))

            // 时段卡片（色差输入框方案）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SaltTheme.shapes.medium)
                    .background(colors.subBackground)
                    .border(Dp.Hairline, colors.stroke, SaltTheme.shapes.medium)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("显示时段", color = colors.subText, fontSize = 12.sp)
                    Text(
                        formatPeriod(startMin, endMin),
                        color = colors.highlight, fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                // 每格 30 分钟：48 段（steps=47），刻度 0/30/60/.../1440，滑动一格即调整半小时
                RangeSlider(
                    value = startMin.toFloat()..endMin.toFloat(),
                    onValueChange = { range ->
                        startMin = (range.start / 30f).roundToInt() * 30
                        endMin = (range.endInclusive / 30f).roundToInt() * 30
                    },
                    valueRange = 0f..1440f,
                    steps = 47,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf("0:00", "6:00", "12:00", "18:00", "24:00").forEach {
                        Text(it, color = colors.subText, fontSize = 12.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(SaltTheme.dimens.subPadding))
            Text("快捷时段", color = colors.subText, fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 8.dp))
            // 快捷时段：官方胶囊（CircleShape + Dp.Hairline）+ 选中态高亮（点选后能看出当前选了哪个）
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                shortcuts.forEach { period ->
                    val p = parsePeriod(period)
                    val selected = startMin == p.first && endMin == p.second
                    Column(
                        modifier = Modifier
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(if (selected) colors.highlight else colors.subBackground)
                            .border(Dp.Hairline, colors.stroke, androidx.compose.foundation.shape.CircleShape)
                            .clickable {
                                startMin = p.first
                                endMin = p.second
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(period, color = if (selected) colors.onHighlight else colors.subText, fontSize = 12.sp)
                    }
                }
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

private fun formatPeriod(start: Int, end: Int): String =
    "%02d:%02d-%02d:%02d".format(start / 60, start % 60, end / 60, end % 60)
