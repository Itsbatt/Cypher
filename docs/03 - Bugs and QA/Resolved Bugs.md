---
type: qa
status: resolved
created: 2026-12-18
updated: 2026-12-26
---

# Resolved Bugs

> Historial de errores críticos resueltos y verificados en commits y notas de release.

---

## Android (`v1.7.2` + working tree)

- **Android Auto roto en arranque en frío, reproducción, búsqueda y reanudación (`CypherMediaLibraryCallback.kt`, `CypherForwardingPlayer.kt`, `IFramePlaybackController.kt`, `MusicPlayerManager.kt`):**
  - Corregido el arranque en frío desde Android Auto (sin `MainActivity`/WebView adjunto): ahora evita quedar en silencio infinito y salta directamente a stream en `ExoPlayer`; además el watchdog encadena correctamente reintento IFrame → fallback `ExoPlayer` esperando `awaitTrackStart()`.
  - Corregido `onAddMediaItems`: usa `getOrderedTracks()` (orden real por `position`), resuelve pistas locales `local_*` de `MediaStore` y pistas de `recently_played` no presentes en `tracks`, y sustituye la URI ficticia `cypher://` por `R.raw.silence` mientras `CypherForwardingPlayer` ignora `setMediaItems` externos sin URI válida.
  - Implementados `onSearch` + `onGetSearchResult` (con `COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT` en `onConnect`), `onPlaybackResumption` (restaurando `PlaybackSessionStore` o recientes/favoritas) y paginación en `Long` inmune a overflow de `Int`.
  - Añadidos overrides de `setPlayWhenReady(Boolean)`, `seekTo(Int, Long)` y `C.TIME_UNSET` en `CypherForwardingPlayer` para modo IFrame.
  - Verificado con `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :desktop:test :shared:jvmTest` (24/24 pruebas aisladas en `AndroidAutoIsolatedTest`).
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

