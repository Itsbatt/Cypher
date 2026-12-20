---
type: decision-log
status: active
created: 2026-12-18
updated: 2026-12-18
---

# Architecture Decisions (ADR)

> Registro de decisiones arquitectónicas verificadas en el código y la documentación de CYPHER.

---

## ADR-001: Modelo 100 % Local-First sin Servidor Propio
- **Estado:** Aceptada
- **Contexto:** Evitar dependencia de cuentas obligatorias, costes de backend o exposición de datos personales.
- **Decisión:** Toda persistencia es local (`Room v9` en Android, `library.json` atómico en PC). La sincronización usa **Cypher Connect (LAN)**, paquetes `.cypherpack` / ZIP y la cuenta YouTube Music del usuario.

## ADR-002: Monorepo Gradle con Módulo `:shared` (KMP) y `jvmToolchain(17)`
- **Estado:** Aceptada
- **Contexto:** Android y Desktop necesitan compartir lógica pura (`LrcParser`, `StatsSync`) y versiones idénticas de Kotlin/Compose.
- **Decisión:** `settings.gradle.kts` incluye `:app`, `:desktop` y `:shared` con `jvmToolchain(17)` unificado para evitar `UnsupportedClassVersionError` en PC.

## ADR-003: Room en Kotlin Puro con KSP (`v9`)
- **Estado:** Aceptada
- **Contexto:** Compatibilidad con AGP 9 y eliminación de procesamiento de anotaciones `javac`.
- **Decisión:** Todas las entidades, DAOs y converters están en Kotlin con KSP (`2.3.5`). Los esquemas en `app/schemas/` nunca se editan manualmente.

## ADR-004: Estrategia *IFrame-first* en Android (`v1.7.2`) y JCEF Pre-empaquetado en PC
- **Estado:** Aceptada
- **Contexto:** Los endpoints directos de YouTube sufren bloqueos `403` / `PO-token`, y `JavaFX Media` carece de MSE/mp4-audio.
- **Decisión:** Usar IFrame oficial como motor principal de YouTube en Android (`android-youtube-player`) con fallback automático a `ExoPlayer`, y `JCEF 122` pre-empaquetado en Windows (`extractCef` en `desktop/build.gradle.kts`).

## ADR-005: Almacenamiento Descargado Aislado con `.nomedia`
- **Estado:** Aceptada
- **Contexto:** Evitar que reproductores del sistema o galería indexen descargas internas de Cypher.
- **Decisión:** `MediaCacheManager` usa `getExternalFilesDirs` (priorizando MicroSD) y garantiza `.nomedia`.

---

## Plantilla

- [[Decision Template]]
