package com.albertorom.nothingisland

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log

/**
 * Apaga los avisos emergentes del sistema mientras la isla está activa.
 * Necesita WRITE_SECURE_SETTINGS, que solo se puede dar por ADB:
 *   adb shell pm grant com.albertorom.nothingisland android.permission.WRITE_SECURE_SETTINGS
 */
object HeadsUp {
    private const val KEY = "heads_up_notifications_enabled"

    fun adbCommand(ctx: Context) =
        "adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS"

    fun hasPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Aplica lo que toca según los ajustes y si la isla está funcionando. */
    fun sync(ctx: Context) {
        val prefs = Prefs.get(ctx)
        val hide = prefs.getBoolean(Prefs.HIDE_HEADS_UP, false) &&
            prefs.getBoolean(Prefs.ENABLED, true) &&
            IslandHub.controller != null
        set(ctx, hide)
    }

    /** Vuelve a dejar los avisos del sistema como estaban (encendidos). */
    fun restore(ctx: Context) {
        if (Prefs.get(ctx).getBoolean(Prefs.HIDE_HEADS_UP, false)) set(ctx, false)
    }

    private fun set(ctx: Context, hide: Boolean) {
        if (!hasPermission(ctx)) return
        val want = if (hide) 0 else 1
        try {
            val now = Settings.Global.getInt(ctx.contentResolver, KEY, 1)
            if (now != want) Settings.Global.putInt(ctx.contentResolver, KEY, want)
        } catch (e: Exception) {
            Log.w("Island", "No se pudo cambiar los avisos emergentes", e)
        }
    }
}
