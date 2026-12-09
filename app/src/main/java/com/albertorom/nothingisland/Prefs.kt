package com.albertorom.nothingisland

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val ENABLED = "enabled"
    const val SHOW_MEDIA = "show_media"
    const val SHOW_NOTIFS = "show_notifs"
    const val SHOW_CHARGING = "show_charging"
    const val SHOW_CALLS = "show_calls"
    const val OFFSET_X = "offset_x"
    const val OFFSET_Y = "offset_y"
    const val HEIGHT = "height"
    const val WIDTH = "width"
    const val EXPANDED_WIDTH = "expanded_width"
    const val HIDE_HEADS_UP = "hide_heads_up"

    const val DEFAULT_HEIGHT = 34
    const val DEFAULT_WIDTH = 150
    /** Porcentaje del ancho de pantalla para la isla desplegada y las notificaciones. */
    const val DEFAULT_EXPANDED_WIDTH = 100

    fun get(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("island", Context.MODE_PRIVATE)
}

/** Colores al estilo Nothing: negro, blanco, gris y el rojo de la marca. */
object Palette {
    val RED = 0xFFD71921.toInt()
    val WHITE = 0xFFFFFFFF.toInt()
    val BLACK = 0xFF000000.toInt()
    val GRAY = 0xFF9A9A9A.toInt()
    val DARK = 0xFF1C1C1C.toInt()
    val DIM = 0xFF333333.toInt()
}
