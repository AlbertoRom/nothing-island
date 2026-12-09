package com.albertorom.nothingisland

import android.os.Handler
import android.os.Looper

/**
 * Cerebro de la isla. El servicio de notificaciones y el de accesibilidad
 * viven en el mismo proceso y se hablan a través de aquí (siempre en el hilo principal).
 *
 * Prioridad de lo que se muestra:
 * llamada entrante > aviso temporal (notificación / carga) > llamada en curso > cronómetro > música
 */
object IslandHub {

    private val handler = Handler(Looper.getMainLooper())

    var controller: IslandController? = null
        set(value) {
            field = value
            refresh()
        }

    var listener: IslandListenerService? = null

    private val ongoing = LinkedHashMap<String, ChronoLive>()
    private var media: MediaLive? = null
    private var transient: Live? = null
    private var preview: Live? = null
    private val clearTransient = Runnable {
        transient = null
        refresh()
    }

    fun putOngoing(c: ChronoLive) {
        ongoing[c.key] = c
        refresh()
    }

    fun removeOngoing(key: String) {
        val removed = ongoing.remove(key) != null
        val t = transient
        if (t is NotifLive && t.sbnKey == key) {
            dismissTransient()
        } else if (removed) {
            refresh()
        }
    }

    fun clearOngoing() {
        ongoing.clear()
        refresh()
    }

    fun setMedia(m: MediaLive?) {
        media = m
        refresh()
    }

    fun showTransient(live: Live, ms: Long) {
        transient = live
        handler.removeCallbacks(clearTransient)
        handler.postDelayed(clearTransient, ms)
        refresh()
    }

    /** Vista previa fija mientras se ajusta la posición. */
    fun setPreview(live: Live?) {
        preview = live
        refresh()
    }

    fun dismissTransient() {
        handler.removeCallbacks(clearTransient)
        if (transient != null) {
            transient = null
            refresh()
        }
    }

    fun current(): Live? {
        val calls = ongoing.values.filter { it.isCall }
        return calls.lastOrNull { it.incoming }
            ?: preview
            ?: transient
            ?: calls.lastOrNull()
            ?: ongoing.values.lastOrNull { !it.isCall }
            ?: media
    }

    fun refresh() {
        controller?.show(current())
    }

    fun setScreenOn(on: Boolean) {
        controller?.view?.screenOn = on
    }

    fun openNotif(n: NotifLive) {
        controller?.send(n.contentIntent)
        if (n.autoCancel && n.sbnKey.isNotEmpty()) listener?.dismissNotification(n.sbnKey)
        dismissTransient()
    }
}
