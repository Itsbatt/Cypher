# Informe de Auditoría y Propuesta de Mejora: Cypher (Android & PC)

Este documento contiene una revisión exhaustiva del proyecto Meloflow (Cypher), identificando componentes obsoletos, áreas de mejora arquitectónica y funcionalidades pendientes para alcanzar la paridad total entre plataformas.

---

## 1. 🗑️ Cosas que se deberían QUITAR

### **Código y Carpetas Obsoletas**
*   **`experimental/supabase`**: Este módulo está marcado como retirado desde la v1.5.0. Mantiene dependencias y archivos que ya no se usan en el flujo actual "local-first". Eliminarlo reducirá el ruido en el repositorio.
*   **Archivos `.tmp` y `.gradle` persistentes**: Hay varias carpetas temporales (`.tmp`, `.kotlin`, `.gradle`) que parecen haberse colado en el control de versiones o que no se limpian correctamente. Asegurar un `.gitignore` más estricto.
*   **Lógica de "God Object" en `MainViewModel.kt` (Android)**: Con casi 2,000 líneas, este ViewModel gestiona demasiadas responsabilidades (reproducción, búsqueda, backups, tema, Spotify, YouTube). Se debería fragmentar en `UseCases` o ViewModels más granulares.

### **Redundancias de Dependencias**
*   **Revisión de `libs.versions.toml`**: La versión de Kotlin está fijada en `2.3.20`. A menos que sea una versión de desarrollo muy específica, debería normalizarse a una versión estable (ej. `2.1.0`) para evitar comportamientos inesperados en el compilador de Compose.

---

## 2. 🛠️ Cosas que se deberían CAMBIAR / REFACTORIZAR

### **Arquitectura Multiplataforma (KMP)**
*   **Compartición de Código**: Actualmente, `app` y `desktop` duplican mucha lógica (ej. `SpotifyImporter.kt`, modelos de `Track`, lógica de `LRCLIB`).
    *   *Propuesta*: Crear un módulo `common` o `core` usando **Kotlin Multiplatform** para compartir modelos, repositorios y lógica de red. Esto evitaría errores de desincronización entre el móvil y el PC.
*   **Unificación de Shaders**: Android usa AGSL y Desktop usa SkSL. Aunque son similares, la lógica de animación y parámetros (`LiquidGlassConfig`) debería estar centralizada para que el "look & feel" sea idéntico.

### **Motor de Audio en Desktop**
*   **De JavaFX a algo más robusto**: El uso de `JavaFX Media` en Desktop es limitado en comparación con `Media3/ExoPlayer` en Android.
    *   *Propuesta*: Explorar el uso de bibliotecas como `VLCJ` o implementaciones nativas que permitan un control más fino sobre el DSP (ecualizador, normalización) y soporten más formatos sin depender del sistema operativo.

### **Navegación y Estado**
*   **`androidx.navigation3`**: El proyecto está usando una versión extremadamente temprana de Navigation 3. Es potente, pero la documentación y estabilidad aún están evolucionando. Considerar si aporta valor real frente a Navigation 2.8+ con Type-Safety.

---

## 3. ➕ Cosas que FALTAN (Roadmap de Paridad)

### **Funcionalidades en Desktop (Paridad con Android)**
*   **Importador de Spotify**: Android ya lo tiene, pero Desktop carece de esta vía de entrada de usuarios.
*   **Cypher Connect (QR Sharing)**: Implementar el escáner y generador de QR en Desktop para permitir la transferencia de playlists P2P de forma fluida.
*   **Temporizador de Sueño con Fade-out**: Android ya tiene el fundido de 30 segundos; Desktop debería imitar este comportamiento para sesiones de escucha nocturna.
*   **Letras Personalizadas**: Permitir el editor de letras y las tarjetas de letras (estilo historias) que tanto éxito tienen en la versión móvil.

### **Mejoras en Android**
*   **Soporte de Predictive Back (Android 14+)**: Implementar el gesto de retroceso predictivo para una navegación más fluida y moderna.
*   **Edge-to-Edge Refinado**: Asegurar que todos los componentes (especialmente los modales de letras y cola) respeten las barras del sistema de forma impecable en Android 15.

### **Nuevas Ideas / Funcionalidades Globales**
*   **Sincronización E2EE Opcional**: Aunque la filosofía es local, una sincronización cifrada de extremo a extremo (usando WebDAV o un backend simple) para favoritos y estadísticas sería una gran ventaja para usuarios con múltiples dispositivos.
*   **Soporte de Podcasts / RSS**: Expandir la resiliencia de streaming para soportar fuentes RSS de podcasts, unificando toda la escucha en una sola app.
*   **Widget de Escritorio (Windows)**: Un widget nativo o una barra de herramientas en la barra de tareas para controlar la música sin abrir la ventana de Cypher.

---
*Informe generado automáticamente por Gemini CLI el 9 de diciembre de 2026.*
