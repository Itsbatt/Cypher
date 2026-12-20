---
type: feature
status: implemented
created: 2026-12-18
updated: 2026-12-18
platforms: [android, desktop]
---

# Playlists

> Creación, ordenación, fusión, portadas personalizadas e intercambio sin servidor.

---

## 1. Persistencia y Orden

- **Android:** Room `v9` (`PlaylistEntity`, `TrackEntity`, `PlaylistTrackCrossRef`, `PlaylistWithTracks`). El orden de pistas se preserva explícitamente mediante `PlaylistTrackCrossRef` (`PlaylistDao.getOrderedTracks`).
- **PC:** `Storage.kt` persiste listas en `library.json` con escritura atómica.

## 2. Funcionalidades Implementadas

- **Portadas personalizadas:** `PlaylistCoverStore.kt` + selector de galería y mosaico automático (`PlaylistMosaicCover.kt`).
- **Fusión y emparejamiento (`v1.7.0`):** `PlaylistSync.kt` (`PlaylistNameMatchTest.kt`, `PlaylistSyncMergeTest.kt`).
- **Compartir sin servidores:** Generación y escaneo de códigos QR con ZXing / Google Code Scanner (`QrCodeGenerator.kt`, `QrScannerSheet.kt`, `ShareCode.kt`, `Qr.kt`).
- **Exportación portátil:** Paquetes `.cypherpack` y ZIP conservando orden y canciones (`ce07447`).

## Enlaces Relacionados

- [[Queue System]] · [[Cloud Sync]] · [[Spotify Integration]]
