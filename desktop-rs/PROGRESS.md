# Cypher Music Desktop (Rust) — Progreso

## Fase 1 — `cypher-core` (Datos, `:shared`, Storage, Pack, Lyrics, Wrapped, Updater) — COMPLETADA

- **Módulos implementados:**
  - `models`: `Track`, `Playlist`, `RemoteTrack`, `LyricDoc`, `DailyStat`, `Profile`, `ThemeColors`, `Preferences`, `RecentSearch`, `HomeSectionPref`, `LibraryData`, `LibraryIndex` (camelCase exacto).
  - `shared`: `ThemePaletteMath`, `LrcParser`, `RecommendationDiversifier`, `StatsSync`, `AvatarCropMath`.
  - `storage`: `Storage` (escritura atómica `sync_all` + `rename`, modo portable `.portable` / `portable.lock` / `CYPHER_PORTABLE` / `CYPHER_DATA_DIR`, migración v2→v3 con backup automático, backup en corrupción), `PlaybackSessionStore`, `ArtworkStore` (caché disco + LRU 48 MB + reescalado 512 px + `clear_memory`).
  - `scanner`: escaneo paralelo (`rayon` + `walkdir`), metadatos (`lofty`) y deduplicación de carátulas SHA-1.
  - `pack`: `CypherPack` (`.cypherpack` bidireccional Android↔PC con protección Zip Slip), `BackupImport`, `ShareCode`, `QrService`.
  - `lyrics`: `Lyrics` (sidecar `.lrc`) y `LyricsProvider` (LRCLIB + fallback `lyrics.ovh` + caché atómica).
  - `wrapped`: `WrappedBuilder` y `WrappedAvailability`.
  - `updater`: `DesktopUpdater` (GitHub Releases `pc-v*`, verificación SHA-256, detección MSI per-user).
- **Resultados Gate 1:**
  - `cargo test -p cypher-core`: **21 passed, 0 failed** (`core_tests`: 8, `pack_tests`: 4, `shared_wrapped_tests`: 6, `storage_migration_tests`: 3).
  - `cargo clippy -p cypher-core --all-targets -- -D warnings`: **0 warnings**.

## Fase 2 — Motor de Audio Nativo + Integración Win32/WinRT — COMPLETADA

- **Módulos implementados en `cypher-desktop`:**
  - `audio`: decodificador nativo `symphonia` (MP3, FLAC, OGG, Opus, AAC/M4A, WAV, PCM), salida `cpal`/WASAPI con ring buffer lock-free (`ringbuf`), ecualizador gráfico de 10 bandas biquad en tiempo real + bass boost + presets (`FLAT`, `ROCK`, `POP`, `BASS_BOOST`, `VOCAL`, `ELECTRONIC`, `CUSTOM`), rampa de volumen suave, `QueueManager` (shuffle/repeat), fallback headless para entornos sin dispositivo de audio.
  - `win32`: SMTC WinRT (`SystemMediaTransportControls`), Discord Rich Presence por Named Pipes (`\\.\pipe\discord-ipc-0..9`, activo solo durante reproducción), `GlobalHotkeys` (`RegisterHotKey` + `GetMessageW` bloqueante), `WindowsChrome` (DWM oscuro), `SystemTrayBridge` (`tray-icon`), `SingleInstance` (`LockFileEx` + loopback TCP), `FilePicker` (`rfd`), `classify_dropped_paths` (Drag & Drop).
- **Resultados Gate 2:**
  - `cargo test --workspace`: **28 passed, 0 failed** (`cypher-core`: 21, `cypher-desktop/playback_dsp_tests`: 7).
  - `cargo clippy --workspace --all-targets -- -D warnings`: **0 warnings**.

## Fase 3 — Cypher Connect + Importadores + YouTube/WebView2 — COMPLETADA

- **Módulos implementados:**
  - `cypher-core::connect`: `ConnectServer` (`axum`) con todos los endpoints exactos (`/`, `/api/status`, `/api/action`, `/api/stats`, `/api/playlists`, `/api/phone/status`, `/api/phone/commands` con long-poll `after=`), autenticación por token (`X-Cypher-Token` / `?token=`), detección IP LAN filtrando loopback y VirtualBox `192.168.56.*`, `ConnectPhonePayloadBuilder`.
  - `cypher-core::importers`: `SpotifyCsv`, `SpotifyZip` (protección Zip Slip y límites de tamaño), `SpotifyMatcher` (normalización NFD, `variant_mismatch`, puntuación exacta, `sp_<hash>`, `SpotifyImportApply`), `YouTubeMusic` (`yt-dlp.exe`, búsqueda, radio, playlist, caché de audio y descargas), `YouTubeArtistClient` (InnerTube `WEB_REMIX`), `YouTubeOAuth` (PKCE S256 + loopback `127.0.0.1` + `YouTubeDataClient`).
  - `cypher-desktop::youtube_wv`: `YouTubeWebViewHost` (ventana auxiliar Win32/WebView2 con `tao` + `wry` bajo demanda, IPC/JS bidireccional, sin incrustar en `iced`) y `DownloadManager`.
- **Resultados Gate 3:**
  - `cargo test --workspace`: **32 passed, 0 failed** (`cypher-core`: 25, `cypher-desktop`: 7).
  - `cargo clippy --workspace --all-targets -- -D warnings`: **0 warnings**.

## Fase 4 — Interfaz Completa (`iced 0.13` + `wgpu`), CLI, Empaquetado y Gate Final — COMPLETADA

