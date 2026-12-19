package com.parcel.redesign.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 原项目 save_data.kt 的完整移植（用 org.json 替代 kotlinx-serialization）。
 * 所有 SharedPreferences 文件名与 key 与原项目保持一致，确保功能 1:1 对齐。
 * 供服务、接收器、小部件与 UI 共用。
 */
object LegacyData {
    const val PREFS_MAIN = "MyPrefs"
    const val PREFS_WIDGET = "parcel_prefs"

    private fun main(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS_MAIN, Context.MODE_PRIVATE)
    private fun widget(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS_WIDGET, Context.MODE_PRIVATE)

    // ---------- 时间筛选 ----------
    fun saveIndex(ctx: Context, index: Int) = main(ctx).edit().putInt("timeFilterIndex", index).apply()
    fun getIndex(ctx: Context): Int = main(ctx).getInt("timeFilterIndex", 3)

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

    // ---------- 已完成 ----------
    fun addCompletedId(ctx: Context, key: String) = addCustomList(ctx, "completedIds", key)
    fun removeCompletedId(ctx: Context, key: String) = removeFromCustomList(ctx, "completedIds", key)
    fun getCompletedIds(ctx: Context): MutableSet<String> = getCustomList(ctx, key = "completedIds")

    // ---------- 首页偏好（parcel_prefs） ----------
    fun getPreferLocker(ctx: Context) = widget(ctx).getBoolean("prefer_locker_address", true)
    fun savePreferLocker(ctx: Context, v: Boolean) = widget(ctx).edit().putBoolean("prefer_locker_address", v).apply()
    fun getShowCompleted(ctx: Context) = widget(ctx).getBoolean("show_completed_codes", true)
    fun saveShowCompleted(ctx: Context, v: Boolean) = widget(ctx).edit().putBoolean("show_completed_codes", v).apply()
    fun getShowCodeTime(ctx: Context) = widget(ctx).getBoolean("show_code_time", true)
    fun saveShowCodeTime(ctx: Context, v: Boolean) = widget(ctx).edit().putBoolean("show_code_time", v).apply()
    fun getShowCompartment(ctx: Context) = widget(ctx).getBoolean("show_compartment", true)
    fun saveShowCompartment(ctx: Context, v: Boolean) = widget(ctx).edit().putBoolean("show_compartment", v).apply()
    fun getTimeSort(ctx: Context) = widget(ctx).getBoolean("time_sort", false)
    fun saveTimeSort(ctx: Context, v: Boolean) = widget(ctx).edit().putBoolean("time_sort", v).apply()
    fun getHorizontalLayout(ctx: Context) = widget(ctx).getBoolean("horizontal_layout", false)
    fun saveHorizontalLayout(ctx: Context, v: Boolean) = widget(ctx).edit().putBoolean("horizontal_layout", v).apply()
    fun getSeniorMode(ctx: Context) = widget(ctx).getBoolean("senior_mode", false)
    fun saveSeniorMode(ctx: Context, v: Boolean) = widget(ctx).edit().putBoolean("senior_mode", v).apply()
    fun getSeniorPromptShown(ctx: Context) = widget(ctx).getBoolean("senior_prompt_shown", false)
    fun saveSeniorPromptShown(ctx: Context, v: Boolean) = widget(ctx).edit().putBoolean("senior_prompt_shown", v).apply()
    fun getNotifySmsPromptDismissed(ctx: Context) = widget(ctx).getBoolean("notify_sms_prompt_dismissed", false)
    fun saveNotifySmsPromptDismissed(ctx: Context, v: Boolean) = widget(ctx).edit().putBoolean("notify_sms_prompt_dismissed", v).apply()

