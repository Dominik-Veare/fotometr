package cz.fotometr.app.ui.apartment

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns

const val EXPORT_MIME_PDF = "application/pdf"
const val EXPORT_MIME_DXF = "application/dxf"
const val EXPORT_MIME_PNG = "image/png"
private const val MIME_ANY = "*/*"
private const val MIME_BINARY = "application/octet-stream"

/**
 * Opens an exported document in another app. Returns false when no installed app can show it.
 *
 * Activities are started directly (no pre-flight `resolveActivity`), so this needs no
 * `<queries>` package-visibility declaration. Few apps register for the DXF MIME type, so for
 * anything other than PDF a generic chooser is offered as a fallback.
 */
fun openExportedFile(context: Context, uri: Uri, mimeType: String): Boolean {
    if (startViewer(context, uri, mimeType, viaChooser = false)) return true
    if (mimeType == EXPORT_MIME_PDF || mimeType == EXPORT_MIME_PNG || mimeType == MIME_ANY) return false
    return startViewer(context, uri, MIME_ANY, viaChooser = true)
}

/** Offers the exported document to other apps (e-mail, messengers, cloud drives). */
fun shareExportedFile(context: Context, uri: Uri, mimeType: String, title: String): Boolean {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        // ClipData is what actually carries the URI grant through the system chooser.
        clipData = ClipData.newRawUri(title, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, title).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return startSafely(context, chooser)
}

/** MIME type to use when sharing: DXF has no widely recognised type, so send it as binary. */
fun shareMimeTypeFor(exportMimeType: String): String = when (exportMimeType) {
    EXPORT_MIME_PDF -> EXPORT_MIME_PDF
    EXPORT_MIME_PNG -> EXPORT_MIME_PNG
    else -> MIME_BINARY
}

/** Display name of a document Uri, or null when the provider does not report one. Call off the main thread. */
fun exportedFileDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
    }
}.getOrNull()?.takeIf { it.isNotBlank() }

private fun startViewer(context: Context, uri: Uri, mimeType: String, viaChooser: Boolean): Boolean {
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val intent = if (viaChooser) {
        Intent.createChooser(view, null).apply { addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    } else {
        view
    }
    return startSafely(context, intent)
}

private fun startSafely(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    // The Uri grant can be gone (e.g. the document was deleted or the grant expired).
    false
}
