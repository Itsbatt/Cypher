---
type: architecture
scope: android-media
status: verified
created: 2026-12-18
updated: 2026-12-26
version: 1.7.5
---

# Media3 and ExoPlayer

> Motor multimedia de Cypher Android (`v1.7.2`), basado en **AndroidX Media3 `1.11.1`** + **android-youtube-player `13.1.0`**.

---

## 1. Estrategia Híbrida (IFrame-first en `v1.7.2`)

A partir de `v1.7.2` (`fd087a1`), Cypher Android restauró la estrategia **IFrame-first** para pistas de YouTube / YouTube Music:
1. **Motor primario (YouTube):** `android-youtube-player` (`13.1.0`) embebido en `MusicPlayerManager.kt`, evitando bloqueos HTTP `403` y requisitos de `PO-token` en URLs directas.
   - Incluye guarda `hasStartedPlayingCurrentTrack` para ignorar eventos `PAUSED` espurios emitidos por el IFrame antes de alcanzar `PLAYING`.
2. **Motor primario (Local / Offline) y Respaldo (YouTube):** `ExoPlayer` (`media3-exoplayer`, `hls`, `dash`, `datasource-okhttp`).
   - Si el IFrame falla (`VIDEO_NOT_PLAYABLE_IN_EMBEDDED_PLAYER`), agota reintento o no arranca a tiempo, cambia automáticamente a stream directo en `ExoPlayer` resuelto vía `InnertubeStreamApi` / `ProxiedStreamResolver` sin bucles entre motores.

---

## 2. Servicio en Segundo Plano y Android Auto

- **`PlaybackService.kt` (`MediaLibraryService`):**
  - Declarado en `AndroidManifest.xml` con `foregroundServiceType="mediaPlayback"` y acciones `MediaLibraryService`, `MediaSessionService`, `MediaBrowserService` (habilitando **Android Auto**).
  - Canal de notificación `cypher_playback` (`NOTIFICATION_ID = 1001`).
  - **Protección Android 14+:** `PlaybackService.updateService()` comprueba `if (!isRunning) return` antes de llamar `startService(ACTION_UPDATE)` para evitar `ForegroundServiceStartNotAllowedException` en ColorOS/HyperOS/One UI.
  - **Desconexión de auriculares:** `audioBecomingNoisyReceiver` (`ACTION_AUDIO_BECOMING_NOISY`) pausa el motor IFrame explícitamente, ya que su audio no pasa por `ExoPlayer`.

---

## 3. Suite DSP, Audio Focus y Políticas

- **Normalización y Ecualizador:** `EqualizerManager.kt`, `AudioVolumeManager.kt` y `PlaybackAudioEffectsController.kt` (`LoudnessEnhancer` a -14 LUFS, ecualizador de 5 bandas, *Bass Boost*, volumen maestro, *crossfade* y *sleep timer*).
- **Sesión y Cola:** `CypherMediaLibraryCallback.kt` (`MediaLibrarySession.Callback` para Android Auto con navegación paginada segura frente a overflow, orden real por `PlaylistTrackCrossRef.position`, resolución de pistas locales `MediaStore` y recientes no persistidas en `tracks`, búsqueda `onSearch`/`onGetSearchResult` tolerante a acentos NFD, botón personalizado de Favorito ♥ vía `onCustomCommand`/`setCustomLayout` y reanudación `onPlaybackResumption`), `CypherForwardingPlayer.kt` (expone la cola completa vía `QueueTimeline` para "A continuación" en Android Auto e intercepta `setPlayWhenReady`, `seekTo(index, pos)` y `setMediaItems` externos en modo IFrame) y `PlaybackQueueController.kt` (cola, *shuffle* con respaldo y repetición).
- **Arranque en frío (Android Auto sin `MainActivity`):** Cuando el WebView de YouTube no está adjunto (`!iframeController.isAttached`), `MusicPlayerManager.playTrack()` y `IFramePlaybackController.loadVideo()` pasan directamente a stream directo en `ExoPlayer`, y el watchdog encadena correctamente el reintento IFrame → fallback `ExoPlayer` con espera real `awaitTrackStart()`.
- **Políticas puras testeadas:** `PlaybackOutputPolicy.kt`, `PlaybackResilience.kt`, `SleepFade.kt`, `ResumePolicy`, `TrackTransitionGuard` (con tests unitarios en `app/src/test/java/com/cypher/music/playback/`).

---

## Enlaces Relacionados

- [[Android Architecture]]
- [[Music Playback]]
- [[Queue System]]
- [[Known Bugs]]
