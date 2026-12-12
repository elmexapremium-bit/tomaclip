package com.tomaclip.app.download

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class MediaInfo(
    val url: String,
    val title: String,
    val thumbnail: String?,
    val uploader: String?,
    val site: String?,
    val durationSec: Int,
    val heights: List<Int>,   // resoluciones de vídeo disponibles, de mayor a menor
    val images: List<String> = emptyList(),   // publicaciones de solo foto
) {
    val isPhoto get() = images.isNotEmpty()
}

/** Error definitivo: no tiene sentido probar el plan B de imágenes. */
class FinalError(message: String) : Exception(message)

/** Envoltorio sencillo alrededor de yt-dlp. */
object Ytdl {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var initJob: Deferred<Unit>? = null

    @Synchronized
    fun init(context: Context) {
        val current = initJob
        if (current != null && !current.isCancelled) return  // si falló, se reintenta
        val app = context.applicationContext
        initJob = scope.async {
            YoutubeDL.getInstance().init(app)
            FFmpeg.getInstance().init(app)
        }
    }

    suspend fun ready(context: Context) {
        init(context)
        initJob!!.await()
    }

    suspend fun fetchInfo(context: Context, url: String): MediaInfo = withContext(Dispatchers.IO) {
        ready(context)
        val request = YoutubeDLRequest(url).apply {
            addOption("--dump-single-json")
            addOption("--no-playlist")
            addOption("--skip-download")
            addOption("--flat-playlist")
            addOption("--socket-timeout", "20")
        }
        // Si el usuario cierra la tarjeta, se para el análisis en vez de dejarlo corriendo.
        val processId = "info-" + System.nanoTime()
        val response = coroutineScope {
            val killer = launch {
                try { awaitCancellation() } finally { YoutubeDL.getInstance().destroyProcessById(processId) }
            }
            try {
                runInterruptible { YoutubeDL.getInstance().execute(request, processId = processId) }
            } finally {
                killer.cancel()
            }
        }
        val json = JSONObject(response.out.trim().lines().last { it.startsWith("{") })
        if (json.optString("_type") == "playlist") {
            throw FinalError("Es una lista de reproducción. De momento comparte o pega un vídeo suelto.")
        }

        val heights = mutableSetOf<Int>()
        json.optJSONArray("formats")?.let { formats ->
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val vcodec = f.optString("vcodec", "")
                val h = f.optInt("height", 0)
                val w = f.optInt("width", 0)
                // yt-dlp mide la resolución por el lado más corto (sirve para vídeos verticales)
                val res = if (w > 0) minOf(w, h) else h
                if (res > 0 && vcodec != "none") heights += res
            }
        }
        if (heights.isEmpty()) json.optInt("height", 0).takeIf { it > 0 }?.let { heights += it }

        MediaInfo(
            url = url,
            title = json.optString("title").ifBlank { "Sin título" },
            thumbnail = json.optString("thumbnail").takeIf { it.startsWith("http") },
            uploader = (json.optString("uploader").takeIf { it.isNotBlank() && it != "null" }
                ?: json.optString("channel").takeIf { it.isNotBlank() && it != "null" }),
            site = json.optString("extractor_key").takeIf { it.isNotBlank() && it != "null" },
            durationSec = json.optDouble("duration", 0.0).let { if (it.isNaN()) 0 else it.toInt() },
            heights = heights.sortedDescending(),
        )
    }

    /** Actualiza yt-dlp a la última versión estable. Devuelve true si se ha actualizado. */
    suspend fun update(context: Context): Boolean = withContext(Dispatchers.IO) {
        ready(context)
        val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext)
        status == YoutubeDL.UpdateStatus.DONE
    }

    suspend fun version(context: Context): String? = withContext(Dispatchers.IO) {
        runCatching {
            ready(context)
            YoutubeDL.getInstance().version(context.applicationContext)
        }.getOrNull()
    }

    fun isNetworkError(t: Throwable): Boolean {
        val msg = t.message.orEmpty()
        return t is java.net.UnknownHostException || t is java.net.SocketTimeoutException ||
            msg.contains("Unable to resolve host", true) || msg.contains("Failed to resolve", true) ||
            msg.contains("timed out", true) || msg.contains("Network is unreachable", true)
    }

    /** Convierte los errores de yt-dlp en un mensaje corto y entendible. */
    fun friendlyError(t: Throwable): String {
        val msg = t.message.orEmpty()
        val line = msg.lines().lastOrNull { it.contains("ERROR") }?.substringAfter("ERROR:")?.trim()
        return when {
            msg.contains("Unsupported URL", true) -> "Este enlace no es compatible."
            msg.contains("login", true) || msg.contains("cookies", true) ->
                "Este contenido es privado o necesita iniciar sesión."
            isNetworkError(t) -> "Sin conexión o la web no responde. Prueba otra vez."
            !line.isNullOrBlank() -> line.take(200)
            msg.isNotBlank() -> msg.lines().first().take(200)
            else -> "Algo ha fallado."
        }
    }
}
