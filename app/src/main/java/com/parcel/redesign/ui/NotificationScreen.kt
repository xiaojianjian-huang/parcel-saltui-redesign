package com.parcel.redesign.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.screen.ScreenCard
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.ThirdPartyDefaults
import com.parcel.redesign.service.ParcelNotificationListenerService

/** 通知监听引导与配置页（移植自原项目 UseNotificationScreen 核心功能） */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun NotificationScreen(nav: NavController, context: Context) {
    val colors = SaltTheme.colors
    var mainSwitch by remember { mutableStateOf(LegacyData.getMainSwitch(context)) }
    var accessGranted by remember { mutableStateOf(isNotificationAccessGranted(context)) }
    var batteryIgnored by remember { mutableStateOf(isBatteryIgnored(context)) }
    var systemSmsSwitch by remember { mutableStateOf(LegacyData.getSystemSmsNotifySwitch(context)) }
    var systemPkgs by remember { mutableStateOf(LegacyData.getSystemSmsPackages(context).toList()) }
    var showSmsPicker by remember { mutableStateOf(false) }
    // 标题输入「添加成功」提示去重：本次编辑过标题置 true；按 Done 或离开页面时若仍为 true 则弹 Toast 并复位，
    // 避免「按完 Done 弹一次 + 直接返回又弹一次」的重复提示。
    val titleDirty = remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            if (titleDirty.value) {
                Toast.makeText(context, "添加成功", Toast.LENGTH_SHORT).show()
                titleDirty.value = false
            }
        }
    }
    // 用 SnapshotStateMap：内部 [key]=value 修改会触发重组，否则普通 MutableMap 改元素界面不刷新（开关看着打不开）
    val pkgTitles = remember {
        mutableStateMapOf<String, String>().apply {
            // 统一读取已保存的多个标题并用「、」回显；不再为微信注入默认名字
            listOf(
                ThirdPartyDefaults.PDD_PACKAGE, ThirdPartyDefaults.DOUYIN_PACKAGE,
                ThirdPartyDefaults.XHS_PACKAGE, ThirdPartyDefaults.WECHAT_PACKAGE
            ).forEach { pkg ->
                put(pkg, LegacyData.getTitlesForPackage(context, pkg).joinToString("、"))
            }
        }
    }
    val pkgSwitches = remember {
        mutableStateMapOf<String, Boolean>().apply {
            listOf(
                ThirdPartyDefaults.PDD_PACKAGE, ThirdPartyDefaults.DOUYIN_PACKAGE,
                ThirdPartyDefaults.XHS_PACKAGE, ThirdPartyDefaults.WECHAT_PACKAGE
            ).forEach { put(it, LegacyData.getAppSwitch(context, it)) }
        }
    }

    fun refreshAccess() {
        accessGranted = isNotificationAccessGranted(context)
        batteryIgnored = isBatteryIgnored(context)
    }

    SubPage("通知取件码", nav) {
        ItemOuterTitle(text = "总开关")
        ScreenCard {
            ItemSwitcher(
                state = mainSwitch,
                onChange = {
                    // 无论是否授权，都先保存总开关状态；未授权仅额外跳转授权页，不阻塞开关本身
                    LegacyData.setMainSwitch(context, it)
                    mainSwitch = it
                    if (it) {
                        if (!accessGranted) openNotificationAccess(context)
                        try { android.service.notification.NotificationListenerService.requestRebind(
                            ComponentName(context, ParcelNotificationListenerService::class.java)) } catch (_: Exception) {}
                        // 开启总开关时拉起常驻保活服务与 5 分钟兜底闹钟
                        com.parcel.redesign.service.ListenerKeepAliveService.start(context)
                    } else {
                        // 主开关关闭时不清空下级开关值，仅通过 enabled=mainSwitch 置灰，方便下次恢复
                        showSmsPicker = false
                        com.parcel.redesign.service.ListenerKeepAliveService.stop(context)
                    }
                },
                text = "从第三方APP获取取件码",
                sub = if (accessGranted) "已获得通知读取权限" else "未授权 · 点击去授权"
            )
            if (mainSwitch && !accessGranted) {
                Item(onClick = { openNotificationAccess(context) }, text = "去授权通知读取", sub = "点击后开启本应用的通知使用权", textColor = colors.warning)
            }
            if (mainSwitch && !batteryIgnored) {
                Item(onClick = {
                    try { context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                }, text = "建议不限制耗电", sub = "点击设置电池不优化，保证后台监听稳定", textColor = colors.warning)
            }
        }

        ItemOuterTitle(text = "网络短信通知")
        ScreenCard {
            ItemSwitcher(
                state = systemSmsSwitch,
                onChange = { systemSmsSwitch = it; LegacyData.setSystemSmsNotifySwitch(context, it) },
                enabled = mainSwitch,
                text = "监听短信 App 通知",
                sub = if (!mainSwitch) "需先打开总开关" else "短信读不到时，自动保存所选短信 App 的通知"
            )
            Item(onClick = { showSmsPicker = !showSmsPicker }, enabled = mainSwitch, text = "选择短信应用",
                sub = if (!mainSwitch) "需先打开总开关" else if (systemPkgs.isEmpty()) "未选择短信应用" else "已监听：${systemPkgs.joinToString("、") { appLabel(context, it) }}")
            if (showSmsPicker) {
                candidateSmsPackages(context).forEach { pkg ->
                    Item(onClick = {
                        if (systemPkgs.contains(pkg)) { LegacyData.removeSystemSmsPackage(context, pkg) }
                        else { LegacyData.addSystemSmsPackage(context, pkg) }
                        systemPkgs = LegacyData.getSystemSmsPackages(context).toList()
                    }, text = appLabel(context, pkg), sub = if (systemPkgs.contains(pkg)) "✓ 已选择（点击取消）" else "点击选择")
                }
            }
        }

        ItemOuterTitle(text = "监听的应用")
        val listenedApps = listOf(
            ThirdPartyDefaults.PDD_PACKAGE to "拼多多",
            ThirdPartyDefaults.DOUYIN_PACKAGE to "抖音",
            ThirdPartyDefaults.XHS_PACKAGE to "小红书",
            ThirdPartyDefaults.WECHAT_PACKAGE to "微信（会话名）"
        )
        ScreenCard {
            listenedApps.forEachIndexed { index, (pkg, label) ->
                ItemSwitcher(
                    state = pkgSwitches[pkg] ?: false,
                    onChange = { pkgSwitches[pkg] = it; LegacyData.setAppSwitch(context, pkg, it) },
                    enabled = mainSwitch,
                    text = label,
                    sub = if (!mainSwitch) "需先打开总开关" else {
                        val shown = pkgTitles[pkg]?.takeIf { it.isNotBlank() }
                            ?: ThirdPartyDefaults.defaultTitleFor(pkg).ifBlank { "未设置" }
                        "监听标题：$shown"
                    }
                )
                SaltInputLine(
                    value = pkgTitles[pkg] ?: "",
                    onChange = { v ->
                        pkgTitles[pkg] = v
                        // 按逗号拆成多个标题存储（兼容顿号/分号输入）；微信不再预置默认名字
                        LegacyData.setAppTitles(context, pkg, LegacyData.splitTitles(v))
                        titleDirty.value = true
                    },
                    onDone = {
                        // 回车=完成：内容已在 onChange 实时保存，这里再确保一次并弹提示，然后复位去重标志
                        LegacyData.setAppTitles(context, pkg, LegacyData.splitTitles(pkgTitles[pkg] ?: ""))
                        Toast.makeText(context, "添加成功", Toast.LENGTH_SHORT).show()
                        titleDirty.value = false
                    },
                    enabled = mainSwitch,
                    hint = "多个标题用逗号分隔，如：标题一，标题二"
                )
                // 最后一个输入框底部补 subPadding(12dp)：Card 本身无 content padding，
                // 中间项靠下一个 Item 的顶部内边距撑开，末项无后继 Item 故需单独补，避免贴住卡片底边
                if (index == listenedApps.lastIndex) {
                    Spacer(modifier = Modifier.height(SaltTheme.dimens.subPadding))
                }
            }
        }

        ItemOuterTitle(text = "保活建议")
        ScreenCard {
            Item(onClick = { openQuickSettings(context) }, text = "下拉通知栏添加「取件码」开关", sub = "点击展开通知栏，点「编辑」将「取件码」加入快捷开关")
            Item(onClick = { openAppDetails(context) }, text = "允许自启动与后台运行", sub = "在系统设置中允许本应用自启动、关联启动")
        }
        // 刷新按钮：按官方 Subtle 样式对齐（保留浅灰底 subBackground、48dp 胶囊、15sp 字号，去 1dp 描边、字由蓝改深色）
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp)
                .height(48.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(colors.subBackground)
                .clickable {
                    refreshAccess()
                    val grantState = if (accessGranted) "通知读取已授权" else "通知读取未授权"
                    val batteryState = if (batteryIgnored) "电池不受限" else "电池优化开启"
                    Toast.makeText(context, "检测完成：$grantState，$batteryState", Toast.LENGTH_SHORT).show()
                },
            contentAlignment = Alignment.Center
        ) {
            Text("重新检测权限状态", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@OptIn(UnstableSaltUiApi::class)
@Composable
private fun SaltInputLine(
    value: String,
    onChange: (String) -> Unit,
    onDone: () -> Unit,
    hint: String,
    enabled: Boolean = true
) {
    val focusManager = LocalFocusManager.current
    Box(modifier = Modifier.fillMaxWidth()
        .padding(horizontal = SaltTheme.dimens.padding)
        // 对齐 SaltUI 官方 RoundedColumn：subBackground 色差 + Dp.Hairline 极细边框 + medium 圆角。
        .clip(SaltTheme.shapes.medium)
        .background(SaltTheme.colors.subBackground)
        .border(Dp.Hairline, SaltTheme.colors.stroke, SaltTheme.shapes.medium)
        .alpha(if (enabled) 1f else 0.5f)) {
        ItemEdit(
            text = value,
            // 过滤换行：回车键走「完成」而非插入新行；内容每次 onChange 已实时落盘
            onChange = { v -> onChange(v.replace("\n", "")) },
            hint = hint,
            readOnly = !enabled,
            // 回车键 = 完成：收键盘 + 保存 + Toast 提示（保存/提示由 onDone 处理）
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus(); onDone() })
        )
    }
}

private fun isNotificationAccessGranted(context: Context): Boolean {
    val flat = try { Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: "" } catch (_: Exception) { return false }
    val cn = ComponentName(context, ParcelNotificationListenerService::class.java)
    return flat.contains(cn.flattenToString()) || flat.contains("${context.packageName}/${ParcelNotificationListenerService::class.java.name}")
}

private fun isBatteryIgnored(context: Context): Boolean = try {
    (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(context.packageName)
} catch (_: Exception) { false }

private fun openNotificationAccess(context: Context) {
    try {
        val i = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(context, ParcelNotificationListenerService::class.java).flattenToString())
        else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        try { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }
}

/** 跳转到本应用的系统设置详情页，从中开启自启动、关联启动与后台运行权限 */
private fun openAppDetails(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Exception) {}
}

/** 展开下拉通知栏，引导用户把「取件码」Tile 加入快捷开关。反射失败不影响 Toast 提示。 */
private fun openQuickSettings(context: Context) {
    try {
        @Suppress("DEPRECATION")
        val statusBar = context.getSystemService("statusbar")
        statusBar?.javaClass?.getMethod("expandNotificationsPanel")?.let { m ->
            m.isAccessible = true
            m.invoke(statusBar)
        }
    } catch (_: Exception) {}
    Toast.makeText(context, "从顶部下拉通知栏 → 点「编辑」→ 找到「取件码」拖入快捷开关", Toast.LENGTH_LONG).show()
}

/** 取应用显示名，失败时回退包名 */
private fun appLabel(context: Context, pkg: String): String = try {
    val pm = context.packageManager
    val info = pm.getApplicationInfo(pkg, 0)
    pm.getApplicationLabel(info).toString()
} catch (_: Exception) { pkg }

private fun candidateSmsPackages(context: Context): List<String> {
    val set = mutableSetOf<String>()
    val pm = context.packageManager
    try {
        val apps = pm.getInstalledApplications(0).map { it.packageName }
        apps.filter { it.contains("sms", true) || it.contains("messag", true) || it.contains("mms", true) }.forEach { set.add(it) }
    } catch (_: Exception) {}
    if (set.isEmpty()) set.add("com.google.android.apps.messaging")
    return set.toList().sorted().take(10)
}
