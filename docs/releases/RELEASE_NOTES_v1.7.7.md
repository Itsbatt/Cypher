# Cypher v1.7.7 — Soporte completo para Android TV y mejoras de Android Auto

**Fecha:** 2026-12-28 · **versionCode:** 41

## Novedades principales

- **Soporte nativo para Android TV / Google TV (mismo APK universal):**
  - **Interfaz 10-foot con D-pad:** Nuevo rail de navegación lateral (`CypherTvNavRail`), foco visual de alto contraste (`TvFocusIndication` y `tvFocusHighlight`), escape de foco en campos de texto (`tvTextFieldFocusEscape`), banner oficial de Leanback (`tv_banner.png`) y soporte de teclas multimedia del mando.
  - **Reproducción optimizada para TV:** Modo *ExoPlayer audio-only first* en Android TV con pre-calentamiento en segundo plano de `yt-dlp`, evitando los decodificadores de vídeo por hardware problemáticos de televisores de gama de entrada.
  - **Cypher TV Connect (`CypherTvConnectServer`):** Servidor LAN HTTP en el puerto `8484` exclusivo para TV compatible con el protocolo de Cypher Connect, permitiendo controlar la TV, cola, volumen y *handoff* directamente desde el móvil.
- **Mejoras en Android Auto y Cypher Connect:**
  - Botón de favorito sincronizado en `CypherMediaLibraryCallback`, salto directo en cola (`onJumpToQueueIndex`) en `CypherForwardingPlayer` y reconexión en un toque al último equipo emparejado (`reconnectLastPc`).
- **Copias de seguridad automáticas y búsqueda más inteligente:**
  - Respaldo local automático semanal rotativo en formato `.cypherpack` (`AutoBackupManager`).
  - Búsqueda tolerante a acentos y puntuación (`SearchTextMatcher`) verificada con pruebas unitarias en `SearchTextMatcherAndAutoBackupTest`.
  - Perfil base (`baseline-prof.txt`) para arranque más rápido y migración a `collectAsStateWithLifecycle`.
