# CI / CD (GitHub Actions)

Los flujos de integración continua están activos en `.github/workflows/`:

| Workflow | Archivo | Qué ejecuta |
|---|---|---|
| **Android CI & Release** | [`.github/workflows/android.yml`](../.github/workflows/android.yml) | `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleRelease`, firma de APKs y subida con `SHA256SUMS.txt` en tags `v*`. |
| **Desktop CI & Release** | [`.github/workflows/desktop.yml`](../.github/workflows/desktop.yml) | Tests de `:desktop` y `:shared`, empaquetado MSI y ZIP portable en Windows, y publicación en tags `pc-v*`. |
| **Web (GitHub Pages)** | [`.github/workflows/pages.yml`](../.github/workflows/pages.yml) | Despliegue automático de `web/` en GitHub Pages (`https://itsbatt.github.io/Cypher/`). |

## Secretos de firma (Android)

Para firmar los APK de release en CI se utilizan los secretos del repositorio:
- `CYPHER_KEYSTORE_BASE64`
- `CYPHER_KEYSTORE_PASSWORD`
- `CYPHER_KEY_ALIAS`
- `CYPHER_KEY_PASSWORD`

Sin estos secretos, las compilaciones de verificación siguen ejecutándose pero no publican binarios firmados.
