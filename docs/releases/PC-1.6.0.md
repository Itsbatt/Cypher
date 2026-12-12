# Cypher PC v1.6.0

## YouTube Music

- **Tus listas se leen enteras.** La paginación sigue hasta el final y muestra cuántas canciones van llegando, así que una lista de 200 canciones se importa completa en vez de quedarse en la primera página.
- **«Canciones que te gustan» aparece en la biblioteca**, igual que en el móvil.
- **La sesión se renueva sola.** El permiso de Google dura una hora; si caduca a mitad de la sincronización, el PC pide un permiso nuevo en silencio. Si ya no es válido, lo dice y te pide volver a conectar, en lugar de mostrar una cuenta vacía.
- **Las canciones retiradas no desaparecen.** Una canción privada o borrada se queda en la lista marcada como no disponible.
- **Refrescar la biblioteca reemplaza la lista anterior**, sin mezclar resultados viejos ni perder la lista que estabas viendo.

## Importación de Spotify

- **Los títulos con adornos ya coinciden.** «Canción - Remastered 2011», «(feat. …)» o «Canción» encuentran la misma pista de tu biblioteca.
- **La búsqueda en YouTube usa el mismo criterio que el móvil.** Antes pedía un solo resultado y sin puntuarlo, así que de una lista de 99 canciones solo entraban unas pocas. Ahora pide ocho, prueba consultas más cortas cuando la primera no sirve, puntúa título, artista y duración, y elige la mejor.
- **La búsqueda empieza sola** al leer el CSV, sin tener que pulsar otro botón, y se puede parar en cualquier momento.
- **Nada de coincidencias inventadas.** Una canción solo entra si el artista también coincide; una toma en directo o un remix nunca sustituye al estudio.
- **Las listas largas se reconocen casi enteras.** Probado con búsquedas reales: 12 de 12 canciones conocidas encontradas.

## Actualizaciones

- Esta versión se detecta como actualización desde la 1.5.5 y aplica el MSI como siempre.

## Notas

- Compatible con Cypher Android 1.6.9.
- La biblioteca y los ajustes se guardan en `%APPDATA%\Cypher` (instalador) o en `data\` junto al ejecutable (versión portable).
