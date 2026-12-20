---
type: feature
status: implemented
created: 2026-12-18
updated: 2026-12-19
platforms: [android, desktop]
---

# Queue System

> Gestión de cola de reproducción, shuffle, modos de repetición, radio infinita y persistencia de sesión.

---

## 1. Estado de Cola

- **Android (`MusicPlayerManager.kt` + `PlaybackQueueController.kt`):** `PlayerState` mantiene `queue: List<Track>`, `queueIndex: Int`, `isShuffle: Boolean` y `repeatMode: RepeatMode` (`OFF`, `ALL`, `ONE`).
  - Persistencia de sesión: `PlaybackSessionStore.kt` y políticas `ResumePolicy`, `TrackTransitionGuard`, `TrackRowPlayback`.
  - UI: `CypherQueueSheet.kt` (canción actual destacada arriba, conservación visual de anteriores y siguientes, y desenfoque de superficie vinculado a `LocalThemePreferences`) y `CypherNowPlayingModal.kt`.
  - Pre-caching *gapless*: resolución anticipada en los últimos 25 s de la pista actual.
- **PC (`AudioPlayer.kt` & `AppState.kt`):** Cola adaptativa con acciones rápidas (`51227d5`), radio infinita (InnerTube Mix), crossfade y transferencia completa de cola vía **Cypher Connect**.

## Enlaces Relacionados

- [[Music Playback]] · [[Media3 and ExoPlayer]] · [[Remote Control]]
