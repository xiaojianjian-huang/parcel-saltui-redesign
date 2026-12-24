package com.parcel.redesign.util

import android.content.Context
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.RuleForm
import com.parcel.redesign.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import android.util.Base64 as AndroidBase64
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 数据与统计 —— 备份与恢复。
 * 备份对象：自定义地址（地址归类映射）+ 自己设定的规则（4 类规则源 + 规则元信息 + 表单快照）。
 * 参照电子称项目 smart-body-scale-android-miuix 的 WebDavManager：
 * 坚果云路径规范化、逐级 MKCOL 建目录、PROPFIND 探测可用同步目录、手动跟踪重定向并保留方法与认证头。
 * 用原生 HttpURLConnection 实现，不引入新依赖，避免影响包体与稳定性。
 */
object BackupManager {
    private const val BACKUP_FILE = "parcel_backup.json"
    private const val BACKUP_DIR = "Parcel"
    private const val VERSION = 1
    private const val CONNECT_TIMEOUT = 15000
    private const val READ_TIMEOUT = 15000

    private val ruleKeys = listOf("address", "code", "codeKeyword", "ignoreKeywords")

    // ---------------- 数据序列化（备份对象：自定义地址 + 自定义规则） ----------------

    /** 导出为 JSON 字符串（本地备份与 WebDAV 共用同一份数据格式） */
    fun exportJson(ctx: Context): String {
        val root = JSONObject()
        root.put("app", "parcel-saltui-redesign")
        root.put("version", VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        // 自定义地址：新数据（parcel_design_prefs）+ 原项目兼容数据（MyPrefs）
        val addrObj = JSONObject()
        Store.getAddressMappings(ctx).forEach { (k, v) -> addrObj.put(k, v) }
        root.put("addressMappings", addrObj)
        val legacyAddrArr = JSONArray()
        LegacyData.getAddressMappingsLegacy(ctx).forEach { (k, v) ->
            legacyAddrArr.put(JSONObject().apply {
                put("originalAddress", k); put("tag", v)
            })
        }
        root.put("addressMappingsLegacy", legacyAddrArr)

        // 自定义规则：4 类规则的两个数据源（MyPrefs / parcel_design_prefs）
        val rulesLegacy = JSONObject()
        val rulesDesign = JSONObject()
        ruleKeys.forEach { key ->
            val legacy = LegacyData.getCustomList(ctx, key).filter { it.isNotBlank() }
            val design = Store.getSet(ctx, key).filter { it.isNotBlank() }
            rulesLegacy.put(key, JSONArray().apply { legacy.forEach { put(it) } })
            rulesDesign.put(key, JSONArray().apply { design.forEach { put(it) } })
        }
        root.put("rulesLegacy", rulesLegacy)
        root.put("rulesDesign", rulesDesign)

        // 规则元信息（短信原文 + 外显名称）
        val metaObj = JSONObject()
        Store.getRuleMetaEntries(ctx).forEach { (key, sms, display) ->
            metaObj.put(key, JSONObject().apply { put("sms", sms); put("display", display) })
        }
        root.put("ruleMeta", metaObj)

        // 规则填写表单快照
        val formsObj = JSONObject()
        Store.getRuleFormEntries(ctx).forEach { (sms, form) ->
            formsObj.put(sms, JSONObject().apply {
                put("code", form.code)
                put("codeKeyword", form.codeKeyword)
                put("address", form.address)
                put("locker", form.locker)
                put("compartment", form.compartment)
                put("ignore", form.ignore)
            })
        }
        root.put("ruleForms", formsObj)

        return root.toString(2)
    }

    /** 从 JSON 恢复（合并策略：保留本地已有数据，叠加备份中的地址与规则，不覆盖/清空现有内容） */
    fun importJson(ctx: Context, json: String): Result<String> = runCatching {
        val root = JSONObject(json)
        if (root.optInt("version", 0) > VERSION) {
            throw Exception("备份文件版本较新，请升级应用后再恢复")
        }
        var addrCount = 0
        var ruleCount = 0

        // 自定义地址（合并）
        root.optJSONObject("addressMappings")?.let { obj ->
            obj.keys().forEach { key ->
                Store.saveAddressMapping(ctx, key, obj.optString(key))
                addrCount++
            }
        }
        root.optJSONArray("addressMappingsLegacy")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val original = o.optString("originalAddress")
                if (original.isNotBlank()) {
                    LegacyData.saveAddressMappingLegacy(ctx, original, o.optString("tag"))
                    addrCount++
                }
            }
        }

