package com.albertorom.nothingisland

import android.app.Notification
import android.app.PendingIntent
import android.graphics.Bitmap
import android.media.session.MediaController
import android.os.SystemClock

/** Lo que puede aparecer dentro de la isla. */
sealed class Live {
    abstract val key: String
}

class MediaLive(
    override val key: String,
    val appLabel: String,
    val title: String,
    val artist: String,
    val art: Bitmap?,
    val playing: Boolean,
    val duration: Long,
    val position: Long,
    val positionAt: Long,
    val speed: Float,
    val controller: MediaController,
) : Live() {
    fun currentPosition(): Long {
        if (position < 0) return 0L
        val p = if (playing && positionAt > 0) {
            position + ((SystemClock.elapsedRealtime() - positionAt) * speed).toLong()
        } else position
        return if (duration > 0) p.coerceIn(0L, duration) else p.coerceAtLeast(0L)
    }
}

/** Llamadas y cualquier notificación en curso con cronómetro (temporizador, cronómetro, grabación...). */
class ChronoLive(
    override val key: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val icon: Bitmap?,
    val iconIsAvatar: Boolean,
    val base: Long,
    val countDown: Boolean,
    val showTime: Boolean,
    val isCall: Boolean,
    val incoming: Boolean,
    val contentIntent: PendingIntent?,
    val actions: List<Notification.Action>,
) : Live()

class NotifLive(
    override val key: String,
    val sbnKey: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val icon: Bitmap?,
    val iconIsAvatar: Boolean,
    val contentIntent: PendingIntent?,
    val autoCancel: Boolean,
) : Live()

class ChargingLive(val level: Int) : Live() {
    override val key: String = "charging"
}

fun formatDuration(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    val h = s / 3600L
    val m = (s % 3600L) / 60L
    val sec = s % 60L
    return if (h > 0) String.format("%d:%02d:%02d", h, m, sec) else String.format("%d:%02d", m, sec)
}

fun chronoText(c: ChronoLive): String? {
    if (!c.showTime) return null
    val now = System.currentTimeMillis()
    val ms = if (c.countDown) c.base - now + 999L else now - c.base
    return formatDuration(ms)
}
