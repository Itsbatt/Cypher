# Cypher v1.7.3 — Desenfoque real en menús, transiciones fluidas y estabilidad

- **Desenfoque real (`RenderEffect`) en menús y hojas modales:** Añadido `BackdropBlurController` (`SheetBlurEffect.kt` + `MainScreen.kt`) para aplicar `Modifier.blur` acelerado por hardware en Android 12+ sobre el contenido subyacente al abrir menús contextuales (`CypherContextMenu`), cola (`CypherQueueSheet`), dispositivos (`CypherDeviceSheet`, `CypherRemoteSheet`) y menús desplegables, funcionando incluso en dispositivos/emuladores con `FLAG_BLUR_BEHIND` desactivado. Unificado el borde superior alrededor del `dragHandle`.
- **Cierre sincronizado del reproductor expandido:** Sincronizada la duración de `boundsTransform` (`tween(240ms)`) con `AnimatedVisibility` (`fadeOut(240ms)`), evitado el montaje simultáneo de `CypherMiniPlayer` durante el arrastre y corregido el rebote al soltar (`isDismissing`) eliminando la persistencia fantasma de la carátula.
- **Descargas offline y reproducción:** Corregidos timeouts de `yt-dlp`, respaldo Tier 4 en Kotlin (`StreamResolvers`), claves únicas en `DownloadsSectionView` para evitar cierres al abrir Descargas con errores, `configChanges` en `AndroidManifest.xml` para evitar pausas al rotar el dispositivo y modularización de `MusicPlayerManager.kt` (`CypherMediaLibraryCallback`, `PlaybackAudioEffectsController`, `PlaybackQueueController`).
- **Ajustes, perfil y recomendaciones:** Reorganización semántica de `SettingsScreen.kt`, recorte 1:1 de avatar (`AvatarCropDialog.kt` / `AvatarCropMath`) y diversificación de recomendaciones (`RecommendationDiversifier`).

## Notas

- Tu biblioteca, descargas y ajustes se conservan al actualizar.