- **Atajos de reproducción activados al escribir en cuadros de texto y alcance incompleto en la ventana (`KeyboardShortcuts.kt`, `Main.kt`, `App.kt`, `LibraryViews.kt`, `TrackContextMenu.kt`, `YouTubeView.kt`, `ImportView.kt`, `FilePicker.kt`, `ProfileSetup.kt`, `TrackMetadataEditor.kt`, `ThemeEditor.kt`):** Los atajos de teclado (`Espacio`, `M`, flechas) vivían en `Column.onKeyEvent` sin comprobar si un campo de texto tenía el foco —provocando pausas/muteos al escribir en el buscador o al dar nombre a una playlist— y no cubrían el arranque sin clic previo ni vistas hermanas (`FloatingPlayer`, `ExpandedPlayer`, `FullscreenKaraokeView`). Se centralizaron en `AppKeyboardController` conectado al `Window` principal con seguimiento dual de foco de texto (`InterceptPlatformTextInput` + `Modifier.trackTextInputFocus()`), desenfoque automático al hacer clic fuera, cerrar búsqueda o pulsar `Escape`, y soporte de `Enter` en `CypherField`. Verificado con `.\gradlew.bat :desktop:test :shared:jvmTest --no-configuration-cache` (incluyendo `KeyboardShortcutsTest`).
- **Portadas de YouTube ausentes con placeholder de iniciales (`ArtworkStore.kt`, `Components.kt`):** Cuando una miniatura `i.ytimg.com/.../maxresdefault.jpg` o `googleusercontent.com/...=w1080...` devolvía 404, `ArtworkStore` dejaba la portada como `OFFLINE` y mostraba las 2 iniciales. Añadida cadena de fallback automática (`sddefault.jpg` → `hqdefault.jpg` → `mqdefault.jpg` → `default.jpg` para YouTube, y `=w544-h544-l90-rj` → URL base para Google/YTM) más fallback `hqdefault.jpg` en `viewOf` cuando `artworkUrl` está vacío. Verificado con `.\gradlew.bat :desktop:test :shared:jvmTest`.
- **Barra de búsqueda superior sin resultados de YouTube Music (`App.kt`, `AppState.kt`):** `SearchPanel` usaba `remember(query, data)` sin incluir `ui.onlineQuery`, `ui.onlineHits` ni `ui.onlineArtistHits` en las claves de recomposición, bloqueaba nuevas búsquedas con `!ui.onlineBusy` durante el *debounce* y limitaba los resultados online a 4. Corregido añadiendo las claves de estado online a `remember`, ampliando a 10 resultados de YouTube Music en la lista con scroll (`LazyColumn`), disparando la búsqueda al pulsar Enter (`onSearch`), mostrando un indicador de carga/detalle de estado real y cancelando búsquedas previas en `AppState.searchOnline()` con ejecución en `Dispatchers.IO`. Verificado con `.\gradlew.bat :desktop:test :shared:jvmTest`.
- **Pista siguiente pausada que reproduce la canción anterior al pulsar Play (`AudioPlayer.kt`, `AppState.kt`, `YouTubeMusic.kt`):** Al pasar a una pista remota (`preview`/`playNativeStream`), decodificada (`decodeJob`) o fallida (`stop`/`reportError`), el `MediaPlayer` saliente de JavaFX permanecía asignado en `player` mientras `PlaybackState.track` ya mostraba la nueva canción en pausa, provocando que `toggle()` reanudara el audio de la pista anterior y que `outgoingPlayer` siguiera disparando `currentTimeProperty` / `onCrossfadeTriggered`. Además, `playNativeStream()` invocaba `YouTubeMusic.cancelActive()` matando el `yt-dlp` lanzado por `preBufferNext()` para el mismo `videoId` (provocando colisiones de `.part` en Windows y paradas al iniciar), `preview()` no cancelaba `crossfadeJob`, `onCrossfadeTriggered` cortaba/duplicaba el final de cola sin `repeat`/`autoplay` y `smtc.onPlay`/`onPause` no contemplaban cargas remotas en curso. Corregido retirando el motor anterior, cancelando `crossfadeJob` en `preview()`, deduplicando descargas por `videoId` en `YouTubeMusic.cachedAudio` con `cancelActive(exceptVideoId)`, protegiendo `hasNextForAutoAdvance()` / `extendWithAutoplay()`, limpiando archivos corruptos de `stream-cache` en `onPlaybackError` y sincronizando `smtc.onPlay`/`onPause` con `remoteJob` y `!hasActiveEngine()`. Verificado con `.\gradlew.bat :desktop:test :shared:jvmTest`.

- **Surface blur oculto en menú contextual y paneles planos (`TrackContextMenu.kt`, `App.kt`, `ExpandedPlayer.kt`):** Eliminado el fondo opaco `CypherColors.Surface` en `TrackContextMenuContent` que tapaba `.cypherGlass(...)`, aplicado `.cypherGlass(...)` al panel derecho (`RightPanel` / cola `COLA`) y a los menús desplegables de perfil y temporizador, y sincronizado `slideOutVertically` de `ExpandedPlayer` con `fadeOut(tween(220ms))`.
- **Consumo de memoria UI/carátulas en segundo plano (`14a382d`):** Liberación de memoria de UI/artwork al ocultar en bandeja del sistema y caché de carátulas SMTC.
- **Pérdida de canciones en `.cypherpack` (`ce07447`):** Conservación íntegra de las canciones de cada playlist al exportar/importar paquetes portátiles.
- **Desalineación de importación de Spotify (`a18eb37`):** Algoritmo de búsqueda y puntuación en PC alineado con Android.
- **Arrastre de ventana y límites maximizados (`d8d6287`, `3d5dd27`, `6b1bbea`):** Corregidos `WM_NCHITTEST` sobre `SkiaLayer` y `WM_GETMINMAXINFO` en ventanas nativas DWM.

## Enlaces Relacionados

- [[Known Bugs]] · [[Release History]] · [[Technical Changelog]]
