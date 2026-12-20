package com.cypher.music.playback

import android.content.Context
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.cypher.music.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coordinates master volume, crossfade ramps, sleep timer fades, and native DSP
 * (Equalizer + LoudnessEnhancer) independently of the playback engines.
 */
@OptIn(UnstableApi::class)
internal class PlaybackAudioEffectsController(
    context: Context,
    private val scope: CoroutineScope,
    private val isExoOwningAudio: () -> Boolean,
    private val getExoVolume: () -> Float,
    private val getExoAudioSessionId: () -> Int,
    private val applyVolumeToEngine: (Float) -> Unit,
    private val onSleepTimerExpired: () -> Unit
) {
    private val audioPrefs = context.getSharedPreferences("cypher_audio_prefs", Context.MODE_PRIVATE)

    val equalizerManager = EqualizerManager(context)

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var isLoudnessEnhancerEnabled: Boolean = audioPrefs.getBoolean("loudness_normalization", false)
    private val _isLoudnessNormalizationEnabled = MutableStateFlow(isLoudnessEnhancerEnabled)
    val isLoudnessNormalizationEnabled: StateFlow<Boolean> = _isLoudnessNormalizationEnabled.asStateFlow()

    private val _sleepTimerMode = MutableStateFlow(SleepTimerMode.OFF)
    val sleepTimerMode: StateFlow<SleepTimerMode> = _sleepTimerMode.asStateFlow()

    private val _sleepTimerRemainingSeconds = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingSeconds: StateFlow<Long?> = _sleepTimerRemainingSeconds.asStateFlow()

    private var sleepTimerJob: Job? = null
    private var fadeInJob: Job? = null
    private var sleepFadeBaseline: Float = 1f

    @Volatile
    private var lastAppliedVolume: Float = 1f
    val lastAppliedVolumeValue: Float get() = lastAppliedVolume
    val isLoudnessEnhancerEnabledValue: Boolean get() = isLoudnessEnhancerEnabled

    private var crossfadeSeconds: Int = 0

    fun setMasterPlaybackVolume(volume: Float, rememberAsUserVolume: Boolean = true) {
        val clamped = volume.coerceIn(0f, 1f)
        if (rememberAsUserVolume) {
            lastAppliedVolume = clamped
        }
        applyVolumeToEngine(clamped)
    }

    fun setCrossfadeDuration(seconds: Int) {
        crossfadeSeconds = seconds
    }

    fun sleepTimerFadeFraction(): Float? {
        val mode = _sleepTimerMode.value
        if (mode == SleepTimerMode.OFF || mode == SleepTimerMode.END_OF_TRACK) return null
        val remaining = _sleepTimerRemainingSeconds.value ?: return null
        val fraction = SleepFade.volumeFraction(remaining)
        return fraction.takeIf { it < 1f }
    }

    fun restoreVolumeIfSilenced() {
        if (sleepTimerFadeFraction() != null) return
        if (fadeInJob?.isActive == true) return
        if (!isExoOwningAudio()) return
        if (lastAppliedVolume <= 0.01f) return
        val currentExoVol = getExoVolume()
        if (kotlin.math.abs(currentExoVol - lastAppliedVolume) < 0.01f) return
        Log.w(
            "AppleMusicPlayer",
            "Volumen restaurado a %.2f (estaba en %.2f)".format(lastAppliedVolume, currentExoVol)
        )
        setMasterPlaybackVolume(lastAppliedVolume)
    }

    fun startFadeIn() {
        fadeInJob?.cancel()
        sleepTimerFadeFraction()?.let { fraction ->
            setMasterPlaybackVolume(sleepFadeBaseline * fraction)
            return
        }
        val targetVol = lastAppliedVolume.takeIf { it > 0.01f } ?: 1f
        if (crossfadeSeconds <= 0) {
            setMasterPlaybackVolume(targetVol)
            return
        }
        fadeInJob = scope.launch {
            setMasterPlaybackVolume(0f, rememberAsUserVolume = false)
            val steps = (crossfadeSeconds * 10).coerceAtLeast(10)
            val stepDelay = (crossfadeSeconds * 1000L) / steps
            for (i in 0..steps) {
                val vol = (i.toFloat() / steps) * targetVol
                setMasterPlaybackVolume(vol, rememberAsUserVolume = false)
                delay(stepDelay)
            }
            setMasterPlaybackVolume(targetVol)
        }
    }

    fun checkVolumeTransitions(currentPosMs: Long, totalDurationMs: Long) {
        if (totalDurationMs <= 0) return
        if (sleepTimerFadeFraction() != null) return
        val remainingMs = totalDurationMs - currentPosMs

        if (_sleepTimerMode.value == SleepTimerMode.END_OF_TRACK) {
            if (remainingMs in 0..10000L) {
                val fade = (remainingMs / 10000f).coerceIn(0f, 1f)
                setMasterPlaybackVolume(fade, rememberAsUserVolume = false)
                return
            }
        }

        if (crossfadeSeconds > 0) {
            val crossfadeMs = crossfadeSeconds * 1000L
            if (remainingMs in 0..crossfadeMs) {
                val fade = (remainingMs.toFloat() / crossfadeMs.toFloat()).coerceIn(0f, 1f)
                setMasterPlaybackVolume(fade, rememberAsUserVolume = false)
            }
        }
    }

    fun setSleepTimer(mode: SleepTimerMode) {
        val previousMode = _sleepTimerMode.value
        val hadCountdown = previousMode != SleepTimerMode.OFF &&
            previousMode != SleepTimerMode.END_OF_TRACK
        sleepTimerJob?.cancel()

        if (mode == SleepTimerMode.OFF) {
            setMasterPlaybackVolume(sleepFadeBaseline)
            if (previousMode != SleepTimerMode.OFF) {
                Log.i(
                    "AppleMusicPlayer",
                    "Sleep timer cancelled: volumen restaurado a %.2f".format(sleepFadeBaseline)
                )
            }
        } else {
            sleepFadeBaseline = if (hadCountdown) {
                sleepFadeBaseline
            } else {
                lastAppliedVolume.takeIf { it > 0.01f } ?: lastAppliedVolume
            }
            setMasterPlaybackVolume(sleepFadeBaseline)
        }
        _sleepTimerMode.value = mode

        when (mode) {
            SleepTimerMode.OFF -> _sleepTimerRemainingSeconds.value = null
            SleepTimerMode.END_OF_TRACK -> _sleepTimerRemainingSeconds.value = null
            else -> {
                val totalSeconds = mode.minutes * 60L
                val baseline = sleepFadeBaseline
                sleepTimerJob = scope.launch {
                    var remaining = totalSeconds
                    while (remaining > 0 && isActive) {
                        _sleepTimerRemainingSeconds.value = remaining
                        delay(1000)
                        remaining--
                        val fraction = SleepFade.volumeFraction(remaining)
                        if (fraction < 1f) {
                            setMasterPlaybackVolume(baseline * fraction)
                            Log.i(
                                "AppleMusicPlayer",
                                "Sleep fade: ${remaining}s restantes, volumen %.2f".format(baseline * fraction)
                            )
                        }
                    }
                    setMasterPlaybackVolume(0f)
                    onSleepTimerExpired()
                    setMasterPlaybackVolume(baseline)
                    _sleepTimerMode.value = SleepTimerMode.OFF
                    _sleepTimerRemainingSeconds.value = null
                }
            }
        }
    }

    fun attachLoudnessEnhancer(sessionId: Int) {
        try {
            loudnessEnhancer?.release()
            loudnessEnhancer = null
            if (!isLoudnessEnhancerEnabled) return
            if (sessionId != C.AUDIO_SESSION_ID_UNSET && Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                val enhancer = LoudnessEnhancer(sessionId)
                enhancer.setTargetGain(300)
                enhancer.enabled = true
                loudnessEnhancer = enhancer
                Log.d("MusicPlayerManager", "Attached LoudnessEnhancer to audioSessionId: $sessionId")
            }
        } catch (e: Exception) {
            Log.w("MusicPlayerManager", "Could not attach LoudnessEnhancer", e)
        }
    }

    fun setLoudnessEnhancerEnabled(enabled: Boolean) {
        isLoudnessEnhancerEnabled = enabled
        audioPrefs.edit().putBoolean("loudness_normalization", enabled).apply()
        _isLoudnessNormalizationEnabled.value = enabled
        if (enabled) {
            attachLoudnessEnhancer(getExoAudioSessionId())
        } else {
            try {
                loudnessEnhancer?.enabled = false
                loudnessEnhancer?.release()
            } catch (e: Exception) {
                Log.w("MusicPlayerManager", "Error releasing LoudnessEnhancer", e)
            }
            loudnessEnhancer = null
        }
    }

    fun release() {
        sleepTimerJob?.cancel()
        fadeInJob?.cancel()
        equalizerManager.release()
        loudnessEnhancer?.release()
        loudnessEnhancer = null
    }
}
