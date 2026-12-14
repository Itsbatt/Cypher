# Cypher v1.7.2 — Estabilidad en streaming de Android

- **Reproducción no local restaurada (IFrame-first):** Las canciones de YouTube / YouTube Music vuelven a reproducirse directamente mediante el motor oficial IFrame como motor principal, evitando los cortes y bloqueos `403` / `PO-token` al resolver URLs directas.
- **Respaldo automático en `ExoPlayer`:** Si un vídeo concreto bloquea la inserción (`VIDEO_NOT_PLAYABLE_IN_EMBEDDED_PLAYER`), falla tras el reintento o no arranca a tiempo, la app cambia automáticamente al stream directo de `ExoPlayer` sin bucles entre motores.
- **Corrección de pausas iniciales en playlists:** Ignorados los eventos `PAUSED` espurios emitidos por el IFrame antes de que la pista llegue a `PLAYING` (`hasStartedPlayingCurrentTrack`), evitando que canciones de playlists se quedasen atascadas en `UNSTARTED`.

## Notas

- Tu biblioteca, descargas y ajustes se conservan al actualizar.
