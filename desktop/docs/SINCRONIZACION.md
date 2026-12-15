# Sincronización e Intercambio de Datos (Cypher PC ↔ Android)

Cypher sigue un modelo **100 % local-first**, sin servidor central ni cuentas en la nube propias. La sincronización entre **Cypher PC (`1.7.0`)** y **Cypher Android (`1.7.2`)** se realiza mediante tres vías complementarias:

---

## 1. Cypher Connect (Red local Wi-Fi / LAN)

- **Implementación:** `ConnectServer.kt` (PC) y `CypherConnectManager.kt` + `CypherRemoteSheet.kt` (Android).
- **Emparejamiento:** Código QR generado en PC (`Qr.kt` con ZXing) o detección directa en la red local.
- **Capacidades:**
  - **Mando remoto bidireccional:** Control de reproducción, volumen, cola y visualización de pista activa desde la notificación y pantalla de bloqueo de Android.
  - **Handoff ("Pasar reproducción"):** Transferencia inmediata de la pista en curso, posición exacta y cola entre móvil y PC.
  - **Sincronización de biblioteca y estadísticas:** Intercambio directo de playlists, favoritos y filas de escucha (`StatsSync` en `:shared`) entre dispositivos en la misma red.

---

## 2. Paquetes portátiles `.cypherpack` y respaldos ZIP

- **Implementación:** `CypherPack.kt` / `BackupImport.kt` (PC) y exportación/importación ZIP en Android.
- **Contenido:** Playlists (conservando orden y portadas), favoritos, letras cacheadas, estadísticas y preferencias.
- **Compatibilidad:** Bidireccional entre Android y Windows; en Windows `.cypherpack` cuenta con asociación de archivo para importación directa con doble clic.

---

## 3. YouTube Music y Spotify

- **YouTube Music:** `YouTubeMusicAccount.kt` y `YouTubeOAuth.kt` permiten sincronizar playlists paginadas y «Canciones que te gustan» directamente contra la cuenta del usuario, sin intermediarios.
- **Spotify:** `SpotifyImport.kt` importa exportaciones (ZIP/CSV/JSON) o enlaces públicos resolviendo y puntuando coincidencias con el mismo criterio que Android.
