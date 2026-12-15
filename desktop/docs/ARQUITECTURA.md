# Arquitectura de Cypher Desktop (`:desktop` v1.7.0)

## Tecnología y módulos

- **Lenguaje y UI:** Kotlin `2.3.20` + Compose Multiplatform `1.10.1` + Material 3 (`jvmToolchain(17)`).
- **Módulo compartido:** `:shared` (Kotlin Multiplatform) para lógica pura compartida con Android (`LrcParser`, `StatsSync`).
- **Motores de audio y vídeo:**
  - `JavaFX Media` (`21.0.5:win`) para reproducción local estándar.
  - `VlcEngine` (`vlcj 4.8.2`) para formatos adicionales (FLAC, OGG, Opus, WebM) y ecualizador de 10 bandas.
  - `YouTubeEmbed` (`jcefmaven 122.1.10`, Chromium 122 pre-empaquetado) para streaming de YouTube / YouTube Music sin descarga previa.
- **Metadatos y portadas:** `jaudiotagger 3.0.1` para etiquetas ID3/FLAC/M4A y `ArtworkStore` para caché en disco y memoria.
- **Integración nativa Windows:** `JNA 5.14.0` para barra de título DWM oscura (`WindowsChrome`), `SmtcBridge` (controles multimedia de Windows), `GlobalHotkeys`, `SystemTrayBridge` y `DiscordRpc` (Win32).

---

## Estructura de paquetes (`desktop/src/main/kotlin/com/cypher/desktop/`)

| Paquete / Archivo | Responsabilidad |
|---|---|
| `Main.kt` | Ventana principal, ciclo de vida, bandeja del sistema, `--self-test`, `--screenshots`, `--cef-check`. |
| `core/AppState.kt` | Estado central reactivo de la aplicación (biblioteca, cola, ajustes, tema). |
| `core/Storage.kt` | Persistencia local en `%APPDATA%\Cypher Desktop` o `data/` (modo portable) con escritura atómica. |
| `core/Scanner.kt` | Escaneo de carpetas de música locales y extracción de metadatos. |
| `core/ArtworkStore.kt` | Caché de carátulas en disco (`artwork-cache/`) y memoria, con limpieza al minimizar a bandeja. |
| `core/ConnectServer.kt` | Servidor HTTP/LAN de **Cypher Connect** (mando remoto, handoff y sync con Android). |
| `core/CypherPack.kt` / `BackupImport.kt` | Exportación e importación de paquetes `.cypherpack` y respaldos ZIP compatibles con Android. |
| `core/YouTubeMusicAccount.kt` / `YouTubeOAuth.kt` | Autenticación y sincronización de biblioteca y playlists de YouTube Music. |
| `core/SpotifyImport.kt` | Importación inteligente de playlists desde Spotify con puntuación compartida. |
| `core/Lyrics.kt` / `LyricsProvider.kt` | Obtención de letras en LRCLIB y parseo sincronizado vía `:shared`. |
| `core/WrappedStats.kt` | Cálculo local de estadísticas y Cypher Wrapped anual. |
| `core/DesktopUpdater.kt` | Comprobación y actualización automática vía GitHub Releases (instalaciones MSI). |
| `player/AudioPlayer.kt` | Orquestador de reproducción (JavaFX, `VlcEngine`, `YouTubeEmbed`, cola, crossfade, radio y sleep timer). |
| `player/SmtcBridge.kt` | Integración con *System Media Transport Controls* de Windows. |
| `player/DiscordRpc.kt` | Presencia enriquecida en Discord mediante IPC nativo Win32. |
| `player/GlobalHotkeys.kt` | Atajos multimedia globales en Windows. |
| `ui/` | Vistas Compose (`App.kt`, `HomeFeed.kt`, `LibraryViews.kt`, `ExpandedPlayer.kt`, `FullscreenKaraokeView.kt`, `WrappedView.kt`, `ThemeEditor.kt`, `LyricCardRenderer.kt`). |
| `ui/theme/GlassSurface.kt` | Shaders *SkSL* para efectos *Liquid Glass*. |
