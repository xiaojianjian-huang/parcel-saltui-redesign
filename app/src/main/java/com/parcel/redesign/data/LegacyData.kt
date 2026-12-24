package com.parcel.redesign.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 原项目 save_data.kt 的移植（用 org.json 替代 kotlinx-serialization）。
 * 所有 SharedPreferences 文件名与 key 与原项目保持一致，确保功能 1:1 对齐。
 * 供服务、接收器、小部件与 UI 共用；仅保留实际在用的读写方法。
 */
object LegacyData {
    const val PREFS_MAIN = "MyPrefs"
    const val PREFS_WIDGET = "parcel_prefs"

    private fun main(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS_MAIN, Context.MODE_PRIVATE)
    private fun widget(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS_WIDGET, Context.MODE_PRIVATE)

    // ---------- 通用字符串集合 ----------
    fun saveCustomList(ctx: Context, key: String, set: Set<String>) = main(ctx).edit().putStringSet(key, set).apply()
    fun getCustomList(ctx: Context, key: String): MutableSet<String> =
        main(ctx).getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
    fun addCustomList(ctx: Context, key: String, value: String) {
        val s = getCustomList(ctx, key); s.add(value); saveCustomList(ctx, key, s)
    }
    fun removeFromCustomList(ctx: Context, key: String, value: String) {
        val s = getCustomList(ctx, key); s.remove(value); saveCustomList(ctx, key, s)
    }

    // ---------- 首页偏好（parcel_prefs） ----------
    fun getSeniorMode(ctx: Context) = widget(ctx).getBoolean("senior_mode", false)

    // ---------- 通知监听主开关 / 应用开关 / 标题 ----------
    fun getMainSwitch(ctx: Context) = main(ctx).getBoolean("notification_listener_enabled", false)
    fun setMainSwitch(ctx: Context, v: Boolean) = main(ctx).edit().putBoolean("notification_listener_enabled", v).apply()
    fun isMainSwitchEnabled(ctx: Context) = getMainSwitch(ctx)
    fun getAppSwitch(ctx: Context, pkg: String) = main(ctx).getBoolean("listen_package_$pkg", false)
    fun setAppSwitch(ctx: Context, pkg: String, v: Boolean) = main(ctx).edit().putBoolean("listen_package_$pkg", v).apply()
    fun isAppSwitchEnabled(ctx: Context, pkg: String) = getAppSwitch(ctx, pkg)
    fun getAppTitles(ctx: Context, pkg: String, count: Int = 5, defaultFirst: String = ""): List<String> {
        val jsonStr = main(ctx).getString("listen_titles_$pkg", null)
        if (!jsonStr.isNullOrBlank()) {
            return try {
                val arr = JSONArray(jsonStr)
                (0 until arr.length()).map { arr.optString(it) }
            } catch (_: Exception) { emptyList() }
        }
        // 旧键回退
        val result = mutableListOf<String>()
        for (i in 0 until count) {
            val k = if (i == 0) "listen_title_$pkg" else "listen_title_${pkg}_$i"
            val v = main(ctx).getString(k, null)
            if (!v.isNullOrBlank()) result.add(v)
        }
        return if (result.isEmpty()) listOf(defaultFirst) else result
    }
    fun setAppTitles(ctx: Context, pkg: String, titles: List<String>) {
        val arr = JSONArray()
        titles.map { it.trim() }.filter { it.isNotBlank() }.forEach { arr.put(it) }
        main(ctx).edit().putString("listen_titles_$pkg", arr.toString()).apply()
    }
    fun getTitlesForPackage(ctx: Context, pkg: String, count: Int = 5, defaultFirst: String? = null): List<String> {
        val list = getAppTitles(ctx, pkg, count, defaultFirst ?: "")
        return if (list.isEmpty() && defaultFirst != null) listOf(defaultFirst) else list
    }

    /** 把输入框文本按中英文逗号/顿号/分号拆成多个标题（兼容旧的单值数据） */
    fun splitTitles(text: String): List<String> =
        text.split(Regex("[,，、;；]")).map { it.trim() }.filter { it.isNotBlank() }

    // ---------- 系统短信通知监听 ----------
    fun getSystemSmsNotifySwitch(ctx: Context) = main(ctx).getBoolean("listen_system_sms_notify", true)
    fun setSystemSmsNotifySwitch(ctx: Context, v: Boolean) = main(ctx).edit().putBoolean("listen_system_sms_notify", v).apply()
    fun getSystemSmsPackages(ctx: Context): MutableSet<String> =
        main(ctx).getStringSet("system_sms_pkgs", emptySet())?.toMutableSet() ?: mutableSetOf()
    fun setSystemSmsPackages(ctx: Context, pkgs: Set<String>) = main(ctx).edit().putStringSet("system_sms_pkgs", pkgs).apply()
    fun addSystemSmsPackage(ctx: Context, pkg: String) { val s = getSystemSmsPackages(ctx); s.add(pkg); setSystemSmsPackages(ctx, s) }
    fun removeSystemSmsPackage(ctx: Context, pkg: String) { val s = getSystemSmsPackages(ctx); s.remove(pkg); setSystemSmsPackages(ctx, s) }

    // ---------- 自定义短信 ----------
    fun addCustomSms(ctx: Context, sms: SmsModelJson) {
        val arr = try { JSONArray(main(ctx).getString("custom_sms_list", "[]")) } catch (_: Exception) { JSONArray() }
        val o = JSONObject().apply { put("id", sms.id); put("body", sms.body); put("timestamp", sms.timestamp) }
        arr.put(o)
        main(ctx).edit().putString("custom_sms_list", arr.toString()).apply()
    }

    // ---------- 日志 ----------
    // 统一走 Store（key=logs）：此前业务日志写在独立的 logs_json，日志页/导出只读 logs，导致
    // 通知/短信/广播等日志全部看不到。改为委托 Store.addLog，一处写入、一处展示、一处导出。
    fun addLog(ctx: Context, text: String) {
        Store.addLog(ctx, text)
    }

    // ---------- 地址归类 ----------
    fun getAddressMappingsLegacy(ctx: Context): Map<String, String> {
        val arr = try { JSONArray(main(ctx).getString("address_mappings_json", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .associate { it.getString("originalAddress") to it.getString("tag") }
    }
    fun saveAddressMappingLegacy(ctx: Context, original: String, tag: String) {
        val arr = try { JSONArray(main(ctx).getString("address_mappings_json", "[]")) } catch (_: Exception) { JSONArray() }
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getString("originalAddress") != original) kept.put(o)
        }
        kept.put(JSONObject().apply { put("originalAddress", original); put("tag", tag) })
        main(ctx).edit().putString("address_mappings_json", kept.toString()).apply()
    }
}

/** 第三方通知监听默认常量（与原项目 ThirdPartyDefaults 一致） */
object ThirdPartyDefaults {
    const val PDD_PACKAGE = "com.xunmeng.pinduoduo"
    const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"
    const val XHS_PACKAGE = "com.xingin.xhs"
    const val WECHAT_PACKAGE = "com.tencent.mm"
    fun defaultTitleFor(pkg: String): String = when (pkg) {
        PDD_PACKAGE -> "商品待取件提醒"
        DOUYIN_PACKAGE -> "包裹已放至自提柜/代收点"
        XHS_PACKAGE -> "订单待取件"
        else -> ""
    }
}