        // 自定义规则（并集合并，两个数据源分别写回）
        fun applyRules(obj: JSONObject?, write: (String, Set<String>) -> Unit) {
            if (obj == null) return
            ruleKeys.forEach { key ->
                val arr = obj.optJSONArray(key) ?: return@forEach
                val set = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
                if (set.isEmpty()) return@forEach
                write(key, set)
                ruleCount += set.size
            }
        }
        applyRules(root.optJSONObject("rulesLegacy")) { key, set ->
            LegacyData.saveCustomList(ctx, key, LegacyData.getCustomList(ctx, key) + set)
        }
        applyRules(root.optJSONObject("rulesDesign")) { key, set ->
            Store.saveSet(ctx, key, Store.getSet(ctx, key) + set)
        }

        // 规则元信息（同名 key 合并）
        root.optJSONObject("ruleMeta")?.let { obj ->
            obj.keys().forEach { key ->
                val parts = key.split("|", limit = 2)
                if (parts.size == 2) {
                    val m = obj.optJSONObject(key) ?: return@forEach
                    Store.saveRuleMeta(ctx, parts[0], parts[1], m.optString("sms"), m.optString("display"))
                }
            }
        }

        // 规则表单快照（合并）
        root.optJSONObject("ruleForms")?.let { obj ->
            obj.keys().forEach { sms ->
                val f = obj.optJSONObject(sms) ?: return@forEach
                Store.saveRuleForm(ctx, sms, RuleForm(
                    code = f.optString("code"),
                    codeKeyword = f.optString("codeKeyword"),
                    address = f.optString("address"),
                    locker = f.optString("locker"),
                    compartment = f.optString("compartment"),
                    ignore = f.optString("ignore")
                ))
            }
        }

