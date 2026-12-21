---
type: feature
status: implemented
created: 2026-12-18
updated: 2026-12-21
platforms: [android, desktop]
---

# Remote Control (Cypher Connect)

> Control remoto bidireccional completo (estilo Spotify Connect), *handoff* de reproducción y sincronización por red local entre Android y Windows.

---

## 1. Componentes

- **PC (`connect/ConnectServer.kt`, `app/AppState.kt`, `ui/ConnectServerDialog.kt`, `ui/App.kt`):** Servidor HTTP/LAN local con código QR, selector de dispositivos (*Este ordenador* ↔ *Móvil conectado*) y canal inverso en tiempo real (`/api/phone/status` + *long-poll* `/api/phone/commands`).
- **Android (`playback/CypherConnectManager.kt`, `playback/RemoteMediaPlayer.kt`, `playback/RemoteStatusParser.kt`, `ui/components/CypherDeviceSheet.kt`, `ui/components/CypherRemoteSheet.kt`):** Cliente de control remoto, publicador de estado local del teléfono y ejecutor instantáneo de órdenes desde el PC.

## 2. Capacidades Verificadas

- **Mando remoto Android → PC:** Controla reproducción, pausa, siguiente/anterior, volumen, *seek*, aleatorio, repetición, listas y cola del PC desde la app, notificación de Android, pantalla de bloqueo y auriculares Bluetooth.
- **Mando remoto PC → Android (Cypher Connect):** Desde el selector de dispositivos en el dock de Cypher PC (`ConnectServerDialog`), el usuario puede elegir el móvil conectado para controlar su reproducción, progreso, volumen, cola, aleatorio, repetición y lanzar canciones o listas desde la biblioteca/YouTube del PC directamente en el teléfono, con exclusión mutua automática entre ambos modos.
- **Handoff bidireccional:** Transferencia de la pista actual y posición en ambos sentidos (*Enviar actual al móvil* y *Traer del móvil al PC*).
- **Unificación de estadísticas:** El PC envía sus escuchas al teléfono (`CypherConnectManager.kt`), donde se unifican mediante `StatsSync` (`:shared`).
- **Integración Windows:** `SmtcBridge.kt` (`cypher-smtc.exe`) y `GlobalHotkeys.kt` reflejan el estado en el sistema operativo.

## Enlaces Relacionados

- [[Cloud Sync]] · [[PC Architecture]] · [[Media3 and ExoPlayer]]
