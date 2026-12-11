# Cypher Android v1.6.7 (`versionCode 31`)

## Cypher Connect: el móvil es un mando completo del PC

- **La notificación y los botones de los auriculares controlan el PC.** Con el mando activo el
  teléfono publica en su sesión multimedia lo que suena en el ordenador: canción, artista, portada,
  posición y cola. Pausar, reproducir, siguiente y anterior desde la notificación, los auriculares
  Bluetooth o la pantalla de bloqueo llegan al PC.
- **«Enviar actual al PC» funciona a la primera.** La transferencia reintenta hasta tres veces con
  más margen, y deja registro de cada intento en el log.
- **«Traer del PC aquí» vuelve a sonar.** El móvil pide una URL de audio nueva de la canción en vez
  de reutilizar el identificador del vídeo, que YouTube rechazaba con un error 403. Si la URL falla,
  busca la canción por título y artista.
- **Panel «Cypher Remote» conectado.** El botón «Abrir controles del PC» del panel de dispositivos
  abre la hoja con barra de progreso, volumen, cola y listas del PC. Al pulsar una lista del
  ordenador, el PC la reproduce al momento.
- **Cola, aleatorio y repetido del PC** se leen con un analizador propio y se muestran como en el
  móvil, sin desajustes de índice al cambiar de canción.

## Estadísticas

- **Ajustes y Wrapped muestran los mismos totales.** Ajustes leía solo lo escuchado en el teléfono y
  Wrapped el resumen diario, que ya incluye lo sincronizado del PC. Ahora los dos leen el mismo
  resumen: el total de horas y de reproducciones coincide.

## Ajustes y detalles

- El texto «Quitar» de la lista de dispositivos ya no se corta.
- El botón de reproducir del mando envía una orden explícita de reproducción, así que no pausa una
  canción que ya estaba sonando en el PC.

## Pruebas

- 163 pruebas de Android, 114 del escritorio y 12 del módulo compartido: todas correctas.
- Probado en un Galaxy S22 con Android 16: sesión multimedia del PC, las dos transferencias, el panel
  de listas y los totales de Ajustes.
