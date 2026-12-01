package com.tomaclip.app

import android.app.Application
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.tomaclip.app.download.DownloadStore
import com.tomaclip.app.download.Downloads
import com.tomaclip.app.download.Status
import com.tomaclip.app.download.Ytdl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class TomaClipApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        DownloadStore.init(this)
        Downloads.createChannels(this)
        // yt-dlp se prepara en segundo plano: la app se abre al instante.
        Ytdl.init(this)
        scope.launch { fixInterrupted() }
    }

    /** Marca como fallidas las descargas que quedaron a medias si ya no hay trabajo para ellas. */
    private suspend fun fixInterrupted() {
        delay(3000)
        val wm = WorkManager.getInstance(this)
        DownloadStore.items.value.filter { it.isActive }.forEach { item ->
            val infos = runCatching { wm.getWorkInfosForUniqueWork(item.id).get() }.getOrNull().orEmpty()
            val alive = infos.any { !it.state.isFinished }
            val cancelled = infos.any { it.state == WorkInfo.State.CANCELLED }
            if (!alive) {
                DownloadStore.update(item.id) {
                    if (cancelled) it.copy(status = Status.CANCELLED)
                    else it.copy(status = Status.FAILED, error = "Descarga interrumpida")
                }
            }
        }
    }
}
