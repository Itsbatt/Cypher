# Cypher 1.5.2 — Soporte HLS/DASH, Radio Infinita, Arranque Ultrarrápido, .cypherpack Nativo y Cypher Connect Handoff

`versionName` **1.5.2** · `versionCode` **23** · `applicationId` sin cambios (`com.cypher.music`).

## Novedades y Correcciones Principales

### 1. Soporte Nativo HLS / DASH y Blindaje R8 (`HlsMediaSource$Factory`)
- Incorporación de `media3-exoplayer-hls` y `media3-exoplayer-dash` junto con reglas explícitas de preservación en R8 *full mode*, eliminando de raíz el cierre inesperado (`ClassNotFoundException: HlsMediaSource$Factory`) al reproducir flujos `.m3u8` devueltos por clientes iOS, directos o instancias Piped.

### 2. Blindaje de Segundo Plano (`PlaybackService`) en Android 14 / 15 / 16
- Protección integral del ciclo de vida del servicio multimedia contra `ForegroundServiceStartNotAllowedException` en capas agresivas (ColorOS, HyperOS y One UI) cuando el sistema reclama la aplicación en reposo.

### 3. Resolución Instantánea de Streams (~200 ms) y Pre-buffering Real en Caché
- Nuevo nivel rápido de resolución directa vía InnerTube verificado antes de invocar subprocesos de `yt-dlp`, reduciendo el arranque de canciones de ~3,5 s a fracciones de segundo.
- Pre-carga anticipada de los primeros **512 KB** de audio de la siguiente canción en `SimpleCache` para transiciones *gapless* inmediatas.

### 4. Radio Dinámica por Canción y Autoplay Infinito
- Nueva acción **«Iniciar radio de esta canción»** en el menú contextual de cualquier pista (online o local), generando al vuelo una cola dinámica de temas relacionados (`RDAMVM`).
- **Autoplay Infinito** configurable en **Ajustes › Audio y Reproducción**: al terminar una cola o canción suelta, Cypher continúa automáticamente con canciones similares sin detener la música.

### 5. Apertura Directa de Archivos `.cypherpack` e Interoperabilidad Total con PC
- Asociación nativa de archivos `.cypherpack` en Android: toca cualquier respaldo recibido por WhatsApp, Telegram, Quick Share o el gestor de archivos para importarlo directamente en Cypher.
- Compatibilidad completa bidireccional con paquetes `.cypherpack` creados en **Cypher PC** (catálogo de pistas remotas, listas por referencia `trackIds`, favoritos y letras sincronizadas `.lrc`).

### 6. Cypher Connect 2.0: Handoff Móvil ↔ PC y Descubrimiento Multi-subred
- Nuevas acciones **«Enviar actual al PC»** y **«Traer del PC aquí»** en el selector de dispositivos Cypher Connect para transferir la canción en curso entre el teléfono y el ordenador sin interrupciones.
- Nuevo motor de descubrimiento LAN basado en `ConnectivityManager` y `NetworkInterface` compatible con cualquier rango de red local (`192.168.0.*`, `192.168.1.*`, `10.*`, `172.16-31.*`) en Android 13–16 sin requerir permisos de ubicación.

### 7. Buscador Instantáneo en «Añadir a Playlist» y Mejoras en Login de YouTube Music
- Campo **«Busca una lista...»** con filtrado en tiempo real e indicador visual `✓ • Incluida` en la hoja de añadir a playlist.
- Corrección de cierre prematuro en el inicio de sesión de YouTube Music ante pantallas intermedias de Google (`accounts.google.com` / `gds.google.com`), rebote automático desde `myaccount.google.com` y soporte de canales secundarios (`X-Goog-PageId`).

## Instalación y Requisitos

- Android 10 o superior (API 29+), arquitecturas `arm64-v8a`, `armeabi-v7a` y Universal. Compatible hasta Android 16 (API 36).
- Actualización limpia sobre cualquier versión anterior conservando biblioteca, playlists, favoritos, descargas y ajustes.
