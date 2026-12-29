package com.tiviinc.stream

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile

/**
 * Recordings in Live TV (round 20). A recording reads from the live buffer ([LiveTap]) of the same channel –
 * if you are watching the channel, it needs no second connection to the provider. If the running show is already
 * in the buffer, the recording starts at its beginning, otherwise from now. End: end of the show according to the TV guide plus
 * overrun, or by hand. Stored as .ts with a small .json next to it (channel, title, times).
 */
object Recorder {
    class Rec(
        val name: String, val channelId: String, val channel: String, val title: String, val file: File,
        val startMs: Long, @Volatile var endAtMs: Long, val tap: LiveTap,
        val docUri: String? = null, var metaUri: String? = null
    ) {
        @Volatile var bytes = 0L
        @Volatile var running = true
        @Volatile var error: String? = null
        internal var thread: Thread? = null
    }

    /** Finished or running recording on the storage. */
    class RecFile(
        val file: File, val channel: String, val title: String, val startMs: Long, val endMs: Long,
        val bytes: Long, val running: Boolean, val uploaded: Boolean = false,
        val docUri: String? = null, val metaUri: String? = null
    )

    val active = mutableStateListOf<Rec>()

    /** Bumps when a recording is saved, finished or deleted, so the External row reloads. */
    var revision by mutableStateOf(0)
        private set

    /** At most this long without a program end (safety in case nobody stops). */
    private const val MAX_MS = 4L * 3600_000

    /** Possible storage locations: internal storage and inserted USB sticks/SD cards (app folder, no permission needed). */
    fun dirs(c: Context): List<File> {
        val ext = runCatching { c.getExternalFilesDirs("recordings").filterNotNull() }.getOrDefault(emptyList())
        return ext.ifEmpty { listOf(File(c.filesDir, "recordings")) }
    }

    fun dirLabel(c: Context, i: Int, f: File): String {
        val free = runCatching { f.usableSpace }.getOrDefault(0L) / (1024L * 1024 * 1024)
        val kind = if (i == 0) "Interner Speicher" else "USB / Speicherkarte $i"
        return Lang.tr(kind) + " · " + free + " GB " + Lang.tr("frei")
    }

    fun dir(c: Context): File {
        val d = dirs(c)
        return (d.getOrNull(LiveSettings.recDir) ?: d.first()).also { it.mkdirs() }
    }

    fun isRecording(channelId: String): Boolean = active.any { it.channelId == channelId && it.running }

    /**
     * Start a recording of channel [ch] from the buffer [tap] (the buffer is held for it).
     * [prog] = running show (start/end), null = from now until stopped.
     */
    fun start(c: Context, ch: Item, prog: EpgEntry?, tap: LiveTap): Rec? {
        active.firstOrNull { it.channelId == ch.id && it.running }?.let { return it }
        val now = System.currentTimeMillis()
        val progStartMs = prog?.start?.let { it * 1000 }
        val fromTapMs = if (progStartMs != null) (progStartMs - tap.startedWall).coerceIn(tap.oldestMs(), tap.nowMs()) else tap.nowMs()
        val fromByte = if (tap.index.size() == 0) tap.start else tap.index.byteAt(fromTapMs)
        val startMs = tap.startedWall + tap.index.msAt(fromByte).coerceAtMost(tap.nowMs())
        val end = prog?.end?.let { it * 1000 + LiveSettings.recPad * 60_000L } ?: (now + MAX_MS)
        val title = prog?.title?.takeIf { it.isNotBlank() } ?: ch.title
        val name = TapLogic.fileName(ch.title, if (prog != null) title else "", startMs)
        val tree = storageTree(c)
        val file: File
        val docUri: String?
        val metaUri: String?
        if (tree != null) {
            val doc = createDoc(c, tree, name, "video/mp2t") ?: return null
            docUri = doc.toString()
            metaUri = createDoc(c, tree, name.removeSuffix(".ts") + ".json", "application/json")?.toString()
            file = File(name)
        } else {
            val dir = dir(c)
            if (dir.usableSpace < 300L * 1024 * 1024) return null
            file = File(dir, name)
            docUri = null
            metaUri = null
        }
        val r = Rec(name, ch.id, ch.title, title, file, startMs, end, tap.acquire(), docUri, metaUri)
        writeMeta(file, r, running = true)
        val t = Thread({ copy(r, fromByte) }, "Rec-" + ch.id)
        t.isDaemon = true
        r.thread = t
        active.add(r)
        revision++
        t.start()
        RecordService.update(c)
        return r
    }

    fun stop(c: Context, r: Rec) {
        r.running = false
        r.thread?.interrupt()
        RecordService.update(c)
    }

