---
type: feature
status: implemented
created: 2026-12-18
updated: 2026-12-18
platforms: [android, desktop]
---

# Spotify Integration

> Importación inteligente de playlists desde Spotify sin requerir API privada ni cuenta de desarrollador obligatoria.

---

## 1. Funcionamiento

- **Android:** `SpotifyImporter.kt`, `SpotifyImportService.kt`, `SpotifyExportParser.kt`, `TitleCleaner.kt`, `SpotifyImportSheet.kt`, `SpotifySyncSheet.kt`.
- **PC:** `core/SpotifyImport.kt` (alineado con Android en el commit `a18eb37`).
- **Formatos soportados:** Exportaciones de Spotify (ZIP/CSV/JSON) y enlaces públicos de playlists.

## 2. Algoritmo de Limpieza y Puntuación

1. **`TitleCleaner`:** Elimina adornos como `Remastered`, `feat.`, versiones entre paréntesis, etc.
2. **Búsqueda y puntuación compartida (`a18eb37`):** Evalúa coincidencias en YouTube Music ponderando título, artista y duración, filtrando directos/remixes no deseados y procesando por lotes.
3. **Tests verificables:** `SpotifyExportTest.kt`, `SpotifyImportTest.kt`, `TitleCleanerTest.kt` (Android) y `SpotifyMatcherTest.kt` (PC).

## Enlaces Relacionados

- [[Playlists]] · [[YouTube Integration]]
