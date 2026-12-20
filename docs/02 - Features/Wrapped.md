---
type: feature
status: implemented
created: 2026-12-18
updated: 2026-12-18
platforms: [android, desktop]
---

# Wrapped

> **Cypher Wrapped**: resumen anual interactivo estilo historias basado en estadísticas locales reales.

---

## 1. Funcionamiento

- **Disponibilidad (`WrappedAvailability.kt`):** Ventana estacional de fin de año (diciembre–enero), con soporte de flag de depuración `DEBUG_FORCE_WRAPPED` (`cypherForceWrapped` / `CYPHER_FORCE_WRAPPED`) en `app/build.gradle.kts` para probarlo cualquier día del año.
- **Notificación y Deep Link (Android):** `WrappedScheduler.kt` + `WrappedAlarmReceiver.kt` abren `MainActivity` mediante `cypher://wrapped`.
- **Recolección de datos:** `PlaybackAnalyticsDao` + `PlaybackDailyDao` (Android) y `WrappedStats.kt` (PC), unificados entre móvil y PC mediante `StatsSync` (`:shared`) al usar Cypher Connect.
- **UI y Exportación:** `WrappedScreen.kt` / `WrappedSlides.kt` / `WrappedCardRenderer.kt` (Android) y `WrappedView.kt` (PC).

## Enlaces Relacionados

- [[Jetpack Compose]] · [[Cloud Sync]]
