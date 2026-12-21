package com.tiviinc.stream

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts

private const val OPEN_WITH = "Open with"

/** CreateDocument, then the system Open With dialog so the Shield explorer is not forced. */
internal class ChooserCreateDocument(mime: String) : ActivityResultContracts.CreateDocument(mime) {
    override fun createIntent(context: Context, input: String): Intent =
        Intent.createChooser(super.createIntent(context, input), OPEN_WITH)
}

/** OpenDocument, then the system Open With dialog. */
internal class ChooserOpenDocument : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        Intent.createChooser(super.createIntent(context, input), OPEN_WITH)
}

/** OpenDocumentTree, then the system Open With dialog. The grant can be persisted. */
internal class ChooserOpenDocumentTree : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: Context, input: Uri?): Intent {
        val inner = super.createIntent(context, input).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )
        return Intent.createChooser(inner, OPEN_WITH)
    }
}
