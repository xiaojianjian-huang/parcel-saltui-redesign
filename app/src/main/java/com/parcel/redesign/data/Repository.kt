package com.parcel.redesign.data

import android.content.Context
import com.parcel.redesign.util.SmsParser
import com.parcel.redesign.util.SmsUtil
import java.util.Calendar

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
        // 始终读取全部短信并缓存到 result；「近 N 天 / 仅未取件」筛选交给首页做纯内存过滤，
        // 这样切换筛选不再重复读短信 + 重新解析（原方案每次筛选都全量重载，是首页卡顿主因）。
        val system = SmsUtil.readSms(ctx, 0)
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

        // 去重优化：原实现对组内每条做 any{} 逐条比对（O(n²)），且 isSameDay 每次 new 2 个 Calendar。
        // 改为「地址+取件码+日期键」登记本 O(1) 查重；日期键严格沿用 isSameDay 口径（年 + 一年中的第几天），
        // Calendar 只建一个复用，避免误删不同天正常码或漏删同天重复码。
        val seenKeys = HashMap<String, MutableSet<String>>()
        val dayCal = Calendar.getInstance()
        fun dayKeyOf(ts: Long): Int {
            dayCal.timeInMillis = ts
            return dayCal.get(Calendar.YEAR) * 1000 + dayCal.get(Calendar.DAY_OF_YEAR)
        }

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
                // 查重键用地址+码+日期，分隔符用不可见字符避免与内容冲突
                val dedupKey = "${data.address}\u0000${data.code}\u0000${dayKeyOf(sms.timestamp)}"
                val bucket = seenKeys.getOrPut(groupTitle) { HashSet() }
                if (bucket.add(dedupKey)) {
                    val parcel = map.getOrPut(groupTitle) { ParcelData(groupTitle, mutableListOf()) }
                    parcel.smsDataList.add(data.copy())
                }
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
