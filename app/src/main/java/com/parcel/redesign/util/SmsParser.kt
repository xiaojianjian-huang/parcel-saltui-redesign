package com.parcel.redesign.util

import com.parcel.redesign.data.ParseResult
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * 取件短信解析器 —— 移植自 shareven/parcel 的 SmsParser，并做小幅改进：
 *  - 保留全部取件码关键词、地址关键词、中文数字柜号归一化
 *  - 改进：解析结果增加“滞留时长”所需的时间戳由调用方处理，这里保持纯解析无 Android 依赖
 */
class SmsParser {
    var preferLockerAddress: Boolean = true

    val lockerPattern: Pattern =
        Pattern.compile("""(?i)([0-9]+|[零〇一二两三四五六七八九十百]+)号(?:柜|快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜)""")
    private val compartmentPattern: Pattern =
        Pattern.compile("""([A-Za-z0-9\-*—_]+)\s*格口""")
    private val compartmentPrefixPattern: Pattern =
        Pattern.compile("""格口\s*[:：]?\s*([A-Za-z0-9\-*—_]+)""")
    private val compartmentAfterLockerPattern: Pattern =
        Pattern.compile("""(?:[0-9]+|[零〇一二两三四五六七八九十百]+)号(?:柜|快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜)\s*(?:领取|取件)?\s*([A-Za-z0-9\-*—_]+)""")
    private val unitAfterNumberPattern: Pattern =
        Pattern.compile("""^(小时|天|日|分钟|秒|元|件|个|月|年|折)""")
    private val addressPattern: Pattern =
        Pattern.compile("""(?i)(地址|收货地址|送货地址|位于|放至|已到达|到达|已到|送达|到|已放入|已存放至|已存放|放入)[\s\S]*?([\w\s-]+?(?:门牌|驿站|快递点|门面|柜|,|，|。|$|[“”"'」』]))""")
    private val codePattern: Pattern = Pattern.compile(
        """(?i)(请用|取件码为|提货号为|取货码为|提货码为|取件码"|提货号"|取货码"|提货码"|凭"|取件码“|提货号“|取货码“|提货码“|凭“|取件码（|提货号（|取货码（|提货码（|凭（|取件码『|提货号『|取货码『|提货码『|凭『|取件码【|提货号【|取货码【|提货码【|凭【|取件码\(|提货号\(|取货码\(|提货码\(|凭\(|取件码\[|提货号\[|取货码\[|提货码\[|凭\[|取件码|提货号|取货码|提货码|凭|签收码|操作码|提货编码|快件编号|快件编码|快件码|提货编号|取件编码|取件编号|收货编码|签收编码|取件編號|提貨號碼|運單碼|快遞碼|快件碼|包裹碼|貨品碼)\s*[：:]?\s*[A-Za-z0-9\s-*—]{2,}(?:[，,、][A-Za-z0-9\s-*—]{2,})*"""
    )

    private val customAddressPatterns = mutableListOf<String>()
    private val customCodePatterns = mutableListOf<Pattern>()
    private val customCodeKeywords = mutableListOf<String>()
    private val ignoreKeywords = mutableListOf<String>()

