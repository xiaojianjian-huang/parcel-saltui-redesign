package com.parcel.redesign.util

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * 第三方电商/快递身份码、取件码快捷入口。
 * 移植自 MashiroJKB/pickupcode 的 TaobaoDeepLinkLauncher：
 * 10 路快捷入口（1 路包启动 + 8 路 DeepLink + 1 路显式组件），包名优先、隐式兜底，带 NEW_TASK + CLEAR_TOP 保证后台预热应用也能正确路由。
 */
object IdentityCodeLauncher {
    const val CAINIAO_APP_PACKAGE = "com.cainiao.wireless"
    const val TAOBAO_PACKAGE = "com.taobao.taobao"
    const val PINDUODUO_PACKAGE = "com.xunmeng.pinduoduo"
    const val JD_PACKAGE = "com.jingdong.app.mall"
    const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"
    const val XHS_PACKAGE = "com.xingin.xhs"

    const val CAINIAO_IDENTITY_DEEPLINK =
        "tbopen://m.taobao.com/tbopen/index.html?h5Url=https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html"
    const val TAOBAO_IDENTITY_DEEPLINK =
        "taobao://m.taobao.com/tbopen/index.html?h5Url=https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code"
    const val TAOBAO_ORDER_DEEPLINK =
        "http://h5.m.taobao.com/awp/base/order/listultron.htm?tabCode=waitConfirm"
    const val PINDUODUO_IDENTITY_DEEPLINK =
        "pinduoduo://com.xunmeng.pinduoduo/mdkd/package"
    const val PINDUODUO_PICKUP_DEEPLINK =
        "pinduoduo://com.xunmeng.pinduoduo/psnl_goods_help.html?_t_module_name=assistant_pickup"
    const val JD_IDENTITY_DEEPLINK =
        "openapp.jdmobile://virtual?params=%7B%22category%22%3A%22jump%22%2C%22des%22%3A%22m%22%2C%22url%22%3A%22https%3A%2F%2Fconvenient-h5.jd.com%2FidentityCode%3Fchannel%3Dxueshengjirukou%22%7D"
    const val JD_ORDER_DEEPLINK =
        "openApp.jdMobile://virtual?params={category:jump,des:orderlist,functionId:daishouhuo}"
    const val XHS_ORDER_DEEPLINK =
        "xhsdiscover://rn/lancer-slim/order/list"
    const val DOUYIN_ORDER_ACTIVITY =
        "com.ss.android.ugc.aweme.app.DeepLinkHandlerActivity"

    const val DEEPLINK_INTENT_FLAGS: Int =
        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP

    /** 一个第三方入口：key 用于路由，label/sub 用于界面展示 */
    data class Entry(val key: String, val label: String, val sub: String)

    /** 10 路快捷入口，首页弹窗与设置页共用同一份定义，顺序一致（默认按 app 名称拼音排序，同 app 聚在一起、先身份码后订单） */
    val entries = listOf(
        Entry("cainiao_app", "菜鸟APP", "一键打开菜鸟客户端"),
        Entry("cainiao", "菜鸟身份码", "一键直达菜鸟驿站身份码"),
        Entry("douyin", "抖音订单", "一键直达抖音商城待收货订单"),
        Entry("jd", "京东身份码", "一键直达京东驿站身份码"),
        Entry("jd_order", "京东订单", "一键直达京东待收货订单"),
        Entry("pinduoduo", "拼多多身份码", "一键直达拼多多身份码"),
        Entry("pinduoduo_pickup", "拼多多取件码", "一键直达拼多多取件码"),
        Entry("taobao", "淘宝身份码", "一键直达淘宝驿站身份码"),
        Entry("taobao_order", "淘宝订单", "一键直达淘宝待收货订单"),
        Entry("xhs_order", "小红书订单", "一键直达小红书订单")
    )

    /** 按持久化 orderKeys 排列入口；新增或缺失的 key 自动追加到末尾，保证兼容老用户配置 */
    fun orderedEntries(orderKeys: List<String>): List<Entry> {
        val byKey = entries.associateBy { it.key }
        val result = orderKeys.mapNotNull { byKey[it] }.toMutableList()
        val used = result.map { it.key }.toSet()
        entries.filter { it.key !in used }.forEach { result.add(it) }
        return result
    }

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
            "pinduoduo_pickup" -> tryStartAppUri(context, PINDUODUO_PICKUP_DEEPLINK, PINDUODUO_PACKAGE) ||
                    tryStartAppUri(context, PINDUODUO_PICKUP_DEEPLINK, null)
            "jd" -> tryStartAppUri(context, JD_IDENTITY_DEEPLINK, JD_PACKAGE) ||
                    tryStartAppUri(context, JD_IDENTITY_DEEPLINK, null)
            "taobao_order" -> tryStartAppUri(context, TAOBAO_ORDER_DEEPLINK, TAOBAO_PACKAGE) ||
                    tryStartAppUri(context, TAOBAO_ORDER_DEEPLINK, null)
            "jd_order" -> tryStartAppUri(context, JD_ORDER_DEEPLINK, JD_PACKAGE) ||
                    tryStartAppUri(context, JD_ORDER_DEEPLINK, null)
            "douyin" -> tryStartComponent(context, DOUYIN_PACKAGE, DOUYIN_ORDER_ACTIVITY)
            "xhs_order" -> tryStartAppUri(context, XHS_ORDER_DEEPLINK, XHS_PACKAGE) ||
                    tryStartAppUri(context, XHS_ORDER_DEEPLINK, null)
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

    /** 显式组件启动（目标为完整 Activity 类名，而非 URI） */
    private fun tryStartComponent(context: Context, packageName: String, className: String): Boolean = try {
        context.startActivity(Intent().apply {
            component = ComponentName(packageName, className)
            addFlags(DEEPLINK_INTENT_FLAGS)
        })
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: Exception) {
        false
    }
}
