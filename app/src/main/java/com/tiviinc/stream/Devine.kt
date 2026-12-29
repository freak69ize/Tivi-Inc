package com.tiviinc.stream

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Local movies from SD card, USB or other external storage.
 * Each saved folder is its own row on Movies. Up and down in Settings move that row
 * among the other movie rows. Nothing is pinned to the top.
 * Posters are a frame from five minutes in. The big background is a frame from ten minutes in.
 */
object Devine {
    /** Sidebar entry under Movies. Not part of the reorderable menu list. */
    const val TAB = 20
    const val DEFAULT_NAME = "External"
    const val PAGE = 23
    private const val PREFS = "ipvio_devine"
    private const val FIVE_MIN_US = 5L * 60L * 1_000_000L
    private const val TEN_MIN_US = 10L * 60L * 1_000_000L
    private const val MAX_VIDEOS = 400
    private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "m4v", "webm", "ts", "m2ts", "wmv", "mpg", "mpeg", "3gp", "flv")

    class Folder(
        val key: String,
        val uri: String,
        val name: String,
        items0: List<Item> = emptyList(),
        scanning0: Boolean = false,
        after0: String = "@end",
        ord0: Int = 0
    ) {
        var items by mutableStateOf(items0)
        var scanning by mutableStateOf(scanning0)
        /** Row this folder follows. "" = first on the page. "@end" = after the playlist rows. */
        var after by mutableStateOf(after0)
        var ord by mutableStateOf(ord0)
    }

    var folders by mutableStateOf<List<Folder>>(emptyList())
        private set

    var sideName by mutableStateOf(DEFAULT_NAME)
        private set

    fun sidebarName(): String = sideName.ifBlank { DEFAULT_NAME }

    fun setSidebarName(ctx: Context, name: String) {
        val n = name.trim().ifBlank { DEFAULT_NAME }
        sideName = n
        prefs(ctx).edit().putString("side", if (n == DEFAULT_NAME) "" else n).apply()
    }

    fun resetSidebarName(ctx: Context) = setSidebarName(ctx, DEFAULT_NAME)

    /** Playlist rows on Movies, last time that page was shown. Settings uses this to move a folder past them. */
    var rowIds by mutableStateOf<List<String>>(emptyList())
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()
    private val backgrounds = HashMap<String, String>()
    private var started = false
    /** Bumps when a 10-minute background frame is saved, so the billboard picks it up. */
    var bgTick by mutableStateOf(0)
        private set

    fun background(item: Item): String? {
        bgTick
        return backgrounds[item.id]
    }

    fun owns(item: Item): Boolean = item.id.startsWith("devine:")

    /** Drops a deleted recording from any External folder row that is still showing that file. */
    fun dropRecording(url: String) {
        if (url.isBlank()) return
        val decoded = runCatching { Uri.decode(url) }.getOrDefault(url)
        val name = runCatching { Uri.parse(url).lastPathSegment }.getOrNull()?.let { Uri.decode(it) }
        folders.forEach { folder ->
            val next = folder.items.filterNot { item ->
                val u = item.url
                u == url || runCatching { Uri.decode(u) }.getOrDefault(u) == decoded ||
                    (name != null && name.endsWith(".ts") && (u.endsWith(name) || u.endsWith(Uri.encode(name)) || Uri.decode(u).endsWith(name)))
            }
            if (next.size != folder.items.size) folder.items = next
        }
    }

    fun meta(item: Item): Meta {
        val frame = find(item.id)?.logo ?: item.logo
        val wide = background(item) ?: frame
        return Meta(tmdbId = 0, isTv = false, poster = frame, backdrop = wide, overview = null, rating = null, year = null)
    }

    fun rowTitle(folder: Folder): String {
        val same = folders.filter { it.name == folder.name }
        if (same.size <= 1) return folder.name
        val n = same.indexOfFirst { it.key == folder.key } + 1
        return if (n <= 1) folder.name else folder.name + " " + n
    }

    fun start(ctx: Context) {
        refresh(ctx, force = false)
    }

    /** Read every saved folder again. Called each time the app comes to the front. */
    fun refresh(ctx: Context) {
        refresh(ctx, force = true)
    }

    private fun refresh(ctx: Context, force: Boolean) {
        val app = ctx.applicationContext
        if (!started) {
            started = true
            folders = load(app)
            rowIds = loadRows(app)
            sideName = prefs(app).getString("side", null)?.trim()?.ifBlank { DEFAULT_NAME } ?: DEFAULT_NAME
        }
        if (!force && jobs.isNotEmpty()) return
        folders.forEach { scan(app, it) }
    }

    /** Movies page tells us which playlist rows exist, so the arrows can move a folder past them. */
    fun noteRows(ctx: Context, ids: List<String>) {
        if (ids == rowIds) return
        rowIds = ids
        val arr = JSONArray()
        ids.forEach { arr.put(it) }
        prefs(ctx).edit().putString("rows", arr.toString()).apply()
    }

    /**
     * Playlist row ids, then each folder inserted after the row it follows.
     * Folders are not forced to the top.
     */
    fun arrange(standards: List<String>, list: List<Folder> = folders): List<String> {
        val seq = standards.toMutableList()
        val heads = list.filter { it.after.isEmpty() }.sortedBy { it.ord }
        seq.addAll(0, heads.map { "f:" + it.key })
        val pending = list.filter { it.after.isNotEmpty() && it.after != "@end" }.sortedByDescending { it.ord }.toMutableList()
        var guard = pending.size * pending.size + 1
        while (pending.isNotEmpty() && guard-- > 0) {
            val f = pending.firstOrNull { seq.contains(it.after) } ?: break
            pending.remove(f)
            val at = seq.indexOf(f.after)
            seq.add(at + 1, "f:" + f.key)
        }
        list.filter { it.after == "@end" }.sortedBy { it.ord }.forEach { seq.add("f:" + it.key) }
        pending.sortedBy { it.ord }.forEach { seq.add("f:" + it.key) }
        return seq
    }

    /** Move one folder one place up (-1) or down (+1) among the External rows. Favorites stays above them. */
    fun move(ctx: Context, key: String, dir: Int) {
        val order = arrange(emptyList()).filter { it.startsWith("f:") }.toMutableList()
        val token = "f:$key"
        val i = order.indexOf(token)
        if (i < 0) return
        val j = i + dir
        if (j !in order.indices) return
        val tmp = order[i]
        order[i] = order[j]
        order[j] = tmp
        order.forEachIndexed { idx, t ->
            val f = folders.firstOrNull { it.key == t.removePrefix("f:") } ?: return@forEachIndexed
            f.after = "@end"
            f.ord = idx
        }
        folders = folders.toList()
        save(ctx)
    }

    /** Movies marked with the detail-page Favorite button, playlist titles and local ones. */
    fun favorites(byId: Map<String, Item>): List<Item> {
        return Library.favs.mapNotNull { id ->
            if (id.startsWith("devine:")) find(id) else byId[id]?.takeIf { it.kind == Kind.MOVIE }
        }
    }

    fun remember(ctx: Context, uri: Uri) {
        val app = ctx.applicationContext
        val text = uri.toString()
        if (folders.any { it.uri == text }) return
        app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val name = displayName(app, uri) ?: uri.lastPathSegment ?: "Folder"
        val folder = Folder(key = hash(text).take(12), uri = text, name = name, scanning0 = true, after0 = "@end", ord0 = (folders.maxOfOrNull { it.ord } ?: -1) + 1)
        folders = folders + folder
        started = true
        save(app)
        scan(app, folder)
    }

    fun remove(ctx: Context, key: String) {
        forget(ctx, key, cancelJob = true)
    }

    private fun forget(ctx: Context, key: String, cancelJob: Boolean) {
        val app = ctx.applicationContext
        val folder = folders.firstOrNull { it.key == key } ?: return
        if (cancelJob) jobs.remove(key)?.cancel()
        runCatching {
            app.contentResolver.releasePersistableUriPermission(Uri.parse(folder.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        folder.items.forEach { dropThumbs(it) }
        folders = folders.filter { it.key != key }
        save(app)
    }

    private fun find(id: String): Item? {
        for (f in folders) {
            val hit = f.items.firstOrNull { it.id == id }
            if (hit != null) return hit
        }
        return null
    }

    private fun scan(ctx: Context, folder: Folder) {
        jobs.remove(folder.key)?.cancel()
        folder.scanning = true
        val tree = runCatching { Uri.parse(folder.uri) }.getOrNull() ?: run {
            folder.scanning = false
            return
        }
        jobs[folder.key] = scope.launch {
            val treeState = folderState(ctx, tree)
            if (!isActive) return@launch
            if (treeState == 0) {
                withContext(Dispatchers.Main) { forget(ctx, folder.key, cancelJob = false) }
                return@launch
            }
            val found = if (treeState == 1) runCatching { collect(ctx, tree) }.getOrNull() else null
            if (!isActive) return@launch
            if (found == null) {
                withContext(Dispatchers.Main) { folder.scanning = false }
                return@launch
            }
            val showAsWeGo = folder.items.isEmpty()
            val built = ArrayList<Item>(found.size)
            for (doc in found) {
                if (!isActive) return@launch
                val frame = runCatching { frameFile(ctx, tree, doc) }.getOrNull()
                val builtItem = itemOf(folder, tree, doc, frame)
                val bg = File(File(ctx.filesDir, "devine"), hash(doc.id) + "-bg.jpg")
                built.add(builtItem)
                val snap = built.toList()
                withContext(Dispatchers.Main) {
                    if (bg.exists() && bg.length() > 0) {
                        val uri = Uri.fromFile(bg).toString()
                        if (backgrounds[builtItem.id] != uri) {
                            backgrounds[builtItem.id] = uri
                            bgTick++
                        }
                    }
                    if (showAsWeGo) folder.items = snap
                }
            }
            withContext(Dispatchers.Main) {
                val keep = built.map { it.id }.toSet()
                folder.items.filter { it.id !in keep }.forEach { dropThumbs(it) }
                folder.items = built.toList()
                folder.scanning = false
            }
        }
    }

    /** 1 = the folder is still in storage, 0 = it was deleted, -1 = storage could not be read. */
    private fun folderState(ctx: Context, tree: Uri): Int = try {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val cursor = ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
        if (cursor == null) -1 else cursor.use { if (it.moveToFirst()) 1 else 0 }
    } catch (_: Exception) {
        -1
    }

    private fun dropThumbs(item: Item) {
        backgrounds.remove(item.id)
        val path = item.logo?.let { runCatching { Uri.parse(it).path }.getOrNull() } ?: return
        runCatching { File(path).delete() }
        if (path.endsWith(".jpg")) runCatching { File(path.removeSuffix(".jpg") + "-bg.jpg").delete() }
    }

    private fun itemOf(folder: Folder, tree: Uri, doc: Doc, frame: File?): Item {
        val title = doc.name.substringBeforeLast('.').ifBlank { doc.name }
        val play = DocumentsContract.buildDocumentUriUsingTree(tree, doc.id)
        return Item(
            id = "devine:" + folder.key + ":" + doc.id,
            kind = Kind.MOVIE,
            title = title,
            year = null,
            url = play.toString(),
            logo = frame?.takeIf { it.exists() && it.length() > 0 }?.let { Uri.fromFile(it).toString() },
            group = folder.name
        )
    }

    private data class Doc(val id: String, val name: String, val mime: String)

    private fun collect(ctx: Context, tree: Uri): List<Doc>? {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val out = ArrayList<Doc>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(root to 0)
        var rootListed = false
        while (queue.isNotEmpty() && out.size < MAX_VIDEOS) {
            val (id, depth) = queue.removeFirst()
            val kids = children(ctx, tree, id)
            if (kids == null) {
                if (id == root && !rootListed) return null
                continue
            }
            if (id == root) rootListed = true
            for (doc in kids) {
                if (out.size >= MAX_VIDEOS) break
                if (doc.mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (depth < 6 && !doc.name.startsWith(".")) queue.add(doc.id to depth + 1)
                } else if (isVideo(doc)) out.add(doc)
            }
        }
        return out.sortedBy { it.name.lowercase() }
    }

    private fun isVideo(doc: Doc): Boolean {
        if (doc.mime.startsWith("video/")) return true
        val ext = doc.name.substringAfterLast('.', "").lowercase()
        return ext in VIDEO_EXT
    }

    private fun children(ctx: Context, tree: Uri, docId: String): List<Doc>? {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cursor = try {
            ctx.contentResolver.query(
                uri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ),
                null, null, null
            )
        } catch (_: Exception) {
            null
        } ?: return null
        val out = ArrayList<Doc>()
        cursor.use { c ->
            val idI = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameI = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeI = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (c.moveToNext()) {
                if (idI < 0) continue
                out.add(Doc(c.getString(idI) ?: continue, if (nameI >= 0) c.getString(nameI) ?: "" else "", if (mimeI >= 0) c.getString(mimeI) ?: "" else ""))
            }
        }
        return out
    }

    private fun frameFile(ctx: Context, tree: Uri, doc: Doc): File? {
        val dir = File(ctx.filesDir, "devine").also { it.mkdirs() }
        val poster = File(dir, hash(doc.id) + ".jpg")
        val bg = File(dir, hash(doc.id) + "-bg.jpg")
        if (poster.exists() && poster.length() > 0 && bg.exists() && bg.length() > 0) return poster
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, doc.id)
        val retriever = MediaMetadataRetriever()
        try {
            val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return null
            pfd.use {
                retriever.setDataSource(it.fileDescriptor)
                val durUs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000L
                if (!(poster.exists() && poster.length() > 0)) {
                    grab(retriever, atUs(durUs, FIVE_MIN_US), poster, 480)
                }
                if (!(bg.exists() && bg.length() > 0)) {
                    grab(retriever, atUs(durUs, TEN_MIN_US), bg, 960)
                }
            }
            return poster.takeIf { it.exists() && it.length() > 0 }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun atUs(durUs: Long, want: Long): Long = when {
        durUs <= 0L -> want
        durUs > want + 1_000_000L -> want
        else -> (durUs - 500_000L).coerceAtLeast(0L)
    }

    private fun grab(retriever: MediaMetadataRetriever, at: Long, out: File, maxW: Int) {
        var bmp = retriever.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST)
            ?: retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: return
        if (bmp.width > maxW) {
            val h = (bmp.height * (maxW.toFloat() / bmp.width)).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, maxW, h, true)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }
        FileOutputStream(out).use { stream -> bmp.compress(Bitmap.CompressFormat.JPEG, 82, stream) }
        bmp.recycle()
    }

    private fun hash(s: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        return d.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun load(ctx: Context): List<Folder> {
        val raw = prefs(ctx).getString("folders", null)
        if (raw != null) {
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
            val out = ArrayList<Folder>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uri = o.optString("uri")
                if (uri.isBlank()) continue
                val name = o.optString("name").ifBlank { "Folder" }
                val key = o.optString("key").ifBlank { hash(uri).take(12) }
                val after = if (o.has("after")) o.optString("after") else "@end"
                val ord = o.optInt("ord", i)
                out.add(Folder(key, uri, name, after0 = after, ord0 = ord))
            }
            return out
        }
        val tree = prefs(ctx).getString("tree", null) ?: return emptyList()
        val name = prefs(ctx).getString("name", null) ?: "Folder"
        return listOf(Folder(hash(tree).take(12), tree, name))
    }

    private fun save(ctx: Context) {
        val arr = JSONArray()
        folders.forEach { f ->
            arr.put(JSONObject().put("key", f.key).put("uri", f.uri).put("name", f.name).put("after", f.after).put("ord", f.ord))
        }
        prefs(ctx).edit().putString("folders", arr.toString()).remove("tree").remove("name").apply()
    }

    private fun displayName(ctx: Context, tree: Uri): String? = runCatching {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun loadRows(ctx: Context): List<String> {
        val raw = prefs(ctx).getString("rows", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }
    }
}

/** Settings > Movies. Same rows as the other settings pages. */
@Composable
fun DevineSettingsPage(ctx: Context) {
    val prefer = remember { booleanArrayOf(true) }
    val pick = rememberLauncherForActivityResult(ChooserOpenDocumentTree { prefer[0] }) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (Devine.folders.any { it.uri == uri.toString() }) {
            AppToast.show(ctx, "That folder is already added.")
            return@rememberLauncherForActivityResult
        }
        val ok = runCatching { Devine.remember(ctx, uri) }.isSuccess
        if (!ok) AppToast.show(ctx, "This folder could not be saved.")
    }
    SectionTitle("Sidebar")
    Hint("This name is shown under Movies. Leave it blank to use External.")
    var side by remember { mutableStateOf(Devine.sidebarName()) }
    Row(
        Modifier.fillMaxWidth().widthIn(max = 760.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Field(side, { side = it; Devine.setSidebarName(ctx, it) }, "External", modifier = Modifier.weight(1f))
        SmallPill("Reset") { Devine.resetSidebarName(ctx); side = Devine.DEFAULT_NAME }
    }
    SectionTitle("Folders")
    FileExplorerRow(ctx)
    Hint("Add as many folders as you want from an SD card, USB drive or other external storage. Each folder is its own row on the External page, titled with the folder name. The arrows move that row up or down. Posters are a frame from five minutes into the video.")
    PillRow {
        PillButton("Add a folder", icon = AIcon.Plus) {
            launchPicker(prefer, FileExplorerPref.pkg(ctx) != null, FileExplorerPref.failMessage(), { AppToast.show(ctx, it) }, { pick.launch(null) }, "This device has no folder picker.")
        }
    }
    val list = Devine.folders
    if (list.isEmpty()) Hint("No folders yet.")
    val shown = Devine.arrange(emptyList()).mapNotNull { token ->
        if (!token.startsWith("f:")) null else list.firstOrNull { it.key == token.removePrefix("f:") }
    }
    shown.forEach { folder ->
        FolderLine(folder, onUp = { Devine.move(ctx, folder.key, -1) }, onDown = { Devine.move(ctx, folder.key, 1) }) { Devine.remove(ctx, folder.key) }
    }
    SectionTitle("Recordings storage")
    Hint("Live recordings are saved in this folder and shown in the Recordings row at the bottom of the External page.")
    var recName by remember { mutableStateOf(Recorder.storageLabel(ctx)) }
    val recPrefer = remember { booleanArrayOf(true) }
    val recPick = rememberLauncherForActivityResult(ChooserOpenDocumentTree(write = true) { recPrefer[0] }) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (Recorder.setStorage(ctx, uri)) recName = Recorder.storageLabel(ctx) ?: "Folder"
        else AppToast.show(ctx, "This folder could not be saved.")
    }
    Text(recName ?: "No folder chosen yet", color = Muted, fontSize = 15.sp)
    PillRow {
        PillButton("Recordings storage") {
            launchPicker(recPrefer, FileExplorerPref.pkg(ctx) != null, FileExplorerPref.failMessage(), { AppToast.show(ctx, it) }, { recPick.launch(null) }, "This device has no folder picker.")
        }
    }
}

