---
type: ai-workflow
status: active
created: 2026-12-18
updated: 2026-12-18
---

# Development Workflow (Antigravity ↔ FreeBuf ↔ Humano)

> Flujo operativo compartido para mantener sincronizados el código y la bóveda `docs/`.

---

## 1. Descubrimiento Automático de la Bóveda

- **Antigravity / Codex / agentes compatibles con `AGENTS.md`:** Leen [`AGENTS.md`](../../AGENTS.md) en la raíz del repositorio, que redirige a [[Agent Instructions]].
- **FreeBuf / agentes sin lectura automática de bóveda:** Deben recibir o consultar `AGENTS.md` y `docs/07 - AI Agents/Agent Instructions.md` al inicio de la sesión como contexto inicial.
- **No duplicación:** `AGENTS.md` actúa únicamente como puntero; toda la documentación viva reside en `docs/`.

---

## 2. Ciclo de Trabajo Estándar (6 Pasos)

1. **Contexto:** Leer [[Agent Instructions]] → [[CYPHER Dashboard]] → nota de arquitectura/feature afectada → [[Known Bugs]].
2. **Planificación:** Definir alcance mínimo; si hay cambio arquitectónico, preparar borrador con [[Decision Template]].
3. **Implementación:** Editar código respetando `CONTRIBUTING.md` (Kotlin idiomático, KSP en Room, Compose inmutable).
4. **Verificación Real:**
   - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
   - Desktop / Shared: `.\gradlew.bat :desktop:test :shared:jvmTest`
5. **Mantenimiento Documental Selectivo:**
   - Usar la matriz de impacto en [[Documentation Rules]] para actualizar solo las notas afectadas.
6. **Entrega:** Reportar archivos tocados, comandos ejecutados con resultado real y notas actualizadas. **No hacer `commit` ni `push` sin autorización explícita del usuario.**

---

## 3. Auditorías Periódicas de Documentación

Se recomienda ejecutar una auditoría mensual o antes de cada release mayor usando [[Technical Audit Template]]:
1. Comparar `git log` desde la última fecha `updated:` de [[CYPHER Dashboard]].
2. Verificar versiones en `app/build.gradle.kts`, `desktop/build.gradle.kts` y `gradle/libs.versions.toml`.
3. Revisar si algún bug de [[Known Bugs]] ya fue resuelto o si hay nuevos `TODO`/riesgos.
4. Actualizar fechas `updated: YYYY-MM-DD` en los documentos revisados.
