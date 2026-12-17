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
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.screen.ScreenCard
import com.parcel.redesign.NavController
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.ThirdPartyDefaults
import com.parcel.redesign.service.ParcelNotificationListenerService
import com.parcel.redesign.SubPage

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
    var pkgTitles by remember {
        mutableStateOf(
            mapOf(
                ThirdPartyDefaults.PDD_PACKAGE to LegacyData.getAppTitle(context, ThirdPartyDefaults.PDD_PACKAGE),
                ThirdPartyDefaults.DOUYIN_PACKAGE to LegacyData.getAppTitle(context, ThirdPartyDefaults.DOUYIN_PACKAGE),
                ThirdPartyDefaults.XHS_PACKAGE to LegacyData.getAppTitle(context, ThirdPartyDefaults.XHS_PACKAGE),
                ThirdPartyDefaults.WECHAT_PACKAGE to (LegacyData.getTitlesForPackage(context, ThirdPartyDefaults.WECHAT_PACKAGE, 5, ThirdPartyDefaults.WECHAT_DEFAULT_FIRST).firstOrNull() ?: "")
            ).toMutableMap()
        )
    }
    var pkgSwitches by remember {
        mutableStateOf(
            listOf(
                ThirdPartyDefaults.PDD_PACKAGE, ThirdPartyDefaults.DOUYIN_PACKAGE,
                ThirdPartyDefaults.XHS_PACKAGE, ThirdPartyDefaults.WECHAT_PACKAGE
            ).associateWith { LegacyData.getAppSwitch(context, it) }.toMutableMap()
        )
    }

    fun refreshAccess() {
        accessGranted = isNotificationAccessGranted(context)
        batteryIgnored = isBatteryIgnored(context)
    }

    SubPage("通知监听", nav) {
        ItemOuterTip(text = "开启后可从第三方 App 通知与系统短信通知中自动提取取件码；所有处理均在本机完成。")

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
                    } else {
                        // 主开关关闭时联动关闭所有第三方 App 开关
                        pkgSwitches.keys.forEach { pkg -> LegacyData.setAppSwitch(context, pkg, false) }
                        pkgSwitches = pkgSwitches.mapValues { false }.toMutableMap()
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
                text = "监听短信 App 通知",
                sub = "短信读不到时，自动保存所选短信 App 的通知"
            )
            Item(onClick = { showSmsPicker = !showSmsPicker }, text = "选择短信应用",
                sub = if (systemPkgs.isEmpty()) "未选择短信应用" else "已监听：${systemPkgs.joinToString("、") { appLabel(context, it) }}")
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
                    // state 只反映真实存储值，不再与 mainSwitch 做「与」运算（否则总开关关闭/未授权时永远打不开）
                    state = pkgSwitches[pkg] ?: false,
                    onChange = {
                        if (!mainSwitch) {
                            Toast.makeText(context, "请先打开「从第三方APP获取取件码」总开关", Toast.LENGTH_SHORT).show()
                        } else {
                            pkgSwitches[pkg] = it; LegacyData.setAppSwitch(context, pkg, it)
                        }
                    },
                    text = label,
                    sub = if (!mainSwitch) "需先打开总开关" else
                        "监听标题：${pkgTitles[pkg]?.takeIf { it.isNotBlank() } ?: ThirdPartyDefaults.defaultTitleFor(pkg).ifBlank { "默认" }}"
                )
                SaltInputLine(
                    value = pkgTitles[pkg] ?: "",
                    onChange = { v -> pkgTitles[pkg] = v; LegacyData.setAppTitle(context, pkg, v) },
                    hint = if (pkg == ThirdPartyDefaults.WECHAT_PACKAGE) "会话名（多个用逗号分隔）" else "监听标题"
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
            Item(onClick = {}, text = "下拉通知栏添加开关", sub = "编辑快速设置，添加名为「取件码」的开关，可一键重启监听")
            Item(onClick = {}, text = "允许自启动与后台运行", sub = "在系统设置中允许本应用自启动、关联启动")
            Item(onClick = {}, text = "刷新授权状态", sub = "点击重新检测通知读取与电池状态")
        }
        // 刷新按钮单独放置：SaltUI 风格圆角按压反馈
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp)
                .clip(SaltTheme.shapes.medium).background(colors.subBackground)
                .clickable {
                    refreshAccess()
                    val grantState = if (accessGranted) "通知读取已授权" else "通知读取未授权"
                    val batteryState = if (batteryIgnored) "电池不受限" else "电池优化开启"
                    Toast.makeText(context, "检测完成：$grantState，$batteryState", Toast.LENGTH_SHORT).show()
                },
            contentAlignment = Alignment.Center
        ) {
            Text("重新检测权限状态", color = colors.highlight, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(vertical = 12.dp))
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@OptIn(UnstableSaltUiApi::class)
@Composable
private fun SaltInputLine(value: String, onChange: (String) -> Unit, hint: String) {
    Box(modifier = Modifier.fillMaxWidth()
        .padding(horizontal = SaltTheme.dimens.padding)
        .clip(SaltTheme.shapes.medium)
        .background(SaltTheme.colors.subBackground)
        .border(Dp.Hairline, SaltTheme.colors.stroke, SaltTheme.shapes.medium)) {
        ItemEdit(text = value, onChange = onChange, hint = hint)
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
