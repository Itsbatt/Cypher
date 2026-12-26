---
type: release-index
status: active
created: 2026-12-18
updated: 2026-12-26
---

# Release History

> Registro de lanzamientos verificados por tags de Git y notas en `docs/releases/`.

---

## Android (`:app`) — Última versión: `v1.7.6` (`versionCode 40`)

| Versión | Tag | Fecha aprox. | Hitos principales | Nota detallada |
|---|---|---|---|---|
| **1.7.6** | `v1.7.6` | 2026-12-26 | Reparación completa de Android Auto (arranque en frío sin WebView, búsqueda `onSearch`/`onGetSearchResult`, reanudación `onPlaybackResumption`, reproducción de pistas locales/recientes, orden de playlists, controles `CypherForwardingPlayer`), optimizaciones de arranque/memoria y 24 pruebas aisladas | [RELEASE_NOTES_v1.7.6.md](../releases/RELEASE_NOTES_v1.7.6.md) |
| **1.7.5** | `v1.7.5` | 2026-12-24 | Modo sin conexión automático, `DownloadForegroundService`, editor de metadatos/letras, volumen remoto con botones físicos, `ThemePaletteMath` compartido y extracción `IFramePlaybackController` / `CypherForwardingPlayer` | [RELEASE_NOTES_v1.7.5.md](../releases/RELEASE_NOTES_v1.7.5.md) |
| **1.7.4** | `v1.7.4` | 2026-12-21 | Cypher Connect bidireccional (PC ↔ móvil), tema adaptativo WCAG con botón custom, fix FGS Android 15/16, Ajustes por categorías | [RELEASE_NOTES_v1.7.4.md](../releases/RELEASE_NOTES_v1.7.4.md) |
| **1.7.3** | `v1.7.3` | 2026-12-20 | Desenfoque `RenderEffect` real en menús, cierre sincronizado de portada, descargas estables, ajustes y `AvatarCrop` | [RELEASE_NOTES_v1.7.3.md](../releases/RELEASE_NOTES_v1.7.3.md) |
| **1.7.2** | `v1.7.2` | 2026-12-14 | Reproducción *IFrame-first*, respaldo automático `ExoPlayer`, fix pausas iniciales en playlists | [RELEASE_NOTES_v1.7.2.md](../releases/RELEASE_NOTES_v1.7.2.md) |
| **1.7.1** | `v1.7.1` | 2026-12-13 | Estabilidad multi-hilo, crossfade fiable, `audio/mp4` mayor bitrate, protección de orden/descargas | [RELEASE_NOTES_v1.7.1.md](../releases/RELEASE_NOTES_v1.7.1.md) |
| **1.7.0** | `v1.7.0` | 2026-12-13 | Estabilidad reproducción, YTM sync, fusión de playlists y pulido UI | [RELEASE_NOTES_v1.7.0.md](../releases/RELEASE_NOTES_v1.7.0.md) |
| **1.6.9** | — | 2026-12-12 | Importación inteligente Spotify, congelado shaders en pausa/segundo plano | [RELEASE_NOTES_v1.6.9.md](../releases/RELEASE_NOTES_v1.6.9.md) |
| **1.6.8** | `v1.6.8` | 2026-12-12 | Sin ANR al resolver audio, volumen Bluetooth sin spam | [RELEASE_NOTES_v1.6.8.md](../releases/RELEASE_NOTES_v1.6.8.md) |
| **1.6.7** | `v1.6.7` | — | Mando remoto completo de PC y totales unificados | [RELEASE_NOTES_v1.6.7.md](../releases/RELEASE_NOTES_v1.6.7.md) |
| **1.6.0** | `v1.6.0` | — | Perfiles de artista, discografía, guardar álbumes, artistas relacionados | [RELEASE_NOTES_v1.6.0.md](../releases/RELEASE_NOTES_v1.6.0.md) |
| **1.0.0 – 1.5.2** | `v1.0.0`..`v1.5.2` | — | Base Room v9 + KSP, Liquid Glass AGSL, DSP -14 LUFS, Wrapped, Proxies | Carpeta `docs/releases/` |

---

## Windows PC (`:desktop` / `desktop-rs`) — Última versión: `v1.7.4` (Rust nativo)

| Versión | Tag | Hitos principales | Nota detallada |
|---|---|---|---|
| **1.7.4** | `pc-v1.7.4` | 2026-12-26 | Nueva app de PC reescrita en Rust nativo (`desktop-rs`: `iced 0.13` + `wgpu` WGSL, `symphonia` + `cpal`/WASAPI, EQ 10 bandas, WebView2 bajo demanda, SMTC, Discord RPC, Cypher Connect, `.cypherpack`, Wrapped y modo portable de ~34 MB) + atajos de teclado mejorados en `:desktop` | [PC-1.7.4.md](../releases/PC-1.7.4.md) |
| **1.7.3** | `pc-v1.7.3` | 2026-12-24 | Decodificador FLAC integrado (`jflac`), persistencia de sesión (`PlaybackSessionStore`), editor de metadatos/letras, fallback de portadas y búsqueda YTM, estabilidad de cola/SMTC y `GetMessage` en hotkeys | [PC-1.7.3.md](../releases/PC-1.7.3.md) |
| **1.7.2** | `pc-v1.7.2` | Control remoto PC → móvil (selector de dispositivos Cypher Connect), color Connect adaptativo y nuevos Ajustes por categorías | [PC-1.7.2.md](../releases/PC-1.7.2.md) |
| **1.7.1** | `pc-v1.7.1` | Surface blur `cypherGlass` en menús/cola, liberación de memoria en bandeja, `DesktopAvatarCropDialog` y recomendaciones | [PC-1.7.1.md](../releases/PC-1.7.1.md) |
| **1.7.0** | `pc-v1.7.0` | Cliente `YouTubeMusicAccount`, `.cypherpack` íntegro, Spotify alineado con Android, ConnectServer/RPC | [PC-1.7.0.md](../releases/PC-1.7.0.md) |
| **1.6.0** | `pc-v1.6.0` | Sync YouTube Music e importación Spotify | [PC-1.6.0.md](../releases/PC-1.6.0.md) |
| **1.5.5** | `pc-v1.5.5` | Mando remoto completo y estadísticas unificadas con Android | [PC-1.5.5.md](../releases/PC-1.5.5.md) |
| **1.4.0** | `pc-v1.4.0` | Perfiles de artista, discografía y relacionados | [PC-1.4.0.md](../releases/PC-1.4.0.md) |
| **1.0.0 – 1.3.3** | `pc-v1.0.0`..`v1.3.3` | Compose Desktop + SkSL, JCEF offline, MSI auto-updater, modo portable, DWM Chrome | Carpeta `docs/releases/` |

---

## Plantilla

- [[Release Template]]
