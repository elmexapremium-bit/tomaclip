package com.tomaclip.app

import android.app.Application
import android.content.ClipDescription
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tomaclip.app.data.AppSettings
import com.tomaclip.app.data.SettingsRepo
import com.tomaclip.app.data.ThemeMode
import com.tomaclip.app.download.DownloadItem
import com.tomaclip.app.download.DownloadStore
import com.tomaclip.app.download.FinalError
import com.tomaclip.app.download.ImageExtractor
import com.tomaclip.app.download.Downloads
import com.tomaclip.app.download.MediaInfo
import com.tomaclip.app.download.MediaSaver
import com.tomaclip.app.download.Status
import com.tomaclip.app.download.ThreadsExtractor
import com.tomaclip.app.download.Ytdl
import com.tomaclip.app.update.AppRelease
import com.tomaclip.app.update.AppUpdater
import com.tomaclip.app.update.UpdateCheck
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Tab { HOME, DOWNLOADS, SETTINGS }

/** Aviso inferior con acción opcional (p. ej. "Deshacer"). */
data class Snack(
    val text: String,
    val action: String? = null,
    val onAction: () -> Unit = {},
    val onDismiss: () -> Unit = {},
)

sealed interface InfoState {
    data object Idle : InfoState
    data object Loading : InfoState
    data class Ready(val info: MediaInfo) : InfoState
    data class Failed(val message: String) : InfoState
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val settingsRepo = SettingsRepo(app)

    val settings: StateFlow<AppSettings?> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val downloads: StateFlow<List<DownloadItem>> = DownloadStore.items

    var tab by mutableStateOf(Tab.HOME)
    var url by mutableStateOf("")
    var info by mutableStateOf<InfoState>(InfoState.Idle)
        private set
    var audioOnly by mutableStateOf(false)
    var quality by mutableStateOf(0)
    var message by mutableStateOf<String?>(null)
    var snack by mutableStateOf<Snack?>(null)

    /** Enlace detectado en el portapapeles, ofrecido en un aviso. */
    var clipLink by mutableStateOf<String?>(null)
        private set
    private var lastClipStamp = -1L

    // Motor (yt-dlp)
    var engineVersion by mutableStateOf<String?>(null)
        private set
    var engineUpdating by mutableStateOf(false)
        private set
    var engineChecked by mutableStateOf(false)
        private set

    // Actualización de la app
    var appRelease by mutableStateOf<AppRelease?>(null)
        private set
    var appChecking by mutableStateOf(false)
        private set
    var appDownloadProgress by mutableStateOf<Float?>(null)
        private set

    private var fetchJob: Job? = null

    init {
        viewModelScope.launch {
            engineVersion = Ytdl.version(ctx)
            engineChecked = true
            val s = settingsRepo.current()
            val now = System.currentTimeMillis()
            if (s.autoUpdateApp && now - settingsRepo.lastAppCheck() > 6 * HOUR) {
                checkAppUpdate(silent = true)
            }
            if (s.autoUpdateEngine && now - settingsRepo.lastEngineUpdate() > 24 * HOUR) {
                updateEngine(silent = true)
            }
        }
    }

    fun onSharedText(text: String) {
        val link = findUrl(text) ?: return
        tab = Tab.HOME
        url = link
        fetch()
    }

    fun fetch() {
        val link = findUrl(url.trim())
        if (link == null) {
            info = InfoState.Failed("Pega un enlace válido (que empiece por http).")
            return
        }
        url = link
        fetchJob?.cancel()
        info = InfoState.Loading
        fetchJob = viewModelScope.launch {
            info = try {
                val result = when {
                    ImageExtractor.isDirectImage(link) -> ImageExtractor.direct(link)
                    ThreadsExtractor.handles(link) -> ThreadsExtractor.extract(ctx, link)
                    else -> try {
                        Ytdl.fetchInfo(ctx, link)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        // yt-dlp no descarga fotos: plan B para publicaciones de solo imagen.
                        if (e is FinalError || Ytdl.isNetworkError(e)) throw e
                        ImageExtractor.extract(ctx, link) ?: throw e
                    }
                }
                quality = if (result.heights.any { it > 1080 }) 1080 else 0
                InfoState.Ready(result)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                InfoState.Failed(Ytdl.friendlyError(e))
            }
        }
    }

    /** Pega lo que haya en el portapapeles y lo analiza. */
    fun pasteAndFetch(clip: String?) {
        val link = clip?.let { findUrl(it) }
        if (link == null) {
            message = "No hay ningún enlace copiado"
            return
        }
        clipLink = null
        url = link
        fetch()
    }

