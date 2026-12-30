package com.mariam.shadelkabs

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat

class MonitorService : Service() {

    private lateinit var store: ConfigStore
    private lateinit var usage: UsageRepository
    private lateinit var overlay: OverlayController
    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private var lastRestAt = 0L
    private var lastSyncAt = 0L

    private val ticker = object : Runnable {
        override fun run() {
            try {
                tick()
            } catch (t: Throwable) {
                Log.w(TAG, "tick failed", t)
            }
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        store = ConfigStore(this)
        usage = UsageRepository(this)
        overlay = OverlayController(this)
        MonitorBus.service = this
        startForegroundNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!started) {
            started = true
            handler.post(ticker)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        MonitorBus.service = null
        handler.removeCallbacksAndMessages(null)
        overlay.hideAll()
        super.onDestroy()
    }

    private fun tick() {
        val cfg = store.config
        if (!cfg.enabled) {
            overlay.hideAll()
            return
        }
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!power.isInteractive) {
            overlay.hideLock()
            return
        }
        evaluate(cfg)
        maybeEyeRest(cfg)
        maybeSync(cfg)
    }

    fun onForegroundChanged(pkg: String) {
        try {
            val cfg = store.config
            if (!cfg.enabled) return
            evaluate(cfg)
        } catch (t: Throwable) {
            Log.w(TAG, "foreground change failed", t)
        }
    }

    private fun evaluate(cfg: WaqtiConfig) {
        val essentials = cfg.essentials.toHashSet()
        val used = usage.nonEssentialMinutes(essentials)
        val limitHit = cfg.dailyLimitMinutes > 0 && used >= cfg.dailyLimitMinutes
        val windowHit = LockLogic.isLockWindow(cfg.lockAt, cfg.unlockAt)
        if (!limitHit && !windowHit) {
            overlay.hideLock()
            return
        }
        val fg = ForegroundTracker.pkg ?: usage.currentForegroundPackage() ?: return
        if (BlockRules.isAllowed(fg, essentials, packageName)) {
            overlay.hideLock()
            return
        }
        overlay.showLock(lockMessage(cfg, limitHit, windowHit))
    }

    private fun lockMessage(cfg: WaqtiConfig, limitHit: Boolean, windowHit: Boolean): String {
        return when {
            limitHit -> {
                val h = cfg.dailyLimitMinutes / 60
                val m = cfg.dailyLimitMinutes % 60
                getString(R.string.lock_limit, h, m)
            }
            windowHit -> {
                val until = if (cfg.unlockAt.trim().isEmpty()) "07:00" else cfg.unlockAt
                getString(R.string.lock_window, until)
            }
            else -> getString(R.string.lock_generic)
        }
    }

    private fun maybeEyeRest(cfg: WaqtiConfig) {
        if (cfg.eyeRestIntervalMin <= 0 || cfg.eyeRestSeconds <= 0) return
        if (overlay.isLockShown()) return
        val now = System.currentTimeMillis()
        if (lastRestAt == 0L) {
            lastRestAt = now
            return
        }
        if (now - lastRestAt < cfg.eyeRestIntervalMin * 60_000L) return
        lastRestAt = now
        overlay.showRest(cfg.eyeRestSeconds)
    }

    private fun maybeSync(cfg: WaqtiConfig) {
        val now = System.currentTimeMillis()
        if (now - lastSyncAt < SYNC_MS) return
        lastSyncAt = now
        val essentials = cfg.essentials.toHashSet()
        val used = usage.nonEssentialMinutes(essentials)
        val locked = overlay.isLockShown()
        Thread {
            try {
                val sync = RemoteSync(applicationContext)
                sync.pullAndApply()
                sync.report(used, locked)
            } catch (t: Throwable) {
                Log.w(TAG, "sync failed", t)
            }
        }.start()
    }

    private fun startForegroundNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_waqti)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_text))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        startForeground(NOTIF_ID, notif)
    }

    companion object {
        private const val TAG = "WaqtiService"
        private const val CHANNEL_ID = "shad_monitor"
        private const val NOTIF_ID = 4101
        private const val TICK_MS = 4000L
        private const val SYNC_MS = 5 * 60_000L

        fun start(context: Context) {
            val intent = Intent(context, MonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MonitorService::class.java))
        }
    }
}