    fun stopFor(c: Context, channelId: String) { active.filter { it.channelId == channelId && it.running }.forEach { stop(c, it) } }

    private fun copy(r: Rec, fromByte: Long) {
        val at = longArrayOf(fromByte)
        val raf = arrayOfNulls<RandomAccessFile>(1)
        val idx = longArrayOf(-1)
        val buf = ByteArray(64 * 1024)
        val out = openOut(r)
        if (out == null) {
            r.error = "Speicher"
            r.running = false
            r.tap.release()
            done(r)
            return
        }
        try {
            out.use { stream ->
                while (r.running && System.currentTimeMillis() < r.endAtMs) {
                    val n = try { r.tap.read(at, buf, 0, buf.size, raf, idx) } catch (e: java.io.InterruptedIOException) { break }
                    if (n < 0) { r.error = r.tap.failure ?: "Verbindung beendet"; break }
                    if (n == 0) continue
                    stream.write(buf, 0, n)
                    r.bytes += n
                }
            }
        } catch (e: Exception) {
            r.error = e.javaClass.simpleName
        } finally {
            runCatching { raf[0]?.close() }
            r.running = false
            writeMeta(r.file, r, running = false)
            r.tap.release()
            done(r)
        }
    }

    @Volatile private var appCtx: Context? = null
    fun attach(c: Context) { appCtx = c.applicationContext }

