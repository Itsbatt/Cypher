---
type: qa
status: active
created: 2026-12-18
updated: 2026-12-19
---

# QA Strategy

> Estrategia de pruebas automatizadas y verificación manual definida para `:app`, `:desktop` y `:shared`.

---

## 1. Suite de Tests Existente (Verificada en Repositorio)

| Módulo | Ubicación | Archivos de Test | Enfoque |
|---|---|---|---|
| `:app` | `app/src/test/java/com/cypher/music/` | 33 archivos | Room migrations (Robolectric), streaming parsers, políticas de reproducción, Spotify, Wrapped, updater |
| `:desktop` | `desktop/src/test/kotlin/com/cypher/desktop/` | 24 archivos | `AppState`, `Storage`, `CypherPack`, `BackupImport`, `ConnectServer`, `SpotifyMatcher`, `UiSmokeTest` |
| `:shared` | `shared/src/commonTest/kotlin/com/cypher/shared/` | 2 archivos | `LrcParserTest.kt`, `StatsSyncTest.kt` |

## 2. Comandos Obligatorios Pre-PR (según `CONTRIBUTING.md`)

```powershell
# Android
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:lintDebug
.\gradlew.bat :app:assembleDebug

# Desktop y Módulo Compartido
.\gradlew.bat :desktop:test :shared:jvmTest
```

## 3. Verificación Funcional y Visual en PC (`desktop/README.md`)

- `.\gradlew.bat :desktop:run --args="--self-test"` — Autochequeo real del motor de audio (genera WAV, escanea y reproduce).
- `.\gradlew.bat :desktop:run --args="--cef-check"` — Comprobación de binarios embebidos de Chromium/JCEF.
- `.\gradlew.bat :desktop:run --args="--screenshots capturas"` — Capturas automáticas para revisión visual.

## 4. Línea Base Verificada (2026-12-18)

- `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :desktop:test :shared:jvmTest` → **BUILD SUCCESSFUL** (1m 34s, 88 tareas, 0 errores de lint).
- `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` → **BUILD SUCCESSFUL** (2m 34s, 111 tareas, 0 errores de lint) tras los últimos cambios de UI, orientación y transiciones.
- Instalación física verificada en `N7ZHG6Q8DQC6Y99D` (`arm64-v8a`): `app-arm64-v8a-release.apk` → **Success**.

## Enlaces Relacionados

- [[Regression Testing]] · [[Development Workflow]] · [[Known Bugs]]
