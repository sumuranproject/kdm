// SPDX-License-Identifier: GPL-3.0-or-later
// Uses the xdm-core engine from the XDM project (Subhra Das Gupta).
package id.kdm.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import java.io.File
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import xdm.core.CoreConfig
import xdm.core.downloaders.*
import xdm.core.downloaders.web.http.HttpDownloaderTask
import xdm.core.network.http.impl.HttpClientImpl
import xdm.core.storage.StorageFile

data class Item(
    val id: Long,
    val name: String,
    val percent: Int = 0,
    val speed: Float = 0f,
    val status: String = "Menghubungkan",
    val running: Boolean = true,
    val size: Long = 0,
    val segments: List<Float> = emptyList(),
    val saved: String? = null,
    val uri: String? = null,
) {
    val done get() = status == "Selesai"
    val failed get() = status.startsWith("Gagal")
}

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

class Engine private constructor(context: Context) : DownloadHost {
    companion object {
        @Volatile private var inst: Engine? = null
        fun get(context: Context): Engine =
            inst ?: synchronized(this) { inst ?: Engine(context.applicationContext).also { inst = it } }
    }

    private val appContext = context.applicationContext
    val settings = Settings(appContext)
    val items = MutableStateFlow<List<Item>>(emptyList())
    private val out = appContext.getExternalFilesDir("Download")
        ?: File(appContext.filesDir, "Download").apply { mkdirs() }
    override val appDir: String = appContext.filesDir.path
    override val applySpeedLimit = false
    override val speedLimit = 0

    private val config = Config()
    private val client = HttpClientImpl(32)
    private val infos = ConcurrentHashMap<Long, HttpDownloadTaskInfo>()
    private val tasks = ConcurrentHashMap<Long, HttpDownloaderTask>()
    private val started = ConcurrentHashMap.newKeySet<Long>()
    private val nextId = AtomicLong(System.currentTimeMillis())
    private val lastNotify = ConcurrentHashMap<Long, Long>()
    @Volatile private var lastSummary = 0L

    init { Notifier.init(appContext) }

    // ---- status ringkas untuk UI dan notifikasi ----
    fun activeCount() = items.value.count { it.running }
    fun totalSpeed() = items.value.filter { it.running }.sumOf { it.speed.toDouble() }.toFloat()

    // ---- menambah unduhan ----
    fun add(url: String) {
        val gofile = Gofile.contentId(url)
        if (gofile == null) { addDirect(url, null, null); return }
        val id = nextId.incrementAndGet()
        items.update { listOf(Item(id, "gofile.io/d/$gofile", status = "Membaca link gofile")) + it }
        syncService()
        thread {
            try {
                val r = Gofile.resolve(gofile)
                items.update { l -> l.filter { it.id != id } }
                r.files.forEach { addDirect(it.link, it.name, "accountToken=${r.token}") }
                syncService()
            } catch (e: Exception) {
                edit(id) { it.copy(status = "Gagal: ${e.message}", running = false) }
            }
        }
    }

    fun addDirect(url: String, fileName: String?, cookie: String?) {
        val id = nextId.incrementAndGet()
        val name = fileName ?: url.substringBefore('?').trimEnd('/').substringAfterLast('/').ifBlank { "unduhan" }
        val conn = settings.connections
        config.maxSegments = conn
        infos[id] = HttpDownloadTaskInfo(id, url, name, fileName != null, cookie, null, null, null,
            out.path, conn, null, null)
        if (settings.wifiOnly && !onWifi()) {
            items.update { listOf(Item(id, name, status = "Menunggu Wi-Fi", running = false)) + it }
            return
        }
        items.update { listOf(Item(id, name)) + it }
        syncService()
        run(id, resume = false)
    }

    private fun newTask(id: Long): HttpDownloaderTask {
        val dir = File(appDir, "state").apply { mkdirs() }
        return HttpDownloaderTask(infos.getValue(id), this, client, dir.path, config)
    }

    private fun run(id: Long, resume: Boolean) = thread {
        try {
            val task = newTask(id)
            tasks[id] = task
            started.add(id)
            if (resume) task.resume() else task.start()
        } catch (e: Exception) {
            edit(id) { it.copy(status = "Gagal: ${e.message}", running = false) }
            notifyItem(id, true)
        }
    }

    // ---- jeda / lanjut / hapus ----
    fun toggle(item: Item) = toggleById(item.id)

    fun toggleById(id: Long) {
        val cur = items.value.firstOrNull { it.id == id } ?: return
        if (!infos.containsKey(id) || cur.done) return
        if (cur.running) {
            thread { tasks[id]?.stop() }
        } else {
            if (settings.wifiOnly && !onWifi()) {
                edit(id) { it.copy(status = "Menunggu Wi-Fi", running = false) }
                return
            }
            edit(id) { it.copy(status = "Menghubungkan", running = true) }
            syncService()
            run(id, resume = id in started)
        }
    }

