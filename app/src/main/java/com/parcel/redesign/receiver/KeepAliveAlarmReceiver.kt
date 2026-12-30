package com.parcel.redesign.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.parcel.redesign.data.LegacyData
import com.parcel.redesign.service.ListenerKeepAliveService

/** 5 分钟兜底闹钟：进程被杀后系统偶尔不自动拉起保活服务，闹钟到点把服务拉起来并续期 */
class KeepAliveAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // 总开关关闭时不再续期闹钟，重新开启时由 ListenerKeepAliveService.start() 再安排
        if (!LegacyData.getMainSwitch(context)) return
        ListenerKeepAliveService.start(context)
    }
}
