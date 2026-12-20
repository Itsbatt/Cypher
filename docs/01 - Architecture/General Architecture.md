---
type: architecture
scope: general
status: verified
created: 2026-12-18
updated: 2026-12-18
---

# General Architecture

> Visión global del ecosistema **CYPHER** (`com.cypher.music`) y sus tres módulos Gradle: `:app`, `:desktop` y `:shared`.

---

## 1. Estructura de Módulos Gradle

Definida en `settings.gradle.kts`:

| Módulo | Tipo | Plataforma | Responsabilidad |
|---|---|---|---|
| `:app` | Android Application | Android 10+ (API 29–36) | Cliente móvil, Media3, IFrame YouTube, Room `v9`, AGSL shaders, Android Auto |
| `:desktop` | Compose Multiplatform JVM | Windows 10/11 (64-bit) | Cliente escritorio, JavaFX + libVLC + JCEF, SkSL shaders, DWM/SMTC/Tray/Discord RPC |
| `:shared` | Kotlin Multiplatform (`android` + `jvm`) | Común | Lógica pura sin UI ni Android: `LrcParser` y `StatsSync` (serialización JSON) |

Además, el repositorio contiene:
- `web/` — Landing page oficial (GitHub Pages) con sincronización automática de releases (`.github/workflows/pages.yml`).
- `tools/` — Utilidades Node/JS para auditoría visual (`liquid-glass/render.mjs`, `phase-b/`) y OAuth (`oauth-audit/`).
- `docs/` — Bóveda Obsidian y documentación técnica.

---

## 2. Principios Arquitectónicos

1. **100 % Local-First sin backend propio:** No existen cuentas obligatorias ni base de datos en la nube. Toda la persistencia vive en el dispositivo (`cypher_room.db` en Android; `library.json` en `%APPDATA%\Cypher Desktop\` o `data/` portable en PC).
2. **Interoperabilidad por paquete portátil y LAN:**
   - **Cypher Connect (LAN):** Comunicación HTTP/JSON directa en red local entre `CypherConnectManager.kt` (Android) y `ConnectServer.kt` (PC).
   - **`.cypherpack` / ZIP:** Formato de respaldo portátil bidireccional con playlists, orden de pistas, portadas, letras y estadísticas.
3. **Motor Híbrido de Reproducción:** Prioriza estabilidad frente a bloqueos de YouTube (*IFrame-first* en Android y JCEF Chromium 122 en PC) con fallback automático a stream directo (`ExoPlayer` / InnerTube / Proxies).
4. **Toolchain Unificado:** Los tres módulos comparten Kotlin `2.3.20`, Compose `1.10.1` y `jvmToolchain(17)` para evitar incompatibilidades de bytecode (`UnsupportedClassVersionError` en `:shared`).

---

## 3. Diagrama de Alto Nivel

```
[ :app (Android) ]                         [ :desktop (Windows) ]
Compose + Material 3 + AGSL                Compose Desktop + Material 3 + SkSL
ViewModels (Main/Player/Library/YT/Share)  AppState + Storage (JSON atómico)
MusicPlayerManager + PlaybackService       AudioPlayer (JavaFX / VLC / JCEF)
Room v9 (KSP) + Scoped Storage             %APPDATA%\Cypher Desktop o data\
         │                                          │
         └──────────────┬───────────────────────────┘
                        ▼
               [ :shared (KMP) ]
          LrcParser · StatsSync (JSON)
                        │
         ┌──────────────┴──────────────┐
         ▼                             ▼
  Cypher Connect (LAN)        .cypherpack / ZIP
```

---

## Enlaces Relacionados

- [[Android Architecture]]
- [[PC Architecture]]
- [[Dependencies]]
- [[Architecture Decisions]]
