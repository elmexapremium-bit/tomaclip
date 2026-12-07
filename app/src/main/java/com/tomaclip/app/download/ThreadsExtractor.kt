package com.tomaclip.app.download

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * yt-dlp no es compatible con Threads. Se resuelve el enlace hasta la publicación,
 * se abre su versión "embed" (pública, sin iniciar sesión) en un navegador invisible
 * y se busca el vídeo (o las fotos) en la página. Si no aparece, se prueba la página normal.
 */
object ThreadsExtractor {

    private val POST_RE = Regex("""/(@[\w.\-]+)/post/([\w\-]+)""")

    fun handles(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        return host.endsWith("threads.net") || host.endsWith("threads.com")
    }

    private val SCRIPT = """
(function(){
  ${PageScanner.JS_HELPERS}
  var out = {videos: [], images: [], domImages: [], title: '', desc: '', thumb: '', doc: document.title,
             hasVideoKey: false, hasVideoEl: false};
  try {
    document.querySelectorAll('video, video source').forEach(function(v){
      var s = v.currentSrc || v.src;
      if (s && s.indexOf('http') === 0) out.videos.push(s);
    });
    out.hasVideoEl = !!document.querySelector('video');
    var html = document.documentElement.innerHTML;
    var dec = function(s){ try { return JSON.parse('"' + s + '"'); } catch (e) { return ''; } };
    var re = /"video_versions":\[\{[^\]]*?"url":"(.*?)"/g, m;
    while ((m = re.exec(html)) !== null) out.videos.push(dec(m[1]));
    var re2 = /"(https:\\\/\\\/[^"]+?\.mp4[^"]*?)"/g;
    while ((m = re2.exec(html)) !== null) out.videos.push(dec(m[1]));
    var re3 = /(https:\/\/[^"'\s<>]+?\.mp4[^"'\s<>]*)/g;
    while ((m = re3.exec(html)) !== null) out.videos.push(m[1].replace(/&amp;/g, '&'));
    out.hasVideoKey = /video_versions\\*"\s*:\s*\[\s*\{/.test(html);

    out.images = tcAll(/image_versions2\\*"\s*:\s*\{\s*\\*"candidates\\*"\s*:\s*\[\s*\{[^\]]*?\\*"url\\*"\s*:\s*\\*"(.*?)\\*"/g, html);
    document.querySelectorAll('img').forEach(function(i){
      var s = i.currentSrc || i.src;
      if (s && s.indexOf('http') === 0 && i.naturalWidth >= 480 && i.naturalHeight >= 240) out.domImages.push(s);
    });
    out.title = tcMeta('og:title');
    out.desc = tcMeta('og:description');
    out.thumb = tcMeta('og:image');
  } catch (e) {}
  out.videos = out.videos.filter(function(v){ return v && v.indexOf('http') === 0; });
  return JSON.stringify(out);
})()
"""

    private fun noVideoHere(j: JSONObject) = !j.optBoolean("hasVideoKey") && !j.optBoolean("hasVideoEl")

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
        var video: JSONObject? = null
        var photos: List<String>? = null
        for (candidate in candidates) {
            val json = PageScanner.scan(context, candidate, SCRIPT) { j, attempt ->
                j.strings("videos").isNotEmpty() ||
                    (attempt >= 3 && noVideoHere(j) &&
                        (j.strings("images").isNotEmpty() || j.strings("domImages").isNotEmpty()))
            }
            if (meta == null || json.optString("desc").isNotBlank()) meta = json
            if (json.strings("videos").isNotEmpty()) {
                video = json
                break
            }
            if (noVideoHere(json)) {
                // En el embed solo está esta publicación; en la página completa también hay respuestas.
                val imgs = if (candidate.endsWith("/embed")) {
                    json.strings("images") + json.strings("domImages")
                } else {
                    json.strings("images").take(1)
                }
                if (imgs.isNotEmpty()) {
                    photos = ImageExtractor.dedupe(imgs)
                    break
                }
            }
        }

        if (video == null && photos == null) {
            throw IllegalStateException(
                buildString {
                    append("No he encontrado vídeo ni fotos en esta publicación de Threads.")
                    val doc = meta?.optString("doc").orEmpty()
                    if (doc.isNotBlank()) append("\n(La página mostró: ${doc.take(60)})")
                }
            )
        }

        // Los metadatos pueden venir mejor en la página normal que en el embed
        val info = meta ?: JSONObject()
        val ogTitle = info.optString("title")
        val user = post?.first?.removePrefix("@")
            ?: Regex("""\(@([^)]+)\)""").find(ogTitle)?.groupValues?.get(1)
        val desc = info.optString("desc").replace(Regex("\\s+"), " ").trim()
        val title = when {
            desc.isNotBlank() -> desc.take(90)
            user != null -> "Threads de @$user"
            else -> "Publicación de Threads"
        }
        val thumb = info.optString("thumb").takeIf { it.startsWith("http") }

        return MediaInfo(
            url = video?.strings("videos")?.first() ?: url,
            title = title,
            thumbnail = if (photos != null) photos.first() else thumb,
            uploader = user?.let { "@$it" },
            site = "Threads",
            durationSec = 0,
            heights = emptyList(),
            images = photos.orEmpty(),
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
                    setRequestProperty("User-Agent", PageScanner.DESKTOP_UA)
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
}
