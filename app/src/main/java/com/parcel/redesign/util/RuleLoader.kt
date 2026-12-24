package com.parcel.redesign.util

import android.content.Context
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.data.Store

/** 从持久化规则加载解析器（对齐原项目 loadCustomRulesToParser），合并两个数据源 */
fun loadCustomRulesToParser(context: Context, parser: SmsParser) {
    listOf("address", "code", "codeKeyword", "ignoreKeywords").associateWith { key ->
        (LegacyData.getCustomList(context, key) + Store.getSet(context, key)).filter { it.isNotBlank() }
    }.let { rules ->
        rules["address"]?.forEach { parser.addCustomAddressPattern(it) }
        rules["code"]?.forEach { parser.addCustomCodePattern(it) }
        rules["codeKeyword"]?.forEach { parser.addCustomCodeKeyword(it) }
        rules["ignoreKeywords"]?.forEach { parser.addIgnoreKeyword(it) }
    }
    // 以设置页开关为准：关闭后不再优先把「N号柜」识别为取件地址
    parser.preferLockerAddress = Store.getBool(context, "prefer_locker", false)
}

/** 全局广播 action：自定义短信已添加，用于刷新 UI 与小部件 */
const val ACTION_CUSTOM_SMS_ADDED = "com.parcel.redesign.CUSTOM_SMS_ADDED"
