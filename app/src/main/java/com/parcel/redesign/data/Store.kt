package com.parcel.redesign.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本地持久化 —— 移植自原项目 save_data.kt，改用 Android 内置 org.json，
 * 避免引入 kotlinx-serialization 插件，降低构建复杂度。
 */
object Store {
    private const val PREFS = "parcel_design_prefs"
    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------- 字符串集合 ----------
    fun getSet(ctx: Context, key: String): MutableSet<String> =
        sp(ctx).getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()

    fun saveSet(ctx: Context, key: String, set: Set<String>) {
        sp(ctx).edit().putStringSet(key, set).apply()
    }

    fun addToSet(ctx: Context, key: String, value: String) {
        val s = getSet(ctx, key); s.add(value); saveSet(ctx, key, s)
    }

    fun removeFromSet(ctx: Context, key: String, value: String) {
        val s = getSet(ctx, key); s.remove(value); saveSet(ctx, key, s)
    }

    // ---------- 布尔 / 字符串 ----------
    fun getBool(ctx: Context, key: String, def: Boolean = false): Boolean =
        sp(ctx).getBoolean(key, def)

    fun saveBool(ctx: Context, key: String, value: Boolean) {
        sp(ctx).edit().putBoolean(key, value).apply()
    }

    fun getStr(ctx: Context, key: String, def: String = ""): String =
        sp(ctx).getString(key, def) ?: def

    fun saveStr(ctx: Context, key: String, value: String) {
        sp(ctx).edit().putString(key, value).apply()
    }

