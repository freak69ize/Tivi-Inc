package com.ipvio.stream

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Local movies for the Devine row: one folder on SD card, USB or other external storage.
 * Each poster and the detail-page background is a frame from five minutes into that video.
 */
object Devine {
    const val PAGE = 23
    private const val PREFS = "ipvio_devine"
    private const val FIVE_MIN_US = 5L * 60L * 1_000_000L
    private const val MAX_VIDEOS = 400
    private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "m4v", "webm", "ts", "m2ts", "wmv", "mpg", "mpeg", "3gp", "flv")

    var items by mutableStateOf<List<Item>>(emptyList())
        private set
    var folderLabel by mutableStateOf<String?>(null)
        private set
    var scanning by mutableStateOf(false)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var started = false

    fun owns(item: Item): Boolean = item.id.startsWith("devine:")

    fun meta(item: Item): Meta {
        val frame = (items.firstOrNull { it.id == item.id } ?: item).logo
        return Meta(tmdbId = 0, isTv = false, poster = frame, backdrop = frame, overview = null, rating = null, year = null)
    }

    fun start(ctx: Context) {
        if (started) return
        started = true
        val app = ctx.applicationContext
        val uri = savedUri(app) ?: return
        folderLabel = savedName(app)
        rescan(app, uri)
    }

    fun remember(ctx: Context, uri: Uri) {
        val app = ctx.applicationContext
        app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val name = displayName(app, uri) ?: uri.lastPathSegment ?: "Folder"
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("tree", uri.toString())
            .putString("name", name)
            .apply()
        folderLabel = name
        started = true
        rescan(app, uri)
    }

    fun clear(ctx: Context) {
        val app = ctx.applicationContext
        job?.cancel()
        job = null
        savedUri(app)?.let { uri ->
            runCatching { app.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        folderLabel = null
        items = emptyList()
        scanning = false
        runCatching { File(app.filesDir, "devine").deleteRecursively() }
    }

    private fun rescan(ctx: Context, tree: Uri) {
        job?.cancel()
        scanning = true
        items = emptyList()
        job = scope.launch {
            val found = runCatching { collect(ctx, tree) }.getOrDefault(emptyList())
            val built = ArrayList<Item>(found.size)
            for (doc in found) {
                if (!isActive) return@launch
                val frame = runCatching { frameFile(ctx, tree, doc) }.getOrNull()
                built.add(itemOf(tree, doc, frame))
                val snap = built.toList()
                withContext(Dispatchers.Main) { items = snap }
            }
            withContext(Dispatchers.Main) { scanning = false }
        }
    }

    private fun itemOf(tree: Uri, doc: Doc, frame: File?): Item {
        val title = doc.name.substringBeforeLast('.').ifBlank { doc.name }
        val play = DocumentsContract.buildDocumentUriUsingTree(tree, doc.id)
        return Item(
            id = "devine:" + doc.id,
            kind = Kind.MOVIE,
            title = title,
            year = null,
            url = play.toString(),
            logo = frame?.takeIf { it.exists() && it.length() > 0 }?.let { Uri.fromFile(it).toString() },
            group = "Devine"
        )
    }

    private data class Doc(val id: String, val name: String, val mime: String)

    private fun collect(ctx: Context, tree: Uri): List<Doc> {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val out = ArrayList<Doc>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(root to 0)
        while (queue.isNotEmpty() && out.size < MAX_VIDEOS) {
            val (id, depth) = queue.removeFirst()
            for (doc in children(ctx, tree, id)) {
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

    private fun children(ctx: Context, tree: Uri, docId: String): List<Doc> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val out = ArrayList<Doc>()
        ctx.contentResolver.query(
            uri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null, null, null
        )?.use { c ->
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
        val out = File(dir, hash(doc.id) + ".jpg")
        if (out.exists() && out.length() > 0) return out
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, doc.id)
        val retriever = MediaMetadataRetriever()
        try {
            val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return null
            pfd.use {
                retriever.setDataSource(it.fileDescriptor)
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val durUs = durMs * 1000L
                val at = when {
                    durUs <= 0L -> FIVE_MIN_US
                    durUs > FIVE_MIN_US + 1_000_000L -> FIVE_MIN_US
                    else -> (durUs - 500_000L).coerceAtLeast(0L)
                }
                var bmp = retriever.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return null
                val maxW = 480
                if (bmp.width > maxW) {
                    val h = (bmp.height * (maxW.toFloat() / bmp.width)).toInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bmp, maxW, h, true)
                    if (scaled !== bmp) bmp.recycle()
                    bmp = scaled
                }
                FileOutputStream(out).use { stream -> bmp.compress(Bitmap.CompressFormat.JPEG, 82, stream) }
                bmp.recycle()
            }
            return out
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun hash(s: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        return d.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun savedUri(ctx: Context): Uri? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("tree", null)?.let { runCatching { Uri.parse(it) }.getOrNull() }

    private fun savedName(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("name", null)

    private fun displayName(ctx: Context, tree: Uri): String? = runCatching {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}

/** Settings > Movies. Same rows as the other settings pages. */
@Composable
fun DevineSettingsPage(ctx: Context) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching { Devine.remember(ctx, uri) }.isSuccess
        if (!ok) AppToast.show(ctx, "This folder could not be saved.")
    }
    SectionTitle("Folder")
    Hint("Movies from a folder on an SD card, USB drive or other external storage. They show in the Devine row on the Movies page. Each picture is a frame from five minutes into the video.")
    val label = Devine.folderLabel
    if (label != null) Hint("Current folder: $label") else Hint("No folder selected yet.")
    if (Devine.scanning) Hint("Reading the folder …")
    else if (label != null) Hint("${Devine.items.size} videos")
    PillRow {
        PillButton("Add a folder", icon = AIcon.Plus) {
            runCatching { pick.launch(null) }.onFailure {
                AppToast.show(ctx, "This device has no folder picker.")
            }
        }
        if (label != null) ConfirmPill("Remove folder", danger = false) { Devine.clear(ctx) }
    }
}

/** First row on the Movies page. Scrolls with the other rows. */
@Composable
fun DevineRow(onOpen: (Item) -> Unit, upReq: FocusRequester?, leftReq: FocusRequester?) {
    val list = Devine.items
    if (list.isEmpty()) {
        Column {
            RowTitle("Devine", null, null, raw = true, onAll = null)
            EmptyHint(
                when {
                    Devine.scanning -> "Reading the folder …"
                    Devine.folderLabel == null -> "Choose a folder under Settings > Movies."
                    else -> "No videos in this folder."
                }
            )
        }
        return
    }
    val headerReq = remember { FocusRequester() }
    val firstCard = remember { FocusRequester() }
    val style = if (General.cardArt == 1) CARD_LAND else CARD_POSTER
    CardRow(
        "Devine", list, style, onOpen, null,
        RowStates.get("1|Devine"), headerReq, firstCard,
        raw = true, upReq = upReq, leftReq = leftReq
    )
}