    fun parseSms(sms: String): ParseResult {
        var foundAddress = ""
        var foundCode = ""

        for (ignoreKeyword in ignoreKeywords) {
            if (ignoreKeyword.isNotBlank() && sms.contains(ignoreKeyword, ignoreCase = true)) {
                return ParseResult("", "", "", false)
            }
        }

        for (pattern in customAddressPatterns) {
            if (sms.contains(pattern, ignoreCase = true)) {
                foundAddress = pattern
                break
            }
        }
        for (pattern in customCodePatterns) {
            val m = pattern.matcher(sms)
            if (m.find()) {
                foundCode = m.group(1)?.toString() ?: ""
                break
            }
        }
        for (keyword in customCodeKeywords) {
            val km = Pattern.compile(
                """(?i)${Pattern.quote(keyword)}\s*[：:]?\s*[A-Za-z0-9\s\-*—]{2,}(?:[，,、][A-Za-z0-9\s\-*—]{2,})*"""
            ).matcher(sms)
            if (km.find()) {
                val codes = km.group(0)?.split(Regex("[，,、]"))
                foundCode = codes?.joinToString(", ") { it.trim() }
                    ?.replace(Regex("[^A-Za-z0-9-*—, ]"), "")?.trim() ?: ""
                break
            }
        }

        if (foundAddress.isEmpty()) {
            if (preferLockerAddress) {
                val lm: Matcher = lockerPattern.matcher(sms)
                foundAddress = if (lm.find()) {
                    val raw = lm.group(1) ?: ""
                    (lm.group() ?: "").replaceFirst(raw, normalizeLockerNumber(raw))
                } else ""
            }
            if (foundAddress.isEmpty()) {
                val am: Matcher = addressPattern.matcher(sms)
                var longest = ""
                while (am.find()) {
                    val cur = am.group(2)?.toString() ?: ""
                    if (cur.length > longest.length) longest = cur
                }
                foundAddress = longest
            }
        }

        val lockerMatcher: Matcher = lockerPattern.matcher(sms)
        val lockerNumber = if (lockerMatcher.find()) normalizeLockerNumber(lockerMatcher.group(1) ?: "") else ""

        val compartmentNumber = run {
            val m1 = compartmentPattern.matcher(sms)
            if (m1.find()) return@run m1.group(1) ?: ""
            val m1b = compartmentPrefixPattern.matcher(sms)
            if (m1b.find()) return@run m1b.group(1) ?: ""
            val m2 = compartmentAfterLockerPattern.matcher(sms)
            if (m2.find()) {
                val c = m2.group(1) ?: ""
                // 对齐原项目：校验匹配文本「之后」是否为时长/费用单位，排除「7号柜36小时免费」误判为格口
                val after = sms.substring(m2.end())
                if (c.isNotEmpty() && !unitAfterNumberPattern.matcher(after).find()) return@run c
            }
            ""
        }

        // 默认取件码关键词解析（当自定义规则未命中时）—— 对齐原项目：
        // 取最后一个匹配，中文关键词被清理掉，仅保留码本体
        if (foundCode.isEmpty()) {
            val cm: Matcher = codePattern.matcher(sms)
            while (cm.find()) {
                val matched = cm.group(0) ?: ""
                val codes = matched.split(Regex("[，,、]"))
                foundCode = codes.joinToString(", ") { it.trim() }
                    .replace(Regex("[^A-Za-z0-9\\-*—, ]"), "").trim()
            }
        }

        // 对齐原项目：移除地址里的标点符号与「取件」字样，避免标点被并进地址
        // （如「地址：幸福小区，取件」→「幸福小区」，而非「幸福小区，」）
        foundAddress = foundAddress.replace(Regex("[,，。“”\"'」』]"), "")
        foundAddress = foundAddress.replace("取件", "")
        foundAddress = foundAddress.trim()
        foundCode = foundCode.trim()
        val success = foundAddress.isNotBlank() && foundCode.isNotBlank()
        return ParseResult(foundAddress, foundCode, lockerNumber, success, compartmentNumber)
    }

    /** 中文数字柜号归一化为阿拉伯数字 */
    private fun normalizeLockerNumber(raw: String): String {
        if (raw.all { it.isDigit() }) return raw
        val map = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3,
            '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        var total = 0
        var section = 0
        var number = 0
        for (ch in raw) {
            when (ch) {
                '百' -> { section += (if (number == 0) 1 else number) * 100; number = 0 }
                '十' -> { section += (if (number == 0) 1 else number) * 10; number = 0 }
                in map -> number = map[ch]!!
            }
        }
        return (section + number).toString()
    }

    fun addCustomAddressPattern(p: String) { if (p.isNotBlank()) customAddressPatterns.add(p) }
    fun addCustomCodePattern(p: String) { if (p.isNotBlank()) customCodePatterns.add(Pattern.compile(p)) }
    fun addCustomCodeKeyword(k: String) { if (k.isNotBlank()) customCodeKeywords.add(k) }
    fun addIgnoreKeyword(k: String) { if (k.isNotBlank() && !ignoreKeywords.contains(k)) ignoreKeywords.add(k) }
    fun removeIgnoreKeyword(k: String) { ignoreKeywords.remove(k) }
    fun getIgnoreKeywords(): List<String> = ignoreKeywords.toList()
    fun clearAll() {
        customAddressPatterns.clear(); customCodePatterns.clear()
        customCodeKeywords.clear(); ignoreKeywords.clear()
    }
}
