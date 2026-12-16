package com.parcel.redesign.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.parcel.redesign.util.LiveUpdateManager

/** 到达用户设置的显示时长后，取消岛上的 Live Update 通知 */
class LiveUpdateCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == LiveUpdateManager.ACTION_CANCEL) {
            LiveUpdateManager.cancel(context)
        }
    }
}