    fun remove(item: Item) {
        val id = item.id
        thread { tasks[id]?.stop() }
        infos.remove(id); tasks.remove(id); started.remove(id)
        items.update { l -> l.filter { it.id != id } }
        Notifier.cancel(appContext, id)
        syncService()
    }

    // ---- helper ----
    private fun edit(id: Long, change: (Item) -> Item) {
        val before = activeCount()
        items.update { list -> list.map { if (it.id == id) change(it) else it } }
        if (activeCount() != before) syncService()
    }

    private fun onWifi(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun syncService() {
        val n = activeCount()
        try {
            val i = Intent(appContext, DownloadService::class.java)
            if (n > 0) ContextCompat.startForegroundService(appContext, i) else appContext.stopService(i)
        } catch (e: Exception) {}
        if (n > 0) Notifier.postSummary(appContext, n, totalSpeed())
    }

    private fun notifyItem(id: Long, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - (lastNotify[id] ?: 0L) < 1000) return
        lastNotify[id] = now
        val item = items.value.firstOrNull { it.id == id } ?: return
        Notifier.show(appContext, item)
    }

    private fun refreshSummary() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastSummary < 1000) return
        lastSummary = now
        val n = activeCount()
        if (n > 0) Notifier.postSummary(appContext, n, totalSpeed())
    }

    private fun guessName(current: String, contentDisposition: String?, contentType: String?): String {
        var name = current
        contentDisposition?.let { cd ->
            Regex("""filename\*?=(?:UTF-8'')?"?([^";]+)"?""", RegexOption.IGNORE_CASE)
                .find(cd)?.groupValues?.get(1)?.let { n ->
                    name = try { java.net.URLDecoder.decode(n.trim(), "UTF-8") } catch (e: Exception) { n.trim() }
                }
        }
        if (!name.contains('.')) {
            val mime = contentType?.substringBefore(';')?.trim()
            val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            if (ext != null && ext != "bin") name = "$name.$ext"
        }
        return name.replace('/', '_')
    }

    // ---- callback dari xdm-core ----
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

    override fun onDownloadInit(data: DownloadStatusInfo.InitInfo, downloadType: DownloadType) {
        val info = infos[data.id]
        val newName: String? =
            if (info != null && !info.respectFileName) guessName(info.fileName, data.contentDisposition, data.contentType)
            else null
        if (info != null && newName != null && newName != info.fileName) info.fileName = newName
        edit(data.id) { it.copy(status = "Mengunduh", size = data.fileSize ?: it.size, name = newName ?: it.name) }
        notifyItem(data.id, true)
    }

    override fun onDownloadProgress(event: DownloadStatusInfo.ProgressInfo) {
        val segs = try {
            event.segments.sortedBy { it.start }
                .map { if (it.length > 0) (it.downloaded.toFloat() / it.length).coerceIn(0f, 1f) else 0f }
        } catch (e: Exception) { emptyList() }
        edit(event.id) { it.copy(percent = event.progress, speed = event.speed, status = "Mengunduh", segments = segs) }
        notifyItem(event.id)
        refreshSummary()
    }

    override fun onAssembleStart(id: Long) = edit(id) { it.copy(status = "Menyelesaikan") }
    override fun onAssembleProgress(event: DownloadStatusInfo.AssembleInfo) {}

    override fun onDownloadSuccess(event: DownloadStatusInfo.FinalInfo) {
        edit(event.id) {
            it.copy(percent = 100, speed = 0f, status = "Selesai", running = false,
                size = if (event.fileSize > 0) event.fileSize else it.size)
        }
        notifyItem(event.id, true)
        publish(event.id, event.finalOutputFolder, event.finalFileName)
    }

    override fun onDownloadFailed(id: Long, error: DownloadError) {
        edit(id) { it.copy(status = "Gagal: $error", speed = 0f, running = false) }
        notifyItem(id, true)
    }

    override fun onDownloadPaused(id: Long, event: PauseEvent) {
        edit(id) { it.copy(status = "Dijeda", speed = 0f, running = false) }
        notifyItem(id, true)
    }

    /** Salin file jadi ke folder publik Download/XDM (Android 10+), lalu hapus salinan privat. */
    private fun publish(id: Long, dir: String, name: String) = thread {
        val src = File(dir, name)
        if (Build.VERSION.SDK_INT < 29 || !src.exists()) {
            edit(id) { it.copy(saved = src.path) }
            return@thread
        }
        try {
            val ext = name.substringAfterLast('.', "").lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/XDM")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = appContext.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            resolver.openOutputStream(uri)!!.use { o -> src.inputStream().use { it.copyTo(o) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            src.delete()
            edit(id) { it.copy(saved = "Download/XDM/$name", uri = uri.toString()) }
        } catch (e: Exception) {
            edit(id) { it.copy(saved = src.path) }
        }
        notifyItem(id, true)
    }
}
