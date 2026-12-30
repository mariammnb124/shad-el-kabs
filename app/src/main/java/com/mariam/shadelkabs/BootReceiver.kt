package com.mariam.shadelkabs

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val store = ConfigStore(context)
        if (!store.config.enabled) return
        MonitorService.start(context)
    }
}
