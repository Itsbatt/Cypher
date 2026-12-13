# Cypher v1.7.1 — Estabilidad y reproducción

- **Reproducción más fiable:** Corregido el acceso entre hilos al recuperar cortes de YouTube, el salto al restaurar sesión y los errores de crossfade que dejaban la siguiente canción casi muda.
- **Playlists y favoritos protegidos:** El orden personalizado de las listas se conserva al recargar o exportar, y añadir canciones desde búsqueda ya no sobrescribe tus «Me gusta» ni descargas.
- **Sin borrados accidentales:** Eliminado el filtro amplio que podía borrar canciones reales de música clásica en cada arranque.
- **Mejor calidad y descargas seguras:** Selección del stream `audio/mp4` de mayor bitrate en InnerTube, soporte para playlists `FEmusic_` y protección frente a descargas duplicadas o truncadas.
- **Interfaz más fluida:** Importación de respaldos y generación de QR en segundo plano, cierre limpio del `WebView` de inicio de sesión y búsqueda por voz sin cierres accidentales.

## Notas

- Tu biblioteca, descargas y ajustes se conservan al actualizar.