    // ---------- 通知监听主开关 / 应用开关 / 标题 ----------
    fun getMainSwitch(ctx: Context) = main(ctx).getBoolean("notification_listener_enabled", false)
    fun setMainSwitch(ctx: Context, v: Boolean) = main(ctx).edit().putBoolean("notification_listener_enabled", v).apply()
    fun isMainSwitchEnabled(ctx: Context) = getMainSwitch(ctx)
    fun getAppSwitch(ctx: Context, pkg: String) = main(ctx).getBoolean("listen_package_$pkg", false)
    fun setAppSwitch(ctx: Context, pkg: String, v: Boolean) = main(ctx).edit().putBoolean("listen_package_$pkg", v).apply()
    fun isAppSwitchEnabled(ctx: Context, pkg: String) = getAppSwitch(ctx, pkg)
    fun getAppTitle(ctx: Context, pkg: String) = main(ctx).getString("listen_title_$pkg", "") ?: ""
    fun setAppTitle(ctx: Context, pkg: String, title: String) = main(ctx).edit().putString("listen_title_$pkg", title).apply()
    fun setAppTitleAt(ctx: Context, pkg: String, index: Int, title: String) =
        main(ctx).edit().putString("listen_title_${pkg}_$index", title).apply()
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
    fun getTitleForPackage(ctx: Context, pkg: String, defaultTitle: String = ""): String =
        getAppTitles(ctx, pkg, 1, defaultTitle).firstOrNull()?.takeIf { it.isNotBlank() } ?: defaultTitle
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
    fun getCustomSmsList(ctx: Context): List<SmsModelJson> = getCustomSmsByTimeFilter(ctx, 0)
    fun getCustomSmsByTimeFilter(ctx: Context, daysFilter: Int): List<SmsModelJson> {
        val arr = try { JSONArray(main(ctx).getString("custom_sms_list", "[]")) } catch (_: Exception) { JSONArray() }
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SmsModelJson(o.getString("id"), o.getString("body"), o.getLong("timestamp"))
        }
        if (daysFilter <= 0) return list
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_YEAR, -(daysFilter - 1))
        }
        return list.filter { it.timestamp >= cal.timeInMillis }
    }
    fun removeCustomSms(ctx: Context, smsId: String) {
        val arr = try { JSONArray(main(ctx).getString("custom_sms_list", "[]")) } catch (_: Exception) { JSONArray() }
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getString("id") != smsId) kept.put(o)
        }
        main(ctx).edit().putString("custom_sms_list", kept.toString()).apply()
    }

    // ---------- 日志（增强：带版本、按天过滤） ----------
    fun addLog(ctx: Context, text: String) {
        val arr = try { JSONArray(main(ctx).getString("logs_json", "[]")) } catch (_: Exception) { JSONArray() }
        val version = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
        } catch (_: Exception) { "" }
        arr.put(JSONObject().apply { put("timestamp", System.currentTimeMillis()); put("text", text); put("version", version) })
        while (arr.length() > 500) arr.remove(0)
        main(ctx).edit().putString("logs_json", arr.toString()).apply()
    }
    fun getLogs(ctx: Context, dayMillis: Long? = null): List<LogEntry> {
        val arr = try { JSONArray(main(ctx).getString("logs_json", "[]")) } catch (_: Exception) { JSONArray() }
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            LogEntry(o.getLong("timestamp"), o.getString("text"), o.optString("version", ""))
        }.sortedByDescending { it.timestamp }
        return if (dayMillis == null) list else {
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = dayMillis }
            val y = cal.get(java.util.Calendar.YEAR); val d = cal.get(java.util.Calendar.DAY_OF_YEAR)
            list.filter {
                val c = java.util.Calendar.getInstance().apply { timeInMillis = it.timestamp }
                c.get(java.util.Calendar.YEAR) == y && c.get(java.util.Calendar.DAY_OF_YEAR) == d
            }
        }
    }
    fun clearAllLogs(ctx: Context) = main(ctx).edit().remove("logs_json").apply()

    // ---------- 备注 ----------
    fun getCodeNotes(ctx: Context): Map<String, String> {
        val arr = try { JSONArray(main(ctx).getString("code_notes_json", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until arr.length()).map { arr.getJSONObject(it) }.associate { it.getString("id") to it.getString("note") }
    }
    fun saveCodeNote(ctx: Context, id: String, note: String) {
        val arr = try { JSONArray(main(ctx).getString("code_notes_json", "[]")) } catch (_: Exception) { JSONArray() }
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getString("id") != id) kept.put(o)
        }
        if (note.isNotBlank()) kept.put(JSONObject().apply { put("id", id); put("note", note.trim().take(9)) })
        main(ctx).edit().putString("code_notes_json", kept.toString()).apply()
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
    fun removeAddressMappingLegacy(ctx: Context, original: String) {
        val arr = try { JSONArray(main(ctx).getString("address_mappings_json", "[]")) } catch (_: Exception) { JSONArray() }
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getString("originalAddress") != original) kept.put(o)
        }
        main(ctx).edit().putString("address_mappings_json", kept.toString()).apply()
    }
    fun clearAddressMappings(ctx: Context) = main(ctx).edit().remove("address_mappings_json").apply()
    fun getAllTags(ctx: Context): List<String> = getAddressMappingsLegacy(ctx).values.distinct()

    fun hasCustomSameDayBody(ctx: Context, content: String): Boolean =
        getCustomSmsByTimeFilter(ctx, 1).any { it.body == content }
}

data class LogEntry(val timestamp: Long, val text: String, val version: String = "")

/** 第三方通知监听默认常量（与原项目 ThirdPartyDefaults 一致） */
object ThirdPartyDefaults {
    const val PDD_PACKAGE = "com.xunmeng.pinduoduo"
    const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"
    const val XHS_PACKAGE = "com.xingin.xhs"
    const val WECHAT_PACKAGE = "com.tencent.mm"
    const val WECHAT_DEFAULT_FIRST = "老婆"
    fun defaultTitleFor(pkg: String): String = when (pkg) {
        PDD_PACKAGE -> "商品待取件提醒"
        DOUYIN_PACKAGE -> "包裹已放至自提柜/代收点"
        XHS_PACKAGE -> "订单待取件"
        else -> ""
    }
}
