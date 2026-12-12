package com.tomaclip.app.download

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.tomaclip.app.MainActivity
import com.tomaclip.app.R
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object Downloads {
    const val CHANNEL_PROGRESS = "progreso"
    const val CHANNEL_DONE = "terminadas"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, "Descargas en curso", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "Descargas terminadas", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    fun enqueue(context: Context, info: MediaInfo, audioOnly: Boolean, quality: Int, sourceUrl: String? = null) {
        val item = DownloadItem(
            id = UUID.randomUUID().toString(),
            url = info.url,
            title = info.title,
            thumbnail = info.thumbnail,
            audioOnly = audioOnly,
            quality = quality,
            images = info.images,
            sourceUrl = sourceUrl,
        )
        DownloadStore.add(item)
        start(context, item.id)
    }

    fun retry(context: Context, id: String) {
        DownloadStore.update(id) { it.copy(status = Status.QUEUED, progress = 0f, error = null) }
        start(context, id, refresh = true)
    }

    fun cancel(context: Context, id: String) {
        WorkManager.getInstance(context).cancelUniqueWork(id)
        YoutubeDL.getInstance().destroyProcessById(id)
        DownloadStore.update(id) { it.copy(status = Status.CANCELLED) }
    }

    private fun start(context: Context, id: String, refresh: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf("id" to id, "refresh" to refresh))
            .addTag("descarga")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(id, ExistingWorkPolicy.REPLACE, request)
    }
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val ctx get() = applicationContext
    private val notifId get() = (inputData.getString("id") ?: "").hashCode()

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(progressNotification("Preparando…", 0f, indeterminate = true))

    override suspend fun doWork(): Result {
        val id = inputData.getString("id") ?: return Result.failure()
        DownloadStore.init(ctx)
        var item = DownloadStore.get(id) ?: return Result.failure()

        runCatching {
            setForeground(foregroundInfo(progressNotification(item.title, 0f, indeterminate = true)))
        }
        DownloadStore.update(id) { it.copy(status = Status.RUNNING, progress = 0f, error = null) }

        val tmp = File(ctx.cacheDir, "descargas/$id").apply { deleteRecursively(); mkdirs() }
        return try {
            if (inputData.getBoolean("refresh", false)) item = refreshLinks(item)
            if (item.isPhoto) {
                savePhotos(item, tmp)
                return Result.success()
            }
            Ytdl.ready(ctx)
            val request = buildRequest(item, tmp)
            var lastNotify = 0L
            coroutineScope {
                // Si se cancela el trabajo, se mata el proceso de yt-dlp.
                val killer = launch {
                    try { awaitCancellation() } finally { YoutubeDL.getInstance().destroyProcessById(id) }
                }
                try {
                    runInterruptible(Dispatchers.IO) {
                        YoutubeDL.getInstance().execute(request, processId = id) { progress: Float, eta: Long, _: String ->
                            val p = progress.coerceIn(0f, 100f)
                            DownloadStore.update(id, persist = false) { it.copy(progress = p, eta = eta) }
                            val now = System.currentTimeMillis()
                            if (now - lastNotify > 700) {
                                lastNotify = now
                                notify(notifId, progressNotification(item.title, p, indeterminate = p <= 0f))
                            }
                        }
                    }
                } finally {
                    killer.cancel()
                }
            }

            val output = tmp.listFiles()
                ?.filter { it.isFile && it.extension !in setOf("part", "ytdl", "temp", "json") }
                ?.maxByOrNull { it.length() }
                ?: error("No se encontró el archivo descargado")

            val uri = MediaSaver.save(ctx, output, item.audioOnly)
            val mime = MediaSaver.mimeOf(output)
            DownloadStore.update(id) {
                it.copy(status = Status.DONE, progress = 100f, uri = uri.toString(), mime = mime, fileName = output.name)
            }
            notifyDone(item.title, uri.toString(), mime)
            Result.success()
        } catch (e: CancellationException) {
            DownloadStore.update(id) { it.copy(status = Status.CANCELLED) }
            throw e
        } catch (e: Throwable) {
            if (DownloadStore.get(id)?.status == Status.CANCELLED) return Result.failure()
            DownloadStore.update(id) { it.copy(status = Status.FAILED, error = Ytdl.friendlyError(e)) }
            Result.failure()
        } finally {
            tmp.deleteRecursively()
        }
    }

    /**
     * Al reintentar: los enlaces directos de Threads, Instagram o las fotos caducan en unas horas,
     * así que se vuelve a analizar el enlace original para conseguir uno nuevo.
     */
    private suspend fun refreshLinks(item: DownloadItem): DownloadItem {
        val source = item.sourceUrl ?: return item
        // Los vídeos que maneja yt-dlp ya se resuelven de nuevo en cada descarga.
        if (source == item.url && !item.isPhoto) return item
        val fresh = try {
            MediaResolver.resolve(ctx, source)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return item  // si no se puede, se intenta con el enlace que había
        }
        val updated = when {
            item.isPhoto && fresh.isPhoto -> item.copy(images = fresh.images)
            !item.isPhoto && !fresh.isPhoto -> item.copy(url = fresh.url)
            else -> return item
        }
        DownloadStore.update(item.id) { it.copy(url = updated.url, images = updated.images) }
        return updated
    }

    /** Descarga las fotos una a una y las guarda en Imágenes/TomaClip. */
    private suspend fun savePhotos(item: DownloadItem, dir: File) {
        val id = item.id
        val total = item.images.size
        val base = safeName(item.title)
        val saved = mutableListOf<String>()
        var firstMime: String? = null
        item.images.forEachIndexed { index, url ->
            val name = if (total > 1) "$base (${index + 1})" else base
            val file = withContext(Dispatchers.IO) { downloadImage(url, dir, name) }
            val uri = withContext(Dispatchers.IO) { MediaSaver.save(ctx, file, audioOnly = false) }
            if (saved.isEmpty()) firstMime = MediaSaver.mimeOf(file)
            saved += uri.toString()
            val p = (index + 1) * 100f / total
            DownloadStore.update(id, persist = false) { it.copy(progress = p) }
            notify(notifId, progressNotification(item.title, p, indeterminate = false))
        }
        val uri = saved.firstOrNull() ?: error("No se pudo guardar ninguna foto")
        val mime = firstMime ?: "image/jpeg"
        DownloadStore.update(id) {
            it.copy(status = Status.DONE, progress = 100f, uri = uri, uris = saved, mime = mime, fileName = base)
        }
        notifyDone(item.title, uri, mime)
    }

    private fun downloadImage(url: String, dir: File, name: String): File {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", PageScanner.DESKTOP_UA)
        }
        try {
            if (conn.responseCode !in 200..299) error("La imagen no está disponible (${conn.responseCode})")
            val type = conn.contentType.orEmpty().lowercase()
            val ext = when {
                "png" in type -> "png"
                "webp" in type -> "webp"
                "gif" in type -> "gif"
                "jpeg" in type || "jpg" in type -> "jpg"
                else -> Regex("""\.(jpe?g|png|webp|gif)""", RegexOption.IGNORE_CASE)
                    .find(android.net.Uri.parse(url).path.orEmpty())?.groupValues?.get(1)?.lowercase() ?: "jpg"
            }
            val file = File(dir, "$name.$ext")
            conn.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
            return file
        } finally {
            conn.disconnect()
        }
    }

    private fun buildRequest(item: DownloadItem, dir: File) = YoutubeDLRequest(item.url).apply {
        addOption("--no-playlist")
        addOption("--no-mtime")
        addOption("--no-part")
        addOption("--socket-timeout", "20")
        // Enlaces directos a un archivo (p. ej. Threads): se usa el título de la publicación como nombre.
        val direct = Regex("""\.(mp4|m4a|mp3|webm)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(item.url)
        val name = if (direct) safeName(item.title) else "%(title).100B"
        addOption("-o", File(dir, "$name.%(ext)s").absolutePath)
        if (item.audioOnly) {
            addOption("-f", "ba/b")
            addOption("-x")
            addOption("--audio-format", "mp3")
            addOption("--audio-quality", "0")
        } else {
            addOption("-f", "bv*+ba/b")
            // Se prefiere H.264 + AAC en MP4 para que se reproduzca en cualquier móvil.
            val res = if (item.quality > 0) "res:${item.quality}" else "res"
            addOption("-S", "$res,vcodec:h264,acodec:aac,ext:mp4:m4a")
            addOption("--merge-output-format", "mp4")
        }
    }

    private fun safeName(title: String): String =
        title.replace(Regex("[\\\\/:*?\"<>|%\\n\\r]"), " ").replace(Regex("\\s+"), " ").trim().take(80)
            .ifBlank { "TomaClip" }

    private fun foregroundInfo(n: Notification): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, n)
        }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(title: String, progress: Float, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(ctx, Downloads.CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(if (indeterminate) "Descargando…" else "${progress.toInt()} %")
            .setProgress(100, progress.toInt(), indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .build()

    private fun notifyDone(title: String, uri: String, mime: String) {
        val open = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(android.net.Uri.parse(uri), mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pi = PendingIntent.getActivity(
            ctx, notifId, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, Downloads.CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Descarga completada")
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        notify(notifId + 1, n)
    }

    private fun notify(id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}
