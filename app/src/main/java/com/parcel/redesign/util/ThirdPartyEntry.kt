package com.parcel.redesign.util

import android.content.Context
import android.content.Intent
import android.net.Uri

/** 电商身份码入口（移植自原项目 ThirdPartyEntry） */
fun openTaobaoIdentityEntry(context: Context) {
    val lastmile = "https://pages-fast.m.taobao.com/wow/z/uniapp/1100333/last-mile-fe/m-end-school-tab/home"
    val candidates = listOf("tbopen://m.taobao.com/tbopen/index.html?h5Url=" + Uri.encode(lastmile))
    for (u in candidates) {
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i); return
        } catch (_: Exception) {}
    }
    try {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(lastmile)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        i.setClassName("com.taobao.taobao", "com.taobao.browser.BrowserActivity")
        context.startActivity(i)
    } catch (_: Exception) {}
}

fun openPddIdentityEntry(context: Context) {
    val schemes = listOf(
        "pinduoduo://com.xunmeng.pinduoduo/mdkd/package",
        "pinduoduo://com.xunmeng.pinduoduo/",
        "pinduoduo://"
    )
    for (u in schemes) {
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i); return
        } catch (_: Exception) {}
    }
    try {
        context.packageManager.getLaunchIntentForPackage("com.xunmeng.pinduoduo")?.let {
            context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    } catch (_: Exception) {}
}
