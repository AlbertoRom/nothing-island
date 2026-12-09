package com.albertorom.nothingisland

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Gestiona la ventana superpuesta. Se crea desde el servicio de accesibilidad,
 * porque TYPE_ACCESSIBILITY_OVERLAY queda por encima de la barra de estado.
 */
class IslandController(private val ctx: Context) : SharedPreferences.OnSharedPreferenceChangeListener {

    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val prefs = Prefs.get(ctx)
    val view = IslandView(ctx, this)

    private var attached = false
    private var landscape = false

    private val lp = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        title = "Island"
    }

    fun attach() {
        if (attached) return
        reposition()
        wm.addView(view, lp)
        attached = true
        prefs.registerOnSharedPreferenceChangeListener(this)
    }

    fun detach() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        view.release()
        if (attached) {
            try {
                wm.removeViewImmediate(view)
            } catch (e: Exception) {
                Log.w(TAG, "removeView", e)
            }
            attached = false
        }
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        when (key) {
            Prefs.OFFSET_X, Prefs.OFFSET_Y, Prefs.HEIGHT, Prefs.WIDTH, Prefs.EXPANDED_WIDTH -> reposition()
            Prefs.ENABLED -> {
                IslandHub.refresh()
                HeadsUp.sync(ctx)
            }
            Prefs.HIDE_HEADS_UP -> HeadsUp.sync(ctx)
        }
    }

    /** Centra la isla sobre la cámara frontal usando el recorte de pantalla. */
    fun reposition() {
        val metrics = wm.currentWindowMetrics
        val bounds = metrics.bounds
        val insets = metrics.windowInsets
        val density = ctx.resources.displayMetrics.density

        val baseH = prefs.getInt(Prefs.HEIGHT, Prefs.DEFAULT_HEIGHT) * density
        val cut = insets.displayCutout?.boundingRectTop?.takeIf { !it.isEmpty() }
        val statusTop = insets.getInsets(WindowInsets.Type.statusBars()).top

        val centerX = cut?.exactCenterX() ?: (bounds.width() / 2f)
        val centerY = cut?.exactCenterY()
            ?: if (statusTop > 0) statusTop / 2f else baseH / 2f + 8f * density
        val camera = (cut?.let { max(it.width(), it.height()).toFloat() } ?: (baseH * 0.45f))
            .coerceAtMost(baseH - 4f * density)

        lp.x = (centerX - bounds.width() / 2f + prefs.getInt(Prefs.OFFSET_X, 0) * density).roundToInt()
        lp.y = (centerY - baseH / 2f + prefs.getInt(Prefs.OFFSET_Y, 0) * density)
            .roundToInt().coerceAtLeast(0)

        landscape = bounds.width() > bounds.height()
        val compactW = prefs.getInt(Prefs.WIDTH, Prefs.DEFAULT_WIDTH) * density
        val expandedPct = prefs.getInt(Prefs.EXPANDED_WIDTH, Prefs.DEFAULT_EXPANDED_WIDTH).coerceIn(50, 100)
        view.configure(bounds.width().toFloat(), baseH, camera, compactW, expandedPct / 100f)
        applyVisibility(IslandHub.current())
        if (attached) wm.updateViewLayout(view, lp)
    }

    fun show(live: Live?) {
        val visible = applyVisibility(live)
        view.setContent(if (visible) live else null)
    }

    private fun applyVisibility(live: Live?): Boolean {
        val visible = !landscape && prefs.getBoolean(Prefs.ENABLED, true)
        view.visibility = if (visible) View.VISIBLE else View.GONE
        setTouchable(visible && live != null)
        return visible
    }

    private fun setTouchable(touchable: Boolean) {
        val flags = if (touchable) {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (flags != lp.flags) {
            lp.flags = flags
            if (attached) wm.updateViewLayout(view, lp)
        }
    }

    /** Abre la app y pliega la isla. */
    fun open(pi: PendingIntent?) {
        send(pi)
        view.setExpanded(false)
    }

    fun send(pi: PendingIntent?) {
        if (pi == null) return
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                @Suppress("DEPRECATION")
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                pi.send(ctx, 0, null, null, null, null, opts.toBundle())
            } else {
                pi.send()
            }
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "PendingIntent cancelado", e)
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo abrir", e)
        }
    }

    companion object {
        private const val TAG = "Island"
    }
}
