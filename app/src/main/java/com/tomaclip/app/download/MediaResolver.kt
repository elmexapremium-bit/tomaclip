package com.tomaclip.app.download

import android.content.Context
import kotlinx.coroutines.CancellationException

/** Decide qué extractor usar para un enlace y devuelve la información para descargarlo. */
object MediaResolver {

    suspend fun resolve(context: Context, link: String): MediaInfo = when {
        ImageExtractor.isDirectImage(link) -> ImageExtractor.direct(link)
        ThreadsExtractor.handles(link) -> ThreadsExtractor.extract(context, link)
        else -> try {
            Ytdl.fetchInfo(context, link)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (e is FinalError || Ytdl.isNetworkError(e)) throw e
            // yt-dlp no descarga fotos: plan B para publicaciones de solo imagen.
            ImageExtractor.extract(context, link) ?: throw e
        }
    }
}