@Composable
private fun FolderLine(folder: Devine.Folder, onUp: () -> Unit, onDown: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().widthIn(max = 760.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(Devine.rowTitle(folder), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, raw = true)
            Text(
                when {
                    folder.scanning && folder.items.isEmpty() -> "Reading the folder …"
                    folder.scanning -> "${folder.items.size} videos · still reading"
                    folder.items.isEmpty() -> "No videos in this folder"
                    else -> "${folder.items.size} videos"
                },
                color = Muted, fontSize = 15.sp
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ArrowButton(AIcon.Up, onUp)
            ArrowButton(AIcon.Down, onDown)
        }
        ConfirmPill("Remove", danger = false, onConfirm = onRemove)
    }
}

@Composable
private fun ArrowButton(icon: AIcon, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(DS.RadiusField)
    Box(
        Modifier.size(48.dp).clip(shape)
            .background(if (f) DS.FocusFill else Color.Transparent)
            .border(DS.Line, if (f) DS.FocusFill else DS.Hairline, shape)
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { AppIcon(icon, if (f) DS.FocusInk else Color.White, size = 22.dp) }
}

/** One folder row on Movies. Scrolls with the page like the other rows. */
@Composable
fun DevineFolderRow(folder: Devine.Folder, onOpen: (Item) -> Unit, upReq: FocusRequester? = null, leftReq: FocusRequester? = null, grabFocus: Boolean = false, onGrabbed: () -> Unit = {}) {
    val list = folder.items
    val title = Devine.rowTitle(folder)
    if (list.isEmpty()) {
        Column {
            RowTitle(title, null, null, raw = true, onAll = null)
            EmptyHint(if (folder.scanning) "Reading the folder …" else "No videos in this folder.")
        }
        return
    }
    val headerReq = remember { FocusRequester() }
    val firstCard = remember { FocusRequester() }
    LaunchedEffect(grabFocus) {
        if (!grabFocus) return@LaunchedEffect
        repeat(10) {
            if (runCatching { firstCard.requestFocus() }.getOrDefault(false)) { onGrabbed(); return@LaunchedEffect }
            delay(40)
        }
    }
    val style = if (General.cardArt == 1) CARD_LAND else CARD_POSTER
    CardRow(
        title, list, style, onOpen, null,
        RowStates.get("1|" + folder.key), headerReq, firstCard,
        raw = true, upReq = upReq, leftReq = leftReq
    )
}

/** Recordings from live channels. Long press asks before the file is deleted. */
@Composable
fun RecordingsRow(onOpen: (Item) -> Unit) {
    val ctx = LocalContext.current
    val rev = Recorder.revision
    val running = Recorder.active.size
    val items by produceState<List<Item>?>(null, rev, running) {
        value = withContext(Dispatchers.IO) { Recorder.list(ctx).map { Recorder.itemOf(it) } }
    }
    var pending by remember { mutableStateOf<Item?>(null) }
    var gone by remember { mutableStateOf(setOf<String>()) }
    val style = if (General.cardArt == 1) CARD_LAND else CARD_POSTER
    val shown = items?.filter { it.id !in gone }
    if (shown == null || shown.isEmpty()) {
        Column {
            RowTitle("Recordings", null, null, raw = true, onAll = null)
            if (shown != null) EmptyHint("No recordings yet.")
        }
    } else {
        CardRow(
            "Recordings", shown, style, onOpen, null,
            RowStates.get("ext|rec"), raw = true, onLong = { pending = it }
        )
    }
    pending?.let { item ->
        Dialog(onDismissRequest = { pending = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val cancel = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
            Column(
                Modifier.width(560.dp).clip(RoundedCornerShape(DS.RadiusPanel)).background(Surf)
                    .border(DS.Line, DS.Hairline, RoundedCornerShape(DS.RadiusPanel)).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Delete this recording?", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(item.title, color = Color.White, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, raw = true)
                Text("This removes the file from storage.", color = Muted, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Delete", danger = true) {
                        gone = gone + item.id
                        Recorder.deleteByUrl(ctx, item.url)
                        pending = null
                    }
                    PillButton("Cancel", light = true, modifier = Modifier.focusRequester(cancel)) { pending = null }
                }
            }
        }
    }
}
