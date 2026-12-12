package com.tomaclip.app.download

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Status { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

data class DownloadItem(
    val id: String,
    val url: String,
    val title: String,
    val thumbnail: String?,
    val audioOnly: Boolean,
    val quality: Int,            // 0 = la mejor disponible
    val status: Status = Status.QUEUED,
    val progress: Float = 0f,    // 0..100
    val eta: Long = -1,
    val uri: String? = null,     // content:// del archivo guardado
    val mime: String? = null,
    val fileName: String? = null,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val images: List<String> = emptyList(),   // URLs de fotos (publicaciones sin vídeo)
    val uris: List<String> = emptyList(),     // todos los archivos guardados (carruseles)
    val sourceUrl: String? = null,            // enlace original que pegó el usuario
) {
    /** Todos los archivos guardados de esta descarga. */
    val allUris get() = (uris + listOfNotNull(uri)).distinct()

    val isActive get() = status == Status.QUEUED || status == Status.RUNNING
    val isPhoto get() = images.isNotEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("url", url); put("title", title)
        put("thumbnail", thumbnail ?: JSONObject.NULL)
        put("audioOnly", audioOnly); put("quality", quality)
        put("status", status.name); put("progress", progress.toDouble())
        put("uri", uri ?: JSONObject.NULL); put("mime", mime ?: JSONObject.NULL)
        put("fileName", fileName ?: JSONObject.NULL)
        put("error", error ?: JSONObject.NULL); put("createdAt", createdAt)
        put("images", JSONArray(images))
        put("uris", JSONArray(uris))
        put("sourceUrl", sourceUrl ?: JSONObject.NULL)
    }

    companion object {
        private fun JSONObject.str(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

        fun fromJson(o: JSONObject) = DownloadItem(
            id = o.getString("id"),
            url = o.getString("url"),
            title = o.optString("title"),
            thumbnail = o.str("thumbnail"),
            audioOnly = o.optBoolean("audioOnly"),
            quality = o.optInt("quality"),
            status = runCatching { Status.valueOf(o.getString("status")) }.getOrDefault(Status.FAILED),
            progress = o.optDouble("progress", 0.0).toFloat(),
            uri = o.str("uri"),
            mime = o.str("mime"),
            fileName = o.str("fileName"),
            error = o.str("error"),
            createdAt = o.optLong("createdAt"),
            images = o.optJSONArray("images")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
            uris = o.optJSONArray("uris")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
            sourceUrl = o.str("sourceUrl"),
        )
    }
}

/** Lista de descargas en memoria, guardada en un JSON dentro de la app. */
object DownloadStore {
    private var file: File? = null
    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "descargas.json")
        file = f
        if (f.exists()) {
            runCatching {
                val arr = JSONArray(f.readText())
                _items.value = (0 until arr.length()).map { DownloadItem.fromJson(arr.getJSONObject(it)) }
            }
        }
    }

    fun get(id: String): DownloadItem? = _items.value.firstOrNull { it.id == id }

    fun add(item: DownloadItem) {
        _items.update { listOf(item) + it.filterNot { old -> old.id == item.id } }
        save()
    }

    /** Vuelve a poner un elemento quitado (deshacer), en su sitio por fecha. */
    fun restore(item: DownloadItem) {
        _items.update { list -> (list.filterNot { it.id == item.id } + item).sortedByDescending { it.createdAt } }
        save()
    }

    fun update(id: String, persist: Boolean = true, transform: (DownloadItem) -> DownloadItem) {
        _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
        if (persist) save()
    }

    fun remove(id: String) {
        _items.update { list -> list.filterNot { it.id == id } }
        save()
    }

    @Synchronized
    private fun save() {
        val f = file ?: return
        runCatching {
            val arr = JSONArray()
            _items.value.forEach { arr.put(it.toJson()) }
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(f)
        }
    }
}
