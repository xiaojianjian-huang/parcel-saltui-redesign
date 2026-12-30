package com.parcel.redesign.widget

import android.content.Context
import com.parcel.redesign.R

/** 边距预设：仅「标准」与「自定义」（参考 lightmemo，去掉 4×6 / 4×7 桌面专用档位） */
enum class WidgetMarginPreset(val title: String) {
    STANDARD("标准"),
    CUSTOM("自定义")
}

/**
 * 普通小组件外观配置：按「组件类型」存一份（每种小组件一个实例），不按桌面实例 id 区分，
 * 故普通 2×1、2×2、OPPO 3×2、标准 3×2、4×2 各一组设置。HyperOS 澎湃 2×1 / 2×2 / 4×2 不在管理范围内，保持写死 8dp 圆角与默认边距。
 * 圆角档位 drawable 全部引用 @color/widget_bg（values / values-night 静态反色），代码不写死色值。
 */
object WidgetAppearancePrefs {
    private const val PREF = "widget_appearance"
    const val TYPE_2X1 = "2x1"
    const val TYPE_2X2 = "2x2"
    const val TYPE_3X2 = "3x2"
    const val TYPE_3X2_STD = "3x2_std"
    const val TYPE_4X2 = "4x2"

    const val DEFAULT_CORNER_DP = 8
    const val MIN_CORNER_DP = 0
    const val MAX_CORNER_DP = 48
    const val CORNER_STEP_DP = 4
    const val DEFAULT_MARGIN_DP = 0
    const val MIN_MARGIN_DP = 0
    const val MAX_MARGIN_DP = 48

    private fun store(context: Context) =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun cornerRadius(context: Context, type: String): Int =
        store(context).getInt("$type.cornerRadius", DEFAULT_CORNER_DP)
            .coerceIn(MIN_CORNER_DP, MAX_CORNER_DP)

    fun setCornerRadius(context: Context, type: String, dp: Int) {
        val snapped = (dp / CORNER_STEP_DP).coerceIn(0, MAX_CORNER_DP / CORNER_STEP_DP) * CORNER_STEP_DP
        store(context).edit().putInt("$type.cornerRadius", snapped).apply()
    }

    fun marginPreset(context: Context, type: String): WidgetMarginPreset =
        WidgetMarginPreset.entries.firstOrNull {
            it.name == store(context).getString("$type.marginPreset", null)
        } ?: WidgetMarginPreset.STANDARD

    fun setMarginPreset(context: Context, type: String, preset: WidgetMarginPreset) {
        val edit = store(context).edit().putString("$type.marginPreset", preset.name)
        if (preset == WidgetMarginPreset.STANDARD) {
            edit.putInt("$type.marginTop", DEFAULT_MARGIN_DP)
                .putInt("$type.marginBottom", DEFAULT_MARGIN_DP)
        }
        edit.apply()
    }

    fun marginTop(context: Context, type: String): Int =
        store(context).getInt("$type.marginTop", DEFAULT_MARGIN_DP)
            .coerceIn(MIN_MARGIN_DP, MAX_MARGIN_DP)

    fun marginBottom(context: Context, type: String): Int =
        store(context).getInt("$type.marginBottom", DEFAULT_MARGIN_DP)
            .coerceIn(MIN_MARGIN_DP, MAX_MARGIN_DP)

    fun setMargins(context: Context, type: String, top: Int, bottom: Int) {
        store(context).edit()
            .putInt("$type.marginTop", top.coerceIn(MIN_MARGIN_DP, MAX_MARGIN_DP))
            .putInt("$type.marginBottom", bottom.coerceIn(MIN_MARGIN_DP, MAX_MARGIN_DP))
            .putString("$type.marginPreset", WidgetMarginPreset.CUSTOM.name)
            .apply()
    }

    /** 圆角档位对应的背景 drawable：颜色走 @color/widget_bg，切深色由 values-night 自动反色 */
    fun cornerRes(dp: Int): Int = when (dp.coerceIn(MIN_CORNER_DP, MAX_CORNER_DP)) {
        0 -> R.drawable.widget_bg_r0
        4 -> R.drawable.widget_bg_r4
        8 -> R.drawable.widget_background
        12 -> R.drawable.widget_bg_r12
        16 -> R.drawable.widget_bg_r16
        20 -> R.drawable.widget_bg_r20
        24 -> R.drawable.widget_bg_r24
        28 -> R.drawable.widget_bg_r28
        32 -> R.drawable.widget_bg_r32
        36 -> R.drawable.widget_bg_r36
        40 -> R.drawable.widget_bg_r40
        44 -> R.drawable.widget_bg_r44
        else -> R.drawable.widget_bg_r48
    }
}
