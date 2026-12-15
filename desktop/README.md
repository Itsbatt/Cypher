# Cypher PC (`:desktop`)

> **Propietario / Autor:** itsbatt ([@Itsbatt](https://github.com/Itsbatt))  
> **Versión actual:** **1.7.0** (`CypherMusic-1.7.0.msi` / Portable)  
> **Plataforma:** Windows 10 / 11 (64-bit) · JDK 17 · Compose Multiplatform 1.10.1

Cliente de escritorio de **Cypher** construido sobre Compose for Desktop, con funcionamiento **local-first**, motor híbrido de audio (JavaFX Media + libVLC + Chromium/JCEF para YouTube), integración nativa con Windows y sincronización directa por red local (**Cypher Connect**) con Android.

---

## Requisitos

- **JDK 17** (`jvmToolchain(17)`).
- **Windows 10/11** (necesario para JavaFX Windows, JCEF y llamadas nativas DWM/SMTC/Win32).
- **VLC** (opcional): `VlcEngine` lo detecta automáticamente para reproducir formatos adicionales (FLAC, OGG, Opus, WebM); si no está instalado, usa JavaFX Media.
- **WiX Toolset** (solo si vas a generar el instalador `.msi`).

El módulo `:desktop` forma parte del mismo build Gradle que `:app` y `:shared`.

---

## Comandos principales (desde la raíz del repositorio)

### Ejecutar y probar

```powershell
# Arrancar Cypher PC en desarrollo
.\gradlew.bat :desktop:run

# Pruebas unitarias de Desktop y del módulo compartido
.\gradlew.bat :desktop:test :shared:jvmTest

# Autochequeo real del motor de audio (genera WAV, escanea y reproduce)
.\gradlew.bat :desktop:run --args="--self-test"

# Capturas automáticas de pantallas para revisión visual
.\gradlew.bat :desktop:run --args="--screenshots capturas"

# Comprobar binarios embebidos de Chromium/JCEF
.\gradlew.bat :desktop:run --args="--cef-check"
```

### Empaquetado para Windows

```powershell
# Imagen de aplicación con JRE y JCEF embebidos
.\gradlew.bat :desktop:createDistributable

# Paquete portable ZIP (offline, sin tocar %APPDATA%)
.\gradlew.bat :desktop:packagePortable

# Instalador MSI por usuario (con auto-updater integrado)
.\gradlew.bat :desktop:packageMsi
```

---

## Características actuales (`1.7.0`)

- **Motor híbrido de reproducción:** Audio local con JavaFX Media y `VlcEngine` (libVLC), más reproducción de YouTube mediante Chromium embebido (`JCEF 122.1.10` pre-empaquetado para arranque offline).
- **Audio DSP:** Ecualizador de 10 bandas, crossfade/gapless, radio infinita (InnerTube Mix) y temporizador de sueño con *fade-out*.
- **Interfaz *Liquid Glass* (SkSL):** Shaders en tiempo real, acentos y tema personalizables (`ThemeEditor`), modo karaoke a pantalla completa (`F11`) y ventana nativa con DWM oscuro + *Aero Snap* (`WindowsChrome`).
- **YouTube Music y Spotify:** Sincronización de biblioteca de YouTube Music (`YouTubeMusicAccount`, *Canciones que te gustan*, listas paginadas) e importación inteligente de playlists desde Spotify (`SpotifyImport`).
- **Letras y tarjetas:** Letras sincronizadas en vivo vía LRCLIB y exportador de tarjetas de versos (`LyricCardRenderer`).
- **Cypher Connect (LAN):** Servidor local para control remoto desde Android, transferencia/handoff de reproducción y sincronización de biblioteca/estadísticas sin nube.
- **Respaldo portátil:** Exportación e importación en ZIP / `.cypherpack` (con asociación de archivo en Windows) 100 % compatible con Android.
- **Integración Windows:** Controles multimedia nativos (`SmtcBridge`), bandeja del sistema (`SystemTrayBridge`), atajos globales (`GlobalHotkeys`), Discord Rich Presence Win32 (`DiscordRpc`) y auto-actualizador MSI (`DesktopUpdater`).

---

## Almacenamiento local

- **Instalación MSI / desarrollo:** `%APPDATA%\Cypher Desktop\` (`library.json` con escritura atómica, `artwork-cache/`, `lyrics/`, configuración).
- **Modo portable:** Carpeta `data/` junto al ejecutable (aislado del sistema).

---

## Documentación técnica de Desktop

- [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md) — Estructura de paquetes, motores de audio y flujo de datos.
- [docs/INTEGRACION-WINDOWS.md](docs/INTEGRACION-WINDOWS.md) — Ventana DWM, SMTC, Discord RPC, bandeja y empaquetado MSI/Portable.
- [docs/SINCRONIZACION.md](docs/SINCRONIZACION.md) — Cypher Connect (LAN), paquetes `.cypherpack` / ZIP y sincronización con YouTube Music.
- [docs/IDENTIDAD-VISUAL.md](docs/IDENTIDAD-VISUAL.md) — Paleta, tipografía, formas y superficies *SkSL*.
