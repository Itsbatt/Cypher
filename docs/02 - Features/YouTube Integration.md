---
type: feature
status: implemented
created: 2026-12-18
updated: 2026-12-18
platforms: [android, desktop]
---

# YouTube Integration

> Búsqueda, streaming, perfiles de artista y sincronización de biblioteca de **YouTube / YouTube Music**.

---

## 1. Resolución de Streams y Resiliencia

- **Android (`network/streaming/`):**
  - **Nivel 1 (Primario `v1.7.2`):** IFrame oficial embebido para evitar bloqueos `403` / `PO-token`.
  - **Nivel 2–3:** `InnertubeStreamApi.kt` + clientes InnerTube (`audio/mp4` de mayor bitrate) y `youtubedl-android` (`0.18.1`).
  - **Nivel 4 (Contingencia):** `ProxiedStreamResolver.kt` + `ProxiedStreamParser.kt` (instancias **Piped** e **Invidious**, configurables en `ProxyInstanceDialog.kt`).
  - **Telemetría y DNS:** `StreamingTelemetry.kt` y `ResilientDns.kt` (DoH).
- **PC (`:desktop`):** `YouTubeEmbed.kt` (JCEF 122) + `yt-dlp.exe` en `desktop/src/main/resources/native/` + `YouTubeData.kt`.

## 2. Sincronización de Cuenta YouTube Music

- **Android:** `YouTubeAccountManager.kt`, `YouTubeLoginDialog.kt`, soporte para playlists `FEmusic_` y paginación vía `InnerTubePager.kt`.
- **PC (`v1.7.0`):** `importers/YouTubeMusicAccount.kt` + `YouTubeOAuth.kt` (OAuth loopback), sincronización paginada de playlists y «Canciones que te gustan», y renovación silenciosa de sesión.

## 3. Perfiles de Artista y Carátulas

- `YouTubeArtistClient.kt` (en ambos módulos): biografía, oyentes, top canciones, álbumes/singles navegables con guardado en playlists y artistas relacionados.
- `YouTubeArtwork.kt`: solicita `maxresdefault` (1280×720) con fallback automático a `hqdefault`.

## Enlaces Relacionados

- [[Music Playback]] · [[Known Bugs]] · [[Playlists]]
