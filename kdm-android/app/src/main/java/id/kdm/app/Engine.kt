// SPDX-License-Identifier: GPL-3.0-or-later
// Uses the xdm-core engine from the XDM project (Subhra Das Gupta).
package id.kdm.app

import android.content.Context
import java.io.File
import java.net.Proxy
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import xdm.core.CoreConfig
import xdm.core.downloaders.*
import xdm.core.downloaders.web.http.HttpDownloaderTask
import xdm.core.network.http.impl.HttpClientImpl
import xdm.core.storage.StorageFile

data class Item(val id: Long, val name: String, val percent: Int = 0, val speed: Float = 0f,
    val status: String = "Menghubungkan", val running: Boolean = true)

class Config : CoreConfig {
    override var speedLimit = 0
    override var speedLimiterEnabled = false
    override var maxSegments = 8
    override var maxRetries = 5
    override var useProxy = false
    override var socksProxy = false
    override var proxyHost = ""
    override var proxyPort = 0
    override var proxyUser = ""
    override var proxyPass = ""
    override fun toProxy(): Proxy? = null
}

class Engine(context: Context) : DownloadHost {
    val items = MutableStateFlow<List<Item>>(emptyList())
    private val out = context.getExternalFilesDir("Download")!!
    override val appDir: String = context.filesDir.path
    override val applySpeedLimit = false
    override val speedLimit = 0

    private val config = Config()
    private val client = HttpClientImpl(32)
    private val infos = HashMap<Long, HttpDownloadTaskInfo>()
    private val tasks = HashMap<Long, HttpDownloaderTask>()

    fun add(url: String) {
        val id = System.currentTimeMillis()
        val name = url.substringBefore('?').trimEnd('/').substringAfterLast('/').ifBlank { "unduhan" }
        infos[id] = HttpDownloadTaskInfo(id, url, name, false, null, null, null, null,
            out.path, config.maxSegments, null, null)
        items.update { listOf(Item(id, name)) + it }
        run(id, resume = false)
    }

    private fun newTask(id: Long): HttpDownloaderTask {
        val dir = File(appDir, "state").apply { mkdirs() }
        return HttpDownloaderTask(infos.getValue(id), this, client, dir.path, config)
    }

    private fun run(id: Long, resume: Boolean) = thread {
        try {
            val task = newTask(id)
            synchronized(tasks) { tasks[id] = task }
            if (resume) task.resume() else task.start()
        } catch (e: Exception) {
            edit(id) { it.copy(status = "Gagal: ${e.message}", running = false) }
        }
    }

    fun toggle(item: Item) {
        if (item.running) thread { synchronized(tasks) { tasks[item.id] }?.stop() }
        else {
            edit(item.id) { it.copy(status = "Menghubungkan", running = true) }
            run(item.id, resume = true)
        }
    }

    private fun edit(id: Long, change: (Item) -> Item) =
        items.update { list -> list.map { if (it.id == id) change(it) else it } }

    override fun getTempDir(id: Long, url: String, contentType: String?, contentDisposition: String?) =
        File(appDir, "temp").apply { mkdirs() }.path

    override fun commitOutputFile(id: Long, part: StorageFile, downloadType: DownloadType, container: String?): CommitResult {
        val folder = part.folder
        val wanted = infos[id]?.fileName ?: "unduhan"
        var name = wanted
        var n = 1
        while (folder.exists(name)) name = "${n++}_$wanted"
        return try {
            folder.rename(part.name, name, false)
            edit(id) { it.copy(name = name) }
            CommitResult.Success(name, folder.location)
        } catch (e: Exception) {
            CommitResult.Failed(DownloadError.OutputWriteError)
        }
    }

    override fun onDownloadActivated(id: Long) {}
    override fun onDownloadInit(data: DownloadStatusInfo.InitInfo, downloadType: DownloadType) =
        edit(data.id) { it.copy(status = "Mengunduh") }
    override fun onDownloadProgress(event: DownloadStatusInfo.ProgressInfo) =
        edit(event.id) { it.copy(percent = event.progress, speed = event.speed, status = "Mengunduh") }
    override fun onAssembleStart(id: Long) = edit(id) { it.copy(status = "Menyelesaikan") }
    override fun onAssembleProgress(event: DownloadStatusInfo.AssembleInfo) {}
    override fun onDownloadSuccess(event: DownloadStatusInfo.FinalInfo) =
        edit(event.id) { it.copy(percent = 100, status = "Selesai", running = false) }
    override fun onDownloadFailed(id: Long, error: DownloadError) =
        edit(id) { it.copy(status = "Gagal: $error", running = false) }
    override fun onDownloadPaused(id: Long, event: PauseEvent) =
        edit(id) { it.copy(status = "Dijeda", running = false) }
}
