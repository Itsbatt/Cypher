package com.cypher.music.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.cypher.music.MainActivity
import com.cypher.music.R
import com.cypher.music.data.Playlist
import com.cypher.music.model.Track
import com.cypher.music.playback.MediaCacheManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Foreground service that keeps offline track and playlist downloads alive
 * when the app goes to background or is swiped from recents, while showing
 * live progress in a persistent system notification.
 */
class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        val initial = buildProgressNotification(
            title = "Preparando descarga…",
            text = "Cypher está iniciando la descarga sin conexión",
            progressPct = 0,
            indeterminate = true
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initial,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, initial)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startWorkerIfNeeded()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning.set(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startWorkerIfNeeded() {
        if (workerJob?.isActive == true) return
        isRunning.set(true)
        workerJob = serviceScope.launch {
            var totalSucceeded = 0
            try {
                while (true) {
                    val task = pendingTasks.poll() ?: break
                    when (task) {
                        is DownloadTask.SingleTrack -> {
                            val ok = runSingleTrackTask(task)
                            if (ok) totalSucceeded++
                        }
                        is DownloadTask.PlaylistBatch -> {
                            val count = runPlaylistTask(task)
                            totalSucceeded += count
                        }
                    }
                    totalCompletedInBatch.incrementAndGet()
                }
            } finally {
                totalQueuedInBatch.set(0)
                totalCompletedInBatch.set(0)
                isRunning.set(false)
                if (totalSucceeded > 0) {
                    showCompletionNotification(totalSucceeded)
                } else {
                    showFailureNotification()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                stopSelf()
            }
        }
    }

    private suspend fun runSingleTrackTask(task: DownloadTask.SingleTrack): Boolean {
        val batchTotal = totalQueuedInBatch.get().coerceAtLeast(1)
        val batchDone = totalCompletedInBatch.get()
        val header = if (batchTotal > 1) {
            "Descargando (${batchDone + 1}/$batchTotal)"
        } else {
            "Descargando canción"
        }

        val progressWatcher = serviceScope.launch {
            var lastPct = -1
            while (isActive) {
                val frac = MediaCacheManager.downloadProgressMap.value[task.track.id] ?: 0f
                val pct = (frac * 100f).toInt().coerceIn(0, 100)
                if (pct != lastPct) {
                    lastPct = pct
                    updateNotification(
                        buildProgressNotification(
                            title = header,
                            text = "${task.track.title} — ${task.track.artist} ($pct%)",
                            progressPct = pct,
                            indeterminate = pct == 0
                        )
                    )
                }
                delay(250)
            }
        }

        val file = try {
            MediaCacheManager.downloadTrackOffline(applicationContext, task.track)
        } finally {
            progressWatcher.cancel()
        }

        val success = file != null
        task.onComplete?.let { cb ->
            withContext(Dispatchers.Main) { cb(success) }
        }
        return success
    }

    private suspend fun runPlaylistTask(task: DownloadTask.PlaylistBatch): Int {
        val count = MediaCacheManager.downloadPlaylistOffline(
            context = applicationContext,
            playlist = task.playlist,
            onProgress = { cur, tot, trackTitle ->
                val pct = if (tot > 0) ((cur * 100f) / tot).toInt().coerceIn(0, 100) else 0
                updateNotification(
                    buildProgressNotification(
                        title = "Descargando «${task.playlist.name}» ($cur/$tot)",
                        text = trackTitle.ifBlank { "Preparando pistas…" },
                        progressPct = pct,
                        indeterminate = cur == 0
                    )
                )
                task.onProgress?.let { cb ->
                    serviceScope.launch(Dispatchers.Main) { cb(cur, tot, trackTitle) }
                }
            }
        )
        task.onComplete?.let { cb ->
            withContext(Dispatchers.Main) { cb(count) }
        }
        return count
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Descargas sin conexión",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Progreso de descargas de canciones y playlists"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildProgressNotification(
        title: String,
        text: String,
        progressPct: Int,
        indeterminate: Boolean
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progressPct, indeterminate)
            .setContentIntent(openAppIntent)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
    }

    private fun updateNotification(notification: Notification) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun showCompletionNotification(count: Int) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val label = if (count == 1) {
            "1 canción guardada para escuchar sin conexión"
        } else {
            "$count canciones guardadas para escuchar sin conexión"
        }
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Descarga completada")
            .setContentText(label)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()
        nm.notify(COMPLETION_NOTIFICATION_ID, notif)
    }

    private fun showFailureNotification() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val openAppIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Error en la descarga")
            .setContentText("No se pudieron descargar las canciones. Revisa tu conexión o inténtalo de nuevo.")
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()
        nm.notify(COMPLETION_NOTIFICATION_ID, notif)
    }

    private sealed interface DownloadTask {
        data class SingleTrack(
            val track: Track,
            val onComplete: ((Boolean) -> Unit)?
        ) : DownloadTask

        data class PlaylistBatch(
            val playlist: Playlist,
            val onProgress: ((Int, Int, String) -> Unit)?,
            val onComplete: ((Int) -> Unit)?
        ) : DownloadTask
    }

    companion object {
        private const val CHANNEL_ID = "cypher_downloads"
        private const val NOTIFICATION_ID = 4041
        private const val COMPLETION_NOTIFICATION_ID = 4042

        private val pendingTasks = ConcurrentLinkedQueue<DownloadTask>()
        private val totalQueuedInBatch = AtomicInteger(0)
        private val totalCompletedInBatch = AtomicInteger(0)
        private val isRunning = AtomicBoolean(false)

        fun enqueueTrack(
            context: Context,
            track: Track,
            onComplete: ((Boolean) -> Unit)? = null
        ) {
            val appCtx = context.applicationContext
            pendingTasks.add(DownloadTask.SingleTrack(track, onComplete))
            totalQueuedInBatch.incrementAndGet()
            ContextCompat.startForegroundService(
                appCtx,
                Intent(appCtx, DownloadForegroundService::class.java)
            )
        }

        fun enqueuePlaylist(
            context: Context,
            playlist: Playlist,
            onProgress: ((current: Int, total: Int, trackTitle: String) -> Unit)? = null,
            onComplete: ((Int) -> Unit)? = null
        ) {
            val appCtx = context.applicationContext
            pendingTasks.add(DownloadTask.PlaylistBatch(playlist, onProgress, onComplete))
            totalQueuedInBatch.incrementAndGet()
            ContextCompat.startForegroundService(
                appCtx,
                Intent(appCtx, DownloadForegroundService::class.java)
            )
        }
    }
}
