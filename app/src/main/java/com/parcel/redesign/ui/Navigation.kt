package com.parcel.redesign.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.*
import com.parcel.redesign.data.*
import com.parcel.redesign.util.*





enum class Screen { Home, Settings, Add, Sms, Rules, Address, Log, About, Notification, AddRule, EcomEntry, Backup, HistoryStats, PickHistory, AnnualReport, WidgetSettings }

class NavController(initial: Screen = Screen.Home) {
    var current = mutableStateOf<Screen>(initial)
    private val stack = mutableStateListOf<Screen>()

    fun go(s: Screen) {
        if (current.value == s) return
        stack.add(current.value)
        current.value = s
    }

    /** 返回上一层，返回 false 表示已在首页 */
    fun back(): Boolean {
        return if (stack.isNotEmpty()) {
            current.value = stack.removeAt(stack.size - 1)
            true
        } else false
    }

    /** 供 BackHandler 判断是否需要接管系统返回键 */
    val canGoBack: Boolean get() = stack.isNotEmpty()
}



val filterOptions = listOf("全部") + (1..7).map { "近 $it 天" } + listOf("仅未取件")

/* ---------------- 通用外部跳转 ---------------- */
fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        Toast.makeText(context, "无法打开浏览器", Toast.LENGTH_SHORT).show()
    }
}

/* ---------------- 通用页面骨架 ---------------- */
/** 页面滚动状态：输入框聚焦时借它额外上滚，让输入框停在键盘上方一段距离（而非贴着键盘）。 */
val LocalPageScrollState = compositionLocalOf<ScrollState?> { null }

/**
 * 当前聚焦输入框需要为下方内容额外让出的底部距离（px），如规则页「添加关键词」按钮区。
 * 输入框聚焦时写入，页面的 LocalBringIntoViewSpec 读取，使「焦点自动滚动」与「手动补偿」
 * 用同一个目标距离，避免两套机制互相覆盖导致下方按钮被键盘遮住。
 * 用可变对象而非 State：修改不需要触发重组，spec 直接读最新值即可。
 */
class FocusExtraBottomState { var extraPx: Float = 0f }
val LocalFocusExtraBottom = compositionLocalOf { FocusExtraBottomState() }

object TypeScale {
    val main = 16.sp
    val sub = 12.sp
    val largeTitle = 24.sp
    val titleBar = 17.sp
}

@OptIn(UnstableSaltUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

@Composable
fun IconButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    val colors = SaltTheme.colors
    Box(modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable { onClick() }, contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(imageVector = icon, contentDescription = desc, tint = colors.text, modifier = Modifier.size(24.dp))
    }
}

/* ---------------- 图标（参考 SaltUI / Material 面性风格，24dp 填充） ---------------- */

