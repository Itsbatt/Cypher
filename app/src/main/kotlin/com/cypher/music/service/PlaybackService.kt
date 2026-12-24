package com.cypher.music.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.cypher.music.R
import com.cypher.music.playback.MusicPlayerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    companion object {
        const val CHANNEL_ID = "cypher_playback"
        const val NOTIFICATION_ID = 1001

        const val ACTION_PLAY = "com.cypher.music.ACTION_PLAY"
        const val ACTION_PAUSE = "com.cypher.music.ACTION_PAUSE"
        const val ACTION_TOGGLE = "com.cypher.music.ACTION_TOGGLE"
        const val ACTION_NEXT = "com.cypher.music.ACTION_NEXT"
        const val ACTION_PREV = "com.cypher.music.ACTION_PREV"
        const val ACTION_UPDATE = "com.cypher.music.ACTION_UPDATE"

        @Volatile
        var isRunning: Boolean = false
            private set

        /**
         * Refreshes session binding only when the service is already alive.
         * Calling `startService(ACTION_UPDATE)` after the OS reclaimed the background process
         * caused `MediaSessionService.onStartCommand` to trigger `ForegroundServiceStartNotAllowedException`
         * on Android 14+ (ColorOS, HyperOS, One UI) when playback was paused or idle.
         */
        fun updateService(context: Context) {
            if (!isRunning) return
            try {
                val intent = Intent(context, PlaybackService::class.java).apply {
                    action = ACTION_UPDATE
                }
                context.startService(intent)
            } catch (_: Exception) {
                // Ignore if background restrictions block service contact
            }
        }
    }

    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())
    private var isNoisyReceiverRegistered = false
    private var wakeLockObserverJob: Job? = null
    private var wakeLockRenewalJob: Job? = null
    private var playbackWakeLock: PowerManager.WakeLock? = null
    private var hasPromotedForeground = false

    /**
     * Pauses playback when headphones/Bluetooth are disconnected. ExoPlayer already
     * handles this natively for local/offline audio; this receiver stops the YouTube
     * IFrame engine, whose audio does not go through ExoPlayer.
     */
    private val audioBecomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                runCatching { MusicPlayerManager.activeInstance?.pauseForHeadphoneDisconnect() }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        setMediaNotificationProvider(buildNotificationProvider())
        createNotificationChannel()
        val session = MusicPlayerManager.getInstance(this).mediaLibrarySession
        if (session !in sessions) { try { addSession(session) } catch (e: Exception) {} }
        registerAudioBecomingNoisyReceiver()
        observePlaybackForWakeLock()
    }

    /**
     * media3 builds and updates the media notification itself, so the platform gets a
     * real MediaStyle token and the transport buttons come from the session commands
     * instead of a hand-written action list (which some OEM skins ignore).
     */
    private fun buildNotificationProvider(): MediaNotification.Provider {
        val provider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.notification_channel_playback)
            .setNotificationId(NOTIFICATION_ID)
            .build()
        provider.setSmallIcon(R.drawable.ic_cypher_note)
        return provider
    }

    private fun registerAudioBecomingNoisyReceiver() {
        if (isNoisyReceiverRegistered) return
        try {
            ContextCompat.registerReceiver(
                this,
                audioBecomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isNoisyReceiverRegistered = true
        } catch (e: Exception) {
            isNoisyReceiverRegistered = false
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Cypher Playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controles de reproducción de Cypher"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    /**
     * Guarantees Android's startForegroundService() contract is satisfied immediately so
     * Android 12-16 never throws ForegroundServiceDidNotStartInTimeException when Media3
     * is paused, buffering, or attached to RemoteMediaPlayer. Media3's
     * DefaultMediaNotificationProvider then updates the same NOTIFICATION_ID (1001).
     */
    private fun ensureImmediateForeground() {
        if (hasPromotedForeground) return
        try {
            createNotificationChannel()
            val track = MusicPlayerManager.activeInstance?.state?.value?.currentTrack
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_cypher_note)
                .setContentTitle(track?.title?.ifBlank { "Cypher" } ?: "Cypher")
                .setContentText(track?.artist?.ifBlank { "Reproducción lista" } ?: "Reproducción lista")
                .setSilent(true)
                .setOngoing(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            hasPromotedForeground = true
        } catch (e: Exception) {
            android.util.Log.w("PlaybackService", "Immediate startForeground skipped: ${e.message}")
        }
    }

    /**
     * Holds a partial wake lock while a track is playing or buffering. Without it the
     * CPU can fall into Doze between two songs (the engine releases its own locks when
     * the current item ends), so the next stream never resolves and the queue stops
     * when the screen is off or the app is in the background.
     */
    private fun observePlaybackForWakeLock() {
        val manager = MusicPlayerManager.getInstance(this)
        wakeLockObserverJob?.cancel()
        wakeLockObserverJob = serviceScope.launch {
            var lastTrackId: String? = null
            manager.state.collect { snapshot ->
                val trackId = snapshot.currentTrack?.id
                val wantsWakeLock = snapshot.currentTrack != null &&
                    (snapshot.isPlaying || snapshot.isBuffering)
                if (wantsWakeLock) {
                    val trackChanged = trackId != null && trackId != lastTrackId
                    lastTrackId = trackId
                    acquirePlaybackWakeLock(forceRenew = trackChanged)
                    startWakeLockRenewalLoop()
                } else {
                    lastTrackId = null
                    wakeLockRenewalJob?.cancel()
                    wakeLockRenewalJob = null
                    releasePlaybackWakeLock()
                }
            }
        }
    }

    private fun startWakeLockRenewalLoop() {
        if (wakeLockRenewalJob?.isActive == true) return
        wakeLockRenewalJob = serviceScope.launch {
            while (isActive) {
                delay(20 * 60 * 1000L)
                acquirePlaybackWakeLock(forceRenew = true)
            }
        }
    }

    private fun acquirePlaybackWakeLock(forceRenew: Boolean = false) {
        if (!forceRenew && playbackWakeLock?.isHeld == true) return
        try {
            val pm = getSystemService(PowerManager::class.java) ?: return
            val lock = playbackWakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "cypher:playback"
            ).apply {
                setReferenceCounted(false)
            }.also { playbackWakeLock = it }
            // Calling acquire(timeout) extends/refreshes the 30-minute timeout without dropping the lock.
            lock.acquire(30 * 60 * 1000L)
        } catch (e: Exception) {
            playbackWakeLock = null
        }
    }

    private fun releasePlaybackWakeLock() {
        try {
            playbackWakeLock?.takeIf { it.isHeld }?.release()
        } catch (e: Exception) {
            // Already released
        }
        playbackWakeLock = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return try {
            ensureImmediateForeground()
            val connect = com.cypher.music.playback.CypherConnectManager.getInstance(this)
            val remote = connect.isRemoteActive.value && connect.isConnected.value
            val local = MusicPlayerManager.activeInstance
            when (intent?.action) {
                ACTION_TOGGLE -> if (remote) connect.togglePlayPause() else local?.togglePlayPause()
                ACTION_PLAY -> {
                    if (remote) {
                        connect.playIfPaused()
                    } else if (local?.state?.value?.isPlaying == false) {
                        local.togglePlayPause()
                    }
                }
                ACTION_PAUSE -> {
                    if (remote) {
                        connect.pauseIfPlaying()
                    } else if (local?.state?.value?.isPlaying == true) {
                        local.togglePlayPause()
                    }
                }
                ACTION_NEXT -> if (remote) connect.playNext() else local?.playNext()
                ACTION_PREV -> if (remote) connect.playPrevious() else local?.playPrevious()
            }

            MusicPlayerManager.activeMediaSession?.let { session ->
                if (session !in sessions) {
                    try { addSession(session) } catch (e: Exception) { }
                }
            }

            try {
                super.onStartCommand(intent, flags, startId)
            } catch (e: Exception) {
                android.util.Log.w("PlaybackService", "Foreground promotion denied in background (${e.javaClass.simpleName}): ${e.message}")
                stopSelfResult(startId)
                return START_NOT_STICKY
            }

            START_STICKY
        } catch (e: Exception) {
            android.util.Log.e("PlaybackService", "onStartCommand crash: ${e.message}", e)
            START_NOT_STICKY
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return MusicPlayerManager.getInstance(this).mediaLibrarySession
    }

    override fun onDestroy() {
        isRunning = false
        hasPromotedForeground = false
        wakeLockObserverJob?.cancel()
        wakeLockRenewalJob?.cancel()
        serviceScope.cancel()
        releasePlaybackWakeLock()
        if (isNoisyReceiverRegistered) {
            try {
                unregisterReceiver(audioBecomingNoisyReceiver)
            } catch (e: IllegalArgumentException) {
                // Already unregistered
            }
            isNoisyReceiverRegistered = false
        }
        super.onDestroy()
    }
}
