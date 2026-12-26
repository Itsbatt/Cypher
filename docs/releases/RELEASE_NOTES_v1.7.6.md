# Cypher v1.7.6 (Android)

**Fecha:** 2026-12-26 · **versionCode:** 40

## Novedades principales

- **Android Auto reparado al completo:**
  - **Arranque en frío sin abrir la app en el móvil:** Al reproducir YouTube desde Android Auto sin `MainActivity`/WebView activo, Cypher cambia automáticamente a stream directo en `ExoPlayer` en lugar de quedarse en silencio, y el *watchdog* encadena correctamente reintento IFrame → respaldo `ExoPlayer`.
  - **Reproducción fiable desde todas las secciones:** Ahora funcionan correctamente las pistas de *Música en el Dispositivo* (`MediaStore`), *Escuchadas Recientemente* y *Playlists* (respetando el orden real de las canciones y eliminando la colisión de URI `cypher://`).
  - **Búsqueda y reanudación rápida:** Implementados `onSearch` / `onGetSearchResult` (búsqueda por voz y texto en el coche) y `onPlaybackResumption` (reanudación automática al subir al coche).
  - **Controles de transporte completos:** `CypherForwardingPlayer` ahora enruta `setPlayWhenReady` y `seekTo(index, pos)` en modo IFrame, y la paginación queda protegida frente a desbordamiento de enteros.
  - Verificado con 24 pruebas aisladas en `AndroidAutoIsolatedTest`.
- **Rendimiento y arranque más ligero:** Inicialización diferida de `yt-dlp`/`FFmpeg`, caché Coil optimizada (RGB_565 y pool HTTP compartido), caché de géneros locales y animación `LiquidGlass` sin recomposiciones innecesarias.
