package com.albertorom.nothingisland

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * Solo sirve para dibujar la isla por encima de la barra de estado.
 * No lee el contenido de la pantalla (canRetrieveWindowContent = false).
 */
class IslandAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var controller: IslandController? = null
    private var receiverRegistered = false

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> showCharging()
                Intent.ACTION_SCREEN_OFF -> IslandHub.setScreenOn(false)
                Intent.ACTION_SCREEN_ON -> IslandHub.setScreenOn(true)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (controller != null) return
        val c = IslandController(this)
        try {
            c.attach()
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo añadir la isla", e)
            return
        }
        controller = c
        IslandHub.controller = c
        HeadsUp.sync(this)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(systemReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(systemReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun showCharging() {
        if (!Prefs.get(this).getBoolean(Prefs.SHOW_CHARGING, true)) return
        IslandHub.showTransient(ChargingLive(batteryLevel(this)), 4000L)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            controller?.reposition()
            IslandHub.refresh()
        }, 250L)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        handler.removeCallbacksAndMessages(null)
        if (receiverRegistered) {
            try {
                unregisterReceiver(systemReceiver)
            } catch (e: Exception) {
                Log.w(TAG, "unregisterReceiver", e)
            }
            receiverRegistered = false
        }
        val c = controller ?: return
        if (IslandHub.controller === c) IslandHub.controller = null
        HeadsUp.restore(this)
        c.detach()
        controller = null
    }

    companion object {
        private const val TAG = "Island"

        fun batteryLevel(ctx: Context): Int {
            val bm = ctx.getSystemService(BatteryManager::class.java)
            return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }
    }
}