    /** Mira si hay un enlace nuevo copiado (solo lee el contenido si ha cambiado). */
    fun checkClipboard() {
        if (info !is InfoState.Idle) return
        val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
        val desc = runCatching { cm.primaryClipDescription }.getOrNull() ?: return
        val stamp = desc.timestamp
        if (stamp == lastClipStamp) return
        lastClipStamp = stamp
        if (!desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) &&
            !desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        ) return
        val text = runCatching { cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() }.getOrNull() ?: return
        val link = findUrl(text) ?: return
        if (link == url) return
        if (DownloadStore.items.value.any { it.url == link || it.sourceUrl == link }) return
        clipLink = link
    }

    fun dismissClip() {
        clipLink = null
    }

    fun analyzeClip() {
        val link = clipLink ?: return
        pasteAndFetch(link)
    }

    /** Borra (o quita) una descarga con opción de deshacer durante unos segundos. */
    fun removeWithUndo(item: DownloadItem) {
        if (item.isActive) Downloads.cancel(ctx, item.id)
        DownloadStore.remove(item.id)
        val restored = if (item.isActive) item.copy(status = Status.CANCELLED) else item
        snack = Snack(
            text = if (item.status == Status.DONE) "Archivo borrado" else "Quitado de la lista",
            action = "Deshacer",
            onAction = { DownloadStore.restore(restored) },
            onDismiss = { item.allUris.forEach { MediaSaver.delete(ctx, Uri.parse(it)) } },
        )
    }

    fun toggleTheme(currentlyDark: Boolean) {
        setTheme(if (currentlyDark) ThemeMode.LIGHT else ThemeMode.DARK)
    }

    fun cycleTheme() {
        val next = when (settings.value?.theme ?: ThemeMode.SYSTEM) {
            ThemeMode.SYSTEM -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.SYSTEM
        }
        setTheme(next)
        message = when (next) {
            ThemeMode.SYSTEM -> "Tema del sistema"
            ThemeMode.DARK -> "Tema oscuro"
            ThemeMode.LIGHT -> "Tema claro"
        }
    }

    fun clear() {
        fetchJob?.cancel()
        url = ""
        info = InfoState.Idle
    }

    fun download() {
        val current = (info as? InfoState.Ready)?.info ?: return
        Downloads.enqueue(ctx, current, audioOnly && !current.isPhoto, if (audioOnly) 0 else quality, sourceUrl = url)
        message = "Añadido a descargas"
        clear()
    }

    fun retry(id: String) = Downloads.retry(ctx, id)
    fun cancel(id: String) = Downloads.cancel(ctx, id)

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { settingsRepo.setTheme(mode) }
    }

    fun setAutoEngine(on: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoUpdateEngine(on) }
    }

    fun setAutoApp(on: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoUpdateApp(on) }
    }

    fun updateEngine(silent: Boolean = false) {
        if (engineUpdating) return
        engineUpdating = true
        viewModelScope.launch {
            try {
                val updated = Ytdl.update(ctx)
                settingsRepo.markEngineUpdated()
                engineVersion = Ytdl.version(ctx)
                if (!silent) message = if (updated) "Motor actualizado" else "El motor ya está al día"
            } catch (e: Exception) {
                if (!silent) message = "No se pudo actualizar el motor"
            } finally {
                engineUpdating = false
            }
        }
    }

    fun checkAppUpdate(silent: Boolean = false) {
        if (appChecking) return
        appChecking = true
        viewModelScope.launch {
            when (val r = AppUpdater.check()) {
                is UpdateCheck.Available -> appRelease = r.release
                UpdateCheck.UpToDate -> if (!silent) message = "TomaClip está al día"
                is UpdateCheck.Error -> if (!silent) message = r.message
            }
            settingsRepo.markAppChecked()
            appChecking = false
        }
    }

    fun dismissAppUpdate() {
        appRelease = null
    }

    fun installAppUpdate() {
        val release = appRelease ?: return
        if (appDownloadProgress != null) return
        appDownloadProgress = 0f
        viewModelScope.launch {
            try {
                val apk = AppUpdater.download(ctx, release) { p -> appDownloadProgress = p }
                if (!AppUpdater.install(ctx, apk)) {
                    message = "Permite instalar apps desde TomaClip y vuelve a pulsar Actualizar"
                } else {
                    appRelease = null
                }
            } catch (e: Exception) {
                message = "No se pudo descargar la actualización"
            } finally {
                appDownloadProgress = null
            }
        }
    }

    companion object {
        private const val HOUR = 60 * 60 * 1000L
        val URL_REGEX = Regex("""https?://\S+""")

        /** Primer enlace del texto, sin la puntuación que suele ir pegada ("…enlace)." ). */
        fun findUrl(text: String): String? =
            URL_REGEX.find(text)?.value?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'', '»', '>')
    }
}
