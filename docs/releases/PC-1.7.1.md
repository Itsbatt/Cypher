# Cypher PC v1.7.1 — Surface Blur en menús, optimización de memoria y recomendaciones

- **Surface Blur (`cypherGlass`) completo en menús y paneles:** Eliminado el fondo opaco `CypherColors.Surface` que ocultaba el shader en el menú contextual de 3 puntos (`TrackContextMenu`), y aplicado `.cypherGlass(...)` al panel lateral derecho (`RightPanel` / pestaña `COLA`), al panel flotante de cola, a `ConnectServerDialog` y a los menús desplegables de perfil y temporizador (`ExpandedPlayer`).
- **Transición de cierre del reproductor ampliado:** Sincronizado `slideOutVertically` con `fadeOut(tween(220ms))` en `App.kt`.
- **Rendimiento en segundo plano:** Liberación de memoria de UI y carátulas al ocultar la ventana en la bandeja del sistema (`ArtworkStore`) y caché de portadas en `SmtcBridge`.
- **Paridad con Android (`:shared`):** Integrados `RecommendationDiversifier` en `AppState.extendWithAutoplay` y el recorte 1:1 de foto de perfil (`DesktopAvatarCropDialog.kt` + `AvatarCropMath`).
