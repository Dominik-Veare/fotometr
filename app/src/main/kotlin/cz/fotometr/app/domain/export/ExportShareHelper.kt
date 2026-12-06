package cz.fotometr.app.domain.export

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import java.io.File
import java.io.IOException
import java.text.Normalizer

/**
 * Writes floor plan exports (DXF or PDF) into a document the user picked through the system
 * file picker (`ActivityResultContracts.CreateDocument`).
 */
object ExportShareHelper {

    private const val EXPORTS_DIR = "exports"

    fun writeDxfToUri(
        context: Context,
        uri: Uri,
        apartment: Apartment,
        unit: DxfUnit = DxfUnit.MILLIMETERS
    ) {
        val dxfContent = DxfExporter.export(apartment, unit)
        val out = context.contentResolver.openOutputStream(uri)
            ?: throw IOException("Nepodařilo se otevřít cílový soubor pro zápis.")
        out.use { stream ->
            stream.write(dxfContent.toByteArray(Charsets.US_ASCII))
            stream.flush()
        }
    }

    fun writePdfToUri(
        context: Context,
        uri: Uri,
        apartment: Apartment,
        paperSize: PdfPaperSize = PdfPaperSize.A4_LANDSCAPE,
        scaleOption: PdfScaleOption = PdfScaleOption.AUTO,
        displayUnit: DisplayUnit = DisplayUnit.METERS
    ) {
        val tempFile = buildExportFile(context, apartment.name, "pdf")
        try {
            PdfFloorPlanExporter.export(
                apartment = apartment,
                outputFile = tempFile,
                paperSize = paperSize,
                scaleOption = scaleOption,
                displayUnit = displayUnit
            )
            val out = context.contentResolver.openOutputStream(uri)
                ?: throw IOException("Nepodařilo se otevřít cílový soubor pro zápis.")
            out.use { stream ->
                tempFile.inputStream().use { input ->
                    input.copyTo(stream)
                }
                stream.flush()
            }
        } finally {
            tempFile.delete()
        }
    }

    /**
     * Removes a document created by the system file picker when the export into it failed or was
     * abandoned, so the user is not left with an empty 0-byte file.
     */
    fun deleteDocumentQuietly(context: Context, uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }

    fun buildExportFile(context: Context, rawName: String, extension: String): File {
        val safeName = sanitizeFileName(rawName)
        val dir = File(context.cacheDir, EXPORTS_DIR)
        return File(dir, "$safeName.$extension")
    }

    fun sanitizeFileName(rawName: String): String {
        val normalized = Normalizer.normalize(rawName.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        val cleaned = normalized
            .replace(Regex("[^a-zA-Z0-9._-]+"), "_")
            .trim('_', '.')
        return cleaned.ifBlank { "pudorys" }
    }
}
