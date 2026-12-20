---
type: feature
status: implemented
created: 2026-12-18
updated: 2026-12-18
platforms: [android, desktop]
---

# Remote Control (Cypher Connect)

> Control remoto bidireccional, *handoff* de reproducción y sincronización por red local entre Android y Windows.

---

## 1. Componentes

- **PC (`connect/ConnectServer.kt`, `ui/ConnectServerDialog.kt`):** Servidor HTTP/LAN local con código QR de emparejamiento.
- **Android (`playback/CypherConnectManager.kt`, `playback/RemoteMediaPlayer.kt`, `playback/RemoteStatusParser.kt`, `ui/components/CypherRemoteSheet.kt`):** Cliente de control y sesión multimedia remota.

## 2. Capacidades Verificadas

- **Mando remoto desde Android:** Controla reproducción, pausa, siguiente/anterior, volumen y cola del PC desde la app, la notificación de Android, la pantalla de bloqueo y auriculares Bluetooth (`v1.6.7`).
- **Handoff bidireccional:** Transferencia de la pista actual, posición y cola entre Android y PC.
- **Unificación de estadísticas:** El PC envía sus escuchas al teléfono (`CypherConnectManager.kt`), donde se unifican mediante `StatsSync` (`:shared`).
- **Integración Windows:** `SmtcBridge.kt` (`cypher-smtc.exe`) y `GlobalHotkeys.kt` reflejan el estado en el sistema operativo.

## Enlaces Relacionados

- [[Cloud Sync]] · [[PC Architecture]] · [[Media3 and ExoPlayer]]
