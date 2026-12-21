# Cypher v1.7.4 (Android)

**Fecha:** 2026-12-21 · **versionCode:** 38

## Novedades principales

- **Cypher Connect bidireccional (PC ↔ Móvil):** Ahora puedes controlar la reproducción de tu teléfono directamente desde Cypher PC (play/pausa, siguiente/anterior, progreso, volumen del móvil, cola, aleatorio, repetición y lanzamiento de pistas/listas), además de controlar el PC desde el móvil.
- **Color de Cypher Connect adaptado al tema:** Los indicadores activos de Connect ya no usan verde fijo, sino una variante más brillante y vibrante de tu propio color de acento.
- **Tema adaptativo con color personalizado:** Nuevo botón circular personalizado en Ajustes (paridad con Cypher PC) que adapta toda la interfaz (fondo, tarjetas, bordes, textos y *Liquid Glass*) calibrado por luminancia WCAG 2.1 y contraste automático `onAccent` en botones y chips.
- **Nuevos Ajustes organizados por categorías:** Se mantienen en portada **Perfil y Sesión Local** y **Estadísticas y Tiempo de Escucha**, y el resto se agrupa en 5 apartados limpios (*Personalización*, *Reproducción y Audio*, *Conectividad y Cuentas*, *Almacenamiento y Copias* y *Acerca de Cypher*).
- **Estabilidad en Android 15/16:** Corregido el cierre `ForegroundServiceDidNotStartInTimeException` en `PlaybackService` al iniciar sesión en pausa o en modo remoto, y limpieza de sufijos `:timestamp` en IDs de YouTube transferidos desde PC.
