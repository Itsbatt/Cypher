---
type: ai-rules
status: active
created: 2026-12-18
updated: 2026-12-18
---

# Agent Instructions (Antigravity, FreeBuf & Colaboradores IA)

> **Obligatorio:** Todo agente de IA que trabaje en **CYPHER** debe leer este documento antes de modificar código, tests o documentación. La bóveda `docs/` es la fuente de verdad compartida del proyecto.

---

## 1. Reglas Previas a Cualquier Tarea

1. **Leer estas instrucciones primero** y revisar [[CYPHER Dashboard]] para conocer el estado actual del proyecto.
2. **Consultar la arquitectura** antes de tocar código:
   - Cambios en Android (`:app`): leer [[Android Architecture]], [[Media3 and ExoPlayer]], [[Jetpack Compose]].
   - Cambios en PC (`:desktop`): leer [[PC Architecture]].
   - Cambios en `:shared`: leer [[General Architecture]] y [[Dependencies]].
3. **Revisar la funcionalidad afectada** en `02 - Features/` antes de diseñar cambios.
4. **Comprobar bugs conocidos e históricos** en [[Known Bugs]], [[Resolved Bugs]] y [[Regression Testing]].
5. **Respetar las decisiones arquitectónicas** en [[Architecture Decisions]] (ej. modelo 100 % *local-first*, Room `v9` + KSP sin edición manual de `app/schemas/`, *IFrame-first* en Android, `jvmToolchain(17)`). No contradigas una ADR sin justificarlo y registrarlo.

---

## 2. Reglas Durante la Implementación

- **No introducir cambios innecesarios** fuera del alcance de la tarea.
- **No inventar resultados** de compilaciones, tests o comportamientos no verificados en archivos o salida de comandos.
- **No marcar funcionalidades como completadas** sin haberlas verificado realmente.
- **Seguridad y secretos:** Nunca incluyas tokens, credenciales, `keystore.properties`, `local.properties` ni rutas absolutas personales en el código o en `docs/`.

---

## 3. Reglas Posteriores a la Implementación

Cada vez que completes cambios en CYPHER:
1. **Identifica los archivos modificados** (`git status` / `git diff`).
2. **Actualiza únicamente la documentación afectada** siguiendo [[Documentation Rules]] (evita editar todos los documentos en cada tarea).
3. **Registra bugs nuevos** en [[Known Bugs]] (usando [[Bug Found Template]]).
4. **Registra bugs solucionados** en [[Resolved Bugs]] (usando [[Bug Resolved Template]]).
5. **Actualiza el roadmap/backlog** en [[Roadmap]] y [[Backlog]] cuando completes o añadas tareas.
6. **Registra decisiones arquitectónicas** nuevas o modificadas en [[Architecture Decisions]].
7. **Documenta las pruebas ejecutadas y sus resultados reales** (comandos exactos y salida).
8. **Actualiza [[Technical Changelog]]** cuando corresponda.

---

## Enlaces Relacionados

- [[Development Workflow]]
- [[Documentation Rules]]
- [[QA Strategy]]
