package com.parcel.redesign.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * 第三方电商/快递身份码、取件码快捷入口。
 * 移植自 MashiroJKB/pickupcode 的 TaobaoDeepLinkLauncher：
 * 7 路 DeepLink 直达，包名优先、隐式兜底，带 NEW_TASK + CLEAR_TOP 保证后台预热应用也能正确路由。
 */
object IdentityCodeLauncher {
    const val CAINIAO_APP_PACKAGE = "com.cainiao.wireless"
    const val TAOBAO_PACKAGE = "com.taobao.taobao"
    const val PINDUODUO_PACKAGE = "com.xunmeng.pinduoduo"
    const val JD_PACKAGE = "com.jingdong.app.mall"
    const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"

    const val CAINIAO_IDENTITY_DEEPLINK =
        "tbopen://m.taobao.com/tbopen/index.html?h5Url=https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html"
    const val TAOBAO_IDENTITY_DEEPLINK =
        "taobao://m.taobao.com/tbopen/index.html?h5Url=https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code"
    const val PINDUODUO_IDENTITY_DEEPLINK =
        "pinduoduo://com.xunmeng.pinduoduo/mdkd/package"
    const val JD_IDENTITY_DEEPLINK =
        "openapp.jdmobile://virtual?params=%7B%22category%22%3A%22jump%22%2C%22des%22%3A%22m%22%2C%22url%22%3A%22https%3A%2F%2Fconvenient-h5.jd.com%2FidentityCode%3Fchannel%3Dxueshengjirukou%22%7D"
    const val JD_ORDER_DEEPLINK =
        "openapp.jdmobile://virtual?params=%7B%22category%22%3A%22jump%22%2C%22des%22%3A%22orderlist%22%7D"
    const val DOUYIN_ORDER_DEEPLINK =
        "snssdk1128://ecom_order_list"

    const val DEEPLINK_INTENT_FLAGS: Int =
        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP

    /** 一个第三方入口：key 用于路由，label/sub 用于界面展示 */
    data class Entry(val key: String, val label: String, val sub: String)

    /** 7 路快捷入口，首页弹窗与设置页共用同一份定义，顺序一致 */
    val entries = listOf(
        Entry("cainiao_app", "菜鸟APP", "一键打开菜鸟客户端"),
        Entry("cainiao", "菜鸟身份码", "一键直达菜鸟驿站身份码"),
        Entry("taobao", "淘宝身份码", "一键直达淘宝驿站身份码"),
        Entry("pinduoduo", "拼多多取件码", "一键直达拼多多驿站取件码"),
        Entry("jd", "京东身份码", "一键直达京东驿站身份码"),
        Entry("jd_order", "京东订单", "一键直达京东我的订单"),
        Entry("douyin", "抖音订单", "一键直达抖音商城我的订单")
    )

    fun buildDeepLinkIntent(uriString: String, targetPackage: String?): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
            if (!targetPackage.isNullOrBlank()) setPackage(targetPackage)
            addFlags(DEEPLINK_INTENT_FLAGS)
        }

    /** 按 key 跳转；失败时给出 Toast 反馈 */
    fun launch(context: Context, key: String) {
        val ok = when (key) {
            "cainiao_app" -> tryStartAppPackage(context, CAINIAO_APP_PACKAGE)
            "cainiao" -> tryStartAppUri(context, CAINIAO_IDENTITY_DEEPLINK, TAOBAO_PACKAGE) ||
                    tryStartAppUri(context, TAOBAO_IDENTITY_DEEPLINK, TAOBAO_PACKAGE)
            "taobao" -> tryStartAppUri(context, TAOBAO_IDENTITY_DEEPLINK, TAOBAO_PACKAGE) ||
                    tryStartAppUri(context, CAINIAO_IDENTITY_DEEPLINK, TAOBAO_PACKAGE)
            "pinduoduo" -> tryStartAppUri(context, PINDUODUO_IDENTITY_DEEPLINK, PINDUODUO_PACKAGE) ||
                    tryStartAppUri(context, PINDUODUO_IDENTITY_DEEPLINK, null)
            "jd" -> tryStartAppUri(context, JD_IDENTITY_DEEPLINK, JD_PACKAGE) ||
                    tryStartAppUri(context, JD_IDENTITY_DEEPLINK, null)
            "jd_order" -> tryStartAppUri(context, JD_ORDER_DEEPLINK, JD_PACKAGE) ||
                    tryStartAppUri(context, JD_ORDER_DEEPLINK, null)
            "douyin" -> tryStartAppUri(context, DOUYIN_ORDER_DEEPLINK, DOUYIN_PACKAGE) ||
                    tryStartAppUri(context, DOUYIN_ORDER_DEEPLINK, null)
            else -> false
        }
        if (!ok) Toast.makeText(context, "未检测到对应客户端，请先安装后再试", Toast.LENGTH_SHORT).show()
    }

    private fun tryStartAppPackage(context: Context, packageName: String): Boolean = try {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: Exception) {
        false
    }

    private fun tryStartAppUri(context: Context, uriString: String, targetPackage: String?): Boolean = try {
        context.startActivity(buildDeepLinkIntent(uriString, targetPackage))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: Exception) {
        false
    }
}
