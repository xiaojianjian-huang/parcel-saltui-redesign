package com.parcel.redesign.data

/** 一条原始短信（系统短信或用户手动添加） */
data class SmsModel(val id: String, val body: String, val timestamp: Long)

/** 解析成功后的单条取件信息 */
data class SmsData(
    val address: String,
    val code: String,
    val sms: SmsModel,
    val id: String,
    var isCompleted: Boolean = false,
    val lockerNumber: String = "",
    val compartmentNumber: String = ""
)

/** 同一地址下的取件码分组 */
data class ParcelData(
    val address: String,
    val smsDataList: MutableList<SmsData>,
    var num: Int = 0
)

data class ParseResult(
    val address: String,
    val code: String,
    val lockerNumber: String,
    val success: Boolean,
    val compartmentNumber: String = ""
)

data class ProcessResult(
    val successful: List<SmsData>,
    val parcels: List<ParcelData>,
    val failed: List<SmsModel>
)
