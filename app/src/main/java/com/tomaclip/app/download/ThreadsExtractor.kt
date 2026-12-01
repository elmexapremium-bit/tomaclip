package com.tomaclip.app.download

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * yt-dlp no es compatible con Threads, así que la publicación se abre en un
 * navegador invisible (igual que si la vieras en Chrome) y se busca el vídeo en la página.
 */
object ThreadsExtractor {

    fun handles(url: String): Boolean {
        val host = runCatching { android.net.Uri.parse(url).host.orEmpty() }.getOrDefault("")
        return host.endsWith("threads.net") || host.endsWith("threads.com")
    }

    private const val SCRIPT = """
(function(){
  var out = {videos: [], title: '', desc: '', thumb: ''};
  try {
    document.querySelectorAll('video').forEach(function(v){
      var s = v.currentSrc || v.src;
      if (s && s.indexOf('http') === 0) out.videos.push(s);
    });
    var html = document.documentElement.innerHTML;
    var re = /"video_versions":\[\{[^\]]*?"url":"(.*?)"/g, m;
    while ((m = re.exec(html)) !== null) {
      try { out.videos.push(JSON.parse('"' + m[1] + '"')); } catch (e) {}
    }
    var meta = function(p){ var e = document.querySelector('meta[property="' + p + '"]'); return e ? e.content : ''; };
    out.title = meta('og:title') || document.title;
    out.desc = meta('og:description');
    out.thumb = meta('og:image');
  } catch (e) {}
  return JSON.stringify(out);
})()
"""

    suspend fun extract(context: Context, url: String): MediaInfo = withContext(Dispatchers.Main) {
        val json = loadAndScan(context.applicationContext, url)
        val videos = json.optJSONArray("videos")
        val video = (0 until (videos?.length() ?: 0))
            .map { videos!!.getString(it) }
            .firstOrNull { it.startsWith("http") }
            ?: throw IllegalStateException(
                "No he encontrado ningún vídeo en esta publicación de Threads (puede que sea solo texto o fotos)."
            )

        // og:title suele ser "Nombre (@usuario) en Threads"
        val ogTitle = json.optString("title")
        val user = Regex("""\(@([^)]+)\)""").find(ogTitle)?.groupValues?.get(1)
        val desc = json.optString("desc").replace(Regex("\\s+"), " ").trim()
        val title = when {
            desc.isNotBlank() -> desc.take(90)
            user != null -> "Threads de @$user"
            else -> "Vídeo de Threads"
        }

        MediaInfo(
            url = video,
            title = title,
            thumbnail = json.optString("thumb").takeIf { it.startsWith("http") },
            uploader = user?.let { "@$it" },
            site = "Threads",
            durationSec = 0,
            heights = emptyList(),
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun loadAndScan(context: Context, url: String): JSONObject =
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            val web = WebView(context)
            var attempts = 0
            var scanning = false
            var finished = false

            fun finish(result: Result<JSONObject>) {
                if (finished) return
                finished = true
                handler.removeCallbacksAndMessages(null)
                web.stopLoading()
                web.destroy()
                if (cont.isActive) result.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
            }

            fun scan() {
                if (finished) return
                web.evaluateJavascript(SCRIPT) { raw ->
                    val obj = runCatching {
                        JSONObject(JSONTokener(raw).nextValue() as String)
                    }.getOrNull()
                    val hasVideo = (obj?.optJSONArray("videos")?.length() ?: 0) > 0
                    attempts++
                    when {
                        hasVideo -> finish(Result.success(obj!!))
                        attempts >= 16 -> finish(Result.success(obj ?: JSONObject()))
                        else -> handler.postDelayed({ scan() }, 750)
                    }
                }
            }

            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.settings.mediaPlaybackRequiresUserGesture = true
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                    if (!scanning) {
                        scanning = true
                        handler.postDelayed({ scan() }, 600)
                    }
                }
            }
            // Límite total por si la página nunca termina de cargar
            handler.postDelayed({
                if (!finished) web.evaluateJavascript(SCRIPT) { raw ->
                    val obj = runCatching { JSONObject(JSONTokener(raw).nextValue() as String) }.getOrNull()
                    finish(Result.success(obj ?: JSONObject()))
                }
            }, 20_000)

            cont.invokeOnCancellation { handler.post { finish(Result.failure(it ?: Exception("cancelado"))) } }
            web.loadUrl(url)
        }
}
