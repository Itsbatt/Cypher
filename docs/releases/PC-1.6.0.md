# Cypher PC v1.6.0

## YouTube Music

- **Tus listas se leen enteras.** La paginación sigue hasta el final y muestra cuántas canciones van llegando, así que una lista de 200 canciones se importa completa en vez de quedarse en la primera página.
- **«Canciones que te gustan» aparece en la biblioteca**, igual que en el móvil.
- **La sesión se renueva sola.** El permiso de Google dura una hora; si caduca a mitad de la sincronización, el PC pide un permiso nuevo en silencio. Si ya no es válido, lo dice y te pide volver a conectar, en lugar de mostrar una cuenta vacía.
- **Las canciones retiradas no desaparecen.** Una canción privada o borrada se queda en la lista marcada como no disponible.
- **Refrescar la biblioteca reemplaza la lista anterior**, sin mezclar resultados viejos ni perder la lista que estabas viendo.

## Importación de Spotify

- **Los títulos con adornos ya coinciden.** «Canción - Remastered 2011», «(feat. …)» o «Canción» encuentran la misma pista de tu biblioteca.
- **Las listas largas se reconocen casi enteras**, porque el título también coincide cuando una parte contiene a la otra.

## Actualizaciones

- Esta versión se detecta como actualización desde la 1.5.5 y aplica el MSI como siempre.

## Notas

- Compatible con Cypher Android 1.6.9.
- La biblioteca y los ajustes se guardan en `%APPDATA%\Cypher` (instalador) o en `data\` junto al ejecutable (versión portable).
