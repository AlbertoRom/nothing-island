package com.albertorom.nothingisland

import android.app.Activity
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Pantalla blanca para colocar la isla: con el fondo blanco la píldora negra
 * se ve perfectamente y se queda fija mientras mueves los deslizadores.
 */
class CalibrateActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var doto: Typeface
    private lateinit var modeButton: TextView
    private var showExpanded = false
    private val density by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * density).roundToInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs.get(this)
        doto = try {
            resources.getFont(R.font.doto_bold)
        } catch (e: Exception) {
            Typeface.MONOSPACE
        }
        window.setBackgroundDrawable(ColorDrawable(Color.WHITE))
        // Iconos de la barra de estado en oscuro, sobre blanco.
        window.insetsController?.setSystemBarsAppearance(
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(150), dp(24), dp(48))
        }
        root.addView(text("AJUSTA LA ISLA", 34f, Color.BLACK, doto))
        root.addView(
            text(
                "Mueve los deslizadores hasta que la isla quede centrada en la cámara " +
                    "y no tape los iconos de la barra de estado.",
                15f, 0xFF555555.toInt(), Typeface.DEFAULT
            ).apply { setPadding(0, dp(8), 0, dp(16)) }
        )

        root.addView(slider("Horizontal", Prefs.OFFSET_X, -40, 40, 0))
        root.addView(slider("Vertical", Prefs.OFFSET_Y, -30, 30, 0))
        root.addView(slider("Anchura", Prefs.WIDTH, 100, 240, Prefs.DEFAULT_WIDTH))
        root.addView(slider("Altura", Prefs.HEIGHT, 24, 48, Prefs.DEFAULT_HEIGHT))
        root.addView(
            slider(
                "Ancho desplegada y notificaciones", Prefs.EXPANDED_WIDTH, 50, 100,
                Prefs.DEFAULT_EXPANDED_WIDTH, unit = "%", expandedPreview = true
            )
        )

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(24), 0, 0)
        }
        modeButton = pill("Ver desplegada", false) {
            showExpanded = !showExpanded
            modeButton.text = if (showExpanded) "Ver compacta" else "Ver desplegada"
            updatePreview()
        }
        buttons.addView(modeButton)
        buttons.addView(
            pill("Restablecer", false) { reset() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dp(10) }
        )
        root.addView(buttons)
        root.addView(
            pill("Listo", true) { finish() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(14) }
        )

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            isVerticalScrollBarEnabled = false
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        updatePreview()
    }

    override fun onPause() {
        IslandHub.setPreview(null)
        super.onPause()
    }

    private fun updatePreview() {
        val preview: Live = if (showExpanded) {
            NotifLive(
                key = "preview-expanded",
                sbnKey = "",
                appLabel = "Island",
                title = "Vista previa",
                text = "Así se ve la isla desplegada",
                icon = null,
                iconIsAvatar = false,
                contentIntent = null,
                autoCancel = false,
            )
        } else {
            ChargingLive(IslandAccessibilityService.batteryLevel(this))
        }
        IslandHub.setPreview(preview)
    }

    private fun reset() {
        prefs.edit()
            .remove(Prefs.OFFSET_X)
            .remove(Prefs.OFFSET_Y)
            .remove(Prefs.WIDTH)
            .remove(Prefs.HEIGHT)
            .remove(Prefs.EXPANDED_WIDTH)
            .apply()
        recreate()
    }

    // ------------------------------------------------------------ vistas

    private fun text(s: String, size: Float, color: Int, tf: Typeface) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = tf
    }

    private fun pill(label: String, primary: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        setTextColor(if (primary) Color.WHITE else Color.BLACK)
        background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(if (primary) Color.BLACK else 0xFFEDEDED.toInt())
        }
        setPadding(dp(20), dp(12), dp(20), dp(12))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun slider(
        label: String, key: String, lo: Int, hi: Int, def: Int,
        unit: String = "dp", expandedPreview: Boolean = false,
    ): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(4))
        }
        val title = text("", 15f, Color.BLACK, Typeface.DEFAULT)
        fun show(v: Int) {
            val sign = if (lo < 0 && v > 0) "+" else ""
            title.text = "$label   $sign$v $unit"
        }
        val start = prefs.getInt(key, def).coerceIn(lo, hi)
        show(start)
        val sb = SeekBar(this).apply {
            max = hi - lo
            progress = start - lo
            progressTintList = ColorStateList.valueOf(Palette.RED)
            thumbTintList = ColorStateList.valueOf(Color.BLACK)
            progressBackgroundTintList = ColorStateList.valueOf(0xFFCCCCCC.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + lo
                    show(v)
                    if (fromUser) {
                        prefs.edit().putInt(key, v).apply()
                        // Al tocar el ancho desplegado, enseña la isla desplegada.
                        if (expandedPreview && !showExpanded) {
                            showExpanded = true
                            modeButton.text = "Ver compacta"
                            updatePreview()
                        }
                    }
                }

                override fun onStartTrackingTouch(s: SeekBar?) = Unit
                override fun onStopTrackingTouch(s: SeekBar?) = Unit
            })
        }
        box.addView(title)
        box.addView(sb)
        return box
    }
}
