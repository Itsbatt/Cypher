---
type: qa
status: active
created: 2026-12-18
updated: 2026-12-18
---

# Regression Testing

> Áreas críticas con mayor riesgo de regresión en CYPHER y su cobertura actual en el repositorio.

---

## 1. Zonas Críticas de Regresión

1. **Migraciones Room `v9` (`app/schemas/`):**
   - *Riesgo:* Modificar entidades sin incrementar versión o alterar `identityHash` rompe bases de datos instaladas.
   - *Cobertura:* `CypherDatabaseMigrationTest.kt` (Robolectric con SQLite real).
2. **Motor de Streaming IFrame ↔ ExoPlayer:**
   - *Riesgo:* Bucles infinitos de fallback o eventos `PAUSED` espurios al cambiar de pista en playlists.
   - *Cobertura:* `StreamResiliencePolicyTest.kt`, `TrackTransitionGuardTest.kt`, `PlaybackOutputPolicyTest.kt`, `ResumePolicyTest.kt`.
3. **Compatibilidad `.cypherpack` / ZIP Android ↔ PC:**
   - *Riesgo:* Desincronización de esquema JSON o pérdida de orden de pistas.
   - *Cobertura:* `CypherPackTest.kt`, `BackupImportTest.kt`, `StorageMigrationTest.kt` (PC) y `PlaylistSyncMergeTest.kt` (Android).
4. **Cypher Connect (LAN) y `StatsSync` (`:shared`):**
   - *Riesgo:* Desajuste de payloads JSON o fallo de compilación JVM por versión de toolchain en `:shared`.
   - *Cobertura:* `ConnectPayloadTest.kt`, `RemoteStatusParserTest.kt` (Android), `ConnectServerTest.kt`, `ConnectAuditTest.kt`, `ConnectPlaybackTest.kt` (PC) y `StatsSyncTest.kt` (`:shared`).
5. **Empaquetado Desktop CEF Offline:**
   - *Riesgo:* Omisión de `libcef.dll`/`jcef.dll` o fallo de configuration cache en `extractCef`.
   - *Cobertura:* Flag `--cef-check` y workflow `.github/workflows/desktop.yml`.

## Enlaces Relacionados

- [[QA Strategy]] · [[Known Bugs]] · [[Resolved Bugs]]
