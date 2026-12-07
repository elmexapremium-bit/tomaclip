package com.tomaclip.app.download

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Plan B para publicaciones de solo foto, que yt-dlp no descarga:
 * - X / Twitter: API pública de FxTwitter.
 * - Instagram: página "embed" pública (también saca el vídeo si yt-dlp no pudo).
 * - Cualquier otra web: la imagen principal de la página (og:image).
 * - Enlace directo a una imagen: se descarga tal cual.
 */
object ImageExtractor {

    private val IMG_EXT = Regex("""\.(jpe?g|png|webp|gif)$""", RegexOption.IGNORE_CASE)

    fun isDirectImage(url: String): Boolean =
        IMG_EXT.containsMatchIn(runCatching { Uri.parse(url).path.orEmpty() }.getOrDefault(""))

    fun direct(url: String): MediaInfo {
        val uri = Uri.parse(url)
        return MediaInfo(
            url = url,
            title = uri.lastPathSegment?.substringBeforeLast('.')?.take(80) ?: "Imagen",
            thumbnail = url,
            uploader = null,
            site = uri.host?.removePrefix("www."),
            durationSec = 0,
            heights = emptyList(),
            images = listOf(url),
        )
    }

    /** Quita repetidas: la misma foto suele aparecer en varios tamaños. */
    fun dedupe(urls: List<String>): List<String> =
        urls.filter { it.startsWith("http") }
            .distinctBy { runCatching { Uri.parse(it).lastPathSegment }.getOrNull() ?: it }

    /** Devuelve null si no encuentra nada. */
    suspend fun extract(context: Context, url: String): MediaInfo? {
        val host = runCatching { Uri.parse(url).host.orEmpty().lowercase() }.getOrDefault("")
        return runCatching {
            when {
                host.endsWith("x.com") || host.endsWith("twitter.com") ||
                    host.endsWith("fxtwitter.com") || host.endsWith("vxtwitter.com") -> fromX(url)
                host.endsWith("instagram.com") -> fromInstagram(context, url)
                else -> fromPage(context, url)
            }
        }.getOrNull()
    }

    // ───────────── X / Twitter ─────────────

    private suspend fun fromX(url: String): MediaInfo? = withContext(Dispatchers.IO) {
        val id = Regex("""/status(?:es)?/(\d+)""").find(url)?.groupValues?.get(1) ?: return@withContext null
        val conn = (URL("https://api.fxtwitter.com/status/$id").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "TomaClip")
        }
        if (conn.responseCode != 200) return@withContext null
        val tweet = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optJSONObject("tweet")
            ?: return@withContext null
        val photos = tweet.optJSONObject("media")?.optJSONArray("photos") ?: return@withContext null
        val urls = (0 until photos.length()).mapNotNull { i ->
            photos.optJSONObject(i)?.optString("url")?.takeIf { it.startsWith("http") }?.let { u ->
                if (u.contains("pbs.twimg.com") && !u.contains("?")) "$u?name=orig" else u
            }
        }
        if (urls.isEmpty()) return@withContext null
        val user = tweet.optJSONObject("author")?.optString("screen_name")?.takeIf { it.isNotBlank() }
        val text = tweet.optString("text").replace(Regex("""https://t\.co/\S+"""), "").replace(Regex("\\s+"), " ").trim()
        MediaInfo(
            url = url,
            title = text.ifBlank { user?.let { "Foto de @$it" } ?: "Foto de X" }.take(90),
            thumbnail = urls.first(),
            uploader = user?.let { "@$it" },
            site = "X",
            durationSec = 0,
            heights = emptyList(),
            images = urls,
        )
    }

    // ───────────── Instagram ─────────────

    private val IG_SCRIPT = """
(function(){
  ${PageScanner.JS_HELPERS}
  var out = {images: [], videos: [], caption: '', user: '', doc: document.title};
  try {
    var html = document.documentElement.innerHTML;
    out.videos = tcAll(/video_url\\*"\s*:\s*\\*"(.*?)\\*"/g, html);
    out.images = tcAll(/display_url\\*"\s*:\s*\\*"(.*?)\\*"/g, html);
    document.querySelectorAll('img.EmbeddedMediaImage, .EmbeddedMedia img').forEach(function(i){
      var s = i.currentSrc || i.src;
      if (s && s.indexOf('http') === 0 && out.images.indexOf(s) < 0) out.images.push(s);
    });
    var u = document.querySelector('.UsernameText, .Username');
    out.user = u ? u.textContent.trim() : '';
    var c = document.querySelector('.Caption');
    out.caption = c ? c.textContent.replace(/\s+/g, ' ').trim() : '';
  } catch (e) {}
  return JSON.stringify(out);
})()
"""

    private suspend fun fromInstagram(context: Context, url: String): MediaInfo? {
        val code = Regex("""/(?:p|reel|reels|tv)/([\w-]+)""").find(url)?.groupValues?.get(1)
            ?: return fromPage(context, url)
        val json = PageScanner.scan(context, "https://www.instagram.com/p/$code/embed/captioned/", IG_SCRIPT) { j, _ ->
            j.strings("images").isNotEmpty() || j.strings("videos").isNotEmpty()
        }
        val user = json.optString("user").takeIf { it.isNotBlank() }
        val caption = json.optString("caption").let { c ->
            if (user != null) c.removePrefix(user).trim() else c
        }
        val title = caption.ifBlank { user?.let { "Instagram de @$it" } ?: "Publicación de Instagram" }.take(90)
        val images = dedupe(json.strings("images"))
        val video = json.strings("videos").firstOrNull()

        return when {
            video != null -> MediaInfo(
                url = video, title = title, thumbnail = images.firstOrNull(), uploader = user?.let { "@$it" },
                site = "Instagram", durationSec = 0, heights = emptyList(),
            )
            images.isNotEmpty() -> MediaInfo(
                url = url, title = title, thumbnail = images.first(), uploader = user?.let { "@$it" },
                site = "Instagram", durationSec = 0, heights = emptyList(), images = images,
            )
            else -> null
        }
    }

    // ───────────── Cualquier web ─────────────

    private val PAGE_SCRIPT = """
(function(){
  ${PageScanner.JS_HELPERS}
  var out = {image: '', title: '', site: ''};
  try {
    out.image = tcMeta('og:image') || tcMeta('og:image:url') || tcMeta('twitter:image') || tcMeta('twitter:image:src');
    out.title = tcMeta('og:title') || document.title;
    out.site = tcMeta('og:site_name');
  } catch (e) {}
  return JSON.stringify(out);
})()
"""

    private suspend fun fromPage(context: Context, url: String): MediaInfo? {
        val json = PageScanner.scan(context, url, PAGE_SCRIPT, maxAttempts = 6) { j, _ ->
            j.optString("image").startsWith("http")
        }
        val image = json.optString("image").takeIf { it.startsWith("http") } ?: return null
        val host = Uri.parse(url).host?.removePrefix("www.")
        return MediaInfo(
            url = url,
            title = json.optString("title").ifBlank { "Imagen" }.take(90),
            thumbnail = image,
            uploader = null,
            site = json.optString("site").ifBlank { host.orEmpty() }.ifBlank { null },
            durationSec = 0,
            heights = emptyList(),
            images = listOf(image),
        )
    }
}
