package com.albertorom.nothingisland

import android.app.Activity
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/** Pantalla de ajustes: permisos, qué mostrar y posición de la isla. */
class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var doto: Typeface
    private lateinit var a11yRow: PermRow
    private lateinit var listenerRow: PermRow
    private lateinit var restrictedBox: View
    private lateinit var headsUpSwitch: Switch
    private lateinit var adbBox: View
    private val density by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * density).roundToInt()

    private class PermRow(val status: TextView, val button: TextView)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs.get(this)
        doto = try {
            resources.getFont(R.font.doto_bold)
        } catch (e: Exception) {
            Typeface.MONOSPACE
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(72), dp(22), dp(56))
        }

        root.addView(text("ISLAND", 56f, Color.WHITE, doto))
        root.addView(
            text(
                "Una isla dinámica alrededor de la cámara: música, notificaciones, carga, llamadas y temporizadores.",
                15f, Palette.GRAY, Typeface.DEFAULT
            ),
            margins(top = 4)
        )

        root.addView(header("Permisos"))
        a11yRow = permRow(
            root,
            "Accesibilidad",
            "Para dibujar la isla por encima de la barra de estado. No lee tu pantalla."
        ) { openA11ySettings() }
        listenerRow = permRow(
            root,
            "Acceso a notificaciones",
            "Para saber qué suena, quién llama y qué notificaciones llegan."
        ) { openListenerSettings() }

        restrictedBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                text(
                    "¿Android dice «Ajuste restringido»? Abre la info de la app, toca ⋮ arriba a la derecha " +
                        "y elige «Permitir ajustes restringidos». Después vuelve aquí y concede el permiso.",
                    13f, Palette.GRAY, Typeface.DEFAULT
                )
            )
            addView(pillButton("Abrir info de la app", false) { openAppInfo() }, wrap(top = 10))
        }
        root.addView(restrictedBox, margins(top = 6))

        root.addView(header("Isla"))
        root.addView(switchRow("Isla activada", Prefs.ENABLED))

        root.addView(header("Mostrar"))
        root.addView(switchRow("Música", Prefs.SHOW_MEDIA))
        root.addView(switchRow("Notificaciones", Prefs.SHOW_NOTIFS))
        root.addView(switchRow("Carga de batería", Prefs.SHOW_CHARGING))
        root.addView(switchRow("Llamadas y temporizadores", Prefs.SHOW_CALLS))

        root.addView(header("Avisos del sistema"))
        headsUpSwitch = switchRow("Ocultar avisos emergentes del sistema", Prefs.HIDE_HEADS_UP, false) { on ->
            if (on && !HeadsUp.hasPermission(this)) {
                Toast.makeText(this, "Falta dar el permiso por ADB (mira abajo)", Toast.LENGTH_LONG).show()
            }
            HeadsUp.sync(this)
        }
        root.addView(headsUpSwitch)
        root.addView(
            text(
                "Así solo verás la notificación en la isla. También quita el aviso de llamada " +
                    "con el móvil desbloqueado (la isla te deja responder igual). Al apagar la isla vuelven.",
                13f, Palette.GRAY, Typeface.DEFAULT
            )
        )
        adbBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
            addView(
                text(
                    "Necesita un permiso especial que se da una sola vez desde el ordenador, " +
                        "con el móvil conectado por USB y la depuración USB activada:",
                    13f, Palette.GRAY, Typeface.DEFAULT
                )
            )
            addView(
                text(HeadsUp.adbCommand(this@MainActivity), 12f, Color.WHITE, Typeface.MONOSPACE).apply {
                    setTextIsSelectable(true)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(Palette.DARK)
                    }
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                },
                margins(top = 8)
            )
            addView(pillButton("Copiar comando", false) { copyAdb() }, wrap(top = 10))
        }
        root.addView(adbBox)

        root.addView(header("Posición"))
        root.addView(
            text(
                "La isla se centra sola en la cámara. Si la ves algo desplazada o tapa los iconos, " +
                    "ajústala sobre fondo blanco.",
                13f, Palette.GRAY, Typeface.DEFAULT
            )
        )
        root.addView(
            pillButton("Ajustar la isla", false) {
                if (IslandHub.controller == null) {
                    Toast.makeText(this, "Activa primero el permiso de accesibilidad", Toast.LENGTH_LONG).show()
                } else {
                    startActivity(Intent(this, CalibrateActivity::class.java))
                }
            },
            wrap(top = 12)
        )

        root.addView(pillButton("Probar la isla", true) { test() }, wrap(top = 28))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isVerticalScrollBarEnabled = false
            addView(root)
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        if (listenerGranted()) {
            NotificationListenerService.requestRebind(ComponentName(this, IslandListenerService::class.java))
        }
    }

    private fun refreshStatus() {
        val a11y = a11yEnabled()
        val listener = listenerGranted()
        setRow(a11yRow, a11y)
        setRow(listenerRow, listener)
        restrictedBox.visibility = if (a11y && listener) View.GONE else View.VISIBLE
        adbBox.visibility = if (HeadsUp.hasPermission(this)) View.GONE else View.VISIBLE
        HeadsUp.sync(this)
    }

    private fun setRow(row: PermRow, ok: Boolean) {
        row.status.text = if (ok) "● ACTIVADO" else "● PENDIENTE"
        row.status.setTextColor(if (ok) Color.WHITE else Palette.RED)
        row.button.visibility = if (ok) View.GONE else View.VISIBLE
    }

    // ------------------------------------------------------------ permisos

    private fun a11yEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val cn = ComponentName(this, IslandAccessibilityService::class.java)
        return enabled.split(':').any {
            it.equals(cn.flattenToString(), ignoreCase = true) || it.equals(cn.flattenToShortString(), ignoreCase = true)
        }
    }

    private fun listenerGranted(): Boolean =
        getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, IslandListenerService::class.java))

    private fun openA11ySettings() {
        val cn = ComponentName(this, IslandAccessibilityService::class.java)
        if (Build.VERSION.SDK_INT >= 31) {
            val detail = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                .putExtra(Intent.EXTRA_COMPONENT_NAME, cn.flattenToString())
            if (tryStart(detail)) return
        }
        tryStart(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openListenerSettings() {
        val cn = ComponentName(this, IslandListenerService::class.java)
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, cn.flattenToString())
        if (!tryStart(detail)) tryStart(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private fun openAppInfo() {
        tryStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun tryStart(i: Intent): Boolean = try {
        startActivity(i)
        true
    } catch (e: Exception) {
        false
    }

    private fun test() {
        if (IslandHub.controller == null) {
            Toast.makeText(this, "Activa primero el permiso de accesibilidad", Toast.LENGTH_LONG).show()
            return
        }
        if (!prefs.getBoolean(Prefs.ENABLED, true)) {
            Toast.makeText(this, "La isla está desactivada", Toast.LENGTH_SHORT).show()
            return
        }
        IslandHub.showTransient(ChargingLive(IslandAccessibilityService.batteryLevel(this)), 2500L)
        window.decorView.postDelayed({
            IslandHub.showTransient(
                NotifLive(
                    key = "test@" + System.currentTimeMillis(),
                    sbnKey = "",
                    appLabel = "Island",
                    title = "Todo listo",
                    text = "Así se verán tus notificaciones",
                    icon = null,
                    iconIsAvatar = false,
                    contentIntent = null,
                    autoCancel = false,
                ),
                4000L
            )
        }, 2900L)
    }

    // ------------------------------------------------------------ vistas

    private fun text(s: String, size: Float, color: Int, tf: Typeface) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = tf
    }

    private fun header(s: String) = text(s.uppercase(), 13f, Palette.RED, doto).apply {
        letterSpacing = 0.12f
        setPadding(0, dp(32), 0, dp(10))
    }

    private fun pillButton(label: String, primary: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        setTextColor(if (primary) Color.BLACK else Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(if (primary) Color.WHITE else Palette.DARK)
        }
        setPadding(dp(20), dp(12), dp(20), dp(12))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun permRow(root: LinearLayout, title: String, desc: String, onClick: () -> Unit): PermRow {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(title, 16f, Color.WHITE, Typeface.DEFAULT))
        col.addView(text(desc, 13f, Palette.GRAY, Typeface.DEFAULT))
        val status = text("", 12f, Color.WHITE, doto).apply { setPadding(0, dp(4), 0, 0) }
        col.addView(status)
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val btn = pillButton("Conceder", true, onClick)
        row.addView(btn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(12) })
        root.addView(row)
        return PermRow(status, btn)
    }

    private fun copyAdb() {
        val cm = getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("adb", HeadsUp.adbCommand(this)))
        Toast.makeText(this, "Comando copiado", Toast.LENGTH_SHORT).show()
    }

    private fun switchRow(
        label: String, key: String, def: Boolean = true, onChange: ((Boolean) -> Unit)? = null,
    ): Switch = Switch(this).apply {
        text = label
        textSize = 16f
        setTextColor(Color.WHITE)
        isChecked = prefs.getBoolean(key, def)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, 0xFF8A8A8A.toInt()))
        trackTintList = ColorStateList(states, intArrayOf(Palette.RED, 0xFF3A3A3A.toInt()))
        setPadding(0, dp(10), 0, dp(10))
        setOnCheckedChangeListener { _, on ->
            prefs.edit().putBoolean(key, on).apply()
            onChange?.invoke(on)
        }
    }

    private fun margins(top: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun wrap(top: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }
}