        "恢复成功！已合并 $addrCount 条自定义地址、$ruleCount 条自定义规则"
    }

    /** 默认本地备份文件名：parcel-backup-20261221.json */
    fun defaultFileName(): String {
        val day = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
        return "parcel-backup-$day.json"
    }

    // ---------------- WebDAV 网络层（对齐电子称项目 WebDavManager） ----------------

    /** 规范化用户输入的 WebDAV URL（对齐电子称项目：补协议、坚果云 /dav/ 与子目录、补 .json） */
    private fun normalizeUrl(url: String): String {
        var trimmed = url.trim()
        if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) {
            trimmed = "https://$trimmed"
        }
        val parsed = runCatching { URL(trimmed) }.getOrNull()
        if (parsed != null && parsed.host.equals("dav.jianguoyun.com", true)) {
            val segments = parsed.path.split("/").filter { it.isNotEmpty() }
            val prefix = "https://dav.jianguoyun.com"
            when {
                segments.isEmpty() ||
                    (segments.size == 1 && segments[0].equals("dav", true)) ||
                    (segments.size == 2 && segments[0].equals("dav", true) && segments[1].endsWith(".json", true)) -> {
                    val fileName = if (segments.size == 2 && segments[1].endsWith(".json", true)) segments[1] else BACKUP_FILE
                    return "$prefix/dav/$BACKUP_DIR/$fileName"
                }
                !segments[0].equals("dav", true) -> {
                    val rest = segments.joinToString("/")
                    val suffix = if (segments.last().endsWith(".json", true)) "" else "/$BACKUP_FILE"
                    return "$prefix/dav/$rest$suffix"
                }
            }
        }
        return if (!trimmed.endsWith(".json", true)) {
            if (trimmed.endsWith("/")) "${trimmed}$BACKUP_FILE" else "$trimmed/$BACKUP_FILE"
        } else trimmed
    }

    private fun basicAuth(user: String, pass: String): String =
        "Basic " + AndroidBase64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), AndroidBase64.NO_WRAP)

    /**
     * 执行 WebDAV 请求并手动跟踪重定向：
     * HttpURLConnection 在 301/302 时可能把 PUT/MKCOL/PROPFIND 改成 GET 并丢弃认证头，
     * 故关闭自动重定向，手动转发并完整保留方法、请求体与 Authorization。
     */
    private fun execute(
        initialUrl: String,
        method: String,
        credential: String,
        body: ByteArray? = null,
        contentType: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        maxRedirects: Int = 5
    ): Response {
        var currentUrl = initialUrl
        var redirects = 0
        while (true) {
            val conn = URL(currentUrl).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = CONNECT_TIMEOUT
            conn.readTimeout = READ_TIMEOUT
            conn.requestMethod = method
            conn.setRequestProperty("Authorization", credential)
            contentType?.let { conn.setRequestProperty("Content-Type", it) }
            extraHeaders.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308) && redirects < maxRedirects) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) return Response(code, null)
                val base = URL(currentUrl)
                currentUrl = URL(base, location).toString()
                redirects++
                continue
            }
            val bytes = try {
                val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
                stream?.use { readAll(it) }
            } catch (_: Exception) { null }
            conn.disconnect()
            return Response(code, bytes)
        }
    }

    private data class Response(val code: Int, val bytes: ByteArray?)
    private fun readAll(input: InputStream): ByteArray = ByteArrayOutputStream().use { out ->
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        out.toByteArray()
    }

    /** 逐级 MKCOL 创建父目录（目录 URL 必须以 / 结尾，符合 RFC 4918） */
    private fun ensureParentDirs(fileUrl: String, credential: String) {
        val parsed = runCatching { URL(fileUrl) }.getOrNull() ?: return
        val segments = parsed.path.split("/").filter { it.isNotEmpty() }.dropLast(1)
        if (segments.isEmpty()) return
        val sb = StringBuilder("${parsed.protocol}://${parsed.host}")
        if (parsed.port != -1) sb.append(":").append(parsed.port)
        for (seg in segments) {
            sb.append("/").append(seg)
            if (parsed.host.equals("dav.jianguoyun.com", true) &&
                seg.equals("dav", true) && segments.first().equals("dav", true)) continue
            val dirUrl = "$sb/"
            runCatching { execute(dirUrl, "MKCOL", credential) }
        }
    }

    /** PROPFIND Depth:0 检查父目录是否存在且可访问 */
    private fun checkParentDirStatus(fileUrl: String, credential: String): Int {
        val parsed = runCatching { URL(fileUrl) }.getOrNull() ?: return -1
        val segments = parsed.path.split("/").filter { it.isNotEmpty() }.dropLast(1)
        val sb = StringBuilder("${parsed.protocol}://${parsed.host}")
        if (parsed.port != -1) sb.append(":").append(parsed.port)
        segments.forEach { sb.append("/").append(it) }
        val dirUrl = "$sb/"
        val body = PROPFIND_BODY.toByteArray(Charsets.UTF_8)
        return runCatching {
            execute(dirUrl, "PROPFIND", credential, body,
                "application/xml; charset=utf-8", mapOf("Depth" to "0")).code
        }.getOrDefault(-1)
    }

    /** PROPFIND Depth:1 发现账号下已有的同步目录，返回其下的目标文件 URL */
    private fun resolveFallbackFileUrl(originalFileUrl: String, credential: String): String? {
        val parsed = runCatching { URL(originalFileUrl) }.getOrNull() ?: return null
        val segments = parsed.path.split("/").filter { it.isNotEmpty() }
        val baseDirUrl = if (parsed.host.equals("dav.jianguoyun.com", true) &&
            segments.isNotEmpty() && segments[0].equals("dav", true)) {
            "https://dav.jianguoyun.com/dav/"
        } else if (segments.size >= 2) {
            "${parsed.protocol}://${parsed.host}/${segments.first()}/"
        } else {
            "${parsed.protocol}://${parsed.host}/"
        }
        val dirUrl = if (baseDirUrl.endsWith("/")) baseDirUrl else "$baseDirUrl/"
        val resp = try {
            execute(dirUrl, "PROPFIND", credential, PROPFIND_BODY.toByteArray(Charsets.UTF_8),
                "application/xml; charset=utf-8", mapOf("Depth" to "1"))
        } catch (_: Exception) { return null }
        if (resp.code != 207 && resp.code !in 200..299) return null
        val xml = resp.bytes?.toString(Charsets.UTF_8) ?: return null
        val hrefs = Regex("""<(?:[a-zA-Z0-9]+:)?href[^>]*>([^<]+)</(?:[a-zA-Z0-9]+:)?href""", RegexOption.IGNORE_CASE)
            .findAll(xml).map { it.groupValues[1].trim() }.toList()
        val normalizedBase = runCatching { URL(dirUrl).path }.getOrDefault(dirUrl).let {
            if (it.endsWith("/")) it else "$it/"
        }
        val subHref = hrefs.firstOrNull { href ->
            val path = if (href.startsWith("http://", true) || href.startsWith("https://", true))
                runCatching { URL(href).path }.getOrDefault(href) else href
            val normalized = if (path.endsWith("/")) path else "$path/"
            normalized != normalizedBase && normalized.startsWith(normalizedBase) &&
                !normalized.removeSuffix("/").endsWith(".json", true)
        } ?: return null
        val subDir = if (subHref.startsWith("http://", true) || subHref.startsWith("https://", true)) {
            if (subHref.endsWith("/")) subHref else "$subHref/"
        } else {
            val p = if (subHref.endsWith("/")) subHref else "$subHref/"
            "${parsed.protocol}://${parsed.host}$p"
        }
        return "$subDir$BACKUP_DIR/$BACKUP_FILE"
    }

    private const val PROPFIND_BODY =
        """<?xml version="1.0" encoding="utf-8" ?><D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/></D:prop></D:propfind>"""

    suspend fun testConnection(ctx: Context, url: String, user: String, pass: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (url.isBlank()) return@withContext Result.failure(Exception("请填写 WebDAV 服务器地址"))
            var target = normalizeUrl(url)
            val credential = basicAuth(user.trim(), pass)
            ensureParentDirs(target, credential)
            var dirCode = checkParentDirStatus(target, credential)
            if (dirCode == 401 || dirCode == 403 || dirCode == 404 || dirCode == 409) {
                val fallback = resolveFallbackFileUrl(target, credential)
                if (fallback != null) {
                    target = fallback
                    ensureParentDirs(target, credential)
                    dirCode = checkParentDirStatus(target, credential)
                }
            }
            if (dirCode in 200..299 || dirCode == 207) {
                Store.saveWebdavConfig(ctx, url.trim(), user.trim(), pass)
                return@withContext Result.success("连接成功，配置已保存")
            }
            val resp = execute(target, "GET", credential, extraHeaders = mapOf("Range" to "bytes=0-0"))
            when {
                resp.code in 200..299 || resp.code == 206 -> {
                    Store.saveWebdavConfig(ctx, url.trim(), user.trim(), pass)
                    Result.success("连接成功，配置已保存")
                }
                resp.code == 401 || resp.code == 403 || dirCode == 401 || dirCode == 403 ->
                    Result.failure(Exception("认证失败或目录无写入权限 (HTTP ${resp.code})"))
                dirCode == 404 || dirCode == 409 || resp.code == 404 ->
                    Result.failure(Exception("目标路径不存在 (HTTP 404)，请检查服务器地址与目录"))
                else -> Result.failure(Exception("连接失败，HTTP ${resp.code}"))
            }
        } catch (e: Exception) {
            Result.failure(Exception("连接错误：${e.localizedMessage ?: "未知错误"}"))
        }
    }

    suspend fun backup(ctx: Context, url: String, user: String, pass: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (url.isBlank()) return@withContext Result.failure(Exception("请先配置 WebDAV 服务器地址"))
            var target = normalizeUrl(url)
            val credential = basicAuth(user.trim(), pass)
            val json = exportJson(ctx).toByteArray(Charsets.UTF_8)
            var resp = execute(target, "PUT", credential, json, "application/json; charset=utf-8")
            if (resp.code == 404 || resp.code == 409 || resp.code == 403) {
                ensureParentDirs(target, credential)
                resp = execute(target, "PUT", credential, json, "application/json; charset=utf-8")
            }
            if (resp.code == 404 || resp.code == 409 || resp.code == 403) {
                val fallback = resolveFallbackFileUrl(target, credential)
                if (fallback != null && fallback != target) {
                    target = fallback
                    ensureParentDirs(target, credential)
                    resp = execute(target, "PUT", credential, json, "application/json; charset=utf-8")
                }
            }
            if (resp.code in 200..299) {
                Store.saveLastBackupTime(ctx, System.currentTimeMillis())
                Result.success("备份成功，已上传自定义地址与规则")
            } else if (resp.code == 401 || resp.code == 403) {
                Result.failure(Exception("上传被拒绝 (HTTP ${resp.code})，请检查账号密码与写入权限"))
            } else {
                Result.failure(Exception("备份失败，HTTP ${resp.code}"))
            }
        } catch (e: Exception) {
            Result.failure(Exception("备份错误：${e.localizedMessage ?: "未知错误"}"))
        }
    }

    suspend fun restore(ctx: Context, url: String, user: String, pass: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (url.isBlank()) return@withContext Result.failure(Exception("请先配置 WebDAV 服务器地址"))
            val target = normalizeUrl(url)
            val credential = basicAuth(user.trim(), pass)
            var resp = execute(target, "GET", credential)
            if (resp.code == 404) {
                val fallback = resolveFallbackFileUrl(target, credential)
                if (fallback != null && fallback != target) {
                    resp = execute(fallback, "GET", credential)
                } else {
                    return@withContext Result.failure(Exception("服务器上尚未找到备份文件"))
                }
            }
            if (resp.code !in 200..299) {
                return@withContext Result.failure(Exception("恢复失败，HTTP ${resp.code}"))
            }
            val text = resp.bytes?.toString(Charsets.UTF_8)
                ?: return@withContext Result.failure(Exception("服务器返回空数据"))
            importJson(ctx, text)
        } catch (e: Exception) {
            Result.failure(Exception("恢复错误：${e.localizedMessage ?: "未知错误"}"))
        }
    }
}
