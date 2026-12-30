package com.parcel.redesign.widget

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Process
import android.provider.Settings

/**
 * HyperOS / MIUI 澎湃小部件免小部件中心审核一键添加器。
 *
 * 原理：向 com.miui.home 的 InstallWidgetReceiver 发送私有广播 INSTALL_WIDGET，
 * 带 skipConfirmDialog=true 直接落桌；前置条件是 AppOps 10017（OP_INSTALL_SHORTCUT，
 * 即 MIUI「桌面快捷方式」权限）已授权。仅适用于 MIUI 13+ / HyperOS 桌面，
 * 其它机型走 UNSUPPORTED 降级，由调用方引导手动添加。
 * 移植自 HyperOS 小组件免审核添加技术迁移手册（Salt Player 13.1.0 实证）。
 */
object MiuiWidgetInstaller {
    enum class Result { PERMISSION_REQUIRED, SENT, UNSUPPORTED, FAILED }

    /** 支持一键添加的澎湃小部件规格，与 AndroidManifest 中注册的 Provider 一一对应 */
    enum class Widget { WIDGET_2X1, WIDGET_2X2, WIDGET_4X2 }

    private const val ACTION_INSTALL_WIDGET = "com.miui.home.launcher.action.INSTALL_WIDGET"
    private const val MIUI_HOME_PACKAGE = "com.miui.home"
    private const val INSTALL_RECEIVER_CLASS = "com.miui.home.launcher.InstallWidgetReceiver"
    private const val OP_INSTALL_SHORTCUT = 10017
    private const val APP_PERM_EDITOR = "miui.intent.action.APP_PERM_EDITOR"
    private const val SECURITY_CENTER = "com.miui.securitycenter"
    private const val PERMISSIONS_EDITOR_CLASS = "com.miui.permcenter.permissions.PermissionsEditorActivity"

    private fun providerComponent(context: Context, widget: Widget) = ComponentName(
        context,
        when (widget) {
            Widget.WIDGET_2X1 -> MiuiWidget2x1::class.java
            Widget.WIDGET_2X2 -> MiuiWidget2x2::class.java
            Widget.WIDGET_4X2 -> MiuiWidget4x2::class.java
        }
    )

    fun buildIntent(context: Context, widget: Widget): Intent {
        val cn = providerComponent(context, widget)
        return Intent(ACTION_INSTALL_WIDGET)
            .setClassName(MIUI_HOME_PACKAGE, INSTALL_RECEIVER_CLASS)
            .putExtra("miui.intent.extra.provider_component_name", cn)
            .putExtra("android.intent.extra.UID", Process.myUid())
            .putExtra("packageName", cn.packageName)
            .putExtra("className", cn.className)
            .putExtra("skipConfirmDialog", true)
            .putExtra("install-widget", true)
    }

    /** 发起一键添加；权限不足返回 PERMISSION_REQUIRED，由调用方引导开启权限后重试 */
    fun install(context: Context, widget: Widget): Result = try {
        val intent = buildIntent(context, widget)
        val infos: List<ResolveInfo>? = context.packageManager.queryBroadcastReceivers(intent, 0)
        when {
            infos.isNullOrEmpty() -> Result.UNSUPPORTED
            infos.none { it.activityInfo?.exported == true } -> Result.UNSUPPORTED
            !hasShortcutPermission(context) -> Result.PERMISSION_REQUIRED
            else -> {
                context.sendBroadcast(intent)
                Result.SENT
            }
        }
    } catch (_: Exception) {
        Result.FAILED
    }

    /** AppOps 10017 = OP_INSTALL_SHORTCUT（MIUI「桌面快捷方式」权限） */
    private fun hasShortcutPermission(context: Context): Boolean {
        val aom = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        return try {
            val mode = AppOpsManager::class.java
                .getMethod("checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
                .invoke(aom, OP_INSTALL_SHORTCUT, Process.myUid(), context.packageName)
            mode is Int && mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    /** 引导用户开启「桌面快捷方式」权限，失败回退应用详情页；返回 Intent 供 Activity Result 启动以接收回调 */
    fun permissionSettingsIntent(context: Context): Intent {
        val miui = Intent(APP_PERM_EDITOR)
            .setClassName(SECURITY_CENTER, PERMISSIONS_EDITOR_CLASS)
            .putExtra("extra_pkgname", context.packageName)
        // 仅当该 Activity 存在时返回 MIUI 权限编辑器，否则回退标准应用详情页
        return if (context.packageManager.queryIntentActivities(miui, 0).isNotEmpty()) {
            miui
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
        }
    }
}
