# TomaClip

Descargador de vídeos y audio para Android, **sin anuncios, sin suscripciones y sin rastreo**.

- Pega un enlace o usa **Compartir → TomaClip** desde cualquier app.
- Vídeo en MP4 (eliges calidad) o solo audio en MP3.
- Guarda en `Películas/TomaClip` y `Música/TomaClip`.
- Tema claro, oscuro o el del sistema.
- Se actualiza sola:
  - el motor (yt-dlp) una vez al día, para seguir funcionando cuando las webs cambian;
  - la propia app, avisando cuando hay una versión nueva en las *Releases* de este repositorio.

## Cómo se publica una versión

Cada `push` a `main` hace que GitHub Actions compile el APK y lo publique como
*Release* `v1.0.N`. Las apps instaladas lo detectan y ofrecen actualizar.

> Para que la app pueda leer las Releases sin token, el repositorio tiene que ser **público**.

## Firma

Todas las versiones deben firmarse con la misma clave o Android no deja actualizar encima.
La clave no está en el repositorio: se guarda en los secretos de GitHub
(`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
Sin esos secretos el APK se compila (artefacto de la ejecución) pero no se publica.

## Tecnología

Kotlin, Jetpack Compose (Material 3), WorkManager y
[youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (yt-dlp + FFmpeg).
