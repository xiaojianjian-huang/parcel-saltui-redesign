package com.parcel.redesign.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.dialog.YesNoDialog
import com.moriafly.salt.ui.popup.PopupMenuItem
import com.moriafly.salt.ui.screen.ScreenCard
import com.parcel.redesign.widget.MiuiWidgetInstaller
import com.parcel.redesign.widget.WidgetAppearancePrefs
import com.parcel.redesign.widget.WidgetMarginPreset
import com.parcel.redesign.widget.WidgetRefresher
import kotlin.math.roundToInt

/**
 * 小组件设置：二级目录按「安卓小组件」「澎湃小组件」「OPPO小组件」分区。
 * - 安卓小组件：普通 2×1 / 2×2 / 标准 3×2 / 4×2 的圆角与上下外边距预设（按组件类型存一份）；
 * - 澎湃小组件：HyperOS 免审核一键添加 2×1 / 2×2 / 4×2，保持默认样式不接外观自定义；
 * - OPPO小组件：OPPO 3×2（为 OPPO 桌面裁剪放大字体）的圆角与上下外边距预设。
 * 圆角档位全部引用 XML 静态 drawable，改动后立即重绘缓存，不读短信。
 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun WidgetSettingsScreen(nav: NavController, context: Context) {
    val androidTypes = listOf(
        WidgetAppearancePrefs.TYPE_2X1 to "2×1 小组件",
        WidgetAppearancePrefs.TYPE_2X2 to "2×2 小组件",
        WidgetAppearancePrefs.TYPE_3X2_STD to "3×2 小组件",
        WidgetAppearancePrefs.TYPE_4X2 to "4×2 小组件"
    )
    val oppoTypes = listOf(
        WidgetAppearancePrefs.TYPE_3X2 to "OPPO 3×2 小组件"
    )

    // 澎湃一键添加：记住当前待添加规格，供权限引导弹窗标题与从权限设置返回后自动重试
    var pendingWidget by remember { mutableStateOf<MiuiWidgetInstaller.Widget?>(null) }
    var showMiuiPermDialog by remember { mutableStateOf(false) }
    fun addMiuiWidget(widget: MiuiWidgetInstaller.Widget) {
        pendingWidget = widget
        val result = installMiuiWidget(context, widget, onPermissionRequired = { showMiuiPermDialog = true })
        if (result != MiuiWidgetInstaller.Result.PERMISSION_REQUIRED) pendingWidget = null
    }
    val miuiPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        pendingWidget?.let { addMiuiWidget(it) }
    }

    SubPage("小组件设置", nav) {
        ItemOuterTitle(text = "安卓小组件")
        androidTypes.forEachIndexed { index, (type, label) ->
            if (index > 0) Spacer(modifier = Modifier.height(12.dp))
            WidgetStyleCard(context, type, label)
        }

        ItemOuterTitle(text = "澎湃小组件")
        ScreenCard {
            Item(
                onClick = { addMiuiWidget(MiuiWidgetInstaller.Widget.WIDGET_2X1) },
                text = "添加 2×1 澎湃小组件到桌面",
                sub = "HyperOS 2×1 一键添加，免小部件中心审核"
            )
            Item(
                onClick = { addMiuiWidget(MiuiWidgetInstaller.Widget.WIDGET_2X2) },
                text = "添加 2×2 澎湃小组件到桌面",
                sub = "HyperOS 2×2 一键添加，免小部件中心审核"
            )
            Item(
                onClick = { addMiuiWidget(MiuiWidgetInstaller.Widget.WIDGET_4X2) },
                text = "添加 4×2 澎湃小组件到桌面",
                sub = "HyperOS 4×2 一键添加，免小部件中心审核"
            )
        }

        ItemOuterTitle(text = "OPPO小组件")
        oppoTypes.forEach { (type, label) ->
            WidgetStyleCard(context, type, label)
        }
    }

    if (showMiuiPermDialog && pendingWidget != null) {
        val label = when (pendingWidget) {
            MiuiWidgetInstaller.Widget.WIDGET_2X1 -> "2×1"
            MiuiWidgetInstaller.Widget.WIDGET_4X2 -> "4×2"
            else -> "2×2"
        }
        YesNoDialog(
            onDismissRequest = { showMiuiPermDialog = false },
            onConfirm = {
                showMiuiPermDialog = false
                miuiPermLauncher.launch(MiuiWidgetInstaller.permissionSettingsIntent(context))
            },
            title = "添加 ${label} 澎湃小组件到桌面",
            content = "添加小部件需要「桌面快捷方式」权限。请在设置中将此权限设为「允许」，返回后会自动添加小部件。",
            cancelText = "取消",
            confirmText = "前往设置"
        )
    }
}

/** 单个组件类型的样式卡：卡内标题 + 圆角 + 边距预设（自定义时展开上下外边距滑条） */
@OptIn(UnstableSaltUiApi::class)
@Composable
private fun WidgetStyleCard(context: Context, type: String, label: String) {
    val colors = SaltTheme.colors
    var radius by remember(type) {
        mutableFloatStateOf(WidgetAppearancePrefs.cornerRadius(context, type).toFloat())
    }
    var preset by remember(type) {
        mutableStateOf(WidgetAppearancePrefs.marginPreset(context, type))
    }
    var top by remember(type) {
        mutableFloatStateOf(WidgetAppearancePrefs.marginTop(context, type).toFloat())
    }
    var bottom by remember(type) {
        mutableFloatStateOf(WidgetAppearancePrefs.marginBottom(context, type).toFloat())
    }
    fun redraw() = WidgetRefresher.redrawCached(context)

    ScreenCard {
        Text(
            label,
            color = colors.highlight,
            fontSize = TypeScale.main,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(
                horizontal = SaltTheme.dimens.padding,
                vertical = SaltTheme.dimens.subPadding
            )
        )
        // 圆角大小：0~48dp、每 4dp 一档（steps=11），与预置圆角 drawable 档位一一对应
        Column(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Text("圆角大小", color = colors.text, fontSize = TypeScale.main)
                Text(
                    "${radius.roundToInt()}dp",
                    color = colors.highlight, fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Slider(
                value = radius,
                onValueChange = { radius = it },
                onValueChangeFinished = {
                    WidgetAppearancePrefs.setCornerRadius(context, type, radius.roundToInt())
                    redraw()
                },
                valueRange = WidgetAppearancePrefs.MIN_CORNER_DP.toFloat()..WidgetAppearancePrefs.MAX_CORNER_DP.toFloat(),
                steps = WidgetAppearancePrefs.MAX_CORNER_DP / WidgetAppearancePrefs.CORNER_STEP_DP - 1,
                modifier = Modifier.fillMaxWidth()
            )
        }

        ItemDropdown(
            text = "边距预设",
            value = preset.title,
            sub = "标准不缩进，自定义可调上下外边距"
        ) {
            WidgetMarginPreset.entries.forEach { opt ->
                PopupMenuItem(
                    onClick = {
                        preset = opt
                        WidgetAppearancePrefs.setMarginPreset(context, type, opt)
                        top = WidgetAppearancePrefs.marginTop(context, type).toFloat()
                        bottom = WidgetAppearancePrefs.marginBottom(context, type).toFloat()
                        redraw()
                        state.dismiss()
                    },
                    selected = preset == opt,
                    text = opt.title
                )
            }
        }

        if (preset == WidgetMarginPreset.CUSTOM) {
            Column(modifier = Modifier.fillMaxWidth()) {
                MarginSliderRow(
                    title = "顶部外边距",
                    value = top,
                    onValueChange = { top = it },
                    onValueChangeFinished = {
                        WidgetAppearancePrefs.setMargins(context, type, top.roundToInt(), bottom.roundToInt())
                        redraw()
                    }
                )
                MarginSliderRow(
                    title = "底部外边距",
                    value = bottom,
                    onValueChange = { bottom = it },
                    onValueChangeFinished = {
                        WidgetAppearancePrefs.setMargins(context, type, top.roundToInt(), bottom.roundToInt())
                        redraw()
                    }
                )
            }
        }
    }
}

/** 一键添加 HyperOS 澎湃小组件到桌面，按安装结果给出权限引导或 Toast 提示 */
private fun installMiuiWidget(
    context: Context,
    widget: MiuiWidgetInstaller.Widget,
    onPermissionRequired: () -> Unit
): MiuiWidgetInstaller.Result {
    val result = MiuiWidgetInstaller.install(context, widget)
    when (result) {
        MiuiWidgetInstaller.Result.SENT ->
            Toast.makeText(context, "已发送添加请求，可以回到桌面看看", Toast.LENGTH_SHORT).show()
        MiuiWidgetInstaller.Result.PERMISSION_REQUIRED -> onPermissionRequired()
        MiuiWidgetInstaller.Result.UNSUPPORTED ->
            Toast.makeText(context, "当前桌面不支持添加澎湃小部件", Toast.LENGTH_SHORT).show()
        MiuiWidgetInstaller.Result.FAILED ->
            Toast.makeText(context, "无法请求添加小部件，请检查「桌面快捷方式」权限后重试", Toast.LENGTH_SHORT).show()
    }
    return result
}

@OptIn(UnstableSaltUiApi::class)
@Composable
private fun MarginSliderRow(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    val colors = SaltTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Text(title, color = colors.text, fontSize = TypeScale.main)
            Text(
                "${value.roundToInt()}dp",
                color = colors.highlight, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = WidgetAppearancePrefs.MIN_MARGIN_DP.toFloat()..WidgetAppearancePrefs.MAX_MARGIN_DP.toFloat(),
            steps = WidgetAppearancePrefs.MAX_MARGIN_DP - WidgetAppearancePrefs.MIN_MARGIN_DP - 1,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
