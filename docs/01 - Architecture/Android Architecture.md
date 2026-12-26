---
type: architecture
scope: android
status: verified
created: 2026-12-18
updated: 2026-12-25
version: 1.7.2
---

# Android Architecture

> Arquitectura del módulo `:app` (`com.cypher.music`), versión `1.7.2` (`versionCode 36`), `minSdk = 29`, `targetSdk = 36`, `compileSdk = 36`.

---

## 1. Capas Principales

1. **Punto de entrada y ciclo de vida:**
   - `CypherApplication.kt` — Inicialización de aplicación.
   - `MainActivity.kt` — `singleTop`, `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"` (evita pausas al rotar el dispositivo), maneja intents de sistema (`MUSIC_PLAYER`, `MEDIA_PLAY_FROM_SEARCH`, archivos `audio/*`, paquetes `.cypherpack` y deep link `cypher://wrapped`).
   - `Navigation.kt` (`MainNavigation`) — Provee `LocalReducedMotion`, controla `LegalNoticeDialog` y renderiza `MainScreen`.
2. **Capa de ViewModels (`ui/main/`):**
   - `MainViewModel.kt`, `LibraryViewModel.kt`, `PlayerViewModel.kt`, `ShareViewModel.kt`, `YouTubeViewModel.kt`, además de `UpdateViewModel.kt` en `update/`.
3. **Capa de Dominio y Datos (`data/`, `domain/`):**
   - `GetMediaUseCase.kt` — Caso de uso de obtención de medios.
   - `MusicRepository.kt`, `LocalMusicRepository.kt`, `PlaylistRepository.kt`, `FavoritesManager.kt`, `LyricsStore.kt`, `PlaylistCoverStore.kt`.
   - **Room `v9` (`data/room/`):** `CypherDatabase.kt` con 7 entidades (`PlaylistEntity`, `TrackEntity`, `PlaylistTrackCrossRef`, `RecentlyPlayedEntity`, `PlaybackAnalyticsEntity`, `PlaybackDailyEntity`, `SearchQueryEntity`), migraciones explícitas (`MIGRATION_3_4` .. `MIGRATION_8_9`) y generación 100 % Kotlin vía **KSP (`2.3.5`)**. Esquemas exportados en `app/schemas/`.
4. **Capa de Red y Streaming (`network/`):**
   - **InnerTube / YouTube:** `YouTubeRepository.kt`, `YouTubeAccountManager.kt`, `YouTubeArtistClient.kt`, `YouTubeArtwork.kt`, `YouTubeMetadata.kt`, `innertube/InnerTubePager.kt`, `InnerTubePageParser.kt`.
   - **Resolución de streams (`network/streaming/`):** `InnertubeStreamApi.kt`, `ProxiedStreamResolver.kt` (Piped/Invidious), `ProxiedStreamParser.kt`, `StreamingTelemetry.kt`, `ResilientDns.kt`.
   - **Otros servicios:** `LrcLibService.kt` (letras), `SpotifyImportService.kt` + `SpotifyExportParser.kt` + `TitleCleaner.kt`, `PlaylistShareService.kt`, `NetworkConnectivityMonitor.kt` (detección reactiva de modo sin conexión en `MainViewModel` / `MainScreen`).
5. **Capa Multimedia (`playback/`, `service/`):**
   - `MusicPlayerManager.kt` (singleton) + `PlaybackService.kt` (`MediaLibraryService` para notificación con renovación periódica de WakeLock y Android Auto).
   - Controladores extraídos: `CypherMediaLibraryCallback.kt`, `PlaybackAudioEffectsController.kt`, `PlaybackQueueController.kt`, `IFramePlaybackController.kt` y `CypherForwardingPlayer.kt`.
   - Ver detalle completo en [[Media3 and ExoPlayer]].
6. **Actualizaciones y Wrapped (`update/`, `wrapped/`):**
   - `GitHubUpdateClient.kt`, `UpdateAssetSelector.kt`, `UpdateInstaller.kt` (vía `FileProvider` + `REQUEST_INSTALL_PACKAGES`).
   - `WrappedAvailability.kt`, `WrappedScheduler.kt`, `WrappedAlarmReceiver.kt`.

---

## 2. Almacenamiento y Seguridad

- **Scoped Storage:** `MediaCacheManager.kt` utiliza `ContextCompat.getExternalFilesDirs` priorizando tarjeta MicroSD extraíble y creando archivo `.nomedia`.
- **Cifrado de preferencias:** `androidx.security:security-crypto:1.1.0` en dependencias para datos sensibles locales (como sesión/cookies de cuenta).
- **Código 100 % Kotlin:** No existen archivos `.java` en `app/src/`.
- **Optimización de arranque, RAM y carga (2026-12-25):**
  - `CypherApplication.kt`: inicialización diferida de `YoutubeDL`/`FFmpeg`, caché de memoria Coil al 12 % con `RGB_565` y pool `OkHttpClient` compartido con `YouTubeHttp`.
  - `YouTubeRepository.kt` (`YouTubeDns`) / `InnertubeStreamApi.kt`: caché DNS TTL en memoria (5 min) y preferencia dinámica del último perfil InnerTube funcional.
  - `MusicPlayerManager.kt`: `DefaultLoadControl` optimizado (`15s–30s`, inicio en `1s`), precarga de carátula de siguiente pista y actualización de estado acotada a ~1 Hz.
  - `LiquidGlass.kt`: lectura de `iTime` en fase *Draw* sin recomposición por frame y `ShaderBrush` memoizado.
  - `PlaylistRepository.kt` / `LocalMusicRepository.kt`: transacciones Room en bloque y detección de archivos sin instanciar `File` por pista.

---

## 3. Deuda Técnica Observada

- **Modularización en curso de `MusicPlayerManager.kt`:** Se extrajeron `CypherMediaLibraryCallback.kt`, `PlaybackAudioEffectsController.kt`, `PlaybackQueueController.kt`, `IFramePlaybackController.kt` y `CypherForwardingPlayer.kt`; aún concentra ExoPlayer, audio focus y telemetría (ver [[Backlog]]).
- **`navigation3` retirado (`TD-03`):** Eliminadas las dependencias sin uso de `androidx-navigation3-*` en `libs.versions.toml` y `app/build.gradle.kts`.

---

## Enlaces Relacionados

- [[General Architecture]]
- [[Jetpack Compose]]
- [[Media3 and ExoPlayer]]
- [[Known Bugs]]