- **Módulos implementados en `cypher-desktop`:**
  - `state`: `AppState` reactivo con persistencia debounced, historial/estadísticas diarias, edición de etiquetas locales con `lofty`, fallback automático a YouTube y backend completo de `ConnectBackend`.
  - `ui`:
    - `theme.rs`: `CypherPalette`, `CoverPalette` (extracción de acento desde carátula) y `GlassSurface` (estética glass limpia sin hackear el pipeline interno de `iced`).
    - `liquid_bg.rs`: `LiquidBackground` con shader **WGSL** nativo en `wgpu` (`iced::widget::shader`), pausando ticks al minimizar o con `reduceMotion == true`.
    - `lucide.rs`: iconos Lucide embebidos como SVG.
    - `player_ui.rs`: `PlayerDock`, `ExpandedPlayer`, `LyricsStage` (letras sincronizadas clicables + LRCLIB + tarjeta PNG) y `FullscreenKaraokeView`.
    - `views.rs`: `HomeFeed`, `LibraryViews` (Canciones, Álbumes, Artistas, Playlists, Favoritas), `YouTubeView`, `DownloadsView`, `ImportView`, `WrappedView`, `SettingsAccount` (EQ 10 bandas, Bass Boost, OAuth, actualizaciones).
    - `dialogs.rs`: `ProfileSetup`, `AvatarCropDialog`, `ThemeEditor`, `TrackMetadataEditor`, `ConnectServerDialog` (con QR canvas), `LyricCardDialog`, `CreatePlaylist`.
    - `renderers.rs`: `LyricCardRenderer` (PNG `1080x1080`) y `WrappedCardRenderer` (PNG `1080x1920`) con `tiny-skia`.
    - `shortcuts.rs`: atajos de teclado respetando foco en campos de texto.
    - `app.rs`: aplicación principal `CypherApp` conectando SMTC, Discord RPC, GlobalHotkeys, SystemTray, SingleInstance, Drag & Drop y WebView2.
  - `cli`: `--self-test` integral (8 bloques verificados) y `--screenshots`.
  - `packaging`: `build.rs` (incrusta `desktop/packaging/cypher.ico`), `build-portable.ps1` (genera Portable ZIP), `cypher-desktop.wxs` (MSI per-user con `UpgradeCode="7c1f9a52-6f1b-4c59-9b0e-2f5f2f7b6a10"`) y `build-msi.ps1` (con fallback limpio al faltar WiX Toolset).

- **Resultados Gate Final:**
  - `cargo test --workspace`: **36 passed, 0 failed** (`cypher-core`: 25, `cypher-desktop`: 11).
  - `cargo clippy --workspace --all-targets -- -D warnings`: **0 warnings**.
  - `cargo build --release`: **OK** (`desktop-rs/target/release/cypher-desktop.exe`, 27.08 MB).
  - `CYPHER_DATA_DIR=<temp> cypher-desktop.exe --self-test`: **EXIT 0 (8/8 checks passed, 0 errors)**.
  - Portable ZIP generado: `desktop-rs/dist/CypherMusic-1.7.3-windows-portable.zip` (33.80 MB, con `.portable`, `data/`, `cypher.ico` y `yt-dlp.exe`).
  - WiX fallback aplicado: `cypher-desktop.wxs` + `build-msi.ps1` listos para compilar MSI cuando se instale WiX Toolset v4 (`dotnet tool install --global wix`).
  - Auditoría de placeholders: `0` ocurrencias de `todo!()` / `unimplemented!()`.

---

## Checklist de Verificación Manual (para probar en persona)

- [ ] **Audio local:** Abrir `cypher-desktop.exe`, escanear una carpeta con MP3/FLAC/OGG/Opus/M4A/WAV, reproducir, pausar, hacer seek, probar shuffle/repeat y comprobar que la RAM en reposo/local se mantiene baja (~30–70 MB).
- [ ] **Ecualizador 10 bandas & Bass Boost:** Activar el EQ en *Ajustes*, cambiar entre presets (`ROCK`, `BASS_BOOST`, `VOCAL`, `CUSTOM`) y mover sliders en vivo comprobando que no hay pops ni distorsión.
- [ ] **YouTube & WebView2:** Buscar una canción en *YouTube Music*, pulsar *Reproducir* (verificar que la ventana auxiliar WebView2 reproduce el audio y se cierra al volver a una canción local) y probar el botón *Ventana YT* (modo flotante bajo demanda).
- [ ] **YouTube OAuth:** En *Ajustes*, pulsar *Conectar Google* y verificar el flujo loopback en `127.0.0.1` en el navegador (pegar Client Secret si Google lo requiere).
- [ ] **SMTC y Atajos Globales:** Comprobar la tarjeta multimedia de Windows (volumen/pantalla de bloqueo) con título, artista y botones Play/Pause/Next/Prev, así como `Ctrl+Alt+Space/Flechas` con la app en segundo plano.
- [ ] **Cypher Connect (LAN):** Abrir *Cypher Connect*, escanear el QR desde Cypher Android en la misma Wi-Fi y probar Play/Pause/Next/Volumen y handoff.
- [ ] **Modo Portable:** Descomprimir `desktop-rs/dist/CypherMusic-1.7.3-windows-portable.zip` en una carpeta temporal y comprobar que guarda `library.json` dentro de `data/` sin tocar `%APPDATA%\Cypher Desktop\`.
