# Cypher — Documentación Técnica Integral y Arquitectura del Proyecto

> **Nombre Oficial:** Cypher  
> **Propietario / Autor:** itsbatt ([@Itsbatt](https://github.com/Itsbatt))  
> **Web Oficial:** [itsbatt.github.io/Cypher](https://itsbatt.github.io/Cypher/) (código en [`web/`](../web/))  
> **Identificador de Paquete (Package Name):** `com.cypher.music`  
> **Versión Actual Android:** **1.7.2** (`versionCode 36`)  
> **Versión Actual Cypher PC:** **1.7.0** (`CypherMusic-1.7.0.msi` / Portable)  
> **Licencia:** Código Abierto (GNU General Public License v3.0 — GPL-3.0)  
> **Compatibilidad Android:** Android 10+ (API 29 a API 36) | `minSdk = 29`, `targetSdk = 36`, `compileSdk = 36`  
> **Compatibilidad PC:** Windows 10 / 11 (64-bit)  
> **Runtimes y Lenguajes:** Kotlin 2.3.20 (Android, Desktop y `:shared`), Java 17 toolchain, Jetpack Compose / Compose Multiplatform 1.10.1, Material 3, AndroidX Media3, AGSL/SkSL Shaders, Room v9  

---

## 1. Visión General y Filosofía de Diseño

**Cypher** es un reproductor de música de alta fidelidad y cliente de streaming híbrido y resiliente para **Android** y **Windows**.
El proyecto nace con el objetivo de unificar en una experiencia visualmente cuidada, fluida y orientada a la privacidad tanto la biblioteca de música local del usuario como el catálogo de **YouTube Music / InnerTube**.

### Principios Fundamentales
1. **Streaming Híbrido Resiliente:** Resolución directa de audio en streaming mediante yt-dlp y llamadas nativas a InnerTube TVHTML5, respaldado por telemetría reactiva ante bloqueos HTTP 403 o anomalías del protocolo SABR, con fallback automático al reproductor iframe oficial embebido.
2. **Sin Cuentas Obligatorias ni Nube Externa:** Funcionalidad completa fuera de línea; sin registro forzado ni almacenamiento de datos privados en servidores de terceros.
3. **Copia de Seguridad Portátil (ZIP con Letras):** Exportación completa de listas de reproducción, favoritos, configuración y letras descargadas en un único archivo ZIP en el almacenamiento local, compatible directamente con Cypher PC para migración inmediata entre plataformas.
4. **Almacenamiento Local Protegido (Scoped Storage):** Descargas en memoria interna o tarjetas MicroSD extraíbles con protección mediante archivo `.nomedia`, manteniendo los archivos fuera del índice de la galería y reproductores estándar del sistema.
5. **Aceleración por GPU (Liquid Glass AGSL / SkSL):** Shaders de cristal líquido dinámicos procesados en tiempo real por la GPU, calibrados según la paleta cromática de la carátula activa y respetuosos con las opciones de accesibilidad de reducción de movimiento (*Reduced Motion*).
6. **Letras Sincronizadas y Estudio de Tarjetas:** Consulta dinámica con LRCLIB, almacenamiento en caché persistente (`LyricsStore`) y editor integrado para generar tarjetas estilizadas en 1080 px (Historia 1080×1920 o Cuadrado 1080×1080).
7. **Integración con Sistemas de Automoción:** Soporte nativo para Android Auto a través de `MediaLibraryService` en AndroidX Media3.
8. **Cypher PC Multiplataforma:** Aplicación de escritorio moderna construida sobre Jetpack Compose for Desktop, con reproducción de YouTube mediante Chromium embebido (JCEF), códecs nativos mediante JavaFX Media, shaders SkSL y personalización completa de superficies y colores.

---

## 2. Historial Evolutivo y Fases del Proyecto

### Fase 1: Génesis e Interfaz Inicial
- Creación del prototipo con exploración de pestañas (Inicio, Explorar, Biblioteca, Buscar).
- Uso inicial de base de datos SQLite manual y compatibilidad retroactiva con gradientes estáticos en dispositivos sin soporte de shaders nativos.

### Fase 2: Motor de Streaming y Servicios Externos
- Integración de binarios nativos de `yt-dlp` y `ffmpeg` mediante `youtubedl-android`.
- Incorporación de letras sincronizadas con LRCLIB (`LrcLibService`), generación/lectura de códigos QR para compartir listas de reproducción sin servidores y servicio de reproducción en segundo plano `PlaybackService`.

### Fase 3: Reestructuración Arquitectónica y Rebranding (Cypher)
- Reorientación completa a aplicación personal monousuario, simplificando la gestión de estado y persistencia.
- Migración definitiva a **Room Database** con relaciones tipadas `@Relation` / `@Junction`, conversores de tipo y mapeadores idiomáticos entre entidades de Room y modelos de dominio.

### Fase 4: Descargas Ocultas en Almacenamiento Aislado (Scoped Storage)
- Implementación de `MediaCacheManager` utilizando `ContextCompat.getExternalFilesDirs`.
- Detección automática y priorización de tarjetas MicroSD extraíbles para formatos de audio de alta resolución (FLAC/WAV).
- Creación garantizada del archivo `.nomedia`.

### Fase 5: Resiliencia de Streaming y Telemetría en Red
- Implementación de `StreamingTelemetry` para supervisión en vivo del estado de la conexión ante errores HTTP 403 o cortes SABR.
- Sistema de resolución en 4 niveles (Tier 1: clientes móviles yt-dlp; Tier 2: clientes alternativos; Tier 3: InnerTube TVHTML5 JSON directo; Tier 4: conmutación transparente al iframe oficial de YouTube).

### Fase 6: Shaders Nativos AGSL y Optimización Háptica
- Implementación de `LiquidGlass.kt` mediante `RuntimeShader` de GPU con aberración cromática, refracción cáustica y cálculo adaptativo de color.
- Throttling háptico a 45 ms (`fireThrottledHaptic`) en el control de posición (*scrubber*) para evitar sobrecarga del hilo principal y de los actuadores de vibración.

### Fase 7: Identidad Visual Oficial (Lavanda Cypher)
- Definición de la paleta oficial: acento **Lavanda Cypher (`#9D7BB0`)**, fondo OLED puro (`#0D0B11`) y tarjetas (`#16141D`).
- Soporte para personalización de paleta en Ajustes (acentos, fondos y estilos de superficie).

### Fase 8: Sincronización de Progreso y Limpieza de Pistas
- Corrección de desincronización entre el reproductor de YouTube y el rastreo de progreso local de ExoPlayer, evitando saltos de la barra de reproducción y desplazamientos erráticos de letras.
- Limpieza de datos heredados y purga de pruebas en base de datos.

### Fase 9: Consolidación Open Source
- Publicación bajo licencia GPL-3.0 en GitHub (`https://github.com/Itsbatt/Cypher`).
- Configuración de pipelines de integración continua en GitHub Actions.

### Fase 10: Cypher Wrapped Anual Estilo Historias
- Módulo de resumen anual disponible estacionalmente (diciembre-enero) y accesible bajo demanda.
- Experiencia interactiva de diapositivas estilo historias: minutos totales, podio Top 5 canciones, artistas con porcentaje de tiempo, álbumes y géneros reales.
- Exportación en tarjeta visual de alta resolución para compartir en redes o guardar en la galería.

### Fase 11: Suite DSP, Normalización -14 LUFS y Gapless Pre-caching
- Normalización de volumen mediante `LoudnessEnhancer` fijado a -14 LUFS.
- Ecualizador gráfico de 5 bandas interactivas con presets calibrados y realce de graves (*Bass Boost*).
- Pre-caching gapless: resolución anticipada de la URL de streaming en los últimos 25 segundos de la pista en curso.
- Estabilización del compilador de Room en AGP 9 mediante clases base Java y adaptadores Kotlin.

### Fase 12: Estabilización de Descargas e Indicador de Onda
- Centralización de decisiones de salida en `PlaybackOutputPolicy`: restauración de volumen al alternar entre pistas en streaming y archivos descargados sin conexión.
- Indicador animado de onda sonora restringido exclusivamente a la canción activa en reproducción.
- Validación de firmas binarias de audio (MP4/M4A, MP3, FLAC, OGG, WAV, WebM, AAC) para garantizar descargas íntegras.

### Fase 13: Compartición de Letras, Portadas Maxres y Recomendaciones
- Estudio de tarjetas de letras: selección de hasta 6 versos, 3 plantillas tipográficas, renderizado en Canvas nativo a 1080 px y exportación directa a `Pictures/Cypher` o envío vía `ACTION_SEND`.
- Portadas en alta resolución con `YouTubeArtwork` solicitando `maxresdefault` (1280×720) y fallback automático a `hqdefault`, con instancia compartida de `ImageLoader` de Coil y caché acotada de paletas.
- Motor de recomendaciones local basado en historial real de reproducción sin servicios externos.

### Fase 14: Cypher 1.5.0 — Respaldo ZIP con Letras, Atajos y Temporizador con Fade
- **Respaldo Integral en ZIP:** Generación de un archivo comprimido en `Descargas/Cypher` conteniendo la base de datos de listas, canciones favoritas, configuraciones y la totalidad de letras sincronizadas descargadas (`LyricsStore`).
- **Base de Datos Room v9:** Migración declarada y segura desde versiones anteriores, eliminando dependencias de contabilidad externas y asegurando el orden correcto de canciones en listas mediante tabla de cruce relacional.
- **Temporizador de Sueño con Fundido:** Desvanecimiento progresivo del volumen durante los últimos 30 segundos del temporizador antes de la detención completa.
- **Atajos de Lanzador:** Acceso rápido en el icono de la aplicación (Favoritas y Última sesión activa).
- **Portadas Propias de Playlist:** Selector nativo de imágenes desde la galería del dispositivo para personalizar carátulas de listas de reproducción.
- **Gestión de Almacenamiento en Ajustes:** Indicador del espacio ocupado por descargas locales y opción de borrado masivo.

### Fase 15: Cypher PC 1.0.0 y PC 1.1.0 — Llega la Versión de Escritorio
- **Arquitectura de Escritorio:** Aplicación nativa para Windows con Compose for Desktop, Java 17 y Kotlin 2.0.21.
- **Fondo Líquido Animado (SkSL):** Traslado de la experiencia visual de cristal líquido a PC con shaders SkSL de tres campos ondulantes, reflejos cáusticos y tonos derivados de la carátula.
- **Streaming de YouTube con Chromium Embebido (JCEF 122.1.10):** Las canciones de YouTube se transmiten de forma nativa mediante un reproductor iframe en una ventana sincronizada, conservando barra de tiempo, carátula y letras en vivo sin necesidad de descargar el archivo. Fallback transparente a descarga en caso de restricciones de inserción.
- **Letras Personalizables:** Selección de color adaptable (acento del tema, dominante de portada o selector libre HSV/Hex) y efectos visuales animados (*Líquido* y *Neón*).
- **Vista Ampliada con Controles Superpuestos:** Presentación de carátula de gran tamaño con barra de tiempo y botones de reproducción flotantes al pasar el puntero, además de pausa/reanudación mediante clic directo en la imagen.
- **Personalización Integral de Paleta:** Edición en vivo de colores de fondo, paneles, tarjetas, bordes, píldoras y textos.
- **Empaquetado Nativo:** Distribución mediante instalador por usuario MSI (`Cypher-1.1.0.msi`) y paquete portable sin requisitos previos (`Cypher-1.1.0-windows-portable.zip`).

### Fase 16: Cypher Android 1.5.1 y PC 1.1.1 — Resiliencia de Streaming, CEF Offline y KSP
- **Room en Kotlin + KSP:** Migración completa de todas las entidades, DAOs y converters a Kotlin puro con KSP (`com.google.devtools.ksp`), conservando al 100% el esquema v9 y su `identityHash`.
- **Motor de Streaming Modular (`StreamResolver`):** Desacoplamiento total del pipeline de resolución de audio (`YouTubeStreamResolver`, `InnertubeStreamApi`, parser puro y `YouTubeHttp` unificado con DoH).
- **Fallback de Contingencia por Proxies:** Implementación de `ProxiedStreamResolver` (Piped e Invidious) como Tier 4 resiliente ante bloqueos de IP de YouTube, configurable desde Ajustes y persistido en copias de respaldo ZIP.
- **Chromium/CEF Pre-Empaquetado en Escritorio:** Extracción en tiempo de compilación de binarios nativos de CEF en el MSI (`Cypher-1.1.1.msi`) y ZIP portable (`Cypher-1.1.1-windows-portable.zip`), garantizando inicio 100% offline y sin descargas en frío.
- **Diagnóstico y Autochequeo:** Incorporación de tarjeta interactiva de fallos de Chromium (`YouTubeIssueCard`) y parámetro de línea de comandos `--cef-check`.
- **Reproducción Limpia y Silenciosa:** Alojamiento de Chromium en un marco de utilidad en segundo plano, eliminando ventanas emergentes al reproducir canciones.
- **Resolución Robusta de Carátulas:** Carga de imágenes con `HttpClient`, seguimiento de redirecciones entre protocolos y fallback de alta fidelidad para carátulas de YouTube.
- **Modo Portable Autónomo:** Detección de portabilidad con guardado estricto de todos los datos en `data/` sin tocar `%APPDATA%`.
- **Actualizaciones Automáticas para MSI:** Motor de comprobación y actualización nativo (`DesktopUpdater`) vía GitHub Releases, exclusivo para instalaciones MSI.
- **Higiene del Repositorio:** Incorporación de `CONTRIBUTING.md`, `SECURITY.md` y plantillas de issues y Pull Requests, consolidando el modelo 100 % local-first sin backend externo.

### Fase 17: Cypher Android 1.6.0–1.6.8 y PC 1.4.0–1.5.5 — Artistas, Mando Remoto Completo y Estabilidad
- **Perfiles de Artista y Discografía (`v1.6.0` / `PC 1.4.0`):** Fichas completas de artista con oyentes, biografía, top canciones, álbumes/singles navegables con guardado directo en playlists y artistas relacionados.
- **Cypher Connect Bidireccional (`v1.6.7` / `PC 1.5.5`):** El móvil actúa como mando remoto completo del PC mediante sesión multimedia nativa (notificación, pantalla de bloqueo y auriculares Bluetooth), con transferencia bidireccional fiable, panel *Cypher Remote* y totales de estadísticas unificados entre móvil y escritorio.
- **Resolución Asíncrona y Bluetooth (`v1.6.8`):** Eliminación de bloqueos de interfaz (ANR) al resolver audio de YouTube y suavizado del control de volumen Bluetooth.

### Fase 18: Cypher Android 1.6.9–1.7.0 y PC 1.6.0–1.7.0 — Spotify, YouTube Music y `.cypherpack`
- **Importación Inteligente de Spotify (`v1.6.9` / `PC 1.6.0`):** Limpieza de títulos con adornos (`Remastered`, `feat.`), búsqueda y puntuación por título, artista y duración compartida entre Android y PC, filtrando directos/remixes y procesando por lotes.
- **Sincronización de YouTube Music (`PC 1.6.0`–`1.7.0`):** Paginación completa de listas, soporte de «Canciones que te gustan», renovación silenciosa de sesión y nuevo cliente `YouTubeMusicAccount` en escritorio.
- **Ahorro de Batería y Fusión de Playlists (`v1.6.9`–`1.7.0`):** Congelado de shaders *Liquid Glass* en pausa/segundo plano, mejoras de estabilidad de reproducción, fusión de playlists y preservación íntegra de canciones en paquetes `.cypherpack`.

### Fase 19: Cypher Android 1.7.1–1.7.2 y Web Oficial (`web/`)
- **Estabilidad Multi-hilo y Calidad de Audio (`v1.7.1`):** Corrección de concurrencia al recuperar cortes de YouTube, restauración de sesión sin saltos, crossfade fiable, selección del stream `audio/mp4` de mayor bitrate en InnerTube y soporte para playlists `FEmusic_`.
- **Protección de Biblioteca y Descargas (`v1.7.1`):** Preservación del orden personalizado de playlists y favoritos al recargar/exportar, eliminación de filtros amplios en música clásica y protección frente a descargas duplicadas o truncadas.
- **Reproducción IFrame-first y Resiliencia (`v1.7.2`):** Restauración del reproductor oficial IFrame como motor principal para evitar bloqueos `403` / `PO-token`, respaldo automático a `ExoPlayer` sin bucles entre motores y filtrado de eventos `PAUSED` espurios al iniciar pistas en playlists.
- **Web Oficial en GitHub Pages (`web/`):** Lanzamiento de la landing page oficial (`https://itsbatt.github.io/Cypher/`) con diseño *Liquid Glass*, galería interactiva para Android y Desktop, FAQ y sincronización automática con la API de GitHub Releases mediante `.github/workflows/pages.yml`.

---

## 3. Arquitectura del Sistema

```
===================================================================================
                               CYPHER ARQUITECTURA
===================================================================================

[ ANDROID ]                                              [ DESKTOP / PC ]
--------------------------------------------------      ---------------------------
Jetpack Compose + Material 3 + AGSL Shaders              Compose for Desktop (SkSL)
Navigation 3 (Runtime & UI)                              Ventana con DWM Oscuro Nativo
--------------------------------------------------      ---------------------------
                       │                                              │
                       ▼                                              ▼
┌──────────────────────────────────────────────┐        ┌───────────────────────────┐
│              CAPA DE VIEWMODELS              │        │       DESKTOP STATE       │
│ MainViewModel · PlayerViewModel              │        │ PlayerState · ThemeState  │
│ LibraryViewModel · YouTubeViewModel          │        │ LibraryState · LyricsState│
└──────────────────────┬───────────────────────┘        └─────────────┬─────────────┘
                       │                                              │
                       ▼                                              ▼
┌──────────────────────────────────────────────┐        ┌───────────────────────────┐
│         MOTOR MULTIMEDIA Y REPRODUCCIÓN      │        │      MOTOR DE AUDIO PC    │
│ MusicPlayerManager (Singleton)               │        │ AudioPlayer               │
│ - IFrame-first + Fallback a ExoPlayer/Media3 │        │ - JavaFX Media + libVLC   │
│ - PlaybackService (Android Auto / Notif.)    │        │ - JCEF Chromium (YouTube) │
│ - Suite DSP: -14 LUFS, Ecualizador, Fade     │        │ - SMTC, Discord RPC, Tray │
└──────────────────────┬───────────────────────┘        └─────────────┬─────────────┘
                       │                                              │
                       └──────────────┬───────────────────────────────┘
                                      ▼
                       ┌──────────────────────────────┐
                       │     MÓDULO :shared (KMP)     │
                       │ LrcParser · StatsSync (JSON) │
                       └──────────────┬───────────────┘
                                      ▼
┌──────────────────────────────────────────────┐        ┌───────────────────────────┐
│                CAPA DE DATOS                 │        │      DATOS DE PC          │
│ - Room Database v9 (cypher_room.db)          │        │ - %APPDATA%\Cypher Desktop│
│ - Scoped Storage (MicroSD / .nomedia)        │        │   library.json (Local)    │
│ - LyricsStore (LRCLIB caché persistente)     │        │ - Cypher Connect (LAN)    │
│ - Cypher Connect (LAN) + .cypherpack / ZIP   │        │ - .cypherpack / ZIP + QR  │
└──────────────────────────────────────────────┘        └───────────────────────────┘
```

---

## 4. Instrucciones de Compilación y Entorno

### Requisitos del Sistema
- **Java:** JDK 17 o superior (Adoptium Temurin 17 recomendado).
- **Android SDK:** `compileSdk 36`, `targetSdk 36`, `minSdk 29`.
- **Windows:** Windows 10/11 para compilar o ejecutar Cypher PC.

### Compilar Android (APK)
```powershell
# Compilación de la variante release
.\gradlew.bat :app:assembleRelease

# Compilación de depuración
.\gradlew.bat :app:assembleDebug

# Despliegue en dispositivo por ADB
adb install -r app\build\outputs\apk\release\app-arm64-v8a-release.apk
```

*Nota:* Las compilaciones de release se firman mediante el keystore configurado en `keystore.properties` (ignorado por Git). Para compilar una variante de depuración sin credenciales de firma de producción, utiliza `:app:assembleDebug`.

### Verificación de Artefactos Publicados
```bash
sha256sum -c SHA256SUMS.txt
```

### Compilar Cypher PC (Desktop)
```powershell
cd desktop

# Ejecutar localmente
.\gradlew.bat run

# Ejecutar tests unitarios
.\gradlew.bat test

# Generar instalador MSI
.\gradlew.bat packageMsi

# Generar versión portable (build\dist\CypherMusic-1.7.0-windows-portable.zip)
.\gradlew.bat packagePortable
```

### Web Oficial (`web/`)
La landing page estática se encuentra en `web/` (`index.html`, `styles.css`, `script.js` y `assets/`) y se despliega automáticamente en **GitHub Pages** (`https://itsbatt.github.io/Cypher/`) mediante el flujo `.github/workflows/pages.yml` cuando hay cambios en `web/**`.

---

## 5. Detalle Funcional, Red y Módulos Complementarios

### 📱 Capacidades Técnicas en Android (v1.7.2)
- **Perfiles de artista y discografía:** Consulta de perfiles de YouTube Music (oyentes mensuales, suscriptores, biografía, top canciones con duración real, álbumes/singles clicables, artistas relacionados *"A los fans también les gusta"* y guardado directo de álbumes completos en playlists).
- **Motor híbrido de streaming y local:** Reproducción local sin pérdidas (FLAC, WAV, ALAC, MP3, AAC, Ogg Opus) y streaming desacoplado (`StreamResolver`) con InnerTube, DoH y fallback mediante proxies (Piped / Invidious) ante bloqueos de red o HTTP 403.
- **Suite de Audio DSP y Crossfade:** Normalización calibrada a -14 LUFS (`LoudnessEnhancer`), ecualizador de 5 bandas, *Bass Boost*, crossfade configurable (0–10 s) y temporizador de sueño con rampa *fade-out* de 30 s.
- **Gestos, accesos y cola:** Deslizar hacia la derecha para añadir a la cola, deslizar hacia abajo desde la mitad superior del reproductor para cerrarlo, reordenación mediante *long-press drag* y atajos dinámicos desde el lanzador.
- **Almacenamiento, respaldos y actualizaciones:** Descargas aisladas en memoria interna o MicroSD con marcador `.nomedia`, exportación/importación ZIP (playlists, favoritos, ajustes de proxy y letras) compatible con Cypher PC, migración desde Spotify (ZIP, CSV/JSON o enlace público) y auto-updater contra GitHub Releases con verificación criptográfica.

### 💻 Capacidades Técnicas en Escritorio (Cypher PC v1.7.0)
- **Perfiles, discografía y radio:** Fichas completas de artista desde YouTube Music, autoplay infinito y generación dinámica de radio (Mix / Start Radio) con InnerTube.
- **Ventana, Dock y Atajos:** Marco sin bordes con *Aero Snap*, teñido automático de toda la UI a partir del color acento, dock inferior adaptable, modo pantalla completa inmersivo / karaoke (`F11`) y atajos completos (`Espacio`, `←`/`→`, `Shift+←`/`→`, `↑`/`↓`, `M`, `Ctrl+K`, `Enter`).
- **Audio DSP y Cypher Connect:** Ecualizador nativo de 10 bandas, crossfade y gapless, temporizador de apagado con *fade-out*, y control remoto Wi-Fi/LAN mediante QR o detección local.
- **Integración con Windows:** Instalador MSI por usuario con auto-updater, versión portable offline con Java y Chromium (JCEF) embebido, formato `.cypherpack` con asociación de doble clic, Discord Rich Presence nativo (Win32 RPC sin DLLs externas) y bandeja del sistema (*System Tray*).

### 📚 Índice de Documentación Adicional
- 🌐 **[Web oficial de Cypher](https://itsbatt.github.io/Cypher/)** ([`web/index.html`](../web/index.html)) — Sitio web público con descargas, capturas y preguntas frecuentes.
- [`desktop/README.md`](../desktop/README.md) — Guía de compilación, pruebas y empaquetado de Cypher PC.
- [`desktop/docs/ARQUITECTURA.md`](../desktop/docs/ARQUITECTURA.md) — Arquitectura interna del cliente de escritorio.
- [`desktop/docs/SINCRONIZACION.md`](../desktop/docs/SINCRONIZACION.md) — Cypher Connect (LAN), paquetes `.cypherpack` y sincronización YouTube Music.
- [`docs/releases/`](releases/) — Notas de versión detalladas de cada lanzamiento publicado (Android y PC).
- [`docs/liquid-glass/`](liquid-glass/) — Especificaciones técnicas de los shaders AGSL/SkSL.

---

## 6. Licencia

Cypher es software libre publicado bajo la **GNU General Public License v3.0**. Consulta el archivo `LICENSE` para los términos legales completos.
