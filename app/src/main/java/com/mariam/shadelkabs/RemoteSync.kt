package com.mariam.shadelkabs

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class RemoteSync(context: Context) {

    private val appContext = context.applicationContext
    private val store = ConfigStore(appContext)

    fun pullAndApply(): String {
        val base = store.serverUrl.trimEnd('/')
        val url = "$base/api/config?d=${store.deviceId}&k=${store.deviceKey}"
        val body = http("GET", url, null)
        if (body == null) {
            store.lastSyncResult = "no-connection"
            return "no-connection"
        }
        return try {
            val o = JSONObject(body)
            if (!o.optBoolean("ok", false)) {
                val err = o.optString("error", "error")
                store.lastSyncResult = err
                return err
            }
            val c = o.optJSONObject("config")
            if (c == null) {
                store.lastSyncResult = "no-config"
                return "no-config"
            }
            val remote = WaqtiConfig.fromJson(c)
            remote.remoteManaged = true
            store.config = remote
            store.lastSyncAt = System.currentTimeMillis()
            store.lastSyncResult = "ok"
            "ok"
        } catch (e: Exception) {
            store.lastSyncResult = "bad-response"
            "bad-response"
        }
    }

    fun report(usedMinutes: Int, locked: Boolean) {
        val base = store.serverUrl.trimEnd('/')
        val url = "$base/api/report?d=${store.deviceId}&k=${store.deviceKey}"
        val payload = JSONObject()
            .put("usedMinutes", usedMinutes)
            .put("locked", locked)
            .put("apps", AppsCatalog.json(appContext))
            .put("version", "1.0")
            .toString()
        http("POST", url, payload)
    }

    private fun http(method: String, urlStr: String, body: String?): String? {
        var conn: HttpURLConnection? = null
        return try {
            val c = URL(urlStr).openConnection() as HttpURLConnection
            conn = c
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = 15000
            c.setRequestProperty("Accept", "application/json")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                // ignore
            }
        }
    }
}
