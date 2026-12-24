---
type: qa
status: open
created: 2026-12-18
updated: 2026-12-18
---

# Known Bugs & Technical Debt

> Problemas abiertos, limitaciones técnicas y deuda arquitectónica verificados en el estado actual (`Android v1.7.2` / `PC v1.7.0`).

---

## 1. Deuda Técnica y Riesgos Activos

| ID | Área | Descripción | Estado | Evidencia |
|---|---|---|---|---|
| `TD-01` | Android Playback | `MusicPlayerManager.kt` modularizado progresivamente tras extraer `CypherMediaLibraryCallback`, `PlaybackAudioEffectsController`, `PlaybackQueueController`, `IFramePlaybackController` y `CypherForwardingPlayer`. Aún concentra ExoPlayer, audio focus y telemetría. | partial | `app/.../playback/MusicPlayerManager.kt` |
| `RISK-01` | YouTube Streaming | Posibles bloqueos `403` / `PO-token` por cambios de YouTube si el fallback a `ExoPlayer` directo se activa cuando el IFrame está bloqueado para embebido (`VIDEO_NOT_PLAYABLE_IN_EMBEDDED_PLAYER`). | mitigated | `RELEASE_NOTES_v1.7.2.md` |
| `LIM-01` | Desktop Codecs | Formatos locales FLAC, OGG, Opus y WebM en PC dependen de que **VLC** esté instalado en el sistema (`VlcEngine`); sin VLC, `JavaFX Media` no los reproduce. | known-limitation | `desktop/build.gradle.kts`, `desktop/README.md` |
| `TD-02` | Configuración Git | Limpiadas las reglas heredadas de `experimental/supabase/` en `.gitignore`. | resolved | `.gitignore` |
| `TD-03` | Android Navigation | Retiradas las dependencias sin uso de `navigation3` en `libs.versions.toml` y `app/build.gradle.kts`. | resolved | `libs.versions.toml`, `app/build.gradle.kts` |

---

## 2. Verificación Ejecutada (2026-12-18)

- `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :desktop:test :shared:jvmTest` — **BUILD SUCCESSFUL** (1m 40s, 0 errores) tras corregir `MediaCacheManager.kt` y `DownloadsSectionView.kt`.

## Enlaces Relacionados

- [[Resolved Bugs]] · [[Regression Testing]] · [[QA Strategy]] · [[Backlog]]
