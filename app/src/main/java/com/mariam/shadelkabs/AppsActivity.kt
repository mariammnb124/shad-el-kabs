package com.mariam.shadelkabs

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class AppsActivity : AppCompatActivity() {

    data class AppEntry(val pkg: String, val label: String, val icon: Drawable)

    private lateinit var store: ConfigStore
    private val selected = mutableSetOf<String>()
    private var allApps: List<AppEntry> = emptyList()
    private var shown: List<AppEntry> = emptyList()
    private lateinit var adapter: AppsAdapter
    private lateinit var recycler: RecyclerView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_apps)
        store = ConfigStore(this)
        selected.addAll(store.config.essentials)

        recycler = findViewById(R.id.appsList)
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = AppsAdapter()
        recycler.adapter = adapter

        loadApps()

        findViewById<EditText>(R.id.appsSearch).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                applyFilter(s?.toString() ?: "")
            }

            override fun afterTextChanged(s: Editable?) {}
        })

        findViewById<Button>(R.id.appsSave).setOnClickListener {
            val cfg = store.config
            cfg.essentials.clear()
            cfg.essentials.addAll(selected)
            store.config = cfg
            finish()
        }
    }

    private fun loadApps() {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        val list = ArrayList<AppEntry>()
        val seen = HashSet<String>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == packageName) continue
            if (!seen.add(pkg)) continue
            val label = try {
                ri.loadLabel(pm).toString()
            } catch (e: Exception) {
                pkg
            }
            val icon = try {
                ri.loadIcon(pm)
            } catch (e: Exception) {
                null
            } ?: pm.defaultActivityIcon
            list.add(AppEntry(pkg, label, icon))
        }
        list.sortBy { it.label }
        allApps = list
        shown = list
        adapter.notifyDataSetChanged()
    }

    private fun applyFilter(query: String) {
        val q = query.trim()
        shown = if (q.isEmpty()) allApps else allApps.filter {
            it.label.contains(q, ignoreCase = true) || it.pkg.contains(q, ignoreCase = true)
        }
        adapter.notifyDataSetChanged()
    }

    private inner class AppsAdapter : RecyclerView.Adapter<AppsAdapter.Holder>() {

        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.appIcon)
            val label: TextView = view.findViewById(R.id.appLabel)
            val check: CheckBox = view.findViewById(R.id.appCheck)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return Holder(v)
        }

        override fun getItemCount(): Int = shown.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val entry = shown[position]
            holder.icon.setImageDrawable(entry.icon)
            holder.label.text = entry.label
            holder.check.setOnCheckedChangeListener(null)
            holder.check.isChecked = selected.contains(entry.pkg)
            holder.check.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) selected.add(entry.pkg) else selected.remove(entry.pkg)
            }
            holder.itemView.setOnClickListener {
                holder.check.isChecked = !holder.check.isChecked
            }
        }
    }
}
