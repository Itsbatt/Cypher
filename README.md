# Cypher 🎵

> **Cypher** es un ecosistema de música abierto de alta fidelidad para **Android** (10+, API 29–36) y **Windows**, sin cuentas obligatorias ni nube.
> Reproducción local sin pérdidas, streaming híbrido desde YouTube Music, letras sincronizadas y efectos visuales *Liquid Glass* acelerados por GPU.

[![License: GPL-3.0](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Owner: itsbatt](https://img.shields.io/badge/Owner-itsbatt-7952b3.svg)](https://github.com/Itsbatt)
[![Platform](https://img.shields.io/badge/Platform-Android%2010%2B%20%7C%20Windows-green.svg)](https://github.com/Itsbatt/Cypher)
[![Android Version](https://img.shields.io/badge/Android-v1.6.9-purple.svg)](https://github.com/Itsbatt/Cypher/releases/tag/v1.6.9)
[![PC Version](https://img.shields.io/badge/PC-v1.6.0-informational.svg)](https://github.com/Itsbatt/Cypher/releases/tag/pc-v1.6.0)
[![Language](https://img.shields.io/badge/Language-Kotlin%20%7C%20Java%2017-orange.svg)](https://kotlinlang.org)

<p align="center">
  <img src="assets/screenshots/desktop-main.webp" alt="Cypher PC — Vista principal con reproducción activa" width="880"/>
</p>

---

## 📸 Capturas de pantalla

### 💻 Desktop (Windows)

| Inicio y reproducción activa | Letras sincronizadas / Modo ampliado | Playlists y biblioteca |
| :---: | :---: | :---: |
| <img src="assets/screenshots/desktop-main.webp" alt="Cypher PC Inicio" width="320"/> | <img src="assets/screenshots/desktop-lyrics.webp" alt="Cypher PC Letras" width="320"/> | <img src="assets/screenshots/desktop-library.webp" alt="Cypher PC Playlists" width="320"/> |

### 📱 Android

<div align="center">

| Inicio | Reproductor | Letras | Biblioteca | Buscar |
| :---: | :---: | :---: | :---: | :---: |
| <img src="assets/screenshots/android-home.webp" alt="Cypher Android Inicio" width="160"/> | <img src="assets/screenshots/android-player.webp" alt="Cypher Android Reproductor" width="160"/> | <img src="assets/screenshots/android-lyrics.webp" alt="Cypher Android Letras" width="160"/> | <img src="assets/screenshots/android-library.webp" alt="Cypher Android Biblioteca" width="160"/> | <img src="assets/screenshots/android-search.webp" alt="Cypher Android Buscar" width="160"/> |

</div>

---

## ✨ Características principales

### Ecosistema común
- **Streaming híbrido y audio local:** Reproduce FLAC, WAV, ALAC, MP3, AAC/Opus locales junto con streaming de YouTube Music (InnerTube + fallback por proxies).
- **Perfiles de artista y discografía:** Estadísticas reales, top canciones, álbumes/singles navegables con guardado directo en playlists y artistas relacionados.
- **Letras sincronizadas y tarjetas:** Letras en vivo vía LRCLIB con caché local y estudio para exportar versos en 1080 px.
- **Sin nube ni cuentas:** Respaldo portátil en ZIP / `.cypherpack` 100 % compatible entre móvil y PC, además de importación libre desde Spotify y **Cypher Wrapped** anual.

### 📱 Android (`v1.6.9`)
- **Interfaz *Liquid Glass* (AGSL):** Shaders en tiempo real adaptados a la carátula con soporte para *Reduced Motion*.
- **Audio DSP y gestos:** Normalización -14 LUFS, ecualizador de 5 bandas, *Bass Boost*, *Crossfade* (0–10 s), temporizador *fade-out* y **Android Auto**.

### 💻 Desktop (`v1.6.0`)
- **Interfaz *SkSL* y personalización:** Marco nativo con *Aero Snap*, color acento dinámico, modo karaoke (`F11`) y control remoto Wi-Fi/LAN (**Cypher Connect**).
- **Integración Windows:** Ecualizador de 10 bandas, radio infinita, Discord Rich Presence (Win32), *System Tray* y actualizaciones automáticas MSI.

---

## 📦 Descarga e instalación rápida

Descarga los binarios oficiales desde **[GitHub Releases](https://github.com/Itsbatt/Cypher/releases)**:

- **Android (`v1.6.9`):** [`app-arm64-v8a-release.apk`](https://github.com/Itsbatt/Cypher/releases/tag/v1.6.9) (recomendado) · [`app-universal-release.apk`](https://github.com/Itsbatt/Cypher/releases/tag/v1.6.9) · `SHA256SUMS.txt`
- **Windows (`v1.6.0`):** [`CypherMusic-1.6.0.msi`](https://github.com/Itsbatt/Cypher/releases/tag/pc-v1.6.0) (instalador con auto-updater) · [`CypherMusic-1.6.0-windows-portable.zip`](https://github.com/Itsbatt/Cypher/releases/tag/pc-v1.6.0)

### Compilación rápida desde el código fuente (JDK 17+)

```bash
# Android (variante debug sin firma de producción)
./gradlew assembleDebug

# Desktop (Windows)
./gradlew -p desktop run
```

---

## 📖 Documentación y arquitectura

- [`docs/PROJECT_DOCUMENTATION.md`](docs/PROJECT_DOCUMENTATION.md) — Arquitectura interna, persistencia, motor de red/streaming y guía avanzada de compilación.
- [`docs/releases/`](docs/releases/) — Notas de versión de cada lanzamiento publicado (Android y PC).
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — Cómo compilar, ejecutar tests y flujo de contribuciones.
- [`SECURITY.md`](SECURITY.md) — Política de reporte de vulnerabilidades.
- [`LICENSE`](LICENSE) — Licencia **GNU General Public License v3.0** ([@Itsbatt](https://github.com/Itsbatt)).
