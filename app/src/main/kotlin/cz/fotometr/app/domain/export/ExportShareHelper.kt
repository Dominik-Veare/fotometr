package cz.fotometr.app.domain.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.provider.DocumentsContract
import cz.fotometr.app.R
import cz.fotometr.app.data.photo.RoomPhotoStore
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.ui.common.labelRes
import java.io.File
import java.io.IOException
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes floor plan exports (DXF or PDF) into a document the user picked through the system
 * file picker (`ActivityResultContracts.CreateDocument`).
 */
object ExportShareHelper {

    private const val EXPORTS_DIR = "exports"

    /** Room photos are decoded no larger than this for the PDF, which keeps the file small. */
    private const val PDF_PHOTO_MAX_SIZE_PX = 1200

    private fun openTruncatingOutputStream(context: Context, uri: Uri) =
        runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(uri)

    fun writeDxfToUri(
        context: Context,
        uri: Uri,
        apartment: Apartment,
        unit: DxfUnit = DxfUnit.MILLIMETERS
    ) {
        val dxfContent = DxfExporter.export(apartment, unit, dxfLabels(context))
        val out = openTruncatingOutputStream(context, uri)
            ?: throw IOException(context.getString(R.string.dxfdoc_error_open_output))
        out.use { stream ->
            stream.write(dxfContent.toByteArray(Charsets.US_ASCII))
            stream.flush()
        }
    }