object AppIcons {
    /** 向下箭头：用于迷你弹窗入口 */
    val ArrowDown: ImageVector by lazy {
        ImageVector.Builder("ArrowDown", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(5f, 9f)
                lineTo(6.41f, 10.41f)
                lineTo(12f, 16f)
                lineTo(17.59f, 10.41f)
                lineTo(19f, 9f)
                lineTo(17.59f, 7.59f)
                lineTo(12f, 13.17f)
                lineTo(6.41f, 7.59f)
                close()
            }
        }.build()
    }

    /** 筛选：与设置齿轮一致的三横线面性图标 */
    val Filter: ImageVector by lazy {
        ImageVector.Builder("Filter", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(3f, 5f); lineTo(21f, 5f); lineTo(21f, 7f); lineTo(3f, 7f); close()
                moveTo(6f, 11f); lineTo(18f, 11f); lineTo(18f, 13f); lineTo(6f, 13f); close()
                moveTo(10f, 17f); lineTo(14f, 17f); lineTo(14f, 19f); lineTo(10f, 19f); close()
            }
        }.build()
    }

    /** 二维码：Google Material Icons 官方 qr_code（面性 24px），与设置/筛选图标同源 */
    val QrCode: ImageVector by lazy {
        ImageVector.Builder("QrCode", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                // 三个定位框（外 + 内反向形成镂空）
                moveTo(3f, 11f); lineTo(11f, 11f); lineTo(11f, 3f); lineTo(3f, 3f); close()
                moveTo(5f, 5f); lineTo(9f, 5f); lineTo(9f, 9f); lineTo(5f, 9f); close()
                moveTo(3f, 21f); lineTo(11f, 21f); lineTo(11f, 13f); lineTo(3f, 13f); close()
                moveTo(5f, 15f); lineTo(9f, 15f); lineTo(9f, 19f); lineTo(5f, 19f); close()
                moveTo(13f, 3f); lineTo(13f, 11f); lineTo(21f, 11f); lineTo(21f, 3f); close()
                moveTo(15f, 5f); lineTo(19f, 5f); lineTo(19f, 9f); lineTo(15f, 9f); close()
                // 右下点阵（官方 8 个 2×2 数据块）
                moveTo(19f, 19f); lineTo(21f, 19f); lineTo(21f, 21f); lineTo(19f, 21f); close()
                moveTo(13f, 13f); lineTo(15f, 13f); lineTo(15f, 15f); lineTo(13f, 15f); close()
                moveTo(15f, 15f); lineTo(17f, 15f); lineTo(17f, 17f); lineTo(15f, 17f); close()
                moveTo(13f, 17f); lineTo(15f, 17f); lineTo(15f, 19f); lineTo(13f, 19f); close()
                moveTo(15f, 19f); lineTo(17f, 19f); lineTo(17f, 21f); lineTo(15f, 21f); close()
                moveTo(17f, 17f); lineTo(19f, 17f); lineTo(19f, 19f); lineTo(17f, 19f); close()
                moveTo(17f, 13f); lineTo(19f, 13f); lineTo(19f, 15f); lineTo(17f, 15f); close()
                moveTo(19f, 15f); lineTo(21f, 15f); lineTo(21f, 17f); lineTo(19f, 17f); close()
            }
        }.build()
    }

    /** 勾选（一键全取）：Material 风格面性对勾，与筛选/设置图标风格统一 */
    val Check: ImageVector by lazy {
        ImageVector.Builder("Check", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(9f, 16.17f)
                lineTo(4.83f, 12f)
                lineTo(3.41f, 13.41f)
                lineTo(9f, 19f)
                lineTo(21f, 7f)
                lineTo(19.59f, 5.59f)
                close()
            }
        }.build()
    }

    /** 搜索：Material 风格面性放大镜，与筛选/设置图标风格统一 */
    val Search: ImageVector by lazy {
        ImageVector.Builder("Search", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                // 圆环 + 手柄（用 even-odd 的环：外圆顺时针、内圆逆时针形成镂空）
                moveTo(15.5f, 14f)
                lineTo(14.71f, 14f)
                lineTo(14.43f, 13.72f)
                curveTo(15.36f, 12.62f, 16f, 11.15f, 16f, 9.5f)
                curveTo(16f, 5.91f, 13.09f, 3f, 9.5f, 3f)
                curveTo(5.91f, 3f, 3f, 5.91f, 3f, 9.5f)
                curveTo(3f, 13.09f, 5.91f, 16f, 9.5f, 16f)
                curveTo(11.15f, 16f, 12.62f, 15.36f, 13.72f, 14.43f)
                lineTo(14f, 14.71f)
                lineTo(14f, 15.5f)
                lineTo(20f, 21.49f)
                lineTo(21.49f, 20f)
                lineTo(15.5f, 14f)
                close()
                moveTo(9.5f, 14f)
                curveTo(6.46f, 14f, 4f, 11.54f, 4f, 9.5f)
                curveTo(4f, 7.46f, 6.46f, 5f, 9.5f, 5f)
                curveTo(12.54f, 5f, 15f, 7.46f, 15f, 9.5f)
                curveTo(15f, 11.54f, 12.54f, 14f, 9.5f, 14f)
                close()
            }
        }.build()
    }

    /** 分享：Material 风格面性图标（三个节点 + 连线），与搜索/筛选风格统一 */
    val Share: ImageVector by lazy {
        ImageVector.Builder("Share", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(18f, 16.08f)
                curveTo(17.31f, 16.08f, 16.71f, 16.35f, 16.26f, 16.77f)
                lineTo(8.91f, 12.27f)
                curveTo(8.96f, 12.02f, 9f, 11.76f, 9f, 11.5f)
                curveTo(9f, 11.24f, 8.96f, 10.98f, 8.91f, 10.73f)
                lineTo(16.26f, 6.23f)
                curveTo(16.71f, 6.65f, 17.31f, 6.92f, 18f, 6.92f)
                curveTo(19.66f, 6.92f, 21f, 5.58f, 21f, 3.92f)
                curveTo(21f, 2.26f, 19.66f, 0.92f, 18f, 0.92f)
                curveTo(16.34f, 0.92f, 15f, 2.26f, 15f, 3.92f)
                curveTo(15f, 4.18f, 15.04f, 4.44f, 15.09f, 4.69f)
                lineTo(7.74f, 9.19f)
                curveTo(7.29f, 8.77f, 6.69f, 8.5f, 6f, 8.5f)
                curveTo(4.34f, 8.5f, 3f, 9.84f, 3f, 11.5f)
                curveTo(3f, 13.16f, 4.34f, 14.5f, 6f, 14.5f)
                curveTo(6.69f, 14.5f, 7.29f, 14.23f, 7.74f, 13.81f)
                lineTo(15.09f, 18.31f)
                curveTo(15.04f, 18.56f, 15f, 18.82f, 15f, 19.08f)
                curveTo(15f, 20.74f, 16.34f, 22.08f, 18f, 22.08f)
                curveTo(19.66f, 22.08f, 21f, 20.74f, 21f, 19.08f)
                curveTo(21f, 17.42f, 19.66f, 16.08f, 18f, 16.08f)
                close()
            }
        }.build()
    }

    /** 删除/清空：Material 风格面性垃圾桶，与搜索/筛选风格统一 */
    val Delete: ImageVector by lazy {
        ImageVector.Builder("Delete", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 19f)
                curveTo(6f, 20.1f, 6.9f, 21f, 8f, 21f)
                lineTo(16f, 21f)
                curveTo(17.1f, 21f, 18f, 20.1f, 18f, 19f)
                lineTo(18f, 7f)
                lineTo(6f, 7f)
                lineTo(6f, 19f)
                close()
                moveTo(19f, 4f)
                lineTo(15.5f, 4f)
                lineTo(14.5f, 3f)
                lineTo(9.5f, 3f)
                lineTo(8.5f, 4f)
                lineTo(5f, 4f)
                lineTo(5f, 6f)
                lineTo(19f, 6f)
                lineTo(19f, 4f)
                close()
            }
        }.build()
    }

    val Settings: ImageVector by lazy {
        ImageVector.Builder("Settings", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(19.14f, 12.94f); curveTo(19.18f, 12.64f, 19.2f, 12.33f, 19.2f, 12f)
                curveTo(19.2f, 11.68f, 19.18f, 11.37f, 19.13f, 11.06f); lineTo(21.16f, 9.48f)
                curveTo(21.34f, 9.34f, 21.39f, 9.07f, 21.28f, 8.87f); lineTo(19.36f, 5.55f)
                curveTo(19.24f, 5.33f, 18.99f, 5.26f, 18.77f, 5.34f); lineTo(16.38f, 6.3f)
                curveTo(15.88f, 5.92f, 15.35f, 5.6f, 14.76f, 5.36f); lineTo(14.4f, 2.82f)
                curveTo(14.36f, 2.58f, 14.16f, 2.41f, 13.92f, 2.41f); lineTo(10.08f, 2.41f)
                curveTo(9.84f, 2.41f, 9.65f, 2.58f, 9.61f, 2.82f); lineTo(9.25f, 5.36f)
                curveTo(8.66f, 5.6f, 8.13f, 5.92f, 7.63f, 6.3f); lineTo(5.24f, 5.34f)
                curveTo(5.02f, 5.26f, 4.77f, 5.33f, 4.65f, 5.55f); lineTo(2.73f, 8.87f)
                curveTo(2.62f, 9.07f, 2.67f, 9.34f, 2.85f, 9.48f); lineTo(4.88f, 11.06f)
                curveTo(4.83f, 11.37f, 4.8f, 11.68f, 4.8f, 12f); curveTo(4.8f, 12.32f, 4.83f, 12.63f, 4.88f, 12.94f)
                lineTo(2.85f, 14.52f); curveTo(2.67f, 14.66f, 2.62f, 14.93f, 2.73f, 15.13f); lineTo(4.65f, 18.45f)
                curveTo(4.77f, 18.67f, 5.02f, 18.74f, 5.24f, 18.66f); lineTo(7.63f, 17.7f)
                curveTo(8.13f, 18.08f, 8.66f, 18.4f, 9.25f, 18.64f); lineTo(9.61f, 21.18f)
                curveTo(9.65f, 21.42f, 9.84f, 21.59f, 10.08f, 21.59f); lineTo(13.92f, 21.59f)
                curveTo(14.16f, 21.59f, 14.36f, 21.42f, 14.4f, 21.18f); lineTo(14.76f, 18.64f)
                curveTo(15.35f, 18.4f, 15.88f, 18.08f, 16.38f, 17.7f); lineTo(18.77f, 18.66f)
                curveTo(18.99f, 18.74f, 19.24f, 18.67f, 19.36f, 18.45f); lineTo(21.28f, 15.13f)
                curveTo(21.39f, 14.93f, 21.34f, 14.66f, 21.16f, 14.52f); close()
                moveTo(12f, 15.6f); curveTo(10.02f, 15.6f, 8.4f, 13.98f, 8.4f, 12f)
                curveTo(8.4f, 10.02f, 10.02f, 8.4f, 12f, 8.4f); curveTo(13.98f, 8.4f, 15.6f, 10.02f, 15.6f, 12f)
                curveTo(15.6f, 13.98f, 13.98f, 15.6f, 12f, 15.6f); close()
            }
        }.build()
    }
}
