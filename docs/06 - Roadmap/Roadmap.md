---
type: roadmap
status: active
created: 2026-12-18
updated: 2026-12-18
---

# Roadmap

> Hoja de ruta técnica derivada de la auditoría del repositorio (sin inventar funcionalidades no planificadas).

---

## Corto Plazo (Estabilidad y Deuda Técnica)

- [ ] **Refactorización modular de `MusicPlayerManager.kt`:** Extraer controladores separados para IFrame, ExoPlayer, Cola y Audio Focus manteniendo intactos los tests de políticas.
- [ ] **Validación continua de tests:** Verificar `:app:testDebugUnitTest`, `:app:lintDebug`, `:desktop:test` y `:shared:jvmTest` en cada PR.
- [ ] **Higiene de configuración:** Limpiar referencias obsoletas a `experimental/supabase/` en `.gitignore` y revisar uso real de `navigation3` en `app/build.gradle.kts`.

## Mediano Plazo (Paridad Android ↔ PC)

- [ ] Mantener paridad entre `Android v1.7.2` y `PC v1.7.0` en resiliencia de streaming YouTube/IFrame y sincronización `.cypherpack` / Cypher Connect.
- [ ] Ampliar cobertura de tests de regresión en flujos de UI críticos.

## Enlaces Relacionados

- [[Backlog]] · [[Task Template]] · [[Known Bugs]]
