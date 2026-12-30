package com.mariam.shadelkabs

import java.util.Calendar

object LockLogic {

    fun parseMinutes(value: String): Int? {
        val t = value.trim()
        if (t.isEmpty()) return null
        val parts = t.split(":")
        if (parts.size != 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        if (h < 0 || h > 23 || m < 0 || m > 59) return null
        return h * 60 + m
    }

    fun isLockWindow(lockAt: String, unlockAt: String, now: Calendar = Calendar.getInstance()): Boolean {
        val lock = parseMinutes(lockAt) ?: return false
        val unlock = parseMinutes(unlockAt) ?: (24 * 60)
        val cur = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        return if (lock <= unlock) {
            cur >= lock && cur < unlock
        } else {
            cur >= lock || cur < unlock
        }
    }
}

object BlockRules {

    private val alwaysAllowed = setOf(
        "com.android.systemui",
        "android",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.incallui",
        "com.android.emergency",
        "com.android.settings"
    )

    fun isAlwaysAllowed(pkg: String): Boolean {
        if (alwaysAllowed.contains(pkg)) return true
        if (pkg.contains("launcher")) return true
        if (pkg.contains("emergency")) return true
        if (pkg.contains("inputmethod") || pkg.contains("keyboard")) return true
        return false
    }

    fun isAllowed(pkg: String, essentials: Set<String>, ownPackage: String): Boolean {
        if (pkg == ownPackage) return true
        if (isAlwaysAllowed(pkg)) return true
        return essentials.contains(pkg)
    }

    fun shouldBlock(
        cfg: WaqtiConfig,
        essentials: Set<String>,
        pkg: String,
        ownPackage: String,
        usedMinutes: Int
    ): Boolean {
        if (!cfg.enabled) return false
        if (isAllowed(pkg, essentials, ownPackage)) return false
        val limitHit = cfg.dailyLimitMinutes > 0 && usedMinutes >= cfg.dailyLimitMinutes
        val windowHit = LockLogic.isLockWindow(cfg.lockAt, cfg.unlockAt)
        return limitHit || windowHit
    }
}
