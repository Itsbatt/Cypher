# Cypher PC 1.7.4 (Windows — Rust Nativo)

**Fecha:** 2026-12-26

## Novedades principales

- **Nueva app de escritorio reescrita en Rust nativo (`desktop-rs`):**
  - **Interfaz fluida con GPU (`iced 0.13` + `wgpu`):** Fondo *Liquid Glass* en shader **WGSL** nativo, consumo reducido de RAM (~30–70 MB en reproducción local) y pausa automática de animaciones al minimizar.
  - **Motor de audio nativo sin dependencias externas:** Decodificación integrada con `symphonia` (MP3, FLAC, OGG, Opus, AAC/M4A, WAV) y salida `cpal`/WASAPI de baja latencia, sin necesidad de instalar VLC ni JVM.
  - **DSP en tiempo real:** Ecualizador gráfico de 10 bandas biquad, *Bass Boost* y presets (`FLAT`, `ROCK`, `POP`, `BASS_BOOST`, `VOCAL`, `ELECTRONIC`, `CUSTOM`).
  - **Integración completa con Windows:** SMTC WinRT, Discord Rich Presence, atajos globales (`RegisterHotKey` + `GetMessageW`), bandeja del sistema, instancia única, Drag & Drop y YouTube bajo demanda vía WebView2.
  - **Ecosistema Cypher 100 % compatible:** Cypher Connect LAN con QR, paquetes `.cypherpack` bidireccionales Android ↔ PC, importación de Spotify/YouTube Music, letras sincronizadas (LRCLIB), Wrapped y tarjetas exportables PNG.
  - **Distribución ligera:** Paquete portable Windows (`CypherMusic-1.7.4-windows-portable.zip`) de ~34 MB con `.portable`, `data/` y `yt-dlp.exe`.
