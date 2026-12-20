---
type: architecture
scope: ui
status: verified
created: 2026-12-18
updated: 2026-12-19
---

# Jetpack Compose & Liquid Glass UI

> Pila de interfaz unificada con **Compose Multiplatform `1.10.1`** / **Compose BOM `2026.03.01`** y shaders GPU (*AGSL* en Android, *SkSL* en Windows).

---

## 1. Arquitectura de UI

- **Android (`:app`):** Jetpack Compose + Material 3 (`MainScreen.kt`, `HomeSections.kt`, `ListenNowScreen.kt`, `BrowseScreen.kt`, `LibraryScreen.kt`, `PlaylistDetailScreen.kt`, `SearchScreen.kt`, `SettingsScreen.kt`).
- **Desktop (`:desktop`):** Compose for Desktop + Material 3 (`App.kt`, `HomeFeed.kt`, `LibraryViews.kt`, `ExpandedPlayer.kt`, `FullscreenKaraokeView.kt`, `ThemeEditor.kt`, `WindowsChrome.kt`).
- **Principio de estado:** Estado inmutable hacia arriba (*state hoisting*), efectos asíncronos en `LaunchedEffect`/`remember`, sin trabajo bloqueante en composición (ver `CONTRIBUTING.md`).
- **Transiciones y superficies (Android):**
  - `SharedTransitionLayout` en `MainScreen.kt` entre `CypherMiniPlayer` y `CypherNowPlayingModal` (`sharedElement` en carátula y `sharedBounds` en título/artista con `CubicBezierEasing(0.22f, 1f, 0.36f, 1f)`), más gesto de arrastre hacia abajo siguiendo el dedo (`onDismissProgress`).
  - `LocalThemePreferences` vincula la opacidad y desenfoque (`Modifier.blur`, `liquidGlassConfig`, `glassTintAlpha`) en `CypherContextMenu.kt` y `CypherQueueSheet.kt`.
  - Tarjetas de «Elegido para ti» (`HomeSections.kt`) con portada desenfocada (`blur(20.dp)`) y gradiente de contraste; tiempo de escucha concentrado en `SettingsScreen.kt`.

---

## 2. Sistema Visual *Liquid Glass*

- **Paleta oficial:** Acento **Lavanda Cypher (`#9D7BB0`)**, fondo OLED (`#0D0B11`) y tarjetas (`#16141D`), con personalización en vivo en ambos clientes (`ThemeManager.kt`, `ThemeEditor.kt`).
- **Android (`LiquidGlass.kt`, `RealLiquidGlass.kt`):** Shaders **AGSL** (`RuntimeShader`) con aberración cromática, refracción cáustica y extracción adaptativa de color (`PaletteExtractor.kt`).
  - Optimización de batería (`v1.6.9+`): congelado inteligente de shaders cuando la reproducción está en pausa o en segundo plano.
  - Accesibilidad: soporte de `LocalReducedMotion` (`ReducedMotion.kt`, `MotionPreferences.kt`).
- **PC (`LiquidBackground.kt`, `glass/GlassSurface.kt`):** Shaders **SkSL** equivalentes sobre Skia, compartiendo parámetros con Android (ver `docs/liquid-glass/PARAMETROS-COMPARTIDOS.md`).
- **Feedback háptico (Android):** `AppHaptics.kt` aplica throttling de 45 ms en *scrubber* para evitar saturación del hilo principal.

---

## 3. Renderizado de Tarjetas Compartibles

- **Letras:** `LyricsCardRenderer.kt` (Android) y `LyricCardRenderer.kt` (PC) renderizan en Canvas nativo tarjetas de 1080 px (1080×1920 o 1080×1080) con hasta 6 versos.
- **Wrapped:** `WrappedCardRenderer.kt` (Android) exporta tarjetas de resumen anual.

---

## Enlaces Relacionados

- [[Android Architecture]]
- [[PC Architecture]]
- [[Wrapped]]
