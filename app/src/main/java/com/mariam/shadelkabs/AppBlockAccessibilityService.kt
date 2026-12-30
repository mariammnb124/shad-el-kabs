package com.mariam.shadelkabs

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class AppBlockAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        val store = ConfigStore(this)
        if (store.config.enabled) {
            MonitorService.start(this)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg.isEmpty()) return
        ForegroundTracker.pkg = pkg
        val store = ConfigStore(this)
        val cfg = store.config
        if (!cfg.enabled) return
        val service = MonitorBus.service
        if (service != null) {
            service.onForegroundChanged(pkg)
        } else {
            MonitorService.start(this)
        }
    }

    override fun onInterrupt() {
        // nothing to interrupt
    }
}
