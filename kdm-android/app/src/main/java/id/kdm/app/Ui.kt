// SPDX-License-Identifier: GPL-3.0-or-later
package id.kdm.app

import android.Manifest
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URLEncoder

// ---------- komponen kecil ----------

@Composable
private fun H1(text: String) {
    Text(text, fontSize = 34.sp, color = LocalPalette.current.ink, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

@Composable
private fun Pill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier.height(48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (selected) p.tone else p.card)
            .clickable(onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = if (selected) p.onTone else p.ink, fontWeight = FontWeight.Medium) }
}

@Composable
private fun PriButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier.height(48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (enabled) p.acc else p.card)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = if (enabled) p.on else p.dim, fontWeight = FontWeight.Medium) }
}

@Composable
private fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content
    )
}

@Composable
private fun PillField(
    value: String, onChange: (String) -> Unit, placeholder: String,
    modifier: Modifier = Modifier, ime: ImeAction = ImeAction.Done, onGo: () -> Unit = {},
) {
    val p = LocalPalette.current
    TextField(
        value = value, onValueChange = onChange,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
        singleLine = true, shape = RoundedCornerShape(28.dp),
        placeholder = { Text(placeholder) },
        keyboardOptions = KeyboardOptions(imeAction = ime, keyboardType = KeyboardType.Uri),
        keyboardActions = KeyboardActions(onAny = { onGo() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = p.card, unfocusedContainerColor = p.card,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            focusedTextColor = p.ink, unfocusedTextColor = p.ink, cursorColor = p.acc,
            focusedPlaceholderColor = p.dim, unfocusedPlaceholderColor = p.dim
        )
    )
}

// ---------- browser: state & sniffer ----------

class MediaItem(val url: String, val name: String)

class BrowserState {
    val media = mutableStateListOf<MediaItem>()
    var onPage by mutableStateOf(false)
    var address by mutableStateOf("")
    var web: WebView? = null
}

object MediaSniffer {
    private val ext = setOf("mp4", "m4v", "mkv", "webm", "mov", "avi", "flv", "mp3", "m4a", "aac", "ogg", "wav", "flac")

    fun sniff(url: String): MediaItem? {
        if (!url.startsWith("http")) return null
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        if (path.substringAfterLast('.', "") !in ext) return null
        return MediaItem(url, URLUtil.guessFileName(url, null, null))
    }
}

// ---------- root ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XdmApp(engine: Engine) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var sheet by rememberSaveable { mutableIntStateOf(0) } // 0 tidak ada, 1 tambah link, 2 pilih media
    val browser = remember { BrowserState() }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(ctx)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    BackHandler(enabled = tab == 1 && browser.onPage) {
        val w = browser.web
        if (w != null && w.canGoBack()) w.goBack() else browser.onPage = false
    }

    Surface(Modifier.fillMaxSize(), color = p.app, contentColor = p.ink) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            when (tab) {
                0 -> DownloadsScreen(engine)
                1 -> BrowserScreen(engine, browser)
                else -> SettingsScreen(engine.settings)
            }

            val fabLabel = when {
                tab == 0 -> "+ Tambah link"
                tab == 1 && browser.media.isNotEmpty() -> "⬇ ${browser.media.size} media"
                else -> null
            }
            if (fabLabel != null) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 94.dp)
                        .shadow(6.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
                        .background(p.tone).clickable { sheet = if (tab == 0) 1 else 2 }
                        .height(60.dp).padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) { Text(fabLabel, color = p.onTone, fontWeight = FontWeight.Medium) }
            }

            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp)
                    .shadow(8.dp, RoundedCornerShape(36.dp)).clip(RoundedCornerShape(36.dp))
                    .background(p.card).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("Unduhan", "Browser", "Setelan").forEachIndexed { i, label ->
                    val sel = i == tab
                    Box(
                        Modifier.weight(if (sel) 1.6f else 1f).height(48.dp).clip(RoundedCornerShape(24.dp))
                            .background(if (sel) p.acc else Color.Transparent).clickable { tab = i },
                        contentAlignment = Alignment.Center
                    ) { Text(label, color = if (sel) p.on else p.ink, fontWeight = FontWeight.Medium) }
                }
            }
        }
    }

    if (sheet == 1) {
        ModalBottomSheet(onDismissRequest = { sheet = 0 }, containerColor = p.app, contentColor = p.ink) {
            var link by remember { mutableStateOf("") }
            val valid = link.trim().startsWith("http")
            fun start() { if (valid) { engine.add(link.trim()); sheet = 0; tab = 0 } }
            Column(
                Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                H1("Tambah link")
                PillField(link, { link = it }, "Tempel link file", ime = ImeAction.Go, onGo = { start() })
                PriButton("Mulai unduh", Modifier.fillMaxWidth(), enabled = valid) { start() }
                Pill("Tutup", false, Modifier.fillMaxWidth()) { sheet = 0 }
            }
        }
    }

    if (sheet == 2) {
        ModalBottomSheet(onDismissRequest = { sheet = 0 }, containerColor = p.app, contentColor = p.ink) {
            Column(
                Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                H1("Pilih media")
                browser.media.toList().forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.card).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, color = p.ink, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(m.url.substringAfter("://").substringBefore('/'), color = p.dim, fontSize = 13.sp, maxLines = 1)
                        }
                        PriButton("Unduh") {
                            engine.addDirect(m.url, m.name, CookieManager.getInstance().getCookie(m.url))
                            Toast.makeText(ctx, "Unduhan ditambahkan", Toast.LENGTH_SHORT).show()
                            sheet = 0; tab = 0
                        }
                    }
                }
                Pill("Tutup", false, Modifier.fillMaxWidth()) { sheet = 0 }
            }
        }
    }
}

