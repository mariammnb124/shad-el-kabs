package com.mariam.shadelkabs

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var store: ConfigStore
    private lateinit var usage: UsageRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = ConfigStore(this)
        usage = UsageRepository(this)

        findViewById<Button>(R.id.permUsageBtn).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (e: Exception) {
                toast(getString(R.string.cant_open))
            }
        }
        findViewById<Button>(R.id.permOverlayBtn).setOnClickListener {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (e: Exception) {
                toast(getString(R.string.cant_open))
            }
        }
        findViewById<Button>(R.id.permAccessBtn).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (e: Exception) {
                toast(getString(R.string.cant_open))
            }
        }
        findViewById<Button>(R.id.permAdminBtn).setOnClickListener { toggleAdmin() }
        findViewById<Button>(R.id.permBatteryBtn).setOnClickListener { askBattery() }
        findViewById<Button>(R.id.essentialsButton).setOnClickListener {
            startActivity(Intent(this, AppsActivity::class.java))
        }
        findViewById<Button>(R.id.saveButton).setOnClickListener { saveConfig() }
        findViewById<Button>(R.id.toggleButton).setOnClickListener { toggleRunning() }
        findViewById<Button>(R.id.syncButton).setOnClickListener { syncNow() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val cfg = store.config
        val used = usage.nonEssentialMinutes(cfg.essentials)

        findViewById<TextView>(R.id.usageText).text =
            getString(R.string.usage_today, used, cfg.dailyLimitMinutes)

        findViewById<TextView>(R.id.stateText).text =
            if (cfg.enabled) getString(R.string.state_on) else getString(R.string.state_off)

        findViewById<TextView>(R.id.permUsageStatus).text =
            if (usage.hasUsageAccess()) "✓" else "✗"
        findViewById<TextView>(R.id.permOverlayStatus).text =
            if (Settings.canDrawOverlays(this)) "✓" else "✗"
        findViewById<TextView>(R.id.permAccessStatus).text =
            if (isAccessibilityOn()) "✓" else "✗"
        findViewById<TextView>(R.id.permAdminStatus).text =
            if (isAdminActive()) "✓" else "✗"
        findViewById<TextView>(R.id.permBatteryStatus).text =
            if (isBatteryExempt()) "✓" else "✗"

        findViewById<EditText>(R.id.limitHours).setText((cfg.dailyLimitMinutes / 60).toString())
        findViewById<EditText>(R.id.limitMinutes).setText((cfg.dailyLimitMinutes % 60).toString())
        findViewById<EditText>(R.id.lockAt).setText(cfg.lockAt)
        findViewById<EditText>(R.id.unlockAt).setText(cfg.unlockAt)
        findViewById<EditText>(R.id.restInterval).setText(cfg.eyeRestIntervalMin.toString())
        findViewById<EditText>(R.id.restSeconds).setText(cfg.eyeRestSeconds.toString())

        findViewById<TextView>(R.id.essentialsCount).text =
            getString(R.string.essentials_count, cfg.essentials.size)

        findViewById<TextView>(R.id.pairingText).text = store.pairingCode

        val lastSync = store.lastSyncAt
        val syncLine = if (lastSync == 0L) {
            getString(R.string.sync_never)
        } else {
            val fmt = SimpleDateFormat("HH:mm", Locale.US)
            getString(
                R.string.sync_last,
                fmt.format(Date(lastSync)),
                store.lastSyncResult
            )
        }
        findViewById<TextView>(R.id.syncStatus).text = syncLine

        val remote = cfg.remoteManaged
        findViewById<TextView>(R.id.remoteNote).text =
            if (remote) getString(R.string.remote_note_on) else getString(R.string.remote_note_off)
        val editable = !remote
        listOf(
            R.id.limitHours, R.id.limitMinutes, R.id.lockAt,
            R.id.unlockAt, R.id.restInterval, R.id.restSeconds
        ).forEach { id -> findViewById<EditText>(id).isEnabled = editable }
        findViewById<Button>(R.id.saveButton).isEnabled = editable
        findViewById<Button>(R.id.essentialsButton).isEnabled = editable

        val toggle = findViewById<Button>(R.id.toggleButton)
        toggle.text = if (cfg.enabled) getString(R.string.stop) else getString(R.string.start)
        toggle.isEnabled = !remote
        toggle.text = if (remote && cfg.enabled) getString(R.string.stop_locked) else toggle.text
    }

    private fun saveConfig() {
        val cfg = store.config
        val hours = findViewById<EditText>(R.id.limitHours).text.toString().trim().toIntOrNull() ?: 0
        val minutes = findViewById<EditText>(R.id.limitMinutes).text.toString().trim().toIntOrNull() ?: 0
        cfg.dailyLimitMinutes = (hours * 60 + minutes).coerceAtLeast(0)

        val lockAt = findViewById<EditText>(R.id.lockAt).text.toString().trim()
        val unlockAt = findViewById<EditText>(R.id.unlockAt).text.toString().trim()
        if (lockAt.isNotEmpty() && LockLogic.parseMinutes(lockAt) == null) {
            toast(getString(R.string.bad_time))
            return
        }
        if (unlockAt.isNotEmpty() && LockLogic.parseMinutes(unlockAt) == null) {
            toast(getString(R.string.bad_time))
            return
        }
        cfg.lockAt = lockAt
        cfg.unlockAt = unlockAt

        cfg.eyeRestIntervalMin =
            (findViewById<EditText>(R.id.restInterval).text.toString().trim().toIntOrNull() ?: 0)
                .coerceAtLeast(0)
        cfg.eyeRestSeconds =
            (findViewById<EditText>(R.id.restSeconds).text.toString().trim().toIntOrNull() ?: 20)
                .coerceIn(5, 120)

        store.config = cfg
        toast(getString(R.string.saved))
        refresh()
    }

    private fun toggleRunning() {
        val cfg = store.config
        cfg.enabled = !cfg.enabled
        store.config = cfg
        if (cfg.enabled) {
            MonitorService.start(this)
            toast(getString(R.string.started))
        } else {
            MonitorService.stop(this)
            toast(getString(R.string.stopped))
        }
        refresh()
    }

    private fun syncNow() {
        toast(getString(R.string.syncing))
        Thread {
            val result = RemoteSync(applicationContext).pullAndApply()
            runOnUiThread {
                toast(getString(R.string.sync_result, result))
                refresh()
            }
        }.start()
    }

    private fun toggleAdmin() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val comp = ComponentName(this, AdminReceiver::class.java)
        if (dpm.isAdminActive(comp)) {
            dpm.removeActiveAdmin(comp)
            toast(getString(R.string.admin_off))
            refresh()
            return
        }
        try {
            val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            i.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp)
            i.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.admin_explain))
            startActivity(i)
        } catch (e: Exception) {
            toast(getString(R.string.cant_open))
        }
    }

    private fun askBattery() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            toast(getString(R.string.battery_ok))
            return
        }
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e2: Exception) {
                toast(getString(R.string.cant_open))
            }
        }
    }

    private fun isAdminActive(): Boolean {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(ComponentName(this, AdminReceiver::class.java))
    }

    private fun isBatteryExempt(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun isAccessibilityOn(): Boolean {
        val expected = "$packageName/${AppBlockAccessibilityService::class.java.name}"
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
