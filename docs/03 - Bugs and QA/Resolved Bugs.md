---
type: qa
status: resolved
created: 2026-12-18
updated: 2026-12-20
---

# Resolved Bugs

> Historial de errores críticos resueltos y verificados en commits y notas de release.

---

## Android (`v1.7.2` + working tree)

- **Persistencia fantasma de la portada al cerrar `CypherNowPlayingModal` (`MainScreen.kt`, `CypherNowPlayingModal.kt`, `CypherMiniPlayer.kt`):** Sincronizada la duración de `boundsTransform` (`tween(240ms)`) con `AnimatedVisibility` `exit = fadeOut(tween(240ms))`, evitado el montaje simultáneo de `CypherMiniPlayer` durante el arrastre (`miniPlayerVisible`), preservado `isDismissing` para evitar el rebote hacia arriba al soltar y añadido desvanecimiento de `alpha` en `graphicsLayer` y superficie `cypherGlassSheetSurface` en menús desplegables (`PlaylistDetailScreen.kt`, `LibraryScreen.kt`) y panel apaisado de cola.
- **Descargas atascadas / fallo sin respaldo y bloqueo al abrir Descargas (`MediaCacheManager.kt`, `DownloadsSectionView.kt`):** Añadidos timeouts en `yt-dlp` (`45 s` / `25 s`), auto-actualización `updateYoutubeDL`, fallback Kotlin Tier 4 vía `StreamResolvers`, preservación de metadatos en errores y claves únicas en `LazyColumn` (`failed_${id}`) evitando colisiones de clave `"desconocida"`.
- **Pausa de reproducción al girar el dispositivo (`AndroidManifest.xml`):** Añadido `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"` en `.MainActivity` para conservar la sesión y el `YouTubePlayerView` sin recreación.
- **Deuda `TD-02` y `TD-03`:** Limpiadas entradas obsoletas `experimental/supabase/` en `.gitignore` y retiradas dependencias sin uso de `navigation3`.

## Android (`v1.6.8` – `v1.7.2`)

- **Bloqueos `403` / `PO-token` en streaming no local (`v1.7.2`, `fd087a1`):** Restaurada reproducción *IFrame-first* como motor principal con respaldo automático a `ExoPlayer` sin bucles entre motores.
- **Pistas de playlist atascadas en `UNSTARTED` (`v1.7.2`, `fd087a1`):** Ignorados eventos `PAUSED` espurios del IFrame antes de alcanzar `PLAYING` (`hasStartedPlayingCurrentTrack`).
- **Concurrencia al recuperar cortes de YouTube y crossfade (`v1.7.1`, `34924c2`):** Corregidas condiciones de carrera multi-hilo, restauración de sesión sin saltos y selección del stream `audio/mp4` de mayor bitrate.
- **Desorden en playlists/favoritos y descargas truncadas (`v1.7.1`, `34924c2`):** Preservado el orden personalizado al recargar/exportar y protegidas las descargas frente a duplicados o truncamientos.
- **ANR al resolver audio y spam de volumen Bluetooth (`v1.6.8`, `ae7f852`):** Resolución movida fuera del hilo principal y suavizado del control de volumen Bluetooth.
- **`ForegroundServiceStartNotAllowedException` en Android 14+ (`PlaybackService.kt`):** `updateService()` verifica `isRunning` antes de contactar el servicio en segundo plano.

## Desktop / PC (`v1.3.2` – `v1.7.0` + working tree)

- **Surface blur oculto en menú contextual y paneles planos (`TrackContextMenu.kt`, `App.kt`, `ExpandedPlayer.kt`):** Eliminado el fondo opaco `CypherColors.Surface` en `TrackContextMenuContent` que tapaba `.cypherGlass(...)`, aplicado `.cypherGlass(...)` al panel derecho (`RightPanel` / cola `COLA`) y a los menús desplegables de perfil y temporizador, y sincronizado `slideOutVertically` de `ExpandedPlayer` con `fadeOut(tween(220ms))`.
- **Consumo de memoria UI/carátulas en segundo plano (`14a382d`):** Liberación de memoria de UI/artwork al ocultar en bandeja del sistema y caché de carátulas SMTC.
- **Pérdida de canciones en `.cypherpack` (`ce07447`):** Conservación íntegra de las canciones de cada playlist al exportar/importar paquetes portátiles.
- **Desalineación de importación de Spotify (`a18eb37`):** Algoritmo de búsqueda y puntuación en PC alineado con Android.
- **Arrastre de ventana y límites maximizados (`d8d6287`, `3d5dd27`, `6b1bbea`):** Corregidos `WM_NCHITTEST` sobre `SkiaLayer` y `WM_GETMINMAXINFO` en ventanas nativas DWM.

## Enlaces Relacionados

- [[Known Bugs]] · [[Release History]] · [[Technical Changelog]]