// ---------- tab Unduhan ----------

@Composable
private fun DownloadsScreen(engine: Engine) {
    val p = LocalPalette.current
    val list by engine.items.collectAsState()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var open by rememberSaveable { mutableStateOf(-1L) }
    val running = list.filter { it.running }
    val speed = running.sumOf { it.speed.toDouble() }
    val shown = when (filter) { 1 -> list.filter { !it.done }; 2 -> list.filter { it.done }; else -> list }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 170.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp, bottomEnd = 12.dp, bottomStart = 36.dp))
                    .background(p.tone).padding(22.dp)
            ) {
                Text(Fmt.mbps(speed), fontSize = 56.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, color = p.onTone)
                Text("MB/s, ${running.size} unduhan berjalan", color = p.onTone)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Semua", "Berjalan", "Selesai").forEachIndexed { i, t -> Pill(t, i == filter) { filter = i; open = -1 } }
            }
        }
        items(shown, key = { it.id }) { item ->
            DownloadCard(engine, item, expanded = open == item.id) { open = if (open == item.id) -1L else item.id }
        }
        if (shown.isEmpty()) item {
            Text("Belum ada unduhan di sini. Ketuk Tambah link untuk mulai.", color = p.dim, fontSize = 13.sp)
        }
    }
}

@Composable
private fun DownloadCard(engine: Engine, item: Item, expanded: Boolean, onToggleOpen: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val paused = !item.running && !item.done && !item.failed
    val icon = when { item.done -> "✓"; item.failed -> "!"; item.running -> "❚❚"; else -> "▶" }
    val sub = when {
        item.done -> if (item.size > 0) "Selesai, ${Fmt.size(item.size)}" else "Selesai"
        item.failed -> item.status
        item.size > 0 -> "${item.percent}% dari ${Fmt.size(item.size)}" + if (paused) ", dijeda" else ""
        else -> "${item.status}, ${item.percent}%"
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).clickable(enabled = !item.done) { engine.toggle(item) },
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = { if (item.done) 1f else item.percent / 100f },
                    modifier = Modifier.fillMaxSize(), color = p.acc, trackColor = p.tone, strokeWidth = 5.dp
                )
                Text(icon, fontSize = 16.sp, color = p.ink)
            }
            Column(Modifier.weight(1f).clickable(onClick = onToggleOpen)) {
                Text(item.name, color = p.ink, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(sub, color = p.dim, fontSize = 13.sp)
            }
        }
        if (expanded) {
            val segs = if (item.segments.isNotEmpty()) item.segments else listOf(item.percent / 100f)
            Row(Modifier.fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                segs.forEach { f ->
                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(p.app)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(f.coerceIn(0f, 1f)).background(p.acc))
                    }
                }
            }
            item.saved?.let { Text("Tersimpan di: $it", color = p.dim, fontSize = 13.sp) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (item.segments.isNotEmpty()) "${item.segments.size} koneksi" else item.status,
                    color = p.dim, fontSize = 13.sp, modifier = Modifier.weight(1f)
                )
                item.uri?.let { u ->
                    TextButton(
                        onClick = {
                            try {
                                val uri = android.net.Uri.parse(u)
                                ctx.startActivity(
                                    android.content.Intent(android.content.Intent.ACTION_VIEW)
                                        .setDataAndType(uri, ctx.contentResolver.getType(uri) ?: "*/*")
                                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                )
                            } catch (e: Exception) {
                                Toast.makeText(ctx, "Tidak ada aplikasi untuk membuka file ini", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = p.ink)
                    ) { Text("Buka") }
                }
                TextButton(
                    onClick = { engine.remove(item) },
                    colors = ButtonDefaults.textButtonColors(contentColor = p.ink)
                ) { Text("Hapus") }
            }
        }
    }
}

