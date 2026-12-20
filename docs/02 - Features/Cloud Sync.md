---
type: feature
status: local-first-alternative
created: 2026-12-18
updated: 2026-12-18
platforms: [android, desktop]
---

# Cloud Sync (Local-First Architecture)

> **Decisión de diseño:** CYPHER **no utiliza nube propia ni cuentas obligatorias**. Toda sincronización se realiza de forma directa entre dispositivos o contra la cuenta de YouTube Music del propio usuario.

---

## 1. Estado Real en el Repositorio

- Se descartó cualquier backend propietario en la nube (quedan únicamente líneas heredadas en `.gitignore` apuntando a `experimental/supabase/`, directorio ya eliminado del repositorio).
- La sincronización se resuelve mediante **tres mecanismos locales / directos**:

1. **Cypher Connect (Wi-Fi / LAN):** `CypherConnectManager.kt` (Android) ↔ `ConnectServer.kt` (PC). Sincroniza biblioteca, playlists, favoritos y estadísticas de escucha (`StatsSync` en `:shared`).
2. **Paquetes `.cypherpack` y ZIP:** Exportación/importación portátil (`CypherPack.kt`, `BackupImport.kt`) compatible bidireccionalmente entre Android y Windows (incluye playlists, orden, letras cacheadas y preferencias).
3. **YouTube Music Account Sync:** Sincronización directa contra YouTube Music del usuario (`YouTubeAccountManager.kt` / `YouTubeMusicAccount.kt`).

## Enlaces Relacionados

- [[Remote Control]] · [[Architecture Decisions]] · [[Playlists]]
