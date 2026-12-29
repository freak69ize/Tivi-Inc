package com.tiviinc.stream

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts

private const val OPEN_WITH = "Open with"

/** CreateDocument. A saved file manager is opened directly; otherwise the system Open With dialog. */
internal class ChooserCreateDocument(
    private val usePreferred: () -> Boolean,
    mime: String
) : ActivityResultContracts.CreateDocument(mime) {
    override fun createIntent(context: Context, input: String): Intent {
        val inner = super.createIntent(context, input)
        if (usePreferred()) FileExplorerPref.pin(context, inner)?.let { return it }
        return Intent.createChooser(inner, OPEN_WITH)
    }
}

/** OpenDocument. A saved file manager is opened directly; otherwise the system Open With dialog. */
internal class ChooserOpenDocument(
    private val usePreferred: () -> Boolean
) : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent {
        val inner = super.createIntent(context, input)
        if (usePreferred()) FileExplorerPref.pin(context, inner)?.let { return it }
        return Intent.createChooser(inner, OPEN_WITH)
    }
}

/** OpenDocumentTree. A saved file manager is opened directly; otherwise the system Open With dialog. */
internal class ChooserOpenDocumentTree(
    private val write: Boolean = false,
    private val usePreferred: () -> Boolean
) : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: Context, input: Uri?): Intent {
        var flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        if (write) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val inner = super.createIntent(context, input).addFlags(flags)
        if (usePreferred()) FileExplorerPref.pin(context, inner)?.let { return it }
        return Intent.createChooser(inner, OPEN_WITH)
    }
}

/** Try the preferred file manager first. If it will not open, show [fail] and use the system chooser. */
internal fun launchPicker(usePreferred: BooleanArray, hasPreferred: Boolean, fail: String, onMessage: (String) -> Unit, launch: () -> Unit, systemFail: String) {
    usePreferred[0] = hasPreferred
    try {
        launch()
    } catch (e: Exception) {
        android.util.Log.w("TiviPicker", "picker launch failed preferred=$hasPreferred", e)
        if (hasPreferred) {
            onMessage(fail)
            usePreferred[0] = false
            try {
                launch()
            } catch (e2: Exception) {
                android.util.Log.w("TiviPicker", "system picker failed", e2)
                onMessage(systemFail)
            }
        } else {
            onMessage(systemFail)
        }
    }
}
