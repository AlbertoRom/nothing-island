package com.albertorom.nothingisland

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlin.math.roundToInt

/**
 * Lee lo que pasa en el móvil (música, llamadas, temporizadores y notificaciones)
 * y se lo pasa a [IslandHub].
 */
class IslandListenerService : NotificationListenerService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private val handler = Handler(Looper.getMainLooper())
    private var prefs: SharedPreferences? = null
    private var sessionManager: MediaSessionManager? = null
    private val mediaCallbacks = ArrayList<Pair<MediaController, MediaController.Callback>>()
    private var lastMediaPkg: String? = null
    private var pausedSince = 0L
    private var artKey: String? = null
    private var artCache: Bitmap? = null
    private val labelCache = HashMap<String, String>()
    private val lastNotifText = HashMap<String, Int>()

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        setSessions(list ?: emptyList())
    }
    private val mediaTimeout = Runnable { updateMedia() }

    private fun component() = ComponentName(this, IslandListenerService::class.java)

    override fun onListenerConnected() {
        super.onListenerConnected()
        IslandHub.listener = this
        val p = Prefs.get(this)
        prefs = p
        p.registerOnSharedPreferenceChangeListener(this)

        val sm = getSystemService(MediaSessionManager::class.java)
        sessionManager = sm
        try {
            sm.addOnActiveSessionsChangedListener(sessionsListener, component(), handler)
            setSessions(sm.getActiveSessions(component()))
        } catch (e: SecurityException) {
            Log.w(TAG, "Sin acceso a las sesiones multimedia", e)
        }
        rescan()
    }

    override fun onListenerDisconnected() {
        teardown()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        handler.removeCallbacksAndMessages(null)
        prefs?.unregisterOnSharedPreferenceChangeListener(this)
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (e: Exception) {
            Log.w(TAG, "removeOnActiveSessionsChangedListener", e)
        }
        sessionManager = null
        setSessions(emptyList())
        if (IslandHub.listener === this) {
            IslandHub.listener = null
            IslandHub.clearOngoing()
            IslandHub.setMedia(null)
        }
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        when (key) {
            Prefs.SHOW_CALLS, Prefs.SHOW_MEDIA -> rescan()
        }
    }

    private fun pref(key: String) = prefs?.getBoolean(key, true) ?: true

    /** Vuelve a leer todas las notificaciones en curso. */
    private fun rescan() {
        IslandHub.clearOngoing()
        if (pref(Prefs.SHOW_CALLS)) {
            val active: Array<StatusBarNotification>? = try {
                activeNotifications
            } catch (e: Exception) {
                null
            }
            active?.forEach { sbn ->
                if (sbn.packageName != packageName && isLive(sbn)) IslandHub.putOngoing(buildLive(sbn))
            }
        }
        updateMedia()
    }

    // ------------------------------------------------------------ notificaciones

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
        if (sbn == null || sbn.packageName == packageName) return
        val n = sbn.notification ?: return

        if (isLive(sbn)) {
            if (pref(Prefs.SHOW_CALLS)) IslandHub.putOngoing(buildLive(sbn))
            return
        }

        if (!pref(Prefs.SHOW_NOTIFS)) return
        if (sbn.isOngoing || (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val cat = n.category
        if (cat != null && cat in SKIP_CATEGORIES) return
        if (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return
        if (!alerts(sbn, rankingMap)) return
        // Con el móvil bloqueado no enseñamos el contenido.
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) return

        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return

        // Evita repetir la misma notificación cuando la app solo la actualiza.
        val hash = (title + "\u0000" + text).hashCode()
        if (lastNotifText[sbn.key] == hash) return
        if (lastNotifText.size > 300) lastNotifText.clear()
        lastNotifText[sbn.key] = hash

        val size = iconSize()
        val large = Bitmaps.fromIcon(this, n.getLargeIcon(), size, false)
        val icon = large ?: Bitmaps.fromIcon(this, n.smallIcon, size, true)
        val app = appLabel(sbn.packageName)

        IslandHub.showTransient(
            NotifLive(
                key = sbn.key + "@" + sbn.postTime,
                sbnKey = sbn.key,
                appLabel = app,
                title = title.ifEmpty { app },
                text = if (title.isEmpty()) "" else text,
                icon = icon,
                iconIsAvatar = large != null,
                contentIntent = n.contentIntent,
                autoCancel = (n.flags and Notification.FLAG_AUTO_CANCEL) != 0,
            ),
            5000L
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
        val key = sbn?.key ?: return
        lastNotifText.remove(key)
        IslandHub.removeOngoing(key)
    }

    fun dismissNotification(key: String) {
        try {
            cancelNotification(key)
        } catch (e: Exception) {
            Log.w(TAG, "cancelNotification", e)
        }
    }

    /** Respeta el modo No molestar y las notificaciones silenciosas. */
    private fun alerts(sbn: StatusBarNotification, map: RankingMap?): Boolean {
        if (map == null) return true
        val r = Ranking()
        if (!map.getRanking(sbn.key, r)) return true
        if (!r.matchesInterruptionFilter()) return false
        return r.importance >= NotificationManager.IMPORTANCE_DEFAULT
    }

    /** Llamadas en curso/entrantes y notificaciones con cronómetro (temporizadores, grabaciones...). */
    private fun isLive(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        val isCall = n.category == Notification.CATEGORY_CALL
        if (isCall && (sbn.isOngoing || n.fullScreenIntent != null)) return true
        return sbn.isOngoing && n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
    }

    private fun buildLive(sbn: StatusBarNotification): ChronoLive {
        val n = sbn.notification
        val ex = n.extras
        val isCall = n.category == Notification.CATEGORY_CALL
        val showTime = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val callType = if (Build.VERSION.SDK_INT >= 31) ex.getInt(Notification.EXTRA_CALL_TYPE, 0) else 0
        val incoming = isCall && (callType == CALL_TYPE_INCOMING || (callType == 0 && !showTime && n.fullScreenIntent != null))
        val size = iconSize()
        val large = Bitmaps.fromIcon(this, n.getLargeIcon(), size, false)
        val icon = large ?: Bitmaps.fromIcon(this, n.smallIcon, size, true)
        val app = appLabel(sbn.packageName)
        return ChronoLive(
            key = sbn.key,
            appLabel = app,
            title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()?.ifEmpty { null } ?: app,
            text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty(),
            icon = icon,
            iconIsAvatar = large != null,
            base = n.`when`,
            countDown = ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN),
            showTime = showTime && !incoming,
            isCall = isCall,
            incoming = incoming,
            contentIntent = n.contentIntent,
            actions = n.actions?.take(3) ?: emptyList(),
        )
    }

    // ------------------------------------------------------------ música

    private fun setSessions(list: List<MediaController>) {
        for ((mc, cb) in mediaCallbacks) {
            try {
                mc.unregisterCallback(cb)
            } catch (e: Exception) {
                Log.w(TAG, "unregisterCallback", e)
            }
        }
        mediaCallbacks.clear()
        for (mc in list) {
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = updateMedia()
                override fun onMetadataChanged(metadata: MediaMetadata?) = updateMedia()
                override fun onSessionDestroyed() = updateMedia()
            }
            mc.registerCallback(cb, handler)
            mediaCallbacks.add(mc to cb)
        }
        updateMedia()
    }

    private fun isPlaying(st: PlaybackState?): Boolean =
        st?.state == PlaybackState.STATE_PLAYING || st?.state == PlaybackState.STATE_BUFFERING

    private fun updateMedia() {
        handler.removeCallbacks(mediaTimeout)
        if (!pref(Prefs.SHOW_MEDIA)) {
            IslandHub.setMedia(null)
            return
        }
        val list = mediaCallbacks.map { it.first }
        val playing = list.firstOrNull { isPlaying(it.playbackState) && it.metadata != null }
        val chosen: MediaController
        if (playing != null) {
            chosen = playing
            lastMediaPkg = playing.packageName
            pausedSince = 0L
        } else {
            // En pausa: la isla aguanta un rato y luego se esconde.
            val last = list.firstOrNull { it.packageName == lastMediaPkg && it.metadata != null }
            if (last == null) {
                IslandHub.setMedia(null)
                return
            }
            val now = SystemClock.elapsedRealtime()
            if (pausedSince == 0L) pausedSince = now
            val left = PAUSE_GRACE_MS - (now - pausedSince)
            if (left <= 0L) {
                lastMediaPkg = null
                pausedSince = 0L
                IslandHub.setMedia(null)
                return
            }
            handler.postDelayed(mediaTimeout, left)
            chosen = last
        }
        IslandHub.setMedia(buildMedia(chosen))
    }

    private fun buildMedia(mc: MediaController): MediaLive {
        val md = mc.metadata
        val st = mc.playbackState
        val app = appLabel(mc.packageName)
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: app
        val key = mc.packageName + "|" + title + "|" + artist
        if (key != artKey) {
            val raw = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            artCache = Bitmaps.scale(raw, 256)
            // Si la carátula aún no ha llegado, lo volvemos a intentar en la próxima actualización.
            artKey = if (raw != null) key else null
        }
        return MediaLive(
            key = "media:" + mc.packageName,
            appLabel = app,
            title = title,
            artist = artist,
            art = artCache,
            playing = isPlaying(st),
            duration = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            position = st?.position ?: 0L,
            positionAt = st?.lastPositionUpdateTime ?: 0L,
            speed = st?.playbackSpeed ?: 1f,
            controller = mc,
        )
    }

    // ------------------------------------------------------------ utilidades

    private fun iconSize() = (resources.displayMetrics.density * 48f).roundToInt()

    private fun appLabel(pkg: String): String = labelCache.getOrPut(pkg) {
        try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg.substringAfterLast('.')
        }
    }

    companion object {
        private const val TAG = "Island"
        private const val PAUSE_GRACE_MS = 20_000L
        private const val CALL_TYPE_INCOMING = 1
        private val SKIP_CATEGORIES = setOf(
            Notification.CATEGORY_CALL,
            Notification.CATEGORY_TRANSPORT,
            Notification.CATEGORY_SERVICE,
            Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_STATUS,
            Notification.CATEGORY_SYSTEM,
        )
    }
}