    fun writePngToUri(
        context: Context,
        uri: Uri,
        apartment: Apartment,
        displayUnit: DisplayUnit = DisplayUnit.METERS
    ) {
        val paper = PdfPaperSize.A4_LANDSCAPE
        val scale = 3f
        val bitmap = Bitmap.createBitmap(
            (paper.widthPt * scale).toInt(),
            (paper.heightPt * scale).toInt(),
            Bitmap.Config.ARGB_8888
        )
        try {
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            val dateStr = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date())
            PdfFloorPlanExporter.drawPage(
                canvas = canvas,
                apartment = apartment,
                pageIndex = 0,
                paperSize = paper,
                scaleOption = PdfScaleOption.AUTO,
                displayUnit = displayUnit,
                dateStr = dateStr,
                labels = pdfLabels(context)
            )
            val out = openTruncatingOutputStream(context, uri)
                ?: throw IOException(context.getString(R.string.pdfdoc_error_open_output))
            out.use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    throw IOException(context.getString(R.string.pdfdoc_error_open_output))
                }
                stream.flush()
            }
        } finally {
            bitmap.recycle()
        }
    }

    fun writePdfToUri(
        context: Context,
        uri: Uri,
        apartment: Apartment,
        paperSize: PdfPaperSize = PdfPaperSize.A4_LANDSCAPE,
        scaleOption: PdfScaleOption = PdfScaleOption.AUTO,
        displayUnit: DisplayUnit = DisplayUnit.METERS,
        wallViews: Boolean = true,
        photoPages: Boolean = true
    ) {
        val tempFile = buildExportFile(context, apartment.name, "pdf")
        val photoStore = RoomPhotoStore(context)
        try {
            PdfFloorPlanExporter.export(
                apartment = apartment,
                outputFile = tempFile,
                paperSize = paperSize,
                scaleOption = scaleOption,
                displayUnit = displayUnit,
                photoLoader = { fileName -> photoStore.load(fileName, PDF_PHOTO_MAX_SIZE_PX) },
                labels = pdfLabels(context),
                wallViews = wallViews,
                photoPages = photoPages
            )
            if (!tempFile.isFile || tempFile.length() == 0L) {
                throw IOException(context.getString(R.string.pdfdoc_error_open_output))
            }
            val out = openTruncatingOutputStream(context, uri)
                ?: throw IOException(context.getString(R.string.pdfdoc_error_open_output))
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

    /** PDF texts in the language of [context], resolved from string resources. */
    fun pdfLabels(context: Context): PdfLabels {
        val res = context.resources
        return PdfLabels(
            defaultTitle = context.getString(R.string.pdfdoc_default_title),
            overviewSubtitle = context.getString(R.string.pdfdoc_overview_subtitle),
            roomDetailSubtitle = context.getString(R.string.pdfdoc_room_detail_subtitle),
            defaultApartmentName = context.getString(R.string.pdfdoc_default_apartment_name),
            defaultRoomName = { number -> context.getString(R.string.pdfdoc_default_room_name, number) },
            date = context.getString(R.string.pdfdoc_date),
            client = context.getString(R.string.pdfdoc_client),
            address = context.getString(R.string.pdfdoc_address),
            scale = context.getString(R.string.pdfdoc_scale),
            totalArea = context.getString(R.string.pdfdoc_total_area),
            roomCount = context.getString(R.string.pdfdoc_room_count),
            ceilingHeight = context.getString(R.string.pdfdoc_ceiling_height),
            area = context.getString(R.string.pdfdoc_area),
            perimeter = context.getString(R.string.pdfdoc_perimeter),
            wallArea = context.getString(R.string.pdfdoc_wall_area),
            noRooms = context.getString(R.string.pdfdoc_no_rooms),
            ceilingHeightSymbol = context.getString(R.string.pdfdoc_ceiling_height_symbol),
            wallPrefix = context.getString(R.string.pdfdoc_wall_prefix),
            summaryTitle = context.getString(R.string.pdfdoc_summary_title),
            columnRoom = context.getString(R.string.pdfdoc_column_room),
            columnArea = context.getString(R.string.pdfdoc_column_area),
            columnHeight = context.getString(R.string.pdfdoc_column_height),
            columnPerimeter = context.getString(R.string.pdfdoc_column_perimeter),
            moreRooms = { count -> res.getQuantityString(R.plurals.pdfdoc_more_rooms, count, count) },
            totalFloorArea = context.getString(R.string.pdfdoc_total_floor_area),
            totalPerimeter = context.getString(R.string.pdfdoc_total_perimeter),
            totalWallArea = context.getString(R.string.pdfdoc_total_wall_area),
            legendTitle = context.getString(R.string.pdfdoc_legend_title),
            legendPillar = context.getString(R.string.default_pillar_label),
            wallElementsTitle = context.getString(R.string.pdfdoc_wall_elements_title),
            columnWall = context.getString(R.string.pdfdoc_column_wall),
            columnElement = context.getString(R.string.pdfdoc_column_element),
            columnSize = context.getString(R.string.pdfdoc_column_size),
            columnOffset = context.getString(R.string.pdfdoc_column_offset),
            columnSill = context.getString(R.string.pdfdoc_column_sill),
            noWallElements = context.getString(R.string.pdfdoc_no_wall_elements),
            moreElements = { count -> res.getQuantityString(R.plurals.pdfdoc_more_elements, count, count) },
            outletsInWallViews = context.getString(R.string.pdfdoc_outlets_in_wall_views),
            wallViewsSubtitle = context.getString(R.string.pdfdoc_wall_views_subtitle),
            wallViewsNote = context.getString(R.string.pdfdoc_wall_views_note),
            photosSubtitle = context.getString(R.string.pdfdoc_photos_subtitle),
            pillarsTitle = context.getString(R.string.pdfdoc_pillars_title),
            columnName = context.getString(R.string.pdfdoc_column_name),
            columnShape = context.getString(R.string.pdfdoc_column_shape),
            columnDimensions = context.getString(R.string.pdfdoc_column_dimensions),
            morePillars = { count -> res.getQuantityString(R.plurals.pdfdoc_more_pillars, count, count) },
            noteTitle = context.getString(R.string.pdfdoc_note_title),
            elementTypeName = { type -> context.getString(type.labelRes()) },
            pillarShapeName = { shape -> context.getString(shape.labelRes()) }
        )
    }

    /** DXF texts in the language of [context]; the exporter transliterates them to ASCII. */
    fun dxfLabels(context: Context): DxfLabels = DxfLabels(
        ceilingHeightSymbol = context.getString(R.string.dxfdoc_ceiling_height_symbol)
    )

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