    // ---------- 自定义短信列表（JSON） ----------
    fun getCustomSms(ctx: Context): List<SmsModelJson> {
        val raw = getStr(ctx, "custom_sms", "[]")
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SmsModelJson(o.getString("id"), o.getString("body"), o.getLong("timestamp"))
            }
        } catch (e: Exception) { emptyList() }
    }

    fun addCustomSms(ctx: Context, sms: SmsModelJson) {
        val list = getCustomSms(ctx).toMutableList()
        list.add(sms)
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("body", it.body); put("timestamp", it.timestamp)
            })
        }
        saveStr(ctx, "custom_sms", arr.toString())
    }

    // ---------- 地址归类映射（JSON） ----------
    fun getAddressMappings(ctx: Context): Map<String, String> {
        val raw = getStr(ctx, "address_mappings", "{}")
        return try {
            val o = JSONObject(raw)
            val map = mutableMapOf<String, String>()
            o.keys().forEach { key -> map[key] = o.getString(key) }
            map
        } catch (e: Exception) { emptyMap() }
    }

    /** 地址的显示文本：优先用用户自定义的标签，没有映射时回退到原始（解析）地址。
     *  仅用于界面展示；规则匹配、解析结果等数据层必须保留原始地址，不可调用此方法。 */
    fun displayAddress(ctx: Context, original: String): String =
        getAddressMappings(ctx)[original]?.takeIf { it.isNotBlank() } ?: original

    fun saveAddressMapping(ctx: Context, original: String, tag: String) {
        val map = getAddressMappings(ctx).toMutableMap()
        map[original] = tag
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        saveStr(ctx, "address_mappings", o.toString())
    }

    fun removeAddressMapping(ctx: Context, original: String) {
        val map = getAddressMappings(ctx).toMutableMap()
        map.remove(original)
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        saveStr(ctx, "address_mappings", o.toString())
    }

    // ---------- 取件码备注（JSON） ----------
    fun getNotes(ctx: Context): Map<String, String> = getAddressMappings(ctx).let {
        val raw = getStr(ctx, "code_notes", "{}")
        try {
            val o = JSONObject(raw); val map = mutableMapOf<String, String>()
            o.keys().forEach { key -> map[key] = o.getString(key) }; map
        } catch (e: Exception) { emptyMap() }
    }

    fun saveNote(ctx: Context, id: String, note: String) {
        val raw = getStr(ctx, "code_notes", "{}")
        val o = try { JSONObject(raw) } catch (e: Exception) { JSONObject() }
        if (note.isBlank()) o.remove(id) else o.put(id, note.take(9))
        saveStr(ctx, "code_notes", o.toString())
    }

    // ---------- 取件完成时间（用于「隐藏已取件记录」按时间过滤） ----------
    fun getCompleteTimes(ctx: Context): Map<String, Long> {
        val raw = getStr(ctx, "complete_times", "{}")
        return try {
            val o = JSONObject(raw)
            val map = mutableMapOf<String, Long>()
            o.keys().forEach { key -> map[key] = o.getLong(key) }
            map
        } catch (e: Exception) { emptyMap() }
    }

    fun saveCompleteTime(ctx: Context, id: String, ts: Long) {
        val map = getCompleteTimes(ctx).toMutableMap()
        map[id] = ts
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        saveStr(ctx, "complete_times", o.toString())
    }

    fun removeCompleteTime(ctx: Context, id: String) {
        val map = getCompleteTimes(ctx).toMutableMap()
        map.remove(id)
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        saveStr(ctx, "complete_times", o.toString())
    }

    // ---------- 规则元信息（短信原文 + 外显名称，key = "type|value"） ----------
    fun saveRuleMeta(ctx: Context, type: String, value: String, sms: String, display: String) {
        val raw = getStr(ctx, "rule_meta", "{}")
        val o = try { JSONObject(raw) } catch (e: Exception) { JSONObject() }
        o.put("$type|$value", JSONObject().apply {
            put("sms", sms)
            put("display", display)
        })
        saveStr(ctx, "rule_meta", o.toString())
    }

    fun getRuleMeta(ctx: Context, type: String, value: String): Pair<String, String> {
        val raw = getStr(ctx, "rule_meta", "{}")
        return try {
            val o = JSONObject(raw)
            val m = o.optJSONObject("$type|$value")
            if (m == null) "" to "" else (m.optString("sms") to m.optString("display"))
        } catch (e: Exception) { "" to "" }
    }

    fun removeRuleMeta(ctx: Context, type: String, value: String) {
        val raw = getStr(ctx, "rule_meta", "{}")
        val o = try { JSONObject(raw) } catch (e: Exception) { JSONObject() }
        o.remove("$type|$value")
        saveStr(ctx, "rule_meta", o.toString())
    }

    /** 规则元信息条目：first=key("type|value"), second=短信原文, third=外显名称 */
    fun getRuleMetaEntries(ctx: Context): List<Triple<String, String, String>> {
        val raw = getStr(ctx, "rule_meta", "{}")
        val o = try { JSONObject(raw) } catch (e: Exception) { JSONObject() }
        val out = mutableListOf<Triple<String, String, String>>()
        for (k in o.keys()) {
            val m = o.optJSONObject(k) ?: continue
            out.add(Triple(k, m.optString("sms"), m.optString("display")))
        }
        return out
    }

    /** 按短信原文删除该规则组的所有 pattern（两个数据源 + 元信息）。
     *  一次添加会按填写字段生成 address/code/codeKeyword 多条规则，它们共用同一短信原文，
     *  编辑与删除需整组联动，避免残留导致重复显示。 */
    fun removeAllRulesBySms(ctx: Context, targetSms: String) {
        if (targetSms.isBlank()) return
        // 表单快照随规则组一起删除，避免编辑/删除后残留旧填写数据
        removeRuleForm(ctx, targetSms)
        val raw = getStr(ctx, "rule_meta", "{}")
        val o = try { JSONObject(raw) } catch (e: Exception) { JSONObject() }
        val main = ctx.getSharedPreferences(LegacyData.PREFS_MAIN, Context.MODE_PRIVATE)
        // 注意：JSONObject.keys() 返回底层 HashMap 的 fail-fast 迭代器，不能在遍历中 remove，
        // 否则一条短信对应多条规则元信息时会抛 ConcurrentModificationException 导致编辑保存闪退。
        // 先收集待删 key，遍历结束后统一删除。
        val keysToRemove = mutableListOf<String>()
        for (k in o.keys()) {
            val m = o.optJSONObject(k) ?: continue
            if (m.optString("sms") != targetSms) continue
            val parts = k.split("|", limit = 2)
            if (parts.size == 2) {
                val type = parts[0]; val value = parts[1]
                // parcel_design_prefs 源
                getSet(ctx, type).let { s -> if (s.remove(value)) saveSet(ctx, type, s) }
                // MyPrefs 源
                val ms = (main.getStringSet(type, emptySet()) ?: emptySet()).toMutableSet()
                if (ms.remove(value)) main.edit().putStringSet(type, ms).apply()
            }
            keysToRemove.add(k)
        }
        keysToRemove.forEach { o.remove(it) }
        saveStr(ctx, "rule_meta", o.toString())
    }

    // ---------- 规则填写表单快照（按短信原文索引，编辑规则时完整回填原始填写数据） ----------
    /** 保存添加/编辑规则时用户填写的完整表单，key 为短信原文，便于再次编辑时原样回填 */
    fun saveRuleForm(ctx: Context, sms: String, form: RuleForm) {
        if (sms.isBlank()) return
        val raw = getStr(ctx, "rule_forms", "{}")
        val o = try { JSONObject(raw) } catch (e: Exception) { JSONObject() }
        o.put(sms, JSONObject().apply {
            put("code", form.code)
            put("codeKeyword", form.codeKeyword)
            put("address", form.address)
            put("locker", form.locker)
            put("compartment", form.compartment)
            put("ignore", form.ignore)
        })
        saveStr(ctx, "rule_forms", o.toString())
    }

    /** 读取某条短信原文对应的填写表单快照 */
    fun getRuleForm(ctx: Context, sms: String): RuleForm? {
        if (sms.isBlank()) return null
        val raw = getStr(ctx, "rule_forms", "{}")
        return try {
            val o = JSONObject(raw)
            val f = o.optJSONObject(sms) ?: return null
            RuleForm(
                code = f.optString("code"),
                codeKeyword = f.optString("codeKeyword"),
                address = f.optString("address"),
                locker = f.optString("locker"),
                compartment = f.optString("compartment"),
                ignore = f.optString("ignore")
            )
        } catch (e: Exception) { null }
    }

    fun removeRuleForm(ctx: Context, sms: String) {
        if (sms.isBlank()) return
        val raw = getStr(ctx, "rule_forms", "{}")
        val o = try { JSONObject(raw) } catch (e: Exception) { JSONObject() }
        o.remove(sms)
        saveStr(ctx, "rule_forms", o.toString())
    }

    /** 读取全部规则表单快照（key 为短信原文），供备份/恢复使用 */
    fun getRuleFormEntries(ctx: Context): Map<String, RuleForm> {
        val raw = getStr(ctx, "rule_forms", "{}")
        val o = try { JSONObject(raw) } catch (e: Exception) { JSONObject() }
        val out = linkedMapOf<String, RuleForm>()
        for (k in o.keys()) {
            val f = o.optJSONObject(k) ?: continue
            out[k] = RuleForm(
                code = f.optString("code"),
                codeKeyword = f.optString("codeKeyword"),
                address = f.optString("address"),
                locker = f.optString("locker"),
                compartment = f.optString("compartment"),
                ignore = f.optString("ignore")
            )
        }
        return out
    }

    // ---------- WebDAV 云端备份配置 ----------
    fun getWebdavUrl(ctx: Context): String = getStr(ctx, "webdav_url")
    fun getWebdavUser(ctx: Context): String = getStr(ctx, "webdav_user")
    fun getWebdavPass(ctx: Context): String = getStr(ctx, "webdav_pass")
    fun saveWebdavConfig(ctx: Context, url: String, user: String, pass: String) {
        sp(ctx).edit()
            .putString("webdav_url", url)
            .putString("webdav_user", user)
            .putString("webdav_pass", pass)
            .apply()
    }
    fun getLastBackupTime(ctx: Context): Long = getLong(ctx, "last_backup_time")
    fun saveLastBackupTime(ctx: Context, ts: Long) = saveLong(ctx, "last_backup_time", ts)

    fun getLong(ctx: Context, key: String, def: Long = 0L): Long =
        try { sp(ctx).getLong(key, def) } catch (_: Exception) { def }
    fun saveLong(ctx: Context, key: String, value: Long) = sp(ctx).edit().putLong(key, value).apply()

    /** 毫秒时长格式化为「35秒 / 4分31秒 / 1小时20分 / 2天3小时」，用于保活与退出归因日志 */
    fun formatDuration(ms: Long): String {
        if (ms < 60_000) return "${ms / 1000}秒"
        val minutes = ms / 60_000
        if (minutes < 60) return "${minutes}分${(ms % 60_000) / 1000}秒"
        val hours = minutes / 60
        if (hours < 24) return "${hours}小时${minutes % 60}分"
        return "${hours / 24}天${hours % 24}小时"
    }

    // ---------- 运行日志（对齐原版 LogEntry：时间戳 + 正文 + 版本号） ----------
    data class LogEntry(val t: Long, val text: String, val version: String = "")

    /** 写入一条业务运行日志，附带版本号（对齐原版 addLog）。 */
    fun addLog(ctx: Context, text: String, sync: Boolean = false) {
        val raw = getStr(ctx, "logs", "[]")
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val ver = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
        arr.put(JSONObject().apply {
            put("t", System.currentTimeMillis()); put("text", text); put("version", ver)
        })
        while (arr.length() > 500) arr.remove(0)
        val editor = sp(ctx).edit().putString("logs", arr.toString())
        if (sync) editor.commit() else editor.apply()
    }

    fun getLogs(ctx: Context): List<LogEntry> {
        val raw = getStr(ctx, "logs", "[]")
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                LogEntry(o.getLong("t"), o.getString("text"), o.optString("version", ""))
            }.reversed()
        } catch (e: Exception) { emptyList() }
    }

    fun clearLogs(ctx: Context) = saveStr(ctx, "logs", "[]")

    /** 导出为可分享的纯文本（含版本/时间/机型，便于用户发给开发者定位问题） */
    fun exportLogsText(ctx: Context): String {
        val sb = StringBuilder()
        val version = try {
            val p = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            "${p.versionName} (${p.versionCode})"
        } catch (_: Exception) { "?" }
        sb.appendLine("=== Parcel 运行日志 ===")
        sb.appendLine("版本: $version")
        sb.appendLine("机型: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        sb.appendLine("Android: ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
        val night = ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        sb.appendLine("主题: ${if (night == android.content.res.Configuration.UI_MODE_NIGHT_YES) "深色" else "浅色"}")
        val dm = ctx.resources.displayMetrics
        sb.appendLine("分辨率: ${dm.widthPixels}x${dm.heightPixels} (密度 ${dm.density})")
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
        sb.appendLine("导出时间: ${fmt.format(java.util.Date())}")
        sb.appendLine("日志条数: ${getLogs(ctx).size}")
        sb.appendLine("------------------------")
        getLogs(ctx).forEach { (t, text, ver) ->
            sb.appendLine("${if (ver.isNotBlank()) "[v$ver] " else ""}${fmt.format(java.util.Date(t))}\n$text")
        }
        return sb.toString()
    }

    // ---------- 手动编辑覆盖（按短信 id 存解析结果，编辑后优先使用） ----------
    fun getEdits(ctx: Context): Map<String, ParseEdit> {
        val raw = getStr(ctx, "parse_edits", "{}")
        return try {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, ParseEdit>()
            val it = obj.keys()
            while (it.hasNext()) {
                val k = it.next()
                val o = obj.getJSONObject(k)
                map[k] = ParseEdit(
                    o.optString("code", ""), o.optString("address", ""),
                    o.optString("locker", ""), o.optString("compartment", "")
                )
            }
            map
        } catch (e: Exception) { emptyMap() }
    }

    fun saveEdit(ctx: Context, id: String, edit: ParseEdit) {
        val map = getEdits(ctx).toMutableMap()
        map[id] = edit
        val obj = JSONObject()
        map.forEach { (k, v) ->
            obj.put(k, JSONObject().apply {
                put("code", v.code); put("address", v.address)
                put("locker", v.lockerNumber); put("compartment", v.compartmentNumber)
            })
        }
        saveStr(ctx, "parse_edits", obj.toString())
    }
}

/** 用户手动编辑后的解析结果覆盖 */
data class ParseEdit(
    val code: String,
    val address: String,
    val lockerNumber: String = "",
    val compartmentNumber: String = ""
)

/** 添加/编辑规则时用户填写的完整表单快照（编辑时原样回填，在此基础修改） */
data class RuleForm(
    val code: String = "",
    val codeKeyword: String = "",
    val address: String = "",
    val locker: String = "",
    val compartment: String = "",
    val ignore: String = ""
)

data class SmsModelJson(val id: String, val body: String, val timestamp: Long)
