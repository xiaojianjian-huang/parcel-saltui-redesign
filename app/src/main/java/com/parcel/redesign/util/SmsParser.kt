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


    private val customAddressPatterns = mutableListOf<String>()
    private val customCodePatterns = mutableListOf<Pattern>()
    // 动态关键词：在 add 时预编译一次，避免 parseSms 每条短信都 Pattern.compile（1000 条=上千次编译）
    private val customCodeKeywordPatterns = mutableListOf<Pattern>()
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
        for (km in customCodeKeywordPatterns) {
            val m = km.matcher(sms)
            if (m.find()) {
                val codes = m.group(0)?.split(CODE_SPLIT)
                foundCode = codes?.joinToString(", ") { it.trim() }
                    ?.replace(CODE_CLEAN, "")?.trim() ?: ""
                break
            }
        }

        // 地址字段始终「中文地址优先」，不再受「优先显示柜机号」开关影响：
        // 开关只决定首页按什么维度分组（见 Repository.process 的 preferLocker），不决定地址字段内容。
        // 优先级：自定义规则 > 显式「地址：」标签 > 通用中文地址正则 > 纯柜号兜底。
        if (foundAddress.isEmpty()) {
            // 最高优先级：短信里显式写的「地址：xxx」标签，置信度最高
            val em: Matcher = explicitAddressPattern.matcher(sms)
            var explicitLongest = ""
            while (em.find()) {
                val cur = em.group(1)?.toString() ?: ""
                if (cur.length > explicitLongest.length) explicitLongest = cur
            }
            if (explicitLongest.length >= 2) foundAddress = explicitLongest
        }

        if (foundAddress.isEmpty()) {
            // 通用中文地址正则：支持「到/在/到达…」等引导词，并把「N号柜/智能柜/存放」作为终止锚点，柜号不会被吞进地址
            val am: Matcher = addressPattern.matcher(sms)
            var longest = ""
            while (am.find()) {
                val cur = am.group(2)?.toString() ?: ""
                if (cur.length > longest.length) longest = cur
            }
            // 有效地址需含中文且至少两个字，避免把纯数字柜号当成地址
            if (longest.length >= 2 && longest.any { it in '\u4e00'..'\u9fff' }) foundAddress = longest
        }

        if (foundAddress.isEmpty()) {
            // 纯柜号短信（如「凭码到5号柜取件」，没有任何中文地址）才用柜号兜底，避免地址为空
            val lm: Matcher = lockerPattern.matcher(sms)
            foundAddress = if (lm.find()) {
                val raw = lm.group(1) ?: ""
                (lm.group() ?: "").replaceFirst(raw, normalizeLockerNumber(raw))
            } else ""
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
                val codes = matched.split(CODE_SPLIT)
                foundCode = codes.joinToString(", ") { it.trim() }
                    .replace(CODE_CLEAN_DEFAULT, "").trim()
            }
        }

        // 对齐原项目：移除地址里的标点符号与「取件」字样，避免标点被并进地址
        // （如「地址：幸福小区，取件」→「幸福小区」，而非「幸福小区，」）
        foundAddress = foundAddress.replace(ADDRESS_PUNCT, "")
        foundAddress = foundAddress.replace("取件", "")
        // 去掉地址开头误并入的「凭码/取件码 + 码 + 到」前缀（如「凭码9012到东山村口超市」→「东山村口超市」）
        foundAddress = foundAddress.replaceFirst(ADDRESS_PREFIX, "")
        // 兜底：自定义规则值本身可能带柜号（如「...快递中心3号柜」），柜机号/格口已单独识别，这里剥离掉
        val stripped = lockerTailPattern.matcher(foundAddress).replaceFirst("").trim()
        if (stripped.length >= 2 && stripped.any { it in '\u4e00'..'\u9fff' }) foundAddress = stripped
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
    // 关键词在添加时编译一次；规则动态增删改由 buildParser 每次 new SmsParser 重建，故仍能即时生效
    fun addCustomCodeKeyword(k: String) {
        if (k.isNotBlank()) customCodeKeywordPatterns.add(Pattern.compile(
            """(?i)${Pattern.quote(k)}\s*[：:]?\s*[A-Za-z0-9\s\-*—]{2,}(?:[，,、][A-Za-z0-9\s\-*—]{2,})*"""
        ))
    }
    fun addIgnoreKeyword(k: String) { if (k.isNotBlank() && !ignoreKeywords.contains(k)) ignoreKeywords.add(k) }
    fun removeIgnoreKeyword(k: String) { ignoreKeywords.remove(k) }
    fun getIgnoreKeywords(): List<String> = ignoreKeywords.toList()
    fun clearAll() {
        customAddressPatterns.clear(); customCodePatterns.clear()
        customCodeKeywordPatterns.clear(); ignoreKeywords.clear()
    }
    companion object {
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
        // 内置地址规则：用 \p{L}\p{N} 覆盖中文（\w 在 JVM 下不匹配中文，导致中文地址识别不到、只能回退到「N号柜」）。
        // 并把「N号柜 / 快递柜 / 智能柜」等柜号词作为终止锚点，避免柜号被吞进地址。
        private val addressPattern: Pattern =
            Pattern.compile("""(?i)(地址|收货地址|送货地址|位于|放至|已到达|到达|已到|送达|到|已放入|已存放至|已存放|放入|在(?!\d))[\s\S]*?([\p{L}\p{N}\s\-]+?)(?:[0-9]+|[零〇一二两三四五六七八九十百]+)?号?(?:快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜|智能柜|柜|门牌|驿站|快递点|门面|存放|领取|放置|存入|取件|取您的|取你的|取快递|取包裹|自取|取货|取|,|，|。|$|[“”"'」』])""")
        // 显式「地址：xxx」标签：置信度最高的地址来源，命中即优先采用（如菜鸟驿站短信末尾的「地址：南社大街…」）
        private val explicitAddressPattern: Pattern =
            Pattern.compile("""(?:详细地址|收货地址|收件地址|取件地址|投递地址|地址)\s*[:：为]?\s*([\p{L}\p{N}\s\-]+?)(?:[，,。;；]|$|[“”"'」』]|取)""")
        // 兜底：从地址尾部剥离「N号柜 / 快递柜 / 智能柜」及其后的内容（柜机号、格口已单独识别）
        private val lockerTailPattern: Pattern =
            Pattern.compile("""\s*(?:[0-9]+|[零〇一二两三四五六七八九十百]+)号?(?:快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜|智能柜|柜)[\s\S]*$""")
        private val codePattern: Pattern = Pattern.compile(
            """(?i)(请用|取件码为|提货号为|取货码为|提货码为|取件码"|提货号"|取货码"|提货码"|凭"|取件码“|提货号“|取货码“|提货码“|凭“|取件码（|提货号（|取货码（|提货码（|凭（|取件码『|提货号『|取货码『|提货码『|凭『|取件码【|提货号【|取货码【|提货码【|凭【|取件码\(|提货号\(|取货码\(|提货码\(|凭\(|取件码\[|提货号\[|取货码\[|提货码\[|凭\[|取件码|提货号|取货码|提货码|凭|签收码|操作码|提货编码|快件编号|快件编码|快件码|提货编号|取件编码|取件编号|收货编码|签收编码|取件編號|提貨號碼|運單碼|快遞碼|快件碼|包裹碼|貨品碼)\s*[：:]?\s*[A-Za-z0-9\s-*—]{2,}(?:[，,、][A-Za-z0-9\s-*—]{2,})*"""
        )

        // parseSms 里反复使用的临时 Regex 静态化，避免每条短信重新构造
        private val CODE_SPLIT = Regex("[，,、]")
        // 自定义关键词分支的清理正则（原样保留，勿与 CODE_CLEAN_DEFAULT 合并）
        private val CODE_CLEAN = Regex("[^A-Za-z0-9-*—, ]")
        // 默认取件码分支的清理正则（原样保留，含 \\- 转义）
        private val CODE_CLEAN_DEFAULT = Regex("[^A-Za-z0-9\\-*—, ]")
        private val ADDRESS_PUNCT = Regex("[,，。“”\"'」』]")
        private val ADDRESS_PREFIX = Regex("^(?:凭取件码|凭码|取件码|提货码|取货码|凭)[A-Za-z0-9\\-*—]*到")
    }
}
