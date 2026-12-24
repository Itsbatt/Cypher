---
type: feature
status: implemented
created: 2026-12-18
updated: 2026-12-22
platforms: [android, desktop]
---

# Music Playback

> Reproducción local sin pérdidas y streaming híbrido en **Android (`v1.7.2`)** y **Windows (`v1.7.0`)**.

---

## Android (`:app`)

- **Orquestador:** `MusicPlayerManager.kt` + `PlaybackService.kt` (`MediaLibraryService`).
- **Audio local / descargado:** Reproducción mediante `ExoPlayer` (FLAC, WAV, ALAC, MP3, AAC/Opus) con caché aislada en `MediaCacheManager.kt` (MicroSD preferente + `.nomedia` + validación de firmas binarias; descargas con timeouts en `yt-dlp`, auto-actualización `updateYoutubeDL` y respaldo Kotlin Tier 4 vía `StreamResolvers`).
- **Streaming YouTube:** Estrategia *IFrame-first* (`android-youtube-player 13.1.0`) con respaldo automático a `ExoPlayer` (InnerTube `audio/mp4` mayor bitrate / proxies).
- **DSP y Audio:** Normalización `-14 LUFS` (`LoudnessEnhancer`), ecualizador de 5 bandas (`EqualizerManager.kt`), *Bass Boost*, *Crossfade* (0–10 s) y temporizador con *fade-out* de 30 s (`SleepFade.kt`).

## Windows PC (`:desktop`)

- **Orquestador:** `player/AudioPlayer.kt`.
- **Local:** `JavaFX Media` (`21.0.5:win`) + `VlcEngine` (`vlcj 4.8.2` para FLAC, OGG, Opus, WebM si VLC está instalado).
- **Streaming YouTube y fallback `yt-dlp`:** `YouTubeEmbed.kt` + `YouTubeWindow.kt` (Chromium JCEF 122) y caché directa vía `yt-dlp` (`YouTubeMusic.cachedAudio`). Si una pista falla al reproducirse (`onPlaybackError` en `AudioPlayer`, archivo ausente/corrupto, códec no soportado o pista remota sin enlace), `AppState.fallbackToYouTube` la busca y reproduce automáticamente mediante `yt-dlp` (eliminando además archivos corruptos de `stream-cache` si fallan al decodificar). `YouTubeMusic.cachedAudio` deduplica descargas en curso por `videoId` y `cancelActive(exceptVideoId)` preserva el pre-buffer del tema entrante para evitar colisiones de `.part` en Windows; `onCrossfadeTriggered` respeta el final de cola sin `repeat`/`autoplay` para no cortar ni pausar pistas al iniciarse. En transiciones automáticas entre pistas se evita emitir `Paused` transitorio al SMTC de Windows, se limpian y guardan por instancia/generación los callbacks del reproductor saliente durante el crossfade y se retira el motor anterior al iniciar `preview`, `stop` o `reportError` para impedir que al reanudar suene la pista previa.
- **DSP:** Ecualizador de 10 bandas (con VLC), radio infinita (InnerTube Mix), crossfade/gapless y temporizador de sueño.

## Enlaces Relacionados

- [[Media3 and ExoPlayer]] · [[Queue System]] · [[YouTube Integration]]