    private fun done(r: Rec) {
        val c = appCtx
        // #280: a recording that ended without an error goes to Google Drive by itself when the switch is on
        if (c != null && r.docUri == null && r.error == null && DriveSync.available() && DriveSync.connected && DriveSync.autoRecordings(c)) DriveRecUpload.enqueue(c, r.file)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            active.remove(r)
            revision++
            if (c != null) RecordService.update(c)
        }
    }

    private fun metaFile(f: File) = File(f.path.removeSuffix(".ts") + ".json")

    private fun writeMeta(f: File, r: Rec, running: Boolean) {
        val json = JSONObject().put("ch", r.channel).put("chId", r.channelId).put("title", r.title)
            .put("start", r.startMs).put("end", if (running) 0L else System.currentTimeMillis()).put("bytes", r.bytes).toString()
        if (r.docUri != null) {
            val c = appCtx ?: return
            val uri = r.metaUri ?: return
            runCatching {
                c.contentResolver.openOutputStream(Uri.parse(uri), "wt")?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            }
            return
        }
        runCatching { metaFile(f).writeText(json) }
    }

    /** #280: remembers in the recording's info file that a copy is in Google Drive (the key "drive" is new; nothing else changes). */
    fun markUploaded(f: File) {
        runCatching {
            val mf = metaFile(f)
            val o = if (mf.isFile) JSONObject(mf.readText()) else JSONObject()
            mf.writeText(o.put("drive", true).toString())
        }
    }

    /** Recordings on the chosen folder and the app storage, newest first. */
    fun list(c: Context): List<RecFile> {
        val out = ArrayList<RecFile>()
        for (d in dirs(c)) {
            val files = d.listFiles { f -> f.isFile && f.name.endsWith(".ts") } ?: continue
            for (f in files) {
                val m = runCatching { JSONObject(metaFile(f).readText()) }.getOrNull()
                val running = active.any { it.docUri == null && it.file == f && it.running }
                out.add(RecFile(f, m?.optString("ch").orEmpty(), m?.optString("title")?.ifBlank { null } ?: f.name.removeSuffix(".ts"),
                    m?.optLong("start") ?: f.lastModified(), m?.optLong("end") ?: f.lastModified(), f.length(), running, m?.optBoolean("drive") == true))
            }
        }
        storageTree(c)?.let { out.addAll(listTree(c, it)) }
        for (r in active) {
            if (out.none { same(it, r) }) {
                out.add(RecFile(r.file, r.channel, r.title, r.startMs, if (r.running) 0L else System.currentTimeMillis(), r.bytes, r.running, false, r.docUri, r.metaUri))
            }
        }
        return out.sortedByDescending { it.startMs }
    }

    fun delete(c: Context, f: RecFile) {
        val app = c.applicationContext
        deleteQuiet(app, f)
        val name = f.file.name
        if (name.endsWith(".ts")) {
            for (d in dirs(app)) {
                val file = File(d, name)
                if (file.isFile) {
                    runCatching { file.delete() }
                    runCatching { metaFile(file).delete() }
                }
            }
            deleteNamed(app, name)
        }
        Devine.dropRecording(f.docUri ?: runCatching { fileUrl(f.file) }.getOrDefault(""))
        revision++
    }

    /** A recording as an entry to play (like a movie: seekable, progress is remembered). */
    fun itemOf(f: RecFile): Item {
        val url = f.docUri ?: fileUrl(f.file)
        val key = f.docUri ?: f.file.name
        return Item("rec:" + key.hashCode(), Kind.MOVIE, f.title, null, url, null, "Recordings")
    }

    /**
     * Removes one recording from the device and from the lists.
     * Used by Live TV and the External page so both delete the same file.
     */
    fun deleteByUrl(c: Context, url: String) {
        if (url.isBlank()) return
        val name = fileNameOf(url)
        val hits = runCatching { list(c) }.getOrDefault(emptyList()).filter { owns(it, url) || (name != null && it.file.name == name) }
        if (hits.isNotEmpty()) {
            hits.forEach { delete(c, it) }
            return
        }
        deleteAddress(c, url)
        if (name != null) {
            for (d in dirs(c)) {
                val file = File(d, name)
                if (file.isFile) {
                    runCatching { file.delete() }
                    runCatching { metaFile(file).delete() }
                }
            }
            deleteNamed(c, name)
        }
        Devine.dropRecording(url)
        revision++
    }

    private fun deleteQuiet(c: Context, f: RecFile) {
        active.filter { same(f, it) || (f.file.name.isNotEmpty() && it.name == f.file.name) }.forEach { stop(c, it) }
        if (f.docUri != null) {
            val uri = Uri.parse(f.docUri)
            if (!runCatching { DocumentsContract.deleteDocument(c.contentResolver, uri) }.getOrDefault(false)) {
                runCatching { c.contentResolver.delete(uri, null, null) }
            }
            f.metaUri?.let { mu ->
                val meta = Uri.parse(mu)
                if (!runCatching { DocumentsContract.deleteDocument(c.contentResolver, meta) }.getOrDefault(false)) {
                    runCatching { c.contentResolver.delete(meta, null, null) }
                }
            }
        } else {
            runCatching { f.file.delete() }
            runCatching { metaFile(f.file).delete() }
        }
    }

    /** Deletes a recording in the chosen folder by its file name, even if the stored address no longer matches. */
    private fun deleteNamed(c: Context, name: String) {
        val tree = storageTree(c) ?: return
        val root = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return
        val json = name.removeSuffix(".ts") + ".json"
        for (k in treeChildren(c, tree, root)) {
            if (k.name != name && k.name != json) continue
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, k.id)
            if (!runCatching { DocumentsContract.deleteDocument(c.contentResolver, uri) }.getOrDefault(false)) {
                runCatching { c.contentResolver.delete(uri, null, null) }
            }
        }
    }

    private fun deleteAddress(c: Context, url: String) {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        if (uri.scheme == "content") {
            if (!runCatching { DocumentsContract.deleteDocument(c.contentResolver, uri) }.getOrDefault(false)) {
                runCatching { c.contentResolver.delete(uri, null, null) }
            }
            return
        }
        val path = uri.path ?: return
        val f = File(path)
        runCatching { f.delete() }
        runCatching { metaFile(f).delete() }
    }

    private fun fileNameOf(url: String): String? {
        val last = runCatching { Uri.parse(url).lastPathSegment }.getOrNull() ?: return null
        val decoded = Uri.decode(last)
        return decoded.takeIf { it.endsWith(".ts") }
    }

    private fun owns(f: RecFile, url: String): Boolean {
        val own = f.docUri ?: fileUrl(f.file)
        if (own == url) return true
        val name = f.file.name
        if (name.isNotEmpty()) {
            if (url.endsWith("/$name") || url.endsWith(Uri.encode(name))) return true
            val decoded = runCatching { Uri.decode(url) }.getOrNull()
            if (decoded != null && decoded.endsWith("/$name")) return true
        }
        val path = runCatching { Uri.parse(url).path }.getOrNull() ?: return false
        return f.docUri == null && f.file.absolutePath == File(path).absolutePath
    }

    /** Folder chosen in Settings > Movies. Null keeps the app storage. */
    fun storageTree(c: Context): Uri? {
        val s = prefs(c).getString("rec_tree", null) ?: return null
        return runCatching { Uri.parse(s) }.getOrNull()?.takeIf { it != Uri.EMPTY }
    }

    fun storageLabel(c: Context): String? = prefs(c).getString("rec_tree_name", null)?.ifBlank { null }

    fun setStorage(c: Context, uri: Uri): Boolean = try {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val old = storageTree(c)
        if (old != null && old != uri) runCatching { c.contentResolver.releasePersistableUriPermission(old, flags) }
        c.contentResolver.takePersistableUriPermission(uri, flags)
        val name = folderName(c, uri) ?: uri.lastPathSegment ?: "Folder"
        prefs(c).edit().putString("rec_tree", uri.toString()).putString("rec_tree_name", name).apply()
        revision++
        true
    } catch (_: Exception) {
        false
    }

    private fun prefs(c: Context) = c.getSharedPreferences("ipvio_livetv", Context.MODE_PRIVATE)

    private fun openOut(r: Rec): OutputStream? {
        val uri = r.docUri ?: return FileOutputStream(r.file)
        val c = appCtx ?: return null
        return c.contentResolver.openOutputStream(Uri.parse(uri))
    }

    private fun same(f: RecFile, r: Rec): Boolean =
        if (r.docUri != null) f.docUri == r.docUri else f.docUri == null && f.file.absolutePath == r.file.absolutePath

    private fun createDoc(c: Context, tree: Uri, name: String, mime: String): Uri? = runCatching {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, root)
        DocumentsContract.createDocument(c.contentResolver, parent, mime, name)
    }.getOrNull()

    private data class TreeDoc(val id: String, val name: String)

    private fun listTree(c: Context, tree: Uri): List<RecFile> {
        val root = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return emptyList()
        val kids = treeChildren(c, tree, root)
        val jsonByName = HashMap<String, String>()
        for (k in kids) if (k.name.endsWith(".json")) jsonByName[k.name] = k.id
        val out = ArrayList<RecFile>()
        for (k in kids) {
            if (!k.name.endsWith(".ts")) continue
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, k.id).toString()
            val metaUri = jsonByName[k.name.removeSuffix(".ts") + ".json"]?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it).toString() }
            val m = metaUri?.let { readDoc(c, it) }
            val running = active.any { it.docUri == doc && it.running }
            out.add(RecFile(
                File(k.name), m?.optString("ch").orEmpty(),
                m?.optString("title")?.ifBlank { null } ?: k.name.removeSuffix(".ts"),
                m?.optLong("start") ?: 0L, m?.optLong("end") ?: 0L, m?.optLong("bytes") ?: 0L,
                running, m?.optBoolean("drive") == true, doc, metaUri
            ))
        }
        return out
    }

    private fun treeChildren(c: Context, tree: Uri, docId: String): List<TreeDoc> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cursor = runCatching {
            c.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
        }.getOrNull() ?: return emptyList()
        val out = ArrayList<TreeDoc>()
        cursor.use { q ->
            val idI = q.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameI = q.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            while (q.moveToNext()) {
                if (idI < 0) continue
                out.add(TreeDoc(q.getString(idI) ?: continue, if (nameI >= 0) q.getString(nameI) ?: "" else ""))
            }
        }
        return out
    }

    private fun readDoc(c: Context, uri: String): JSONObject? = runCatching {
        c.contentResolver.openInputStream(Uri.parse(uri))?.use { JSONObject(String(it.readBytes(), Charsets.UTF_8)) }
    }.getOrNull()

    private fun folderName(c: Context, tree: Uri): String? = runCatching {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        c.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { q ->
            if (q.moveToFirst()) q.getString(0) else null
        }
    }.getOrNull()
}

