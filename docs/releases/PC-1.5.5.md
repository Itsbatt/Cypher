# Cypher PC v1.5.5

## Cypher Connect

- **Órdenes de reproducción exactas.** El servidor distingue «reproducir», «pausar» y «alternar».
  Antes las dos primeras invertían el estado, así que pedir reproducir mientras sonaba una canción
  la pausaba.
- **Listas del móvil con archivos locales.** Una lista del teléfono puede traer canciones sin vídeo
  de YouTube. El PC arranca las que ya lo tienen y busca las demás por título y artista, sin cambiar
  el orden ni el índice de la canción pedida.
- **Cola, aleatorio y repetido se publican al móvil**, que ahora los muestra igual que en el
  ordenador.
- **Menos bloqueos con el móvil conectado.** El servidor atiende ocho peticiones a la vez, así que
  preguntar el estado mientras se manda una orden ya no deja peticiones esperando. Al cerrar, el
  grupo de hilos se apaga del todo.
- **Añadir a la cola desde el móvil** sin cortar lo que está sonando.

## Estabilidad

- El módulo compartido se compila con Java 17, la misma versión que el resto. Antes podía salir con
  una versión más nueva y el PC fallaba al cargar letras y estadísticas
  (`UnsupportedClassVersionError`).

## Notas

- Compatible con Cypher Android 1.6.7. Las dos versiones se recomiendan juntas: el mando del móvil
  usa las órdenes nuevas del PC.
- La biblioteca y los ajustes se guardan en `%APPDATA%\Cypher` (instalador) o en `data\` junto al
  ejecutable (versión portable).
