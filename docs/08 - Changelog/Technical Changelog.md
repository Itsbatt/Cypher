---
type: changelog
status: active
created: 2026-12-18
updated: 2026-12-20
---

# Technical Changelog

> Registro técnico cronológico basado en el historial real de Git en `main`.

---

## 2026-12-20 — Android `v1.7.3` / PC `v1.7.1`
- **Desenfoque real (`RenderEffect`) y cierre sincronizado del reproductor (Android):**
  - `BackdropBlurController` (`SheetBlurEffect.kt` + `MainScreen.kt`) aplicando `Modifier.blur` en tiempo real sobre la ventana principal cuando se abre cualquier menú o hoja (`CypherContextMenu`, `CypherQueueSheet`, `CypherDeviceSheet`, `CypherRemoteSheet`, `PlaylistDetailScreen`, `LibraryScreen`), y borde superior unificado alrededor del `dragHandle`.
  - Sincronización de `boundsTransform` (`tween(240ms)`) con `AnimatedVisibility` (`fadeOut(240ms)`) en `MainScreen.kt`, `CypherMiniPlayer.kt` y `CypherNowPlayingModal.kt`, más `isDismissing` para evitar rebote al soltar y eliminar la persistencia fantasma de la portada.
- **Surface Blur en Menús y Paneles (Desktop):** Eliminado el fondo opaco `CypherColors.Surface` en `TrackContextMenuContent`, aplicado `.cypherGlass(...)` al panel lateral derecho (`RightPanel` / `COLA`), al popup de cola, `ConnectServerDialog`, menú de perfil y menú del temporizador en `ExpandedPlayer.kt`, más `slideOutVertically` sincronizado a `220ms` en `App.kt`.
- **Reorganización de Ajustes (Android):** `SettingsScreen.kt` agrupado en bloques semánticos (*Perfil y Actividad*, *Reproducción y Audio*, *Interfaz y Aspecto*, *Conectividad (Cypher Connect)*, *Almacenamiento y Caché* y *Acerca de Cypher*) con iconos en `SettingsSectionHeader` y subencabezados uniformes.
- **Surface Blur en Menús (Android & Desktop):**
  - Android: `SheetBlurEffect.kt` (`ApplySheetWindowBlur` con `FLAG_BLUR_BEHIND` + `setBackgroundBlurRadius` en API 31+, `cypherGlassSheetSurface` y `cypherSheetContainerColor`) aplicado a `CypherQueueSheet`, `CypherDeviceSheet`, `CypherRemoteSheet` y `CypherContextMenu`.
  - Desktop: `cypherGlass` aplicado al panel flotante de cola (`App.kt`), `ConnectServerDialog.kt` y `TrackContextMenu.kt`.
- **Diversificación de Recomendaciones (`:shared`, Android & Desktop):** Añadido `RecommendationDiversifier` en `:shared` e integrado en `YouTubeRepository` (combinando artistas actuales, artistas relacionados vía `YouTubeArtistClient.fetchProfile` y géneros afines intercalados), `MainViewModel` y `desktop/.../AppState.kt` (`extendWithAutoplay`).
- **Recorte 1:1 de Foto de Perfil (`:shared`, Android & Desktop):** Añadido `AvatarCropMath` en `:shared`, `AvatarCropDialog.kt` en Android (`UsernameDialog.kt` y `SettingsScreen.kt`) y `DesktopAvatarCropDialog.kt` en Desktop (`ProfileSetup.kt`).
- **Verificación:** `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :desktop:test :shared:jvmTest` — **BUILD SUCCESSFUL** (2m 31s).

## 2026-12-18 *(working tree)*
- **Android (`ui/`, `AndroidManifest.xml`):**
  - Portada desenfocada (`blur(20.dp)`) en tarjetas de «Elegido para ti» (`HomeSections.kt`); tiempo escuchado mantenido únicamente en Ajustes (`ListenNowScreen.kt` → `SettingsScreen.kt`).
  - `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"` en `.MainActivity` para evitar pausas al rotar el dispositivo.
  - Transición suave y pausada (`SharedTransitionLayout`) entre `CypherMiniPlayer` y `CypherNowPlayingModal`, más arrastre hacia abajo siguiendo el dedo (`onDismissProgress`).
  - `CypherContextMenu`: retiradas «Reproducir a continuación» y «Añadir a favoritos».
  - `CypherContextMenu` y `CypherQueueSheet`: opacidad y desenfoque de superficie vinculados a `LocalThemePreferences` (`liquidGlassConfig`, `glassTintAlpha`).
  - `CypherQueueSheet`: tarjeta `EN REPRODUCCIÓN` destacada y más grande arriba conservando todas las canciones anteriores y siguientes.
- **Android (`playback/`, `ui/screens/`):** Corrección en descargas offline (`MediaCacheManager`: timeouts en `yt-dlp`, eliminación de transcodificación FFmpeg forzada en Tier 1, auto-actualización `updateYoutubeDL`, fallback Kotlin Tier 4 vía `StreamResolvers`, y preservación de metadatos en fallos) y en `DownloadsSectionView` (claves únicas en `LazyColumn` para evitar bloqueo/crash al abrir Descargas tras errores).
- **Android (`playback/`):** Modularización parcial de `MusicPlayerManager.kt` (2.559 → 1.561 líneas) extrayendo `CypherMediaLibraryCallback.kt`, `PlaybackAudioEffectsController.kt` y `PlaybackQueueController.kt`.
- **Configuración (`TD-02`, `TD-03`):** Limpieza de `experimental/supabase/` en `.gitignore` y retirada de dependencias `navigation3` sin uso en `libs.versions.toml` / `app/build.gradle.kts`.

## 2026-12-15
- `14a382d` — **Desktop:** Liberación de memoria UI/carátulas al ocultar en bandeja del sistema (`ArtworkStore`) y caché de portadas en `SmtcBridge`.
- `54cde99` — **Web:** Actualización de versión fallback Android a `v1.7.2` y metadatos Open Graph.
- `e5e2f82` — **Docs:** Limpieza de archivos obsoletos y actualización de documentación a Android `v1.7.2` / PC `v1.7.0`.

## 2026-12-14
- `fd087a1` — **Android `v1.7.2`:** Restauración de reproducción *IFrame-first* con respaldo automático a `ExoPlayer` y filtrado de eventos `PAUSED` espurios antes de `PLAYING`.
- `4fb8abc` — **Web/Docs:** Actualización a `v1.7.1`/`v1.7.0` y publicación de web oficial en `web/`.

## 2026-12-13
- `34924c2` — **Android `v1.7.1`:** Estabilidad multi-hilo en recuperación de cortes, crossfade fiable, `audio/mp4` de mayor bitrate, soporte `FEmusic_` y protección de orden/descargas.
- `15cf860` — **Android/PC `v1.7.0`:** Estabilidad de reproducción, sincronización YTM, fusión de playlists y pulido UI.

## 2026-12-12
- `a18eb37` — **PC:** Importación de Spotify alineada en búsqueda y puntuación con Android.
- `6554290` — **Android `1.6.9` / PC `1.6.0`:** Arreglos en Spotify y YouTube Music, congelado de shaders en pausa/segundo plano.
- `ce07447` — **PC/CI:** Preservación de canciones por playlist en `.cypherpack` y build PC sin configuration cache en `extractCef`.
- `ae7f852` — **Android `v1.6.8`:** Resolución asíncrona de audio sin ANR y volumen Bluetooth sin spam.

## Enlaces Relacionados

- [[Release History]] · [[Resolved Bugs]]
