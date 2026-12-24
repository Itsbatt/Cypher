# Cypher v1.7.5 (Android)

**Fecha:** 2026-12-24 · **versionCode:** 39

## Novedades principales

- **Modo sin conexión automático:** Detección reactiva de conectividad (`NetworkConnectivityMonitor`) que cambia automáticamente la interfaz a la vista de descargas cuando no hay internet y restaura toda la navegación al reconectar.
- **Descargas fiables en segundo plano:** Nuevo `DownloadForegroundService` (`dataSync`) para mantener las descargas activas sin interrupciones del sistema.
- **Editor de metadatos y letra:** Nuevo diálogo (`TrackMetadataEditorDialog`) accesible desde el menú contextual de cada canción.
- **Volumen remoto con botones físicos:** Al controlar el PC mediante Cypher Connect, las teclas de volumen del teléfono ajustan el volumen remoto directamente.
- **Modularización y estabilidad de reproducción:** Extracción de `IFramePlaybackController` y `CypherForwardingPlayer` desde `MusicPlayerManager`, mejoras en `PlaybackService`, resolución Tier 3 de `YouTubeStreamResolver`, tema compartido (`ThemePaletteMath`) y diversidad mejorada de recomendaciones (`RecommendationDiversifier`).
