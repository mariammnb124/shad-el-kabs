package com.mariam.shadelkabs

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView

class OverlayController(private val context: Context) {

    private val wm: WindowManager? =
        context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var lockView: View? = null
    private var restView: View? = null
    private var restRunnable: Runnable? = null

    fun canDraw(): Boolean = Settings.canDrawOverlays(context)

    private fun params(): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    fun isLockShown(): Boolean = lockView != null

    fun showLock(message: String) {
        if (!canDraw()) return
        val w = wm ?: return
        val existing = lockView
        if (existing != null) {
            existing.findViewById<TextView>(R.id.lockMessage)?.text = message
            return
        }
        val v = LayoutInflater.from(context).inflate(R.layout.overlay_lock, null)
        v.findViewById<TextView>(R.id.lockMessage)?.text = message
        try {
            w.addView(v, params())
            lockView = v
        } catch (e: Exception) {
            lockView = null
        }
    }

    fun hideLock() {
        val v = lockView ?: return
        lockView = null
        try {
            wm?.removeView(v)
        } catch (e: Exception) {
            // already detached
        }
    }

    fun showRest(seconds: Int) {
        if (!canDraw()) return
        if (restView != null) return
        val w = wm ?: return
        val v = LayoutInflater.from(context).inflate(R.layout.overlay_rest, null)
        val counter = v.findViewById<TextView>(R.id.restCountdown)
        try {
            w.addView(v, params())
            restView = v
        } catch (e: Exception) {
            restView = null
            return
        }
        var left = if (seconds > 0) seconds else 20
        counter?.text = left.toString()
        val r = object : Runnable {
            override fun run() {
                left -= 1
                if (left <= 0) {
                    hideRest()
                } else {
                    counter?.text = left.toString()
                    handler.postDelayed(this, 1000L)
                }
            }
        }
        restRunnable = r
        handler.postDelayed(r, 1000L)
    }

    fun hideRest() {
        restRunnable?.let { handler.removeCallbacks(it) }
        restRunnable = null
        val v = restView ?: return
        restView = null
        try {
            wm?.removeView(v)
        } catch (e: Exception) {
            // already detached
        }
    }

    fun hideAll() {
        hideLock()
        hideRest()
    }
}
