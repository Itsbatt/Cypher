---
type: dashboard
status: active
created: 2026-12-18
updated: 2026-12-28
android_version: 1.7.7
pc_version: 1.7.3
---

# CYPHER Dashboard

> **CYPHER** (`com.cypher.music`) es un ecosistema musical **100 % local-first** de alta fidelidad para **Android (10+, API 29–36)** y **Windows (64-bit)** bajo licencia **GPL-3.0**. Combina reproducción local sin pérdidas, streaming híbrido desde YouTube Music, letras sincronizadas (LRCLIB), shaders *Liquid Glass* (AGSL/SkSL) y sincronización LAN sin servidores propios (**Cypher Connect**).

---

## Estado Actual del Proyecto

| Métrica | Valor Verificado | Fuente en Repositorio |
|---|---|---|
| **Última versión Android** | `v1.7.7` (`versionCode 41`) | `app/build.gradle.kts` |
| **Última versión PC** | `v1.7.3` (`:desktop` Compose Multiplatform — `CypherMusic-1.7.3.msi` / portable) | `desktop/build.gradle.kts` |
| **Rama principal** | `main` | `git branch` |
| **Stack Kotlin / Compose** | Kotlin `2.3.20` · Compose Multiplatform `1.10.1` · AGP `9.0.1` | `gradle/libs.versions.toml` |
| **Toolchain JVM** | Java `17` (`jvmToolchain(17)`) | `app/build.gradle.kts`, `desktop/build.gradle.kts`, `shared/build.gradle.kts` |
| **Base de datos Android** | Room `v9` (`cypher_room.db`) con KSP `2.3.5` | `CypherDatabase.kt` |
| **Motor Media3 Android** | AndroidX Media3 `1.11.1` + IFrame `13.1.0` | `gradle/libs.versions.toml` |

---

## Últimos Commits (verificados en `main`)

- `14a382d` *(2026-12-15)* — `perf(desktop): release UI/artwork memory on tray hide and cache SMTC covers`
- `54cde99` *(2026-12-15)* — `web: update Android fallback version to v1.7.2 and Open Graph metadata`
- `e5e2f82` *(2026-12-15)* — `docs: clean obsolete files and update docs to Android v1.7.2 / PC v1.7.0`
- `fd087a1` *(2026-12-14)* — `chore(android): release v1.7.2 (IFrame-first streaming y estabilidad)`
- `4fb8abc` *(2026-12-14)* — `docs: update to v1.7.1/v1.7.0 and publish official web`
- `34924c2` *(2026-12-13)* — `chore(android): release v1.7.1 (estabilidad)`
- `15cf860` *(2026-12-13)* — `Release v1.7.0: playback stability, YTM sync, playlist merge & UI polish`

---

## Funcionalidades Principales

- [[Music Playback]] — Motor híbrido IFrame-first + ExoPlayer/Media3 (Android) y JavaFX + libVLC + JCEF (PC).
- [[YouTube Integration]] — InnerTube, YouTube Music sync (`YouTubeMusicAccount`), perfiles de artista y fallbacks Piped/Invidious.
- [[Spotify Integration]] — Importación inteligente de playlists (CSV/JSON/ZIP/URL) con limpieza de títulos y puntuación compartida.
- [[Playlists]] & [[Queue System]] — Room `v9` con `PlaylistTrackCrossRef`, portadas personalizadas, fusión de listas y cola persistente.
- [[Cloud Sync]] — Modelo **local-first sin nube propietaria**: sincronización vía **Cypher Connect (LAN)**, YTM y paquetes `.cypherpack` / ZIP.
- [[Remote Control]] — Control remoto bidireccional PC ↔ Android, *handoff* de reproducción y controles en notificación/SMTC.
- [[Wrapped]] — Resumen anual estilo historias (`WrappedScreen` / `WrappedView`) con exportación de tarjetas a 1080 px.

---

## Bugs Abiertos y Deuda Técnica Prioritaria

> Detalle completo en [[Known Bugs]] y [[Resolved Bugs]].

1. **Deuda técnica — `MusicPlayerManager.kt` parcialmente modularizado (1.561 líneas, antes 2.559):** Se extrajeron `CypherMediaLibraryCallback`, `PlaybackAudioEffectsController` y `PlaybackQueueController`; aún concentra IFrame, ExoPlayer, audio focus y telemetría.
2. **Riesgo de regresión — Bloqueos `403` / `PO-token` en YouTube:** Mitigado con arquitectura *IFrame-first* en `v1.7.2`, pero dependiente de cambios externos de YouTube.
3. **Dependencia opcional de VLC en Windows:** Formatos FLAC/OGG/Opus/WebM en PC requieren VLC instalado en el sistema (`VlcEngine`); sin VLC, JavaFX Media tiene soporte de códecs limitado.
4. **Rutas obsoletas en `.gitignore`:** Referencias heredadas a `experimental/supabase/` aunque el directorio `experimental/` ya no existe en el repositorio.

---

## Tareas Pendientes y Próximas Mejoras

> Ver [[Roadmap]] y [[Backlog]].

- [x] Modularizar parcialmente `MusicPlayerManager.kt` (extraídos `CypherMediaLibraryCallback`, `PlaybackAudioEffectsController` y `PlaybackQueueController`).
- [x] Ejecutar y verificar suite completa de tests JVM (`:app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleDebug`, `:desktop:test`, `:shared:jvmTest`).
- [x] Retirar dependencias sin uso de `navigation3` en `libs.versions.toml` / `app/build.gradle.kts` (`TD-03`) y reglas obsoletas en `.gitignore` (`TD-02`).
- [ ] Mantener paridad funcional entre Android (`v1.7.2`) y PC (`v1.7.0`) en estabilidad IFrame/JCEF.

---

## Accesos Directos a la Documentación

### Arquitectura
- [[General Architecture]] · [[Android Architecture]] · [[PC Architecture]]
- [[Jetpack Compose]] · [[Media3 and ExoPlayer]] · [[Dependencies]]

### Calidad, Releases y Decisiones
- [[Known Bugs]] · [[Resolved Bugs]] · [[Regression Testing]] · [[QA Strategy]]
- [[Release History]] · [[Architecture Decisions]] · [[Technical Changelog]]

### Planificación y Agentes IA
- [[Roadmap]] · [[Backlog]]
- [[Agent Instructions]] · [[Development Workflow]] · [[Documentation Rules]]