/**
 * Keeps the app alive while a recording runs ("Recording in progress" notification). Without this service
 * Android could end the app in the background and the recording would break off.
 */
class RecordService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val running = Recorder.active.filter { it.running }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, Lang.tr("Aufnahmen"), NotificationManager.IMPORTANCE_LOW))
        val text = running.joinToString(" · ") { it.channel + ": " + it.title }
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        val n = b.setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(Lang.tr("Aufnahme läuft"))
            .setContentText(text)
            .setOngoing(true)
            .build()
        // After startForegroundService() startForeground() must always follow – even if it ends right away again
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, n)
        } catch (e: Exception) {
            // Foreground not allowed: recording runs anyway as long as the app lives
        }
        if (running.isEmpty()) stopNow()
        return START_NOT_STICKY
    }

    private fun stopNow() {
        runCatching { if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true) }
        stopSelf()
    }

    /** Android 15+: time limit for background data transfer reached – end immediately (otherwise the app crashes). */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Recorder.active.toList().forEach { Recorder.stop(this, it) }
        stopNow()
    }

    companion object {
        private const val CHANNEL = "rec"
        private const val ID = 4711

        /** Start or end the service to match the running recordings. */
        fun update(c: Context) {
            val any = Recorder.active.any { it.running }
            val i = Intent(c, RecordService::class.java)
            runCatching {
                if (any) { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) }
                else c.stopService(i)
            }
        }
    }
}
