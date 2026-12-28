package cz.fotometr.app.domain.export

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import java.io.File
import java.io.IOException
import java.text.Normalizer

enum class ExportFormat(val extension: String, val mimeType: String) {
    PDF("pdf", "application/pdf"),
    DXF("dxf", "application/dxf")
}

/** What the user chose in the export sheet. */
data class ExportOptions(
    val format: ExportFormat,
    val paperSize: PdfPaperSize,
    val scaleOption: PdfScaleOption,
    val dxfUnit: DxfUnit
)

/**
 * Creates floor plan files in the app's cache `exports/` directory and hands them over
 * to another app through the Android Share Sheet, or saves them where the user chooses.
 */
object ExportShareHelper {

    private const val EXPORTS_DIR = "exports"

    /** Takes long for large apartments, call it on a background thread. */
    fun createFile(context: Context, apartment: Apartment, options: ExportOptions, displayUnit: DisplayUnit): File {
        val file = File(File(context.cacheDir, EXPORTS_DIR), fileName(apartment.name, options.format))
        file.parentFile?.mkdirs()
        when (options.format) {
            ExportFormat.PDF -> PdfFloorPlanExporter.export(
                apartment = apartment,
                outputFile = file,
                paperSize = options.paperSize,
                scaleOption = options.scaleOption,
                displayUnit = displayUnit
            )
            ExportFormat.DXF -> file.writeBytes(DxfExporter.exportBytes(apartment, options.dxfUnit))
        }
        return file
    }

    fun copyTo(context: Context, file: File, target: Uri) {
        val output = context.contentResolver.openOutputStream(target, "wt")
            ?: throw IOException("Soubor nejde otevřít pro zápis")
        output.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    fun share(context: Context, file: File, format: ExportFormat, subject: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, null).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun fileName(apartmentName: String, format: ExportFormat): String {
        val withoutAccents = Normalizer.normalize(apartmentName.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        val safeName = withoutAccents
            .replace(Regex("[^a-zA-Z0-9._-]+"), "_")
            .trim('_', '.')
            .ifBlank { "pudorys" }
        return "$safeName.${format.extension}"
    }
}
