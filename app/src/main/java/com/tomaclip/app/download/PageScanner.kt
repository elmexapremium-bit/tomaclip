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
 * Abre una página en un navegador invisible y ejecuta un script que devuelve JSON,
 * repitiendo cada poco hasta que [done] diga que ya tiene lo que busca.
 */
object PageScanner {

    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    /** Funciones JS comunes: deshacer escapes de JSON (también los dobles) y leer metas. */
    const val JS_HELPERS = """
var tcClean = function(s){
  return (s || '').replace(/\\+\//g, '/').replace(/\\+u0026/g, '&').replace(/&amp;/g, '&').replace(/\\+"/g, '');
};
var tcMeta = function(p){
  var e = document.querySelector('meta[property="' + p + '"]') || document.querySelector('meta[name="' + p + '"]');
  return e ? e.content : '';
};
var tcAll = function(re, html){
  var out = [], m;
  while ((m = re.exec(html)) !== null) { var u = tcClean(m[1]); if (u.indexOf('http') === 0 && out.indexOf(u) < 0) out.push(u); }
  return out;
};
"""

    suspend fun scan(
        context: Context,
        url: String,
        script: String,
        maxAttempts: Int = 12,
        done: (JSONObject, attempt: Int) -> Boolean,
    ): JSONObject = withContext(Dispatchers.Main) { load(context.applicationContext, url, script, maxAttempts, done) }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun load(
        context: Context,
        url: String,
        script: String,
        maxAttempts: Int,
        done: (JSONObject, Int) -> Boolean,
    ): JSONObject = suspendCancellableCoroutine { cont ->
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

        fun tick() {
            if (finished) return
            web.evaluateJavascript(script) { raw ->
                val obj = parse(raw)
                attempts++
                when {
                    obj != null && done(obj, attempts) -> finish(Result.success(obj))
                    attempts >= maxAttempts -> finish(Result.success(obj ?: JSONObject()))
                    else -> handler.postDelayed({ tick() }, 700)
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
                    handler.postDelayed({ tick() }, 500)
                }
            }
        }
        // Límite total por si la página nunca termina de cargar
        handler.postDelayed({
            if (!finished) web.evaluateJavascript(script) { raw ->
                finish(Result.success(parse(raw) ?: JSONObject()))
            }
        }, 15_000)

        cont.invokeOnCancellation { handler.post { finish(Result.failure(it ?: Exception("cancelado"))) } }
        web.loadUrl(url)
    }
}

/** Convierte un JSONArray de strings en lista. */
fun JSONObject.strings(key: String): List<String> =
    optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.startsWith("http") } } }
        .orEmpty()
