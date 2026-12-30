package com.mariam.shadelkabs

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import java.util.Calendar

class UsageRepository(context: Context) {

    private val app: Context = context.applicationContext
    private val usm: UsageStatsManager =
        app.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager

    fun startOfToday(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun usageToday(): Map<String, Long> {
        val out = HashMap<String, Long>()
        val stats = usm.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            startOfToday(),
            System.currentTimeMillis()
        ) ?: return out
        for (s in stats) {
            if (s.totalTimeInForeground <= 0L) continue
            out[s.packageName] = (out[s.packageName] ?: 0L) + s.totalTimeInForeground
        }
        return out
    }

    fun nonEssentialMinutes(essentials: Collection<String>): Int {
        val usage = usageToday()
        var ms = 0L
        for ((pkg, time) in usage) {
            if (essentials.contains(pkg)) continue
            if (pkg == app.packageName) continue
            if (BlockRules.isAlwaysAllowed(pkg)) continue
            ms += time
        }
        return (ms / 60000L).toInt()
    }

    fun minutesFor(pkgs: Collection<String>): Int {
        val usage = usageToday()
        var ms = 0L
        for (p in pkgs) ms += usage[p] ?: 0L
        return (ms / 60000L).toInt()
    }

    fun hasUsageAccess(): Boolean {
        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            app.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun currentForegroundPackage(): String? {
        val end = System.currentTimeMillis()
        val events = usm.queryEvents(end - 60_000L, end) ?: return null
        var last: String? = null
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                last = e.packageName
            }
        }
        return last
    }
}
