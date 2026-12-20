---
type: ai-rules
status: active
created: 2026-12-18
updated: 2026-12-18
---

# Documentation Rules

> Estándares de formato, portabilidad y mantenimiento selectivo para la bóveda `docs/`.

---

## 1. Formato y Compatibilidad (Obsidian + GitHub)

- **Markdown limpio:** Compatible con GitHub Flavored Markdown.
- **Enlaces internos:** Usar `[[Nombre del documento]]` dentro de la bóveda para Graph View y backlinks, y rutas relativas (`../releases/...`) para archivos externos/históricos.
- **YAML Frontmatter obligatorio** en notas nuevas o plantillas:
  ```yaml
  ---
  type: feature | bug | decision | release | task | audit | qa-report
  status: open | in_progress | resolved | implemented | active
  created: YYYY-MM-DD
  updated: YYYY-MM-DD
  version:
  related:
  ---
  ```
- **Sin rutas absolutas personales** (`C:\Users\...`) ni credenciales/tokens en ningún documento.
- **Rigor técnico:** Distinguir explícitamente entre hechos verificados en código/logs, inferencias y aspectos no comprobados.

---

## 2. Matriz de Actualización Selectiva

| Si modificas... | Actualiza únicamente... |
|---|---|
| `app/src/.../playback/` o `service/` | [[Media3 and ExoPlayer]], [[Music Playback]], [[Queue System]] (según aplique) |
| `app/src/.../data/room/` | [[Android Architecture]], [[Regression Testing]] |
| `app/src/.../network/` (YouTube/Spotify) | [[YouTube Integration]] o [[Spotify Integration]] |
| `desktop/src/...` | [[PC Architecture]] y la feature afectada |
| `gradle/libs.versions.toml` o `build.gradle.kts` | [[Dependencies]] y [[CYPHER Dashboard]] (si cambia versión) |
| Bugs encontrados o corregidos | [[Known Bugs]] / [[Resolved Bugs]] |
| Nuevo release / tag | [[Release History]], [[Technical Changelog]], [[CYPHER Dashboard]] |
| Decisión estructural importante | [[Architecture Decisions]] |

No regeneres ni reescribas documentos no afectados por el cambio.
