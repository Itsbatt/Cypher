---
type: architecture
scope: desktop
status: verified
created: 2026-12-18
updated: 2026-12-25
version: 1.7.0
---

# PC Architecture

> Arquitectura del módulo `:desktop` (**Cypher PC `v1.7.0`**) para **Windows 10 / 11 (64-bit)** sobre Compose Multiplatform `1.10.1`.

---

## 1. Estructura de Paquetes (`desktop/src/main/kotlin/com/cypher/desktop/`)

| Paquete / Archivo | Responsabilidad |
|---|---|
| `Main.kt` | Ventana principal, ciclo de vida, bandeja del sistema, Drag & Drop de archivos/carpetas/packs, bloqueo `SingleInstance` en `dataDir`, flags `--self-test`, `--screenshots`, `--cef-check`. |
| `app/AppState.kt` | Estado central reactivo (biblioteca, cola, reproducción, tema, vistas). |
| `core/Storage.kt` | Persistencia local en `%APPDATA%\Cypher Desktop\` (`library.json` con escritura atómica) o `data/` en modo portable. |
| `core/Scanner.kt` | Escaneo de carpetas locales y lectura de etiquetas con `jaudiotagger 3.0.1`. |
| `core/ArtworkStore.kt` | Caché de carátulas en disco (`artwork-cache/`) y memoria; libera memoria al ocultar en bandeja (commit `14a382d`). |
| `core/CypherPack.kt` / `BackupImport.kt` | Exportación e importación de `.cypherpack` / ZIP 100 % compatible con Android. |
| `core/SpotifyImport.kt` | Importación de Spotify alineada con el algoritmo de puntuación de Android (`a18eb37`). |
| `core/DesktopUpdater.kt` | Auto-actualización vía GitHub Releases para instalaciones MSI. |
| `connect/ConnectServer.kt` | Servidor HTTP/LAN de **Cypher Connect** para mando remoto, handoff y sincronización. |
| `importers/YouTubeMusicAccount.kt` / `YouTubeOAuth.kt` | Sincronización de cuenta de YouTube Music y OAuth loopback (`jdk.httpserver`). |
| `player/AudioPlayer.kt` | Orquestador híbrido: **JavaFX Media** + **`VlcEngine`** (`vlcj 4.8.2`) + **`YouTubeEmbed`** (`jcefmaven 122.1.10`). |
| `player/SmtcBridge.kt` | Controles multimedia nativos de Windows (*System Media Transport Controls*) vía `cypher-smtc.exe` con caché de carátulas. |
| `player/DiscordRpc.kt` | Discord Rich Presence mediante IPC nativo Win32. |
| `player/GlobalHotkeys.kt` | Atajos multimedia globales en Windows mediante `GetMessage` bloqueante (cero CPU en reposo). |
| `ui/` | Vistas Compose, `KeyboardShortcuts.kt` (atajos de ventana completa con detección de foco de texto y desenfoque al pulsar fuera), `WindowsChrome.kt` (DWM oscuro + Aero Snap), `LiquidBackground.kt` y `glass/GlassSurface.kt` (SkSL). |

---

## 2. Motor Híbrido de Audio en Escritorio

1. **JavaFX Media (`21.0.5:win`):** Reproducción local estándar (MP3, M4A, WAV).
2. **`VlcEngine` (`vlcj 4.8.2`):** Detecta VLC instalado en Windows para FLAC, OGG, Opus, WebM y ecualizador de 10 bandas. Si VLC no está instalado, no se activa.
3. **`YouTubeEmbed` (`jcefmaven 122.1.10` + `YouTubeWindow.kt`):** Chromium 122 pre-empaquetado en el MSI/Portable (`extractCef` en `desktop/build.gradle.kts`) para reproducir IFrame de YouTube sin descarga previa y offline-ready desde el primer arranque.
4. **`yt-dlp.exe` embebido:** Incluido en `desktop/src/main/resources/native/yt-dlp.exe` como respaldo automático (`onPlaybackError` -> `fallbackToYouTube`) cuando una pista local, remota o importada falla al reproducirse, además de streaming y descargas de YouTube Music.

---

## 3. Empaquetado y JVM

- **JVM Args en distribución:** `-Xmx768m`, `-XX:MaxMetaspaceSize=192m`, `-XX:+UseG1GC` (acotado para evitar crecimiento excesivo de heap al navegar carátulas).
- **Formatos:** `CypherMusic-1.7.0.msi` (instalación por usuario con `upgradeUuid` estable) y `CypherMusic-1.7.0-windows-portable.zip` (modo portable autónomo en `data/`).
- **Documentación detallada previa:** Ver `desktop/docs/ARQUITECTURA.md` e `INTEGRACION-WINDOWS.md`.
- **Optimización de arranque, RAM y carga (2026-12-25):**
  - `ArtworkStore.kt`: reescalado Skia a máx. 512 px al decodificar carátulas grandes, caché de memoria acotada a 48 MB y limpieza de `folderCache` al ocultar en bandeja.
  - `Models.kt` (`LibraryData`): índices `@Transient` `by lazy` en O(1) para pistas, playlists, favoritos, remotas, letras y memoización de `albums`/`artists`.
  - `Scanner.kt`: escaneo paralelo con `Semaphore` (2–4 hilos) y deduplicación de carátulas embebidas por hash SHA-1.
  - `AudioPlayer.kt` / `SmtcBridge.kt` / `DiscordRpc.kt`: reproducción directa vía `VlcEngine` cuando VLC está instalado (sin decodificar a WAV temporal), arranque diferido de `cypher-smtc.exe` hasta la primera pista y bucle de `DiscordRpc` activo solo mientras reproduce.
  - `GlassSurface.kt` / `LiquidBackground.kt`: pausa del reloj de cristal al minimizar, reutilización de `Paint` y cierre explícito de `Shader`/`Data` nativos de Skia.

---

## Enlaces Relacionados

- [[General Architecture]]
- [[Jetpack Compose]]
- [[Remote Control]]
- [[Dependencies]]
