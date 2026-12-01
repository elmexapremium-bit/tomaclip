package com.tomaclip.app.download

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * yt-dlp no es compatible con Threads. Se resuelve el enlace hasta la publicación,
 * se abre su versión "embed" (pública, sin iniciar sesión) en un navegador invisible
 * y se busca el vídeo en la página. Si no aparece, se prueba la página normal.
 */
object ThreadsExtractor {

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    private val POST_RE = Regex("""/(@[\w.\-]+)/post/([\w\-]+)""")

    fun handles(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        return host.endsWith("threads.net") || host.endsWith("threads.com")
    }

    private const val SCRIPT = """
(function(){
  var out = {videos: [], title: '', desc: '', thumb: '', href: location.href, doc: document.title};
  try {
    document.querySelectorAll('video, video source').forEach(function(v){
      var s = v.currentSrc || v.src;
      if (s && s.indexOf('http') === 0) out.videos.push(s);
    });
    var html = document.documentElement.innerHTML;
    var dec = function(s){ try { return JSON.parse('"' + s + '"'); } catch (e) { return ''; } };
    var re = /"video_versions":\[\{[^\]]*?"url":"(.*?)"/g, m;
    while ((m = re.exec(html)) !== null) out.videos.push(dec(m[1]));
    var re2 = /"(https:\\\/\\\/[^"]+?\.mp4[^"]*?)"/g;
    while ((m = re2.exec(html)) !== null) out.videos.push(dec(m[1]));
    var re3 = /(https:\/\/[^"'\s<>]+?\.mp4[^"'\s<>]*)/g;
    while ((m = re3.exec(html)) !== null) out.videos.push(m[1].replace(/&amp;/g, '&'));
    var meta = function(p){ var e = document.querySelector('meta[property="' + p + '"]'); return e ? e.content : ''; };
    out.title = meta('og:title');
    out.desc = meta('og:description');
    out.thumb = meta('og:image');
  } catch (e) {}
  out.videos = out.videos.filter(function(v){ return v && v.indexOf('http') === 0; });
  return JSON.stringify(out);
})()
"""

    suspend fun extract(context: Context, url: String): MediaInfo {
        val post = withContext(Dispatchers.IO) { resolvePost(url) }
        val candidates = buildList {
            if (post != null) {
                add("https://www.threads.com/${post.first}/post/${post.second}/embed")
                add("https://www.threads.com/${post.first}/post/${post.second}")
            }
            add(url)
        }.distinct()

        var meta: JSONObject? = null
        var found: JSONObject? = null
        for (candidate in candidates) {
            val json = withContext(Dispatchers.Main) { loadAndScan(context.applicationContext, candidate) }
            if (meta == null || json.optString("desc").isNotBlank()) meta = json
            if ((json.optJSONArray("videos")?.length() ?: 0) > 0) {
                found = json
                break
            }
        }

        val json = found ?: throw IllegalStateException(
            buildString {
                append("No he encontrado ningún vídeo en esta publicación de Threads.")
                val doc = meta?.optString("doc").orEmpty()
                if (doc.isNotBlank()) append("\n(La página mostró: ${doc.take(60)})")
            }
        )
        val video = json.getJSONArray("videos").getString(0)

        // Los metadatos pueden venir mejor en la página normal que en el embed
        val info = if (json.optString("desc").isBlank() && meta != null) meta else json
        val ogTitle = info.optString("title")
        val user = post?.first?.removePrefix("@")
            ?: Regex("""\(@([^)]+)\)""").find(ogTitle)?.groupValues?.get(1)
        val desc = info.optString("desc").replace(Regex("\\s+"), " ").trim()
        val title = when {
            desc.isNotBlank() -> desc.take(90)
            user != null -> "Threads de @$user"
            else -> "Vídeo de Threads"
        }

        return MediaInfo(
            url = video,
            title = title,
            thumbnail = info.optString("thumb").takeIf { it.startsWith("http") }
                ?: json.optString("thumb").takeIf { it.startsWith("http") },
            uploader = user?.let { "@$it" },
            site = "Threads",
            durationSec = 0,
            heights = emptyList(),
        )
    }

    /** Sigue las redirecciones (enlaces /share/…) hasta encontrar /@usuario/post/CÓDIGO. */
    private fun resolvePost(url: String): Pair<String, String>? {
        findPost(url)?.let { return it }
        var current = url
        repeat(6) {
            val conn = runCatching {
                (URL(current).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("User-Agent", DESKTOP_UA)
                    setRequestProperty("Accept-Language", "es-ES,es;q=0.9")
                }
            }.getOrNull() ?: return null
            try {
                val code = runCatching { conn.responseCode }.getOrNull() ?: return null
                val location = conn.getHeaderField("Location")
                if (code in 300..399 && location != null) {
                    current = URL(URL(current), location).toString()
                    findPost(current)?.let { return it }
                } else {
                    // Sin redirección: buscar la publicación dentro de la página
                    val body = runCatching {
                        conn.inputStream.bufferedReader().use { r -> r.readText().take(400_000) }
                    }.getOrDefault("")
                    return findPost(body.replace("\\/", "/"))
                }
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun findPost(text: String): Pair<String, String>? {
        val decoded = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)
        val m = POST_RE.find(text) ?: POST_RE.find(decoded) ?: return null
        return m.groupValues[1] to m.groupValues[2]
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun loadAndScan(context: Context, url: String): JSONObject =
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            val web = WebView(context)
            var attempts = 0
            var scanning = false
            var finished = false

            fun parse(raw: String?): JSONObject? =
                runCatching { JSONObject(JSONTokener(raw).nextValue() as String) }.getOrNull()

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
                    val obj = parse(raw)
                    attempts++
                    when {
                        (obj?.optJSONArray("videos")?.length() ?: 0) > 0 -> finish(Result.success(obj!!))
                        attempts >= 12 -> finish(Result.success(obj ?: JSONObject()))
                        else -> handler.postDelayed({ scan() }, 700)
                    }
                }
            }

            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.settings.userAgentString = DESKTOP_UA
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                    if (!scanning) {
                        scanning = true
                        handler.postDelayed({ scan() }, 500)
                    }
                }
            }
            // Límite total por si la página nunca termina de cargar
            handler.postDelayed({
                if (!finished) web.evaluateJavascript(SCRIPT) { raw ->
                    finish(Result.success(parse(raw) ?: JSONObject()))
                }
            }, 15_000)

            cont.invokeOnCancellation { handler.post { finish(Result.failure(it ?: Exception("cancelado"))) } }
            web.loadUrl(url)
        }
}
