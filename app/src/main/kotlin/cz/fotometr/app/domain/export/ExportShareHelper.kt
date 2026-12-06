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

/**
 * Exports floor plans (DXF or PDF) into the app's cache `exports/` directory and launches
 * the Android Share Sheet via [FileProvider].
 */
object ExportShareHelper {

    private const val EXPORTS_DIR = "exports"
    private const val MIME_PDF = "application/pdf"
    private const val MIME_DXF = "application/dxf"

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

    fun exportAndShareDxf(
        context: Context,
        apartment: Apartment,
        unit: DxfUnit = DxfUnit.MILLIMETERS
    ): File {
        val dxfContent = DxfExporter.export(apartment, unit)
        val file = buildExportFile(context, apartment.name, "dxf")
        file.parentFile?.mkdirs()
        file.writeText(dxfContent, Charsets.UTF_8)
        shareFile(
            context = context,
            file = file,
            mimeType = MIME_DXF,
            subject = "${apartment.name.ifBlank { "Půdorys" }} (DXF)",
            chooserTitle = "Sdílet DXF výkres"
        )
        return file
    }

    fun exportAndSharePdf(
        context: Context,
        apartment: Apartment,
        paperSize: PdfPaperSize = PdfPaperSize.A4_LANDSCAPE,
        scaleOption: PdfScaleOption = PdfScaleOption.AUTO,
        displayUnit: DisplayUnit = DisplayUnit.METERS
    ): File {
        val file = buildExportFile(context, apartment.name, "pdf")
        PdfFloorPlanExporter.export(
            apartment = apartment,
            outputFile = file,
            paperSize = paperSize,
            scaleOption = scaleOption,
            displayUnit = displayUnit
        )
        shareFile(
            context = context,
            file = file,
            mimeType = MIME_PDF,
            subject = "${apartment.name.ifBlank { "Půdorys" }} (PDF)",
            chooserTitle = "Sdílet PDF půdorys"
        )
        return file
    }

    fun shareFile(
        context: Context,
        file: File,
        mimeType: String,
        subject: String = file.name,
        chooserTitle: String = "Sdílet soubor"
    ) {
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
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
