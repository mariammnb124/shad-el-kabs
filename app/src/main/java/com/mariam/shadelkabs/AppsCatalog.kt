package com.mariam.shadelkabs

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import org.json.JSONArray
import org.json.JSONObject

object AppsCatalog {

    fun json(context: Context): JSONArray {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        val seen = HashSet<String>()
        val items = ArrayList<Pair<String, String>>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (!seen.add(pkg)) continue
            val label = try {
                ri.loadLabel(pm).toString()
            } catch (e: Exception) {
                pkg
            }
            items.add(Pair(pkg, label))
        }
        items.sortBy { it.second }
        val arr = JSONArray()
        for ((pkg, label) in items) {
            arr.put(JSONObject().put("pkg", pkg).put("label", label))
        }
        return arr
    }
}
