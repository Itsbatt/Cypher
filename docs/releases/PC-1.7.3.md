# Cypher PC 1.7.3 (Windows)

**Fecha:** 2026-12-24

## Novedades principales

- **FLAC integrado sin VLC:** Nuevo `EmbeddedAudioDecoder` basado en `jflac-codec` para reproducir archivos FLAC de forma nativa incluso sin VLC instalado.
- **Persistencia de sesión de reproducción:** Nuevo `PlaybackSessionStore` para guardar y restaurar la cola y posición de reproducción entre sesiones.
- **Estabilidad de audio, cola y SMTC:** Retirada limpia del motor saliente en `preview`, `stop` y `reportError` para evitar que suene la pista previa al reanudar; deduplicación de descargas `yt-dlp` por `videoId`, protección de fin de cola y eliminación de estados `Paused` transitorios en Windows SMTC.
- **Portadas y búsqueda YouTube Music:** Cadena automática de fallback para miniaturas de YouTube/YTM (`ArtworkStore`) y corrección del panel de búsqueda superior con hasta 10 resultados online.
- **Editor de metadatos y mejoras de escritorio:** Nuevo `TrackMetadataEditor` en el menú contextual, extracción de `PlayerDock`, Drag & Drop de archivos/carpetas/packs y bloqueo `SingleInstance` en `Main.kt`, `GlobalHotkeys` con `GetMessage` bloqueante (cero CPU en reposo) y paleta de tema unificada con `:shared` (`ThemePaletteMath`).
