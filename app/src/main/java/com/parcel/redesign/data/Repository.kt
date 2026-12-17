package com.parcel.redesign.data

import android.content.Context
import com.parcel.redesign.util.SmsParser
import com.parcel.redesign.util.SmsUtil
import com.parcel.redesign.util.isSameDay

/**
 * 数据仓库：把系统短信 + 自定义短信聚合、解析、按地址分组、应用完成态。
 * 移植自原项目 SmsProcessor + ParcelViewModel 的核心逻辑。
 */
object Repository {

    fun buildParser(ctx: Context): SmsParser {
        val p = SmsParser()
        // 合并两个数据源的规则：MyPrefs（原项目/新增规则）与 parcel_design_prefs（旧版规则）
        val rules = listOf("address", "code", "codeKeyword", "ignoreKeywords").associateWith { key ->
            (LegacyData.getCustomList(ctx, key) + Store.getSet(ctx, key)).filter { it.isNotBlank() }
        }
        rules["address"]?.forEach { p.addCustomAddressPattern(it) }
        rules["code"]?.forEach { p.addCustomCodePattern(it) }
        rules["codeKeyword"]?.forEach { p.addCustomCodeKeyword(it) }
        rules["ignoreKeywords"]?.forEach { p.addIgnoreKeyword(it) }
        // 以设置页开关为准：关闭后不再优先把「N号柜」识别为取件地址
        p.preferLockerAddress = Store.getBool(ctx, "prefer_locker", true)
        return p
    }

    fun loadProcessResult(ctx: Context): ProcessResult {
        val daysFilter = Regex("近 (\\d+) 天")
            .find(Store.getStr(ctx, "filter", "全部"))?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val system = SmsUtil.readSms(ctx, daysFilter)
        val custom = Store.getCustomSms(ctx).map { SmsModel(it.id, it.body, it.timestamp) }
        val all = system + custom
        return process(
            all,
            buildParser(ctx),
            Store.getSet(ctx, "completedIds").toList(),
            Store.getAddressMappings(ctx),
            Store.getEdits(ctx),
            preferLocker = Store.getBool(ctx, "prefer_locker", true)
        )
    }

    fun process(
        messages: List<SmsModel>,
        parser: SmsParser,
        completedIds: List<String>,
        mappings: Map<String, String>,
        edits: Map<String, ParseEdit> = emptyMap(),
        preferLocker: Boolean = true
    ): ProcessResult {
        val success = mutableListOf<SmsData>()
        val map = linkedMapOf<String, ParcelData>()
        val failed = mutableListOf<SmsModel>()

        messages.forEach { sms ->
            // 优先使用用户手动编辑后的解析结果
            val r = edits[sms.id]?.let { e ->
                ParseResult(e.address, e.code, e.lockerNumber,
                    e.address.isNotBlank() && e.code.isNotBlank(), e.compartmentNumber)
            } ?: parser.parseSms(sms.body)
            if (r.success) {
                val key = "${sms.id}_${sms.timestamp}"
                // 地址字段始终是中文地址（用于添加页/规则页/岛上的显示）；
                // 分组维度与地址显示解耦：开启「优先显示柜机号」时按柜号分组（分组标题为「N号柜」），否则按地址分组。
                val displayAddress = mappings[r.address] ?: r.address
                val groupTitle = if (preferLocker && r.lockerNumber.isNotBlank()) "${r.lockerNumber}号柜" else displayAddress
                val data = SmsData(r.address, r.code, sms, key, false, r.lockerNumber, r.compartmentNumber)
                success.add(data)
                val parcel = map.getOrPut(groupTitle) { ParcelData(groupTitle, mutableListOf()) }
                val dup = parcel.smsDataList.any {
                    it.address == data.address && it.code == data.code && isSameDay(it.sms.timestamp, sms.timestamp)
                }
                if (!dup) parcel.smsDataList.add(data.copy())
            } else {
                failed.add(sms)
            }
        }

        success.sortByDescending { it.sms.timestamp }
        failed.sortByDescending { it.timestamp }
        map.values.forEach { parcel ->
            parcel.smsDataList.sortWith(compareBy(
                { it.lockerNumber.isEmpty() },
                { it.lockerNumber.toIntOrNull() ?: Int.MAX_VALUE },
                { it.code }
            ))
        }
        return ProcessResult(success, recalculate(map.values.toList(), completedIds), failed)
    }

    fun recalculate(parcels: List<ParcelData>, completedIds: List<String>): List<ParcelData> {
        val set = HashSet(completedIds)
        val result = parcels.map { parcel ->
            val list = parcel.smsDataList.map { d ->
                val completed = set.contains(d.id) || set.contains("${d.sms.id}_${d.sms.timestamp}")
                d.copy(isCompleted = completed)
            }.toMutableList()
            val num = list.count { !it.isCompleted }
            parcel.copy(smsDataList = list, num = num)
        }
        val timeSort = false // 排序由 UI 层按设置处理
        return result.sortedWith(compareByDescending<ParcelData> { it.num > 0 }.thenBy { it.address })
    }

    fun toggleCompleted(ctx: Context, sms: SmsModel) {
        val key = "${sms.id}_${sms.timestamp}"
        val set = Store.getSet(ctx, "completedIds")
        if (set.contains(key) || set.contains(sms.id)) {
            set.remove(key); set.remove(sms.id)
            Store.removeCompleteTime(ctx, key)
        } else {
            set.add(key)
            Store.saveCompleteTime(ctx, key, System.currentTimeMillis())
        }
        Store.saveSet(ctx, "completedIds", set)
    }

    fun isCompleted(ctx: Context, sms: SmsModel): Boolean {
        val set = Store.getSet(ctx, "completedIds")
        return set.contains("${sms.id}_${sms.timestamp}") || set.contains(sms.id)
    }

    /** 一键全取：把传入的所有短信标记为已取件（用于地址栏勾选） */
    fun markAllCompleted(ctx: Context, smsList: List<SmsModel>) {
        val set = Store.getSet(ctx, "completedIds")
        val now = System.currentTimeMillis()
        smsList.forEach { sms ->
            val key = "${sms.id}_${sms.timestamp}"
            if (!set.contains(key) && !set.contains(sms.id)) {
                set.add(key)
                Store.saveCompleteTime(ctx, key, now)
            }
        }
        Store.saveSet(ctx, "completedIds", set)
    }
}
