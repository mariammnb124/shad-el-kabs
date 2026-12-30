package com.mariam.shadelkabs

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

data class WaqtiConfig(
    var enabled: Boolean = false,
    var dailyLimitMinutes: Int = 0,
    var lockAt: String = "",
    var unlockAt: String = "",
    val essentials: MutableList<String> = mutableListOf(),
    var eyeRestIntervalMin: Int = 0,
    var eyeRestSeconds: Int = 20,
    var remoteManaged: Boolean = false
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("enabled", enabled)
        o.put("dailyLimitMinutes", dailyLimitMinutes)
        o.put("lockAt", lockAt)
        o.put("unlockAt", unlockAt)
        val arr = JSONArray()
        for (p in essentials) arr.put(p)
        o.put("essentials", arr)
        o.put("eyeRestIntervalMin", eyeRestIntervalMin)
        o.put("eyeRestSeconds", eyeRestSeconds)
        o.put("remoteManaged", remoteManaged)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): WaqtiConfig {
            val c = WaqtiConfig()
            c.enabled = o.optBoolean("enabled", false)
            c.dailyLimitMinutes = o.optInt("dailyLimitMinutes", 0)
            c.lockAt = o.optString("lockAt", "")
            c.unlockAt = o.optString("unlockAt", "")
            c.eyeRestIntervalMin = o.optInt("eyeRestIntervalMin", 0)
            c.eyeRestSeconds = o.optInt("eyeRestSeconds", 20)
            c.remoteManaged = o.optBoolean("remoteManaged", false)
            val arr = o.optJSONArray("essentials")
            if (arr != null) {
                for (i in 0 until arr.length()) c.essentials.add(arr.optString(i))
            }
            return c
        }
    }
}

class ConfigStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("shadelkabs", Context.MODE_PRIVATE)

    var config: WaqtiConfig
        get() {
            val raw = prefs.getString(KEY_CONFIG, null) ?: return WaqtiConfig()
            return try {
                WaqtiConfig.fromJson(JSONObject(raw))
            } catch (e: Exception) {
                WaqtiConfig()
            }
        }
        set(value) {
            prefs.edit().putString(KEY_CONFIG, value.toJson().toString()).apply()
        }

    val deviceId: String
        get() {
            val existing = prefs.getString(KEY_DEVICE_ID, null)
            if (existing != null) return existing
            val v = randomString(6)
            prefs.edit().putString(KEY_DEVICE_ID, v).apply()
            return v
        }

    val deviceKey: String
        get() {
            val existing = prefs.getString(KEY_DEVICE_KEY, null)
            if (existing != null) return existing
            val v = randomString(12)
            prefs.edit().putString(KEY_DEVICE_KEY, v).apply()
            return v
        }

    val pairingCode: String
        get() = deviceId + "-" + deviceKey

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER, DEFAULT_SERVER) ?: DEFAULT_SERVER
        set(value) {
            prefs.edit().putString(KEY_SERVER, value).apply()
        }

    var lastSyncAt: Long
        get() = prefs.getLong(KEY_LAST_SYNC, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_SYNC, value).apply()
        }

    var lastSyncResult: String
        get() = prefs.getString(KEY_LAST_SYNC_RESULT, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_LAST_SYNC_RESULT, value).apply()
        }

    companion object {
        const val DEFAULT_SERVER = "https://shad-el-kabs.mariam-mnb124.workers.dev"
        private const val KEY_CONFIG = "config"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_KEY = "device_key"
        private const val KEY_SERVER = "server_url"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_LAST_SYNC_RESULT = "last_sync_result"
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        fun randomString(n: Int): String {
            val r = SecureRandom()
            val sb = StringBuilder()
            for (i in 0 until n) sb.append(ALPHABET[r.nextInt(ALPHABET.length)])
            return sb.toString()
        }
    }
}

object ForegroundTracker {
    @Volatile
    var pkg: String? = null
}