// ---------- tab Browser ----------

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun BrowserScreen(engine: Engine, st: BrowserState) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }

    fun web(): WebView = st.web ?: WebView(ctx).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val u = request?.url?.toString()
                if (u != null) {
                    MediaSniffer.sniff(u)?.let { m ->
                        view?.post { if (st.media.none { it.url == m.url }) st.media.add(m) }
                    }
                }
                return null
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (url != null) st.address = url
                st.media.clear()
            }
        }
        setDownloadListener { url, _, cd, mime, _ ->
            engine.addDirect(url, URLUtil.guessFileName(url, cd, mime), CookieManager.getInstance().getCookie(url))
            Toast.makeText(ctx, "Unduhan ditambahkan", Toast.LENGTH_SHORT).show()
        }
    }.also { st.web = it }

    fun go(input: String) {
        val t = input.trim()
        if (t.isEmpty()) return
        val url = when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            !t.contains(' ') && t.contains('.') -> "https://$t"
            else -> "https://www.google.com/search?q=" + URLEncoder.encode(t, "UTF-8")
        }
        st.onPage = true
        st.address = url
        web().loadUrl(url)
    }

    if (!st.onPage) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            H1("Browser")
            PillField(query, { query = it }, "Cari atau ketik alamat", ime = ImeAction.Go, onGo = { go(query) })
            val sites = listOf(
                "Gofile" to "gofile.io", "Archive.org" to "archive.org",
                "Wikimedia Commons" to "commons.wikimedia.org", "Google" to "google.com"
            )
            sites.chunked(2).forEachIndexed { r, pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEachIndexed { c, (label, host) ->
                        val i = r * 2 + c
                        Box(
                            Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(28.dp))
                                .background(if (i % 3 == 0) p.tone else p.card)
                                .clickable { go(host) }.padding(horizontal = 20.dp),
                            contentAlignment = Alignment.CenterStart
                        ) { Text(label, color = if (i % 3 == 0) p.onTone else p.ink, fontWeight = FontWeight.Medium) }
                    }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(bottom = 100.dp)) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(p.card).clickable {
                        val w = st.web
                        if (w != null && w.canGoBack()) w.goBack() else st.onPage = false
                    },
                    contentAlignment = Alignment.Center
                ) { Text("←", color = p.ink, fontSize = 20.sp) }
                PillField(st.address, { st.address = it }, "Alamat situs", Modifier.weight(1f), ime = ImeAction.Go, onGo = { go(st.address) })
            }
            AndroidView(
                factory = { c -> web().also { (it.parent as? ViewGroup)?.removeView(it) } },
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        }
    }
}

// ---------- tab Setelan ----------

@Composable
private fun SettingsScreen(s: Settings) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        H1("Setelan")
        CardBox {
            Text("Warna tema", color = p.ink, fontWeight = FontWeight.Medium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val options = buildList {
                    if (Build.VERSION.SDK_INT >= 31) add(-1)
                    addAll(listOf(265, 215, 145, 340))
                }
                options.forEach { h ->
                    val selected = s.hue == h
                    val fill: Modifier =
                        if (h < 0) Modifier.background(Brush.sweepGradient(listOf(Color(0xFFE57373), Color(0xFFFFD54F), Color(0xFF81C784), Color(0xFF64B5F6), Color(0xFFBA68C8), Color(0xFFE57373))), CircleShape)
                        else Modifier.background(Color.hsl(h.toFloat(), .5f, .5f), CircleShape)
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).border(if (selected) 3.dp else 5.dp, if (selected) p.acc else p.app, CircleShape)
                            .then(fill).clickable { s.setHue(h) },
                        contentAlignment = Alignment.Center
                    ) { if (selected) Text("✓", color = Color.White, fontWeight = FontWeight.Bold) }
                }
            }
            if (Build.VERSION.SDK_INT >= 31) Text("Lingkaran berwarna pelangi mengikuti wallpaper.", color = p.dim, fontSize = 13.sp)
        }
        CardBox {
            Text("Koneksi per unduhan baru", color = p.ink, fontWeight = FontWeight.Medium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(4, 8, 16).forEach { n ->
                    val sel = s.connections == n
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp))
                            .background(if (sel) p.acc else p.tone).clickable { s.setConnections(n) },
                        contentAlignment = Alignment.Center
                    ) { Text("$n", color = if (sel) p.on else p.onTone, fontWeight = FontWeight.Medium) }
                }
            }
        }
        CardBox {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hanya lewat Wi-Fi", color = p.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (s.wifiOnly) PriButton("Aktif") { s.setWifiOnly(false) } else Pill("Mati", true) { s.setWifiOnly(true) }
            }
        }
    }
}
