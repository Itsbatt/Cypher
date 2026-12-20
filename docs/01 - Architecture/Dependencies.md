---
type: architecture
scope: dependencies
status: verified
created: 2026-12-18
updated: 2026-12-19
---

# Dependencies

> Inventario verificado en `gradle/libs.versions.toml`, `app/build.gradle.kts`, `desktop/build.gradle.kts` y `shared/build.gradle.kts`.

---

## 1. Versiones Base (`gradle/libs.versions.toml`)

| Componente | Versión |
|---|---|
| Android Gradle Plugin (AGP) | `9.0.1` |
| Kotlin | `2.3.20` |
| Compose Multiplatform | `1.10.1` |
| AndroidX Compose BOM | `2026.03.01` |
| KSP | `2.3.5` |
| Room | `2.7.1` |
| AndroidX Media3 | `1.11.1` |
| OkHttp | `4.12.0` |
| Coil | `2.7.0` |
| Coroutines | `1.10.2` (Android) / `kotlinx-coroutines-swing:1.9.0` (PC) |

---

## 2. Dependencias Clave de `:app` (Android)

- **Audio y Media:** `media3-*` (`1.11.1`), `com.pierfrancescosoffritti.androidyoutubeplayer:core:13.1.0`, `io.github.junkfood02.youtubedl-android:library:0.18.1` + `ffmpeg:0.18.1`.
- **Persistencia y Seguridad:** `androidx-room-runtime/ktx/compiler` (`2.7.1`), `androidx.security:security-crypto:1.1.0`.
- **QR y Utilidades:** `com.google.zxing:core:3.5.3`, `com.google.android.gms:play-services-code-scanner:16.1.0`, `androidx.palette:palette-ktx:1.0.0`, `com.google.guava:guava:33.3.1-android`.
- **Testing:** `junit:4.13.2`, `kotlinx-coroutines-test:1.10.2`, `org.robolectric:robolectric:4.14.1`, `org.json:json:20240303`, `androidx.room:room-testing`, `espresso-core:3.7.0`.

---

## 3. Dependencias Clave de `:desktop` (Windows)

- **Audio / Vídeo:** `org.openjfx:javafx-{base,graphics,media}:21.0.5:win`, `uk.co.caprica:vlcj:4.8.2`, `me.friwi:jcefmaven:122.1.10` (+ `jcef-natives-windows-amd64` extraído en build).
- **Nativo Windows y Metadatos:** `net.java.dev.jna:jna:5.14.0` + `jna-platform:5.14.0`, `net.jthink:jaudiotagger:3.0.1`, `com.google.zxing:core:3.5.3`.
- **Serialización:** `org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3` (también `api(...)` en `:shared`).

---

## Enlaces Relacionados

- [[General Architecture]]
- [[Android Architecture]]
- [[PC Architecture]]
