---
type: feature
status: implemented
created: 2026-12-18
updated: 2026-12-19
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
- **Streaming YouTube:** `YouTubeEmbed.kt` + `YouTubeWindow.kt` (Chromium JCEF 122 pre-empaquetado en modo ventana oculta/utilidad).
- **DSP:** Ecualizador de 10 bandas (con VLC), radio infinita (InnerTube Mix), crossfade/gapless y temporizador de sueño.

## Enlaces Relacionados

- [[Media3 and ExoPlayer]] · [[Queue System]] · [[YouTube Integration]]
