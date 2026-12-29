package cz.fotometr.app.domain.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import cz.fotometr.app.domain.geometry.ApartmentSummary
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.WallOpenings
import cz.fotometr.app.domain.geometry.WallViews
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.RoomPhoto
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class PdfPaperSize(
    val widthPt: Int,
    val heightPt: Int
) {
    A4_LANDSCAPE(842, 595),
    A4_PORTRAIT(595, 842),
    A3_LANDSCAPE(1191, 842)
}

enum class PdfScaleOption(
    val denominator: Int?
) {
    AUTO(null),
    SCALE_1_50(50),
    SCALE_1_100(100)
}

/**
 * Multi-page architectural PDF exporter using native Android [PdfDocument].
 * - Page 1: Apartment overview (scaled plan, room summary table, symbol legend, exterior dimensions).
 * - Pages 2..N: Dedicated per-room detail pages with wall dimensions and element tables, each followed
 *   by views of its walls, see [PdfWallViews], and by its photos.
 */
object PdfFloorPlanExporter {

    private const val PT_PER_MM = PdfLayoutMath.PT_PER_MM
    private const val PAGE_MARGIN_PT = 28f
    private const val HEADER_HEIGHT_PT = 46f
    private const val CHAIN_TEXT_PT = 7.5f
    private const val LEGEND_LINE_PT = 18f
    private const val OUTLET_RADIUS_PT = 5f

    private val COLOR_INK = Color.parseColor("#1A1D24")
    private val COLOR_MUTED = Color.parseColor("#5A6270")
    private val COLOR_BORDER = Color.parseColor("#D5DAE2")
    private val COLOR_ROOM_FILL = Color.parseColor("#F5F7FA")
    private val COLOR_TABLE_HEADER = Color.parseColor("#E9EEF5")
    private val COLOR_DOOR = Color.parseColor("#1E8E5A")
    private val COLOR_WINDOW = Color.parseColor("#1A73E8")
    private val COLOR_RADIATOR = Color.parseColor("#D95D2B")
    private val COLOR_NICHE = Color.parseColor("#7B4BB7")
    private val COLOR_CUSTOM = Color.parseColor("#616B7A")
    private val COLOR_DIM = Color.parseColor("#C62828")

    // Room note and photo block on the detail pages
    private const val NOTE_MAX_LINES = 10
    private const val NOTE_LINE_HEIGHT_PT = 10.5f
    private const val NOTE_HEADER_HEIGHT_PT = 16f
    private const val PHOTO_MAX_HEIGHT_PT = 190f
    private const val PHOTO_MIN_HEIGHT_PT = 70f
    private const val NOTE_PHOTO_GAP_PT = 8f
    private const val SECTION_GAP_PT = 14f

    /** Longer side of an embedded photo. */
    private const val PHOTO_MAX_PX = 900
    /** Enough for print and keeps a PDF with many photos small enough to send. */
    private const val PHOTO_PAGE_DPI = 150f
    private const val PHOTOS_PER_PAGE = 6
    private const val PHOTO_CELL_GAP_PT = 12f
    private const val PHOTO_CAPTION_PT = 16f

    /** Rows below the room rows of the overview table: floor area, perimeter and wall area totals. */
    private const val SUMMARY_TOTAL_ROWS = 3
    private const val SUMMARY_ROW_PT = 16f
    private const val JOB_NOTE_MIN_LINES = 3

    /**
     * @param photoLoader decodes the photo stored under [RoomPhoto.fileName]; may return `null` or
     * throw (the page is then drawn without a photo). Each file is requested at most once per
     * export and the returned bitmap is owned by the exporter, which recycles it when done.
     */
    fun export(
        apartment: Apartment,
        outputFile: File,
        paperSize: PdfPaperSize = PdfPaperSize.A4_LANDSCAPE,
        scaleOption: PdfScaleOption = PdfScaleOption.AUTO,
        displayUnit: DisplayUnit = DisplayUnit.METERS,
        photoLoader: (fileName: String) -> Bitmap? = { null },
        labels: PdfLabels = PdfLabels.Default,
        /** Adds pages with views of the walls that have something on them. */
        wallViews: Boolean = true,
        /** Adds pages with the photos that are not next to the plan of their room. */
        photoPages: Boolean = true
    ): File {
        val document = PdfDocument()
        val pages = pagesOf(apartment, paperSize, wallViews, photoPages)
        // PdfDocument.close() refuses to run while a page is still open, which would mask the
        // real drawing error and leak the native document.
        var openPage: PdfDocument.Page? = null
        val dateStr = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date())
        // Pages are only recorded until writeTo(), so photos must stay alive until the document
        // has been written and closed.
        val photos = PhotoSession(photoLoader)

        try {
            for ((pageIndex, content) in pages.withIndex()) {
                val pageInfo = PdfDocument.PageInfo.Builder(
                    paperSize.widthPt,
                    paperSize.heightPt,
                    pageIndex + 1
                ).create()
                val page = document.startPage(pageInfo)
                openPage = page
                drawPageContent(page.canvas, apartment, content, paperSize, scaleOption, displayUnit, dateStr, photos, labels)
                document.finishPage(page)
                openPage = null
            }

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos ->
                document.writeTo(fos)
            }
            return outputFile
        } finally {
            openPage?.let { page -> runCatching { document.finishPage(page) } }
            runCatching { document.close() }
            photos.close()
        }
    }

    /**
     * Loads every photo at most once, scaled down to what print needs so the PDF stays small,
     * and recycles all of them in [close]. A loader that fails simply yields no photo.
     */
    private class PhotoSession(private val loader: (String) -> Bitmap?) {
        private val cache = HashMap<String, Bitmap?>()

        fun get(fileName: String, maxPx: Int = PHOTO_MAX_PX): Bitmap? {
            if (cache.containsKey(fileName)) return cache[fileName]
            val bitmap = try {
                loader(fileName)
                    ?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
                    ?.let { downscale(it, min(maxPx, PHOTO_MAX_PX)) }
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
            cache[fileName] = bitmap
            return bitmap
        }

        fun close() {
            cache.values.forEach { bitmap -> runCatching { bitmap?.recycle() } }
            cache.clear()
        }

        private fun downscale(source: Bitmap, maxPx: Int): Bitmap {
            val longer = max(source.width, source.height)
            if (longer <= maxPx) return source
            val factor = maxPx.toFloat() / longer
            val scaled = Bitmap.createScaledBitmap(
                source,
                max(1, Math.round(source.width * factor)),
                max(1, Math.round(source.height * factor)),
                true
            )
            if (scaled !== source) source.recycle()
            return scaled
        }
    }

    // -------------------------------------------------------------------------
    // Page 1: Apartment Overview
    // -------------------------------------------------------------------------

    private sealed interface PageContent {
        data object Overview : PageContent

        /** [listsOutlets] is false when they are drawn in the wall views, so the table can leave them out. */
        class RoomDetail(val roomIndex: Int, val listsOutlets: Boolean) : PageContent
        class Walls(val roomIndex: Int, val sheets: WallViewSheets, val sheetIndex: Int) : PageContent
        class Photos(val roomIndex: Int, val photos: List<RoomPhoto>, val pageIndex: Int, val pageCount: Int) : PageContent
    }

    /** The photo printed next to the plan of the room; the other ones have pages of their own. */
    private fun panelPhoto(room: Room): RoomPhoto? = room.photos.firstOrNull { it.wallIndex == null }

    /** The apartment overview, then every room followed by the views of its walls and its photos. */
    private fun pagesOf(
        apartment: Apartment,
        paperSize: PdfPaperSize,
        wallViews: Boolean,
        photoPages: Boolean
    ): List<PageContent> = buildList {
        add(PageContent.Overview)
        apartment.rooms.forEachIndexed { index, room ->
            add(PageContent.RoomDetail(index, listsOutlets = !wallViews))
            if (wallViews && room.vertices.size >= 3) {
                val sheets = WallViewSheets.layout(
                    views = WallViews.of(room),
                    widthPt = paperSize.widthPt - 2 * PAGE_MARGIN_PT,
                    heightPt = paperSize.heightPt - 2 * PAGE_MARGIN_PT - HEADER_HEIGHT_PT - 10f - LEGEND_LINE_PT
                )
                sheets.pages.indices.forEach { add(PageContent.Walls(index, sheets, it)) }
            }
            if (photoPages) {
                val sheets = photosOnPages(room).chunked(PHOTOS_PER_PAGE)
                sheets.forEachIndexed { page, photos -> add(PageContent.Photos(index, photos, page, sheets.size)) }
            }
        }
    }

    /** Photos of the whole room first, then wall by wall. */
    private fun photosOnPages(room: Room): List<RoomPhoto> = (room.photos - setOfNotNull(panelPhoto(room))).sortedBy { it.wallIndex ?: -1 }

    /** Whether [export] has any photo to put on pages of their own. */
    fun hasPhotoPages(apartment: Apartment): Boolean = apartment.rooms.any { photosOnPages(it).isNotEmpty() }

    internal fun pageCount(
        apartment: Apartment,
        paperSize: PdfPaperSize = PdfPaperSize.A4_LANDSCAPE,
        wallViews: Boolean = true,
        photoPages: Boolean = true
    ): Int = pagesOf(apartment, paperSize, wallViews, photoPages).size

    /**
     * Draws page [pageIndex] onto [canvas] (sized [paperSize] in PostScript points). Separate from
     * [export] so unit tests can run the drawing code against a bitmap canvas. A bitmap returned
     * by [photoLoader] is recycled before this returns, so [canvas] must draw immediately.
     */
    internal fun drawPage(
        canvas: Canvas,
        apartment: Apartment,
        pageIndex: Int,
        paperSize: PdfPaperSize,
        scaleOption: PdfScaleOption,
        displayUnit: DisplayUnit,
        dateStr: String,
        photoLoader: (fileName: String) -> Bitmap? = { null },
        labels: PdfLabels = PdfLabels.Default,
        wallViews: Boolean = true,
        photoPages: Boolean = true
    ) {
        val photos = PhotoSession(photoLoader)
        try {
            val content = pagesOf(apartment, paperSize, wallViews, photoPages)[pageIndex]
            drawPageContent(canvas, apartment, content, paperSize, scaleOption, displayUnit, dateStr, photos, labels)
        } finally {
            photos.close()
        }
    }

    private fun drawPageContent(
        canvas: Canvas,
        apartment: Apartment,
        content: PageContent,
        paperSize: PdfPaperSize,
        scaleOption: PdfScaleOption,
        displayUnit: DisplayUnit,
        today: String,
        photos: PhotoSession,
        labels: PdfLabels
    ) {
        val dateStr = apartment.job.dateText ?: today
        when (content) {
            PageContent.Overview -> drawOverviewPage(canvas, apartment, paperSize, scaleOption, displayUnit, dateStr, labels)
            is PageContent.RoomDetail -> drawRoomDetailPage(
                canvas = canvas,
                apartment = apartment,
                room = apartment.rooms[content.roomIndex],
                roomIndex = content.roomIndex,
                totalRooms = apartment.rooms.size,
                paperSize = paperSize,
                displayUnit = displayUnit,
                dateStr = dateStr,
                photos = photos,
                labels = labels,
                listsOutlets = content.listsOutlets
            )
            is PageContent.Walls -> drawWallViewsPage(canvas, apartment, content, paperSize, displayUnit, dateStr, labels)
            is PageContent.Photos -> drawPhotosPage(canvas, apartment, content, paperSize, displayUnit, dateStr, photos, labels)
        }
    }

    private fun drawPhotosPage(
        canvas: Canvas,
        apartment: Apartment,
        content: PageContent.Photos,
        paperSize: PdfPaperSize,
        displayUnit: DisplayUnit,
        dateStr: String,
        photos: PhotoSession,
        labels: PdfLabels
    ) {
        val room = apartment.rooms[content.roomIndex]
        canvas.drawColor(Color.WHITE)
        drawTitleBlock(
            canvas = canvas,
            left = PAGE_MARGIN_PT,
            top = PAGE_MARGIN_PT,
            right = paperSize.widthPt - PAGE_MARGIN_PT,
            title = room.name.ifBlank { labels.defaultRoomName(content.roomIndex + 1) },
            subtitle = "${labels.photosSubtitle}${if (content.pageCount > 1) " (${content.pageIndex + 1}/${content.pageCount})" else ""}" +
                " — ${apartment.name.ifBlank { labels.defaultApartmentName }}",
            rightLines = listOf("${labels.date}: $dateStr"),
            jobLine = jobLine(apartment, labels)
        )
        val top = PAGE_MARGIN_PT + HEADER_HEIGHT_PT + 10f
        val width = paperSize.widthPt - 2 * PAGE_MARGIN_PT
        val height = paperSize.heightPt - PAGE_MARGIN_PT - top
        val columns = PdfLayoutMath.photoColumns(content.photos.size, width, height, PHOTO_CELL_GAP_PT, PHOTO_CAPTION_PT)
        val rows = (content.photos.size + columns - 1) / columns
        val cellWidth = (width - PHOTO_CELL_GAP_PT * (columns - 1)) / columns
        val cellHeight = (height - PHOTO_CELL_GAP_PT * (rows - 1)) / rows
        val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 9f
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_BORDER
            style = Paint.Style.STROKE
            strokeWidth = 0.6f
        }
        content.photos.forEachIndexed { index, photo ->
            val left = PAGE_MARGIN_PT + (index % columns) * (cellWidth + PHOTO_CELL_GAP_PT)
            val cellTop = top + (index / columns) * (cellHeight + PHOTO_CELL_GAP_PT)
            val boxHeight = cellHeight - PHOTO_CAPTION_PT
            val bitmap = photos.get(photo.fileName, (max(cellWidth, boxHeight) / 72f * PHOTO_PAGE_DPI).toInt())
            val size = bitmap?.let { PdfLayoutMath.aspectFit(it.width.toFloat(), it.height.toFloat(), cellWidth, boxHeight) }
            val photoBottom = if (bitmap != null && size != null) {
                val target = RectF(left, cellTop, left + size.width, cellTop + size.height)
                canvas.drawBitmap(bitmap, null, target, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                target.bottom
            } else {
                canvas.drawRect(left, cellTop, left + cellWidth, cellTop + boxHeight, borderPaint)
                cellTop + boxHeight
            }
            val wall = photo.wallIndex?.takeIf { it in room.vertices.indices }
            val caption = if (wall == null) {
                labels.columnRoom
            } else {
                "${labels.wallPrefix}${wall + 1}: ${formatLength(RoomGeometry.wallLengthMm(room, wall), displayUnit)}"
            }
            canvas.drawText(caption, left, photoBottom + 11f, captionPaint)
        }
    }

    /** Client and address, printed in the header of every page so that a single one can be handed over. */
    private fun jobLine(apartment: Apartment, labels: PdfLabels): String = listOf(
        labels.client to apartment.job.client,
        labels.address to apartment.job.address
    ).filter { it.second.isNotBlank() }.joinToString("   |   ") { (label, value) -> "$label: ${value.trim()}" }

    private fun drawWallViewsPage(
        canvas: Canvas,
        apartment: Apartment,
        content: PageContent.Walls,
        paperSize: PdfPaperSize,
        displayUnit: DisplayUnit,
        dateStr: String,
        labels: PdfLabels
    ) {
        val room = apartment.rooms[content.roomIndex]
        val sheets = content.sheets
        val top = PAGE_MARGIN_PT + HEADER_HEIGHT_PT + 10f
        canvas.drawColor(Color.WHITE)
        drawTitleBlock(
            canvas = canvas,
            left = PAGE_MARGIN_PT,
            top = PAGE_MARGIN_PT,
            right = paperSize.widthPt - PAGE_MARGIN_PT,
            title = room.name.ifBlank { labels.defaultRoomName(content.roomIndex + 1) },
            subtitle = "${labels.wallViewsSubtitle}${if (sheets.pages.size > 1) " (${content.sheetIndex + 1}/${sheets.pages.size})" else ""}" +
                " — ${apartment.name.ifBlank { labels.defaultApartmentName }}",
            rightLines = listOf("${labels.date}: $dateStr   |   ${labels.scale} 1 : ${sheets.scaleDenominator}", labels.wallViewsNote),
            jobLine = jobLine(apartment, labels)
        )
        for (placed in sheets.pages[content.sheetIndex]) {
            PdfWallViews.drawView(
                canvas = canvas,
                view = placed.view,
                x0 = PAGE_MARGIN_PT + placed.x,
                floorY = top + placed.floorY,
                ptPerMm = (PT_PER_MM / sheets.scaleDenominator).toFloat(),
                title = "${labels.wallPrefix}${placed.view.wallIndex + 1}",
                colorOf = ::elementColor,
                nameOf = { it.element.label.ifBlank { labels.elementTypeName(it.element.type) } },
                formatLength = { formatChainLength(it, displayUnit) }
            )
        }
        PdfWallViews.drawLegendLine(canvas, PAGE_MARGIN_PT, paperSize.heightPt - PAGE_MARGIN_PT, outletCounts(listOf(room), labels))
    }

    /** Every kind of outlet used in [rooms] with the number of pieces, frames counted by what they hold. */
    private fun outletCounts(rooms: List<Room>, labels: PdfLabels): List<Pair<WallElementType, String>> = Outlets.TYPES.mapNotNull { type ->
        val count = rooms.sumOf { room -> room.wallElements.filter { it.type == type }.sumOf { it.count } }
        if (count == 0) null else type to "${labels.elementTypeName(type)} $count×"
    }

    private fun elementColor(type: WallElementType): Int = when (type) {
        WallElementType.DOOR -> COLOR_DOOR
        WallElementType.WINDOW -> COLOR_WINDOW
        WallElementType.RADIATOR -> COLOR_RADIATOR
        WallElementType.NICHE -> COLOR_NICHE
        WallElementType.CUSTOM -> COLOR_CUSTOM
        else -> Outlets.argb(type)
    }

    private fun drawOverviewPage(
        canvas: Canvas,
        apartment: Apartment,
        paperSize: PdfPaperSize,
        scaleOption: PdfScaleOption,
        displayUnit: DisplayUnit,
        dateStr: String,
        labels: PdfLabels
    ) {
        val w = paperSize.widthPt.toFloat()
        val h = paperSize.heightPt.toFloat()
        val isLandscape = w >= h

        canvas.drawColor(Color.WHITE)

        val contentTop = PAGE_MARGIN_PT + HEADER_HEIGHT_PT + 10f
        val contentLeft = PAGE_MARGIN_PT
        val contentRight = w - PAGE_MARGIN_PT
        val contentBottom = h - PAGE_MARGIN_PT

        val drawRect: RectF
        val panelRect: RectF
        if (isLandscape) {
            val panelWidth = min(255f, (contentRight - contentLeft) * 0.32f)
            drawRect = RectF(contentLeft, contentTop, contentRight - panelWidth - 14f, contentBottom)
            panelRect = RectF(contentRight - panelWidth, contentTop, contentRight, contentBottom)
        } else {
            val panelHeight = min(240f, (contentBottom - contentTop) * 0.35f)
            drawRect = RectF(contentLeft, contentTop, contentRight, contentBottom - panelHeight - 14f)
            panelRect = RectF(contentLeft, contentBottom - panelHeight, contentRight, contentBottom)
        }

        // Compute world bounding box across all rooms (plus mitered outer wall faces)
        val allRoomWorldVerts = apartment.rooms.map { room ->
            room to room.vertices.map { toWorld(it, room) }
        }
        val allRoomOuterVerts = allRoomWorldVerts.map { (room, verts) ->
            roomOuterVertices(room, verts)
        }
        val bounds = computeBounds(allRoomWorldVerts.flatMap { it.second })
        // Space the drawing really needs: outer wall outlines plus door swings and niches outside them.
        val fitBounds = computeBounds(
            allRoomOuterVerts.flatten() +
                allRoomWorldVerts.flatMap { (room, verts) -> verts + RoomGeometry.elementExtentPoints(verts, room) }
        )

        // Reserve inner padding for exterior bounding dimensions
        val innerPad = 36f
        val availW = max(40f, drawRect.width() - innerPad * 2f)
        val availH = max(40f, drawRect.height() - innerPad * 2f)

        val scaleDenom = resolveScaleDenominator(
            boundsWidthMm = fitBounds.width,
            boundsHeightMm = fitBounds.height,
            availWidthPt = availW,
            availHeightPt = availH,
            option = scaleOption
        )
        val ptPerMm = (PT_PER_MM / scaleDenom).toFloat()

        val summary = RoomGeometry.apartmentSummary(apartment)
        val totalAreaM2 = summary.floorAreaSqM

        // Header
        drawTitleBlock(
            canvas = canvas,
            left = contentLeft,
            top = PAGE_MARGIN_PT,
            right = contentRight,
            title = apartment.name.ifBlank { labels.defaultTitle },
            subtitle = labels.overviewSubtitle,
            rightLines = listOf(
                "${labels.date}: $dateStr   |   ${labels.scale} 1 : $scaleDenom",
                "${labels.totalArea}: ${formatCzech(totalAreaM2, 2)} m²   |   ${labels.roomCount}: ${apartment.rooms.size}"
            ),
            jobLine = jobLine(apartment, labels)
        )

        // Frame around drawing viewport
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_BORDER
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        canvas.drawRect(drawRect, framePaint)

        // Draw apartment floor plan
        if (allRoomWorldVerts.any { it.second.size >= 3 }) {
            val planW = (fitBounds.width * ptPerMm).toFloat()
            val planH = (fitBounds.height * ptPerMm).toFloat()
            val originX = drawRect.left + (drawRect.width() - planW) / 2f - (fitBounds.minX * ptPerMm).toFloat()
            val originY = drawRect.top + (drawRect.height() - planH) / 2f - (fitBounds.minY * ptPerMm).toFloat()

            canvas.save()
            canvas.clipRect(drawRect)

            // 1. Fused mitered outer wall mass across all rooms (snapped rooms share one solid wall)
            for (outerVerts in allRoomOuterVerts) {
                if (outerVerts.size < 3) continue
                drawPolygonFill(canvas, outerVerts, originX, originY, ptPerMm, COLOR_INK)
            }

            // 2. Interior floor cutouts (carves out each room so only crisp walls remain)
            for ((_, verts) in allRoomWorldVerts) {
                if (verts.size < 3) continue
                drawPolygonFill(canvas, verts, originX, originY, ptPerMm, COLOR_ROOM_FILL)
            }

            // 3. Openings, wall elements, and interior pillars
            for ((room, verts) in allRoomWorldVerts) {
                if (verts.size < 3) continue
                drawRoomWallsAndElements(
                    canvas = canvas,
                    room = room,
                    verts = verts,
                    originX = originX,
                    originY = originY,
                    ptPerMm = ptPerMm,
                    deduplicateSharedDoors = true,
                    drawElementWidthLabels = false,
                    displayUnit = displayUnit,
                    drawWalls = false
                )
            }

            // 3. Room labels
            for ((room, verts) in allRoomWorldVerts) {
                if (verts.size < 3) continue
                drawRoomCenterLabel(canvas, room, verts, originX, originY, ptPerMm, compact = true, labels = labels)
            }

            // 4. Overall exterior bounding dimensions
            drawOverallBoundingDimensions(
                canvas = canvas,
                bounds = bounds,
                originX = originX,
                originY = originY,
                ptPerMm = ptPerMm,
                displayUnit = displayUnit
            )

            canvas.restore()
        } else {
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_MUTED
                textSize = 11f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                labels.noRooms,
                drawRect.centerX(),
                drawRect.centerY(),
                emptyPaint
            )
        }

        // Right/Bottom panel: Room summary table + Legend, with the note about the job between them
        // or, on a portrait page, below the legend.
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 8f
        }
        fun noteLines(width: Float, availableHeight: Float): List<String> = PdfLayoutMath.wrapText(
            text = apartment.job.note.trim(),
            maxWidth = width,
            maxLines = ((availableHeight - NOTE_HEADER_HEIGHT_PT) / NOTE_LINE_HEIGHT_PT).toInt().coerceIn(JOB_NOTE_MIN_LINES, NOTE_MAX_LINES),
            measure = notePaint::measureText
        )
        if (isLandscape) {
            val tableHeight = 32f + SUMMARY_ROW_PT * (apartment.rooms.size + SUMMARY_TOTAL_ROWS)
            val lines = noteLines(panelRect.width(), panelRect.height() - 115f - tableHeight - SECTION_GAP_PT)
            val noteHeight = if (lines.isEmpty()) 0f else NOTE_HEADER_HEIGHT_PT + lines.size * NOTE_LINE_HEIGHT_PT + SECTION_GAP_PT
            val tableBottom = drawRoomSummaryTable(
                canvas = canvas,
                rooms = apartment.rooms,
                summary = summary,
                left = panelRect.left,
                top = panelRect.top,
                right = panelRect.right,
                maxBottom = panelRect.bottom - 115f - noteHeight,
                labels = labels
            )
            drawSymbolLegend(
                canvas = canvas,
                left = panelRect.left,
                top = max(tableBottom + 12f + noteHeight, panelRect.bottom - 108f),
                right = panelRect.right,
                labels = labels,
                outlets = outletCounts(apartment.rooms, labels)
            )
            drawNote(canvas, lines, notePaint, panelRect.left, tableBottom + 12f, labels.noteTitle)
        } else {
            val splitX = panelRect.left + panelRect.width() * 0.66f
            drawRoomSummaryTable(
                canvas = canvas,
                rooms = apartment.rooms,
                summary = summary,
                left = panelRect.left,
                top = panelRect.top,
                right = splitX - 10f,
                maxBottom = panelRect.bottom,
                labels = labels
            )
            drawSymbolLegend(
                canvas = canvas,
                left = splitX + 4f,
                top = panelRect.top,
                right = panelRect.right,
                labels = labels,
                outlets = outletCounts(apartment.rooms, labels)
            )
            val noteTop = panelRect.top + 103f + SECTION_GAP_PT
            val lines = noteLines(panelRect.right - splitX - 4f, panelRect.bottom - noteTop)
            drawNote(canvas, lines, notePaint, splitX + 4f, noteTop, labels.noteTitle)
        }
    }

    // -------------------------------------------------------------------------
    // Pages 2..N: Per-Room Detail Page
    // -------------------------------------------------------------------------

    private fun drawRoomDetailPage(
        canvas: Canvas,
        apartment: Apartment,
        room: Room,
        roomIndex: Int,
        totalRooms: Int,
        paperSize: PdfPaperSize,
        displayUnit: DisplayUnit,
        dateStr: String,
        photos: PhotoSession,
        labels: PdfLabels,
        listsOutlets: Boolean
    ) {
        val listed = if (listsOutlets) room.wallElements else room.wallElements.filterNot { it.type.isOutlet }
        val w = paperSize.widthPt.toFloat()
        val h = paperSize.heightPt.toFloat()
        val isLandscape = w >= h

        canvas.drawColor(Color.WHITE)

        val contentLeft = PAGE_MARGIN_PT
        val contentRight = w - PAGE_MARGIN_PT
        val contentTop = PAGE_MARGIN_PT + HEADER_HEIGHT_PT + 10f
        val contentBottom = h - PAGE_MARGIN_PT

        val drawRect: RectF
        val tableRect: RectF
        if (isLandscape) {
            val tableWidth = min(270f, (contentRight - contentLeft) * 0.34f)
            drawRect = RectF(contentLeft, contentTop, contentRight - tableWidth - 14f, contentBottom)
            tableRect = RectF(contentRight - tableWidth, contentTop, contentRight, contentBottom)
        } else {
            val tableHeight = min(230f, (contentBottom - contentTop) * 0.34f)
            drawRect = RectF(contentLeft, contentTop, contentRight, contentBottom - tableHeight - 14f)
            tableRect = RectF(contentLeft, contentBottom - tableHeight, contentRight, contentBottom)
        }

        val localVerts = room.vertices
        val outerVerts = roomOuterVertices(room, localVerts)
        // Net floor area, identical to what the app shows (niches added, pillars subtracted)
        val areaM2 = RoomGeometry.netFloorAreaSqM(room)
        val perimeterMm = roomPerimeterMm(localVerts)
        val bounds = computeBounds(localVerts)
        // Space the drawing really needs: outer wall outline plus door swings and niches outside it.
        val fitBounds = computeBounds(outerVerts + localVerts + RoomGeometry.elementExtentPoints(localVerts, room))

        // Large padding so wall dimension lines and labels never clip or overlap
        val innerPad = 56f
        val availW = max(40f, drawRect.width() - innerPad * 2f)
        val availH = max(40f, drawRect.height() - innerPad * 2f)

        val scaleDenom = resolveScaleDenominator(
            boundsWidthMm = fitBounds.width,
            boundsHeightMm = fitBounds.height,
            availWidthPt = availW,
            availHeightPt = availH,
            option = PdfScaleOption.AUTO
        )
        val ptPerMm = (PT_PER_MM / scaleDenom).toFloat()

        // Title block
        drawTitleBlock(
            canvas = canvas,
            left = contentLeft,
            top = PAGE_MARGIN_PT,
            right = contentRight,
            title = room.name.ifBlank { labels.defaultRoomName(roomIndex + 1) },
            subtitle = "${labels.roomDetailSubtitle} (${roomIndex + 1}/$totalRooms) — ${apartment.name.ifBlank { labels.defaultApartmentName }}",
            rightLines = listOf(
                "${labels.date}: $dateStr   |   ${labels.scale} 1 : $scaleDenom   |   ${labels.ceilingHeight}: ${formatCzech(room.ceilingHeightMm / 1000.0, 2)} m",
                "${labels.area}: ${formatCzech(areaM2, 2)} m²   |   ${labels.perimeter}: ${formatCzech(perimeterMm / 1000.0, 2)} m   |   ${labels.wallArea}: ${formatCzech(RoomGeometry.wallAreaSqM(room), 2)} m²"
            ),
            jobLine = jobLine(apartment, labels)
        )

        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_BORDER
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        canvas.drawRect(drawRect, framePaint)

        if (localVerts.size >= 3) {
            val planW = (fitBounds.width * ptPerMm).toFloat()
            val planH = (fitBounds.height * ptPerMm).toFloat()
            val originX = drawRect.left + (drawRect.width() - planW) / 2f - (fitBounds.minX * ptPerMm).toFloat()
            val originY = drawRect.top + (drawRect.height() - planH) / 2f - (fitBounds.minY * ptPerMm).toFloat()

            canvas.save()
            canvas.clipRect(drawRect)

            drawPolygonFill(canvas, outerVerts, originX, originY, ptPerMm, COLOR_INK)
            drawPolygonFill(canvas, localVerts, originX, originY, ptPerMm, COLOR_ROOM_FILL)
            drawRoomWallsAndElements(
                canvas = canvas,
                room = room,
                verts = localVerts,
                originX = originX,
                originY = originY,
                ptPerMm = ptPerMm,
                deduplicateSharedDoors = false,
                drawElementWidthLabels = true,
                displayUnit = displayUnit,
                drawWalls = false
            )
            drawWallDimensionsForDetail(
                canvas = canvas,
                room = room,
                verts = localVerts,
                originX = originX,
                originY = originY,
                ptPerMm = ptPerMm,
                displayUnit = displayUnit,
                labels = labels
            )
            drawRoomCenterLabel(canvas, room, localVerts, originX, originY, ptPerMm, compact = false, labels = labels)

            canvas.restore()
        }

        // Right/bottom panel: element table, plus the room note and photo when there are any.
        // They only ever take space from this panel, never from the floor plan: in landscape
        // they sit under the table in the side column, in portrait in a column next to it.
        val note = room.note.trim()
        val photo = panelPhoto(room)?.let { photos.get(it.fileName) }
        var tableRight = tableRect.right
        var tableBottom = tableRect.bottom
        var extras: NotePhotoBlock? = null

        if (note.isNotEmpty() || photo != null) {
            val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK
                textSize = 8f
            }
            val extrasLeft: Float
            val availableHeight: Float
            if (isLandscape) {
                extrasLeft = tableRect.left
                // The table keeps what it needs, but never more than 55 % of the column.
                availableHeight = max(
                    tableRect.height() - roomElementsTableHeight(room, listed) - SECTION_GAP_PT,
                    tableRect.height() * 0.45f
                )
            } else {
                val splitX = tableRect.left + tableRect.width() * 0.6f
                extrasLeft = splitX + 6f
                tableRight = splitX - 8f
                availableHeight = tableRect.height()
            }
            val extrasWidth = tableRect.right - extrasLeft
            val measure: (String) -> Float = { notePaint.measureText(it) }

            val allLines = if (note.isEmpty()) {
                emptyList()
            } else {
                PdfLayoutMath.wrapText(note, extrasWidth, NOTE_MAX_LINES, measure)
            }
            // A photo is never wider than the column, so that caps its height as well.
            val photoMaxHeight = if (photo != null) {
                min(PHOTO_MAX_HEIGHT_PT, extrasWidth * photo.height / photo.width)
            } else {
                0f
            }
            val layout = PdfLayoutMath.layoutNoteAndPhoto(
                availableHeightPt = availableHeight,
                noteLineCount = allLines.size,
                noteLineHeightPt = NOTE_LINE_HEIGHT_PT,
                noteHeaderHeightPt = NOTE_HEADER_HEIGHT_PT,
                hasPhoto = photo != null,
                photoMaxHeightPt = photoMaxHeight,
                photoMinHeightPt = PHOTO_MIN_HEIGHT_PT,
                gapPt = NOTE_PHOTO_GAP_PT
            )
            val lines = if (layout.noteLines < allLines.size) {
                PdfLayoutMath.wrapText(note, extrasWidth, layout.noteLines, measure)
            } else {
                allLines
            }
            if (isLandscape) tableBottom = tableRect.bottom - layout.totalHeightPt - SECTION_GAP_PT
            extras = NotePhotoBlock(extrasLeft, lines, notePaint, photo, layout)
        }

        val tableEnd = drawRoomElementsTable(
            canvas = canvas,
            room = room,
            listed = listed,
            left = tableRect.left,
            top = tableRect.top,
            right = tableRight,
            bottom = tableBottom,
            displayUnit = displayUnit,
            labels = labels
        )

        extras?.let { block ->
            val top = if (isLandscape) {
                min(tableEnd + SECTION_GAP_PT, tableRect.bottom - block.layout.totalHeightPt)
            } else {
                tableRect.top
            }
            drawNoteAndPhoto(canvas, block, top, tableRect.right, labels.noteTitle)
        }
    }

    private class NotePhotoBlock(
        val left: Float,
        val noteLines: List<String>,
        val notePaint: Paint,
        val photo: Bitmap?,
        val layout: PdfLayoutMath.NotePhotoLayout
    )

    /** Height [drawRoomElementsTable] needs for the [listed] wall elements and every pillar of [room]. */
    private fun roomElementsTableHeight(room: Room, listed: List<WallElement>): Float {
        val rowH = 15f
        val elements = (if (listed.isEmpty()) 20f else rowH * listed.size) + if (listed.size < room.wallElements.size) rowH else 0f
        val pillars = if (room.interiorElements.isEmpty()) 0f else 20f + rowH * (1 + room.interiorElements.size)
        return 31f + elements + 20f + pillars
    }

    private fun drawNoteAndPhoto(canvas: Canvas, block: NotePhotoBlock, top: Float, right: Float, noteTitle: String) {
        var y = drawNote(canvas, block.noteLines, block.notePaint, block.left, top, noteTitle)
        if (y > top) y += NOTE_PHOTO_GAP_PT

        val photo = block.photo ?: return
        if (photo.isRecycled) return
        val size = PdfLayoutMath.aspectFit(
            contentWidth = photo.width.toFloat(),
            contentHeight = photo.height.toFloat(),
            boxWidth = right - block.left,
            boxHeight = block.layout.photoHeightPt
        ) ?: return
        val target = RectF(block.left, y, block.left + size.width, y + size.height)
        canvas.drawBitmap(photo, null, target, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED
            style = Paint.Style.STROKE
            strokeWidth = 0.6f
        }
        canvas.drawRect(target, borderPaint)
    }

    /** Returns the bottom of the note, which is [top] when there are no [lines]. */
    private fun drawNote(canvas: Canvas, lines: List<String>, notePaint: Paint, left: Float, top: Float, title: String): Float {
        if (lines.isEmpty()) return top
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(title, left, top + 10f, titlePaint)
        var y = top + NOTE_HEADER_HEIGHT_PT
        for (line in lines) {
            canvas.drawText(line, left, y + 8f, notePaint)
            y += NOTE_LINE_HEIGHT_PT
        }
        return y
    }

    // -------------------------------------------------------------------------
    // Shared Drawing Primitives
    // -------------------------------------------------------------------------

    private fun drawTitleBlock(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        title: String,
        subtitle: String,
        rightLines: List<String>,
        jobLine: String
    ) {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED
            textSize = 9.5f
        }
        val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 9f
            textAlign = Paint.Align.RIGHT
        }

        // The right-hand info block is measured first; title and subtitle get what is left, so
        // a long project or room name is shortened instead of printing over the info block.
        val rightBlockWidth = rightLines.maxOfOrNull { rightPaint.measureText(it) } ?: 0f
        val leftMaxWidth = max(60f, right - left - rightBlockWidth - 16f)

        canvas.drawText(fitText(title, titlePaint, leftMaxWidth), left, top + 16f, titlePaint)
        canvas.drawText(fitText(subtitle, subtitlePaint, leftMaxWidth), left, top + 31f, subtitlePaint)

        var ry = top + 15f
        for (line in rightLines) {
            canvas.drawText(line, right, ry, rightPaint)
            ry += 14f
        }

        if (jobLine.isNotEmpty()) {
            val jobPaint = Paint(subtitlePaint).apply { color = COLOR_INK }
            canvas.drawText(fitText(jobLine, jobPaint, right - left), left, top + 42f, jobPaint)
        }

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            strokeWidth = 1.2f
        }
        canvas.drawLine(left, top + HEADER_HEIGHT_PT, right, top + HEADER_HEIGHT_PT, linePaint)
    }

    private fun roomOuterVertices(room: Room, verts: List<Point2D>): List<Point2D> {
        if (verts.size < 3) return verts
        return RoomGeometry.miteredOuterVertices(verts, room)
    }

    private fun drawPolygonFill(
        canvas: Canvas,
        verts: List<Point2D>,
        originX: Float,
        originY: Float,
        ptPerMm: Float,
        color: Int = COLOR_ROOM_FILL
    ) {
        val path = Path()
        verts.forEachIndexed { idx, p ->
            val sx = originX + (p.xMm * ptPerMm).toFloat()
            val sy = originY + (p.yMm * ptPerMm).toFloat()
            if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
        }
        path.close()
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        canvas.drawPath(path, fillPaint)
    }

    private fun drawRoomWallsAndElements(
        canvas: Canvas,
        room: Room,
        verts: List<Point2D>,
        originX: Float,
        originY: Float,
        ptPerMm: Float,
        deduplicateSharedDoors: Boolean,
        drawElementWidthLabels: Boolean,
        displayUnit: DisplayUnit,
        drawWalls: Boolean = true
    ) {
        val signedArea2 = polygonSignedArea2(verts)
        val cwSign = if (signedArea2 >= 0.0) 1.0 else -1.0
        val n = verts.size

        val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.SQUARE
        }
        val gapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.BUTT
        }

        if (drawWalls) {
            for (i in 0 until n) {
                val a = verts[i]
                val b = verts[(i + 1) % n]
                val thicknessPt = max(1.8f, (room.thicknessForWall(i) * ptPerMm).toFloat())
                wallPaint.strokeWidth = thicknessPt
                canvas.drawLine(
                    originX + (a.xMm * ptPerMm).toFloat(),
                    originY + (a.yMm * ptPerMm).toFloat(),
                    originX + (b.xMm * ptPerMm).toFloat(),
                    originY + (b.yMm * ptPerMm).toFloat(),
                    wallPaint
                )
            }
        }

        // Draw wall elements on top of the fused wall band (extending 0..thicknessPt outward)
        for (i in 0 until n) {
            val a = verts[i]
            val b = verts[(i + 1) % n]
            val dx = b.xMm - a.xMm
            val dy = b.yMm - a.yMm
            val len = hypot(dx, dy)
            if (len < 1.0) continue

            val tx = dx / len
            val ty = dy / len
            val inX = -ty * cwSign
            val inY = tx * cwSign
            val outX = ty * cwSign
            val outY = -tx * cwSign
            val thicknessPt = max(1.8f, (room.thicknessForWall(i) * ptPerMm).toFloat())

            val elements = room.wallElements.filter { it.wallIndex == i }
            for (elem in elements) {
                var gapOnly = false
                if (elem.type == WallElementType.DOOR && deduplicateSharedDoors) {
                    val linkedId = elem.linkedElementId
                    // The partner room draws the door leaf; this side still needs its doorway gap,
                    // otherwise the opening shows as a solid wall from this room.
                    gapOnly = linkedId != null && elem.id >= linkedId
                }
                drawWallElement(
                    canvas = canvas,
                    elem = elem,
                    wallStart = a,
                    wallLen = len,
                    tx = tx,
                    ty = ty,
                    inX = inX,
                    inY = inY,
                    outX = outX,
                    outY = outY,
                    thicknessPt = thicknessPt,
                    originX = originX,
                    originY = originY,
                    ptPerMm = ptPerMm,
                    gapPaint = gapPaint,
                    drawWidthLabel = drawElementWidthLabels,
                    displayUnit = displayUnit,
                    gapOnly = gapOnly
                )
            }

            // Symbols in the detail of a room, just dots in the overview
            val rows = Outlets.symbolRows(elements, OUTLET_RADIUS_PT * 2.3 / ptPerMm)
            for (outlet in elements) {
                if (!outlet.type.isOutlet) continue
                val along = outlet.centerOffsetMm.toDouble().coerceIn(0.0, len)
                val wallX = originX + ((a.xMm + tx * along) * ptPerMm).toFloat()
                val wallY = originY + ((a.yMm + ty * along) * ptPerMm).toFloat()
                if (!drawElementWidthLabels) {
                    canvas.drawCircle(wallX, wallY, 1.7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Outlets.argb(outlet.type) })
                    continue
                }
                val distance = OUTLET_RADIUS_PT * (1.4f + 2.3f * (rows[outlet.id] ?: 0))
                val centerX = wallX + (inX * distance).toFloat()
                val centerY = wallY + (inY * distance).toFloat()
                PdfWallViews.drawSymbol(canvas, outlet.type, centerX, centerY, OUTLET_RADIUS_PT)
                if (outlet.count > 1) {
                    val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Outlets.argb(outlet.type)
                        textSize = 6f
                        textAlign = Paint.Align.CENTER
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    }
                    val beyond = OUTLET_RADIUS_PT + 5f
                    canvas.drawText("${outlet.count}×", centerX + (inX * beyond).toFloat(), centerY + (inY * beyond).toFloat() + 2f, countPaint)
                }
            }
        }

        // Draw interior pillars
        for (pillar in room.interiorElements) {
            // If verts are world-transformed (overview), transform pillar; if local (detail), use local
            val isWorld = verts.firstOrNull() != room.vertices.firstOrNull() ||
                room.offsetXMm != 0.0 || room.offsetYMm != 0.0 || room.rotationDeg != 0.0
            val useWorld = deduplicateSharedDoors && isWorld
            drawInteriorPillar(canvas, room, pillar, useWorld, originX, originY, ptPerMm)
        }
    }

    private fun drawWallElement(
        canvas: Canvas,
        elem: WallElement,
        wallStart: Point2D,
        wallLen: Double,
        tx: Double,
        ty: Double,
        inX: Double,
        inY: Double,
        outX: Double,
        outY: Double,
        thicknessPt: Float,
        originX: Float,
        originY: Float,
        ptPerMm: Float,
        gapPaint: Paint,
        drawWidthLabel: Boolean,
        displayUnit: DisplayUnit,
        gapOnly: Boolean = false
    ) {
        val start = elem.offsetFromStartMm.toDouble().coerceIn(0.0, wallLen)
        val end = (start + elem.widthMm.toDouble()).coerceIn(start, wallLen)
        val widthMm = end - start
        if (widthMm < 1.0) return

        val sx = originX + ((wallStart.xMm + tx * start) * ptPerMm).toFloat()
        val sy = originY + ((wallStart.yMm + ty * start) * ptPerMm).toFloat()
        val ex = originX + ((wallStart.xMm + tx * end) * ptPerMm).toFloat()
        val ey = originY + ((wallStart.yMm + ty * end) * ptPerMm).toFloat()
        val widthPt = (widthMm * ptPerMm).toFloat()

        val wallMidOut = thicknessPt * 0.5f
        val msx = sx + (outX * wallMidOut).toFloat()
        val msy = sy + (outY * wallMidOut).toFloat()
        val mex = ex + (outX * wallMidOut).toFloat()
        val mey = ey + (outY * wallMidOut).toFloat()

        when (elem.type) {
            WallElementType.DOOR -> {
                gapPaint.strokeWidth = thicknessPt + 1.2f
                canvas.drawLine(msx, msy, mex, mey, gapPaint)
                if (gapOnly) return

                val doorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_DOOR
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f
                }
                val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_DOOR
                    style = Paint.Style.STROKE
                    strokeWidth = 0.85f
                }

                if (elem.doorSwing == DoorSwing.SLIDING) {
                    val off1 = thicknessPt * 0.35f
                    val off2 = thicknessPt * 0.65f
                    canvas.drawLine(
                        sx + (outX * off1).toFloat(), sy + (outY * off1).toFloat(),
                        ex + (outX * off1).toFloat(), ey + (outY * off1).toFloat(),
                        doorPaint
                    )
                    canvas.drawLine(
                        sx + (outX * off2).toFloat(), sy + (outY * off2).toFloat(),
                        ex + (outX * off2).toFloat(), ey + (outY * off2).toFloat(),
                        doorPaint
                    )
                } else {
                    val isInward = elem.doorSwing == DoorSwing.INWARD_LEFT ||
                        elem.doorSwing == DoorSwing.INWARD_RIGHT
                    val isLeftHinge = elem.doorSwing == DoorSwing.INWARD_LEFT ||
                        elem.doorSwing == DoorSwing.OUTWARD_LEFT
                    val swingX = if (isInward) inX else outX
                    val swingY = if (isInward) inY else outY

                    val hingeFaceOff = if (isInward) 0f else thicknessPt
                    val hx = (if (isLeftHinge) sx else ex) + (outX * hingeFaceOff).toFloat()
                    val hy = (if (isLeftHinge) sy else ey) + (outY * hingeFaceOff).toFloat()
                    val lx = (if (isLeftHinge) ex else sx) + (outX * hingeFaceOff).toFloat()
                    val ly = (if (isLeftHinge) ey else sy) + (outY * hingeFaceOff).toFloat()

                    val ox = hx + (swingX * widthPt).toFloat()
                    val oy = hy + (swingY * widthPt).toFloat()

                    // Door leaf
                    canvas.drawLine(hx, hy, ox, oy, doorPaint)

                    // 90-degree swing arc
                    val aLatch = screenAngleDeg((lx - hx).toDouble(), (ly - hy).toDouble())
                    val aOpen = screenAngleDeg((ox - hx).toDouble(), (oy - hy).toDouble())
                    val cwDelta = normalizeDeg(aOpen - aLatch)
                    val (arcStart, arcSweep) = if (cwDelta <= 180.0) {
                        aLatch.toFloat() to cwDelta.toFloat()
                    } else {
                        aOpen.toFloat() to (360.0 - cwDelta).toFloat()
                    }
                    val arcRect = RectF(hx - widthPt, hy - widthPt, hx + widthPt, hy + widthPt)
                    canvas.drawArc(arcRect, arcStart, arcSweep, false, arcPaint)
                }
            }

            WallElementType.WINDOW -> {
                gapPaint.strokeWidth = thicknessPt + 1.2f
                canvas.drawLine(msx, msy, mex, mey, gapPaint)

                val winPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_WINDOW
                    style = Paint.Style.STROKE
                    strokeWidth = 1.2f
                }
                val off1 = thicknessPt * 0.30f
                val off2 = thicknessPt * 0.70f
                canvas.drawLine(
                    sx + (outX * off1).toFloat(), sy + (outY * off1).toFloat(),
                    ex + (outX * off1).toFloat(), ey + (outY * off1).toFloat(),
                    winPaint
                )
                canvas.drawLine(
                    sx + (outX * off2).toFloat(), sy + (outY * off2).toFloat(),
                    ex + (outX * off2).toFloat(), ey + (outY * off2).toFloat(),
                    winPaint
                )
                // Jamb ticks spanning inner face to outer face
                canvas.drawLine(
                    sx, sy,
                    sx + (outX * thicknessPt).toFloat(), sy + (outY * thicknessPt).toFloat(),
                    winPaint
                )
                canvas.drawLine(
                    ex, ey,
                    ex + (outX * thicknessPt).toFloat(), ey + (outY * thicknessPt).toFloat(),
                    winPaint
                )
            }

            WallElementType.RADIATOR -> {
                drawWallBox(canvas, sx, sy, ex, ey, inX, inY, depthPt(elem, ptPerMm), COLOR_RADIATOR, fillAlpha = 45)
            }

            WallElementType.NICHE -> {
                drawWallBox(canvas, sx, sy, ex, ey, outX, outY, depthPt(elem, ptPerMm), COLOR_NICHE, fillAlpha = 35)
            }

            WallElementType.CUSTOM -> {
                drawWallBox(canvas, sx, sy, ex, ey, inX, inY, depthPt(elem, ptPerMm), COLOR_CUSTOM, fillAlpha = 35)
            }

            // Drawn as symbols of a fixed size by the caller
            else -> return
        }

        // Optional width label on detail pages. Doors and windows are in the dimension row outside the wall.
        val isOpening = elem.type == WallElementType.DOOR || elem.type == WallElementType.WINDOW
        if (drawWidthLabel && !isOpening && widthPt >= 16f) {
            val depthInsidePt = if (elem.type == WallElementType.NICHE) 0f else depthPt(elem, ptPerMm)
            val midX = (sx + ex) / 2f + (inX * (depthInsidePt + 7f)).toFloat()
            val midY = (sy + ey) / 2f + (inY * (depthInsidePt + 7f)).toFloat()
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = elementColor(elem.type)
                textSize = CHAIN_TEXT_PT
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.save()
            canvas.translate(midX, midY)
            canvas.rotate(readableAngleDeg((ex - sx).toDouble(), (ey - sy).toDouble()))
            canvas.drawText(formatLength(widthMm, displayUnit), 0f, CHAIN_TEXT_PT * 0.35f, labelPaint)
            canvas.restore()
        }
    }

    /** Drawn depth of a radiator, niche or custom element; elements without a depth get a usual one. */
    private fun depthPt(elem: WallElement, ptPerMm: Float): Float {
        val usualMm = when (elem.type) {
            WallElementType.RADIATOR -> 120
            WallElementType.NICHE -> 150
            else -> 100
        }
        return max(4f, (if (elem.depthMm > 0) elem.depthMm else usualMm) * ptPerMm)
    }

    private fun drawWallBox(
        canvas: Canvas,
        sx: Float,
        sy: Float,
        ex: Float,
        ey: Float,
        nx: Double,
        ny: Double,
        depthPt: Float,
        color: Int,
        fillAlpha: Int
    ) {
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
            lineTo(ex + (nx * depthPt).toFloat(), ey + (ny * depthPt).toFloat())
            lineTo(sx + (nx * depthPt).toFloat(), sy + (ny * depthPt).toFloat())
            close()
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            alpha = fillAlpha
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
        }
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, strokePaint)
    }

    private fun drawInteriorPillar(
        canvas: Canvas,
        room: Room,
        pillar: InteriorElement,
        useWorld: Boolean,
        originX: Float,
        originY: Float,
        ptPerMm: Float
    ) {
        val center = if (useWorld) toWorld(pillar.center, room) else pillar.center
        val cx = originX + (center.xMm * ptPerMm).toFloat()
        val cy = originY + (center.yMm * ptPerMm).toFloat()

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            alpha = 55
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }

        when (pillar.shape) {
            PillarShape.CIRCULAR -> {
                val r = max(2.5f, (pillar.widthMm / 2.0 * ptPerMm).toFloat())
                canvas.drawCircle(cx, cy, r, fillPaint)
                canvas.drawCircle(cx, cy, r, strokePaint)
            }

            PillarShape.RECTANGULAR -> {
                val hw = max(2.5f, (pillar.widthMm / 2.0 * ptPerMm).toFloat())
                val hd = max(2.5f, (pillar.depthMm / 2.0 * ptPerMm).toFloat())
                val rotDeg = if (useWorld) room.rotationDeg + pillar.rotationDeg else pillar.rotationDeg
                canvas.save()
                canvas.translate(cx, cy)
                canvas.rotate(rotDeg.toFloat())
                val rect = RectF(-hw, -hd, hw, hd)
                canvas.drawRect(rect, fillPaint)
                canvas.drawRect(rect, strokePaint)
                canvas.restore()
            }
        }
    }

    private fun drawRoomCenterLabel(
        canvas: Canvas,
        room: Room,
        verts: List<Point2D>,
        originX: Float,
        originY: Float,
        ptPerMm: Float,
        compact: Boolean,
        labels: PdfLabels
    ) {
        val signedArea2 = polygonSignedArea2(verts)
        val areaM2 = RoomGeometry.netFloorAreaSqM(room)
        val labelPoint = RoomGeometry.labelPoint(verts)
        val cx = originX + (labelPoint.xMm * ptPerMm).toFloat()
        val cy = originY + (labelPoint.yMm * ptPerMm).toFloat()

        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = if (compact) 8.5f else 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val infoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED
            textSize = if (compact) 7.5f else 9.5f
            textAlign = Paint.Align.CENTER
        }

        val lineH = if (compact) 10f else 13f
        canvas.drawText(room.name, cx, cy - lineH * 0.6f, namePaint)
        canvas.drawText("${formatCzech(areaM2, 2)} m²", cx, cy + lineH * 0.45f, infoPaint)
        canvas.drawText("${labels.ceilingHeightSymbol} = ${formatCzech(room.ceilingHeightMm / 1000.0, 2)} m", cx, cy + lineH * 1.45f, infoPaint)
    }

    private fun drawOverallBoundingDimensions(
        canvas: Canvas,
        bounds: Bounds,
        originX: Float,
        originY: Float,
        ptPerMm: Float,
        displayUnit: DisplayUnit
    ) {
        if (bounds.width <= 0.0 || bounds.height <= 0.0) return

        val leftX = originX + (bounds.minX * ptPerMm).toFloat()
        val rightX = originX + (bounds.maxX * ptPerMm).toFloat()
        val topY = originY + (bounds.minY * ptPerMm).toFloat()
        val bottomY = originY + (bounds.maxY * ptPerMm).toFloat()

        // Bottom overall width dimension
        drawDimensionSegment(
            canvas = canvas,
            x1 = leftX,
            y1 = bottomY,
            x2 = rightX,
            y2 = bottomY,
            outX = 0.0,
            outY = 1.0,
            offsetPt = 18f,
            label = formatLength(bounds.width, displayUnit),
            textSizePt = 8.5f
        )

        // Left overall height dimension
        drawDimensionSegment(
            canvas = canvas,
            x1 = leftX,
            y1 = bottomY,
            x2 = leftX,
            y2 = topY,
            outX = -1.0,
            outY = 0.0,
            offsetPt = 18f,
            label = formatLength(bounds.height, displayUnit),
            textSizePt = 8.5f
        )
    }

    /**
     * Length of every wall, measured from its outer face so that thick walls never cover it. Walls
     * with doors or windows get a second, closer row: corner to opening, opening, gap, … to the corner.
     */
    private fun drawWallDimensionsForDetail(
        canvas: Canvas,
        room: Room,
        verts: List<Point2D>,
        originX: Float,
        originY: Float,
        ptPerMm: Float,
        displayUnit: DisplayUnit,
        labels: PdfLabels
    ) {
        val signedArea2 = polygonSignedArea2(verts)
        val cwSign = if (signedArea2 >= 0.0) 1.0 else -1.0
        val n = verts.size

        fun wallThicknessPt(wall: Int) = max(1.8f, room.thicknessForWall(wall) * ptPerMm)
        fun dimensionOffsetPt(wall: Int) =
            wallThicknessPt(wall) + if (WallOpenings.dimensionChain(room, wall).isEmpty()) 16f else 34f
        fun isInnerCorner(corner: Int): Boolean {
            val before = verts[(corner + n - 1) % n]
            val at = verts[corner]
            val after = verts[(corner + 1) % n]
            val cross = (at.xMm - before.xMm) * (after.yMm - at.yMm) - (at.yMm - before.yMm) * (after.xMm - at.xMm)
            return cross * cwSign < 0.0
        }

        for (i in 0 until n) {
            val a = verts[i]
            val b = verts[(i + 1) % n]
            val dx = b.xMm - a.xMm
            val dy = b.yMm - a.yMm
            val len = hypot(dx, dy)
            if (len < 1.0) continue

            val tx = dx / len
            val ty = dy / len
            val outX = ty * cwSign
            val outY = -tx * cwSign

            val x1 = originX + (a.xMm * ptPerMm).toFloat()
            val y1 = originY + (a.yMm * ptPerMm).toFloat()
            val x2 = originX + (b.xMm * ptPerMm).toFloat()
            val y2 = originY + (b.yMm * ptPerMm).toFloat()

            val thicknessPt = wallThicknessPt(i)
            val chain = WallOpenings.dimensionChain(room, i)
            // In a notch the lines of both walls cross: each label moves to the part of its line that is free.
            val takenAtStart = if (isInnerCorner(i)) dimensionOffsetPt((i + n - 1) % n) + 14f else 0f
            val takenAtEnd = if (isInnerCorner((i + 1) % n)) dimensionOffsetPt((i + 1) % n) + 14f else 0f
            drawDimensionSegment(
                canvas = canvas,
                x1 = x1,
                y1 = y1,
                x2 = x2,
                y2 = y2,
                outX = outX,
                outY = outY,
                offsetPt = dimensionOffsetPt(i),
                label = "${labels.wallPrefix}${i + 1}: ${formatLength(len, displayUnit)}",
                textSizePt = 8.5f,
                extensionFromPt = thicknessPt,
                takenAtStartPt = takenAtStart,
                takenAtEndPt = takenAtEnd
            )

            var previousInside = false
            for (span in chain) {
                val spanLabel = formatChainLength(span.lengthMm, displayUnit)
                // A label wider than its span goes to the other side of the line, away from its neighbours.
                val fits = span.lengthMm * ptPerMm >= spanLabel.length * CHAIN_TEXT_PT * 0.6f
                val inside = !fits && !previousInside
                previousInside = inside
                drawDimensionSegment(
                    canvas = canvas,
                    x1 = x1 + (tx * span.startMm * ptPerMm).toFloat(),
                    y1 = y1 + (ty * span.startMm * ptPerMm).toFloat(),
                    x2 = x1 + (tx * span.endMm * ptPerMm).toFloat(),
                    y2 = y1 + (ty * span.endMm * ptPerMm).toFloat(),
                    outX = outX,
                    outY = outY,
                    offsetPt = thicknessPt + 15f,
                    label = spanLabel,
                    textSizePt = CHAIN_TEXT_PT,
                    extensionFromPt = thicknessPt,
                    labelOffsetPt = if (inside) -6.5f else 6.5f
                )
            }
        }
    }

    private fun drawDimensionSegment(
        canvas: Canvas,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        outX: Double,
        outY: Double,
        offsetPt: Float,
        label: String,
        textSizePt: Float,
        extensionFromPt: Float = 0f,
        labelOffsetPt: Float = 8f,
        takenAtStartPt: Float = 0f,
        takenAtEndPt: Float = 0f
    ) {
        val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DIM
            strokeWidth = 0.75f
            style = Paint.Style.STROKE
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DIM
            textSize = textSizePt
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val dx1 = x1 + (outX * offsetPt).toFloat()
        val dy1 = y1 + (outY * offsetPt).toFloat()
        val dx2 = x2 + (outX * offsetPt).toFloat()
        val dy2 = y2 + (outY * offsetPt).toFloat()

        val extGap = extensionFromPt + 4f
        val extOver = 5f
        canvas.drawLine(
            x1 + (outX * extGap).toFloat(), y1 + (outY * extGap).toFloat(),
            dx1 + (outX * extOver).toFloat(), dy1 + (outY * extOver).toFloat(),
            dimPaint
        )
        canvas.drawLine(
            x2 + (outX * extGap).toFloat(), y2 + (outY * extGap).toFloat(),
            dx2 + (outX * extOver).toFloat(), dy2 + (outY * extOver).toFloat(),
            dimPaint
        )

        // Main dimension line
        canvas.drawLine(dx1, dy1, dx2, dy2, dimPaint)

        // 45-degree ticks
        val segLen = hypot((x2 - x1).toDouble(), (y2 - y1).toDouble())
        val tx = if (segLen > 1.0) (x2 - x1) / segLen else 0.0
        val ty = if (segLen > 1.0) (y2 - y1) / segLen else 0.0
        if (segLen > 1.0) {
            val tick = 3.5
            val vx = ((tx + outX) * 0.70710678 * tick).toFloat()
            val vy = ((ty + outY) * 0.70710678 * tick).toFloat()
            canvas.drawLine(dx1 - vx, dy1 - vy, dx1 + vx, dy1 + vy, dimPaint)
            canvas.drawLine(dx2 - vx, dy2 - vy, dx2 + vx, dy2 + vy, dimPaint)
        }

        // Rotated readable label next to the dimension line, in the middle of its free part. When it
        // does not fit there, it reaches over the end that is not taken.
        val halfLabel = textPaint.measureText(label) / 2f
        val freeEnd = segLen - takenAtEndPt
        val fits = freeEnd - takenAtStartPt >= 2f * halfLabel
        val labelCenter = when {
            fits || takenAtStartPt > 0f && takenAtEndPt > 0f -> (takenAtStartPt + freeEnd) / 2.0
            takenAtStartPt > 0f -> takenAtStartPt + halfLabel.toDouble()
            takenAtEndPt > 0f -> freeEnd - halfLabel
            else -> segLen / 2.0
        }
        val labelShiftPt = labelCenter - segLen / 2.0
        val midX = (dx1 + dx2) / 2f + (outX * labelOffsetPt + tx * labelShiftPt).toFloat()
        val midY = (dy1 + dy2) / 2f + (outY * labelOffsetPt + ty * labelShiftPt).toFloat()
        canvas.save()
        canvas.translate(midX, midY)
        canvas.rotate(readableAngleDeg((dx2 - dx1).toDouble(), (dy2 - dy1).toDouble()))
        canvas.drawText(label, 0f, textSizePt * 0.35f, textPaint)
        canvas.restore()
    }

    // -------------------------------------------------------------------------
    // Tables & Legend
    // -------------------------------------------------------------------------

    private fun drawRoomSummaryTable(
        canvas: Canvas,
        rooms: List<Room>,
        summary: ApartmentSummary,
        left: Float,
        top: Float,
        right: Float,
        maxBottom: Float,
        labels: PdfLabels
    ): Float {
        val width = right - left
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headerBgPaint = Paint().apply { color = COLOR_TABLE_HEADER }
        val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 8f
        }
        val boldCellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val gridPaint = Paint().apply {
            color = COLOR_BORDER
            strokeWidth = 0.6f
        }

        var y = top + 10f
        canvas.drawText(labels.summaryTitle, left, y, titlePaint)
        y += 6f

        val rowH = SUMMARY_ROW_PT
        val col1 = left + 4f
        val col2 = left + width * 0.44f
        val col3 = left + width * 0.65f
        val col4 = left + width * 0.84f

        // Header row
        canvas.drawRect(left, y, right, y + rowH, headerBgPaint)
        canvas.drawText(labels.columnRoom, col1, y + 11f, headerTextPaint)
        canvas.drawText(labels.columnArea, col2, y + 11f, headerTextPaint)
        canvas.drawText(labels.columnHeight, col3, y + 11f, headerTextPaint)
        canvas.drawText(labels.columnPerimeter, col4, y + 11f, headerTextPaint)
        y += rowH
        canvas.drawLine(left, y, right, y, gridPaint)

        // Rows that fit above the totals rows. If not all rooms fit, the last slot is used for
        // an explicit "+ N more" note instead of dropping rooms silently.
        val rowCapacity = PdfLayoutMath.tableRowCapacity(maxBottom - y, rowH, SUMMARY_TOTAL_ROWS)
        val visibleRooms = PdfLayoutMath.visibleRowCount(rooms.size, rowCapacity)

        rooms.take(visibleRooms).forEach { room ->
            val area = RoomGeometry.netFloorAreaSqM(room)
            val perim = roomPerimeterMm(room.vertices) / 1000.0

            canvas.drawText(ellipsize(room.name, 16), col1, y + 11f, cellPaint)
            canvas.drawText("${formatCzech(area, 2)} m²", col2, y + 11f, cellPaint)
            canvas.drawText("${formatCzech(room.ceilingHeightMm / 1000.0, 2)} m", col3, y + 11f, cellPaint)
            canvas.drawText("${formatCzech(perim, 2)} m", col4, y + 11f, cellPaint)
            y += rowH
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        val hiddenRooms = rooms.size - visibleRooms
        if (hiddenRooms > 0 && rowCapacity > 0) {
            canvas.drawText(labels.moreRooms(hiddenRooms), col1, y + 11f, cellPaint)
            y += rowH
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        // Totals rows (SUMMARY_TOTAL_ROWS of them, reserved in rowCapacity above)
        val totals = listOf(
            labels.totalFloorArea to "${formatCzech(summary.floorAreaSqM, 2)} m²",
            labels.totalPerimeter to "${formatCzech(summary.perimeterMm / 1000.0, 2)} m",
            labels.totalWallArea to "${formatCzech(summary.wallAreaSqM, 2)} m²"
        )
        val totalValuePaint = Paint(boldCellPaint).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawRect(left, y, right, y + rowH * totals.size, headerBgPaint)
        for ((label, value) in totals) {
            val labelMaxWidth = max(20f, right - 4f - totalValuePaint.measureText(value) - 8f - col1)
            canvas.drawText(fitText(label, boldCellPaint, labelMaxWidth), col1, y + 11f, boldCellPaint)
            canvas.drawText(value, right - 4f, y + 11f, totalValuePaint)
            y += rowH
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        return y
    }

    private fun drawSymbolLegend(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        labels: PdfLabels,
        outlets: List<Pair<WallElementType, String>>
    ) {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 8.5f
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_BORDER
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
        }

        val boxTop = top + 15f
        val boxBottom = boxTop + 88f
        canvas.drawText(labels.legendTitle, left, top + 10f, titlePaint)
        canvas.drawRect(left, boxTop, right, boxBottom, borderPaint)

        // `null` stands for the free-standing pillar, which is not a wall element type.
        val items: List<Pair<WallElementType?, Int>> = listOf(
            WallElementType.DOOR to COLOR_DOOR,
            WallElementType.WINDOW to COLOR_WINDOW,
            WallElementType.RADIATOR to COLOR_RADIATOR,
            WallElementType.NICHE to COLOR_NICHE,
            null to COLOR_INK
        )

        var y = boxTop + 15f
        for ((type, color) in items) {
            val name = type?.let(labels.elementTypeName) ?: labels.legendPillar
            val sx = left + 10f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
            }
            when (type) {
                WallElementType.DOOR -> {
                    canvas.drawLine(sx, y, sx, y - 9f, paint)
                    canvas.drawArc(RectF(sx - 9f, y - 9f, sx + 9f, y + 9f), -90f, 90f, false, paint)
                }

                WallElementType.WINDOW -> {
                    canvas.drawLine(sx, y - 5f, sx + 14f, y - 5f, paint)
                    canvas.drawLine(sx, y - 2f, sx + 14f, y - 2f, paint)
                }

                WallElementType.RADIATOR, WallElementType.NICHE -> {
                    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.color = color
                        alpha = 45
                        style = Paint.Style.FILL
                    }
                    val rect = RectF(sx, y - 7f, sx + 14f, y)
                    canvas.drawRect(rect, fill)
                    canvas.drawRect(rect, paint)
                }

                else -> {
                    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.color = color
                        alpha = 65
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(sx + 3f, y - 8f, sx + 11f, y, fill)
                    canvas.drawRect(sx + 3f, y - 8f, sx + 11f, y, paint)
                }
            }
            canvas.drawText(name, sx + 22f, y - 1f, labelPaint)
            y += 16f
        }

        // Second column: outlets with their numbers in the whole apartment
        val column = left + (right - left) * 0.48f
        outlets.forEachIndexed { index, (type, label) ->
            val rowY = boxTop + 15f + index * 16f
            PdfWallViews.drawSymbol(canvas, type, column + 6f, rowY - 4f, 5.5f)
            canvas.drawText(fitText(label, labelPaint, right - column - 20f), column + 18f, rowY - 1f, labelPaint)
        }
    }

    private fun drawRoomElementsTable(
        canvas: Canvas,
        room: Room,
        listed: List<WallElement>,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        displayUnit: DisplayUnit,
        labels: PdfLabels
    ): Float {
        val width = right - left
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headerBg = Paint().apply { color = COLOR_TABLE_HEADER }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 7.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 7.5f
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED
            textSize = 8.5f
        }
        val gridPaint = Paint().apply {
            color = COLOR_BORDER
            strokeWidth = 0.6f
        }

        var y = top + 10f
        canvas.drawText(labels.wallElementsTitle, left, y, titlePaint)
        y += 6f

        val rowH = 15f
        val cWall = left + 3f
        val cType = left + width * 0.14f
        val cSize = left + width * 0.43f
        val cOffset = left + width * 0.68f
        val cSill = left + width * 0.85f

        canvas.drawRect(left, y, right, y + rowH, headerBg)
        canvas.drawText(labels.columnWall, cWall, y + 10.5f, headerPaint)
        canvas.drawText(labels.columnElement, cType, y + 10.5f, headerPaint)
        canvas.drawText(labels.columnSize, cSize, y + 10.5f, headerPaint)
        canvas.drawText(labels.columnOffset, cOffset, y + 10.5f, headerPaint)
        canvas.drawText(labels.columnSill, cSill, y + 10.5f, headerPaint)
        y += rowH
        canvas.drawLine(left, y, right, y, gridPaint)

        val sortedElements = listed.sortedWith(
            compareBy<WallElement> { it.wallIndex }.thenBy { it.offsetFromStartMm }
        )

        val outletsElsewhere = listed.size < room.wallElements.size
        if (outletsElsewhere) {
            canvas.drawText(labels.outletsInWallViews, cWall, y + 10.5f, cellPaint)
            y += rowH
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        if (sortedElements.isEmpty() && outletsElsewhere) {
            y += 5f
        } else if (sortedElements.isEmpty()) {
            canvas.drawText(labels.noWallElements, left + 4f, y + 13f, mutedPaint)
            y += 20f
        } else {
            // Keep room for the pillar section below, and never drop rows without saying so.
            val pillarReserve = if (room.interiorElements.isEmpty()) {
                0f
            } else {
                20f + rowH * (1 + min(room.interiorElements.size, 3))
            }
            val elementCapacity = max(0, ((bottom - 20f - pillarReserve - y) / rowH).toInt())
            val visibleElements = PdfLayoutMath.visibleRowCount(sortedElements.size, elementCapacity)
            for (elem in sortedElements.take(visibleElements)) {
                val typeName = elem.label.ifBlank { labels.elementTypeName(elem.type) }
                val name = if (elem.count > 1) "$typeName ${elem.count}×" else typeName
                val outlet = elem.type.isOutlet
                val sizeStr = if (outlet) "—" else "${formatLengthCompact(elem.widthMm.toDouble(), displayUnit)}×${formatLengthCompact(elem.heightMm.toDouble(), displayUnit)}"
                val offsetStr = formatLengthCompact((if (outlet) elem.centerOffsetMm else elem.offsetFromStartMm).toDouble(), displayUnit)
                val sillStr = if (elem.elevationMm > 0) {
                    formatLengthCompact((if (outlet) elem.centerHeightMm else elem.elevationMm).toDouble(), displayUnit)
                } else {
                    "—"
                }

                canvas.drawText("${labels.wallPrefix}${elem.wallIndex + 1}", cWall, y + 10.5f, cellPaint)
                canvas.drawText(ellipsize(name, 13), cType, y + 10.5f, cellPaint)
                canvas.drawText(sizeStr, cSize, y + 10.5f, cellPaint)
                canvas.drawText(offsetStr, cOffset, y + 10.5f, cellPaint)
                canvas.drawText(sillStr, cSill, y + 10.5f, cellPaint)
                y += rowH
                canvas.drawLine(left, y, right, y, gridPaint)
            }
            val hiddenElements = sortedElements.size - visibleElements
            if (hiddenElements > 0 && elementCapacity > 0) {
                canvas.drawText(labels.moreElements(hiddenElements), cWall, y + 10.5f, cellPaint)
                y += rowH
                canvas.drawLine(left, y, right, y, gridPaint)
            }
        }

        // Interior pillars section if any
        if (room.interiorElements.isNotEmpty() && y + 40f < bottom) {
            y += 14f
            canvas.drawText(labels.pillarsTitle, left, y, titlePaint)
            y += 6f

            canvas.drawRect(left, y, right, y + rowH, headerBg)
            canvas.drawText(labels.columnName, cWall, y + 10.5f, headerPaint)
            canvas.drawText(labels.columnShape, left + width * 0.35f, y + 10.5f, headerPaint)
            canvas.drawText(labels.columnDimensions, left + width * 0.65f, y + 10.5f, headerPaint)
            y += rowH
            canvas.drawLine(left, y, right, y, gridPaint)

            val pillarCapacity = max(0, ((bottom - y) / rowH).toInt())
            val visiblePillars = PdfLayoutMath.visibleRowCount(room.interiorElements.size, pillarCapacity)
            val hiddenPillars = room.interiorElements.size - visiblePillars
            for (pillar in room.interiorElements.take(visiblePillars)) {
                val dimStr = when (pillar.shape) {
                    PillarShape.CIRCULAR -> "Ø ${formatLength(pillar.widthMm.toDouble(), displayUnit)}"
                    PillarShape.RECTANGULAR -> "${formatLengthCompact(pillar.widthMm.toDouble(), displayUnit)}×${formatLength(pillar.depthMm.toDouble(), displayUnit)}"
                }
                canvas.drawText(ellipsize(pillar.label, 14), cWall, y + 10.5f, cellPaint)
                canvas.drawText(labels.pillarShapeName(pillar.shape), left + width * 0.35f, y + 10.5f, cellPaint)
                canvas.drawText(dimStr, left + width * 0.65f, y + 10.5f, cellPaint)
                y += rowH
                canvas.drawLine(left, y, right, y, gridPaint)
            }
            if (hiddenPillars > 0 && pillarCapacity > 0) {
                canvas.drawText(labels.morePillars(hiddenPillars), cWall, y + 10.5f, cellPaint)
                y += rowH
            }
        }
        return y
    }

    // -------------------------------------------------------------------------
    // Local Pure Math & Formatting Helpers
    // -------------------------------------------------------------------------

    private data class Bounds(
        val minX: Double,
        val minY: Double,
        val maxX: Double,
        val maxY: Double
    ) {
        val width: Double get() = max(0.0, maxX - minX)
        val height: Double get() = max(0.0, maxY - minY)
    }

    private fun computeBounds(points: List<Point2D>): Bounds {
        if (points.isEmpty()) return Bounds(0.0, 0.0, 0.0, 0.0)
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (p in points) {
            if (p.xMm < minX) minX = p.xMm
            if (p.yMm < minY) minY = p.yMm
            if (p.xMm > maxX) maxX = p.xMm
            if (p.yMm > maxY) maxY = p.yMm
        }
        return Bounds(minX, minY, maxX, maxY)
    }

    private fun resolveScaleDenominator(
        boundsWidthMm: Double,
        boundsHeightMm: Double,
        availWidthPt: Float,
        availHeightPt: Float,
        option: PdfScaleOption
    ): Int = PdfLayoutMath.resolveScaleDenominator(
        boundsWidthMm = boundsWidthMm,
        boundsHeightMm = boundsHeightMm,
        availWidthPt = availWidthPt,
        availHeightPt = availHeightPt,
        fixedDenominator = option.denominator
    )

    private fun toWorld(local: Point2D, room: Room): Point2D {
        val rad = Math.toRadians(room.rotationDeg)
        val cos = cos(rad)
        val sin = sin(rad)
        return Point2D(
            xMm = local.xMm * cos - local.yMm * sin + room.offsetXMm,
            yMm = local.xMm * sin + local.yMm * cos + room.offsetYMm
        )
    }

    private fun polygonSignedArea2(verts: List<Point2D>): Double {
        if (verts.size < 3) return 0.0
        var sum = 0.0
        val n = verts.size
        for (i in 0 until n) {
            val a = verts[i]
            val b = verts[(i + 1) % n]
            sum += a.xMm * b.yMm - b.xMm * a.yMm
        }
        return sum
    }

    private fun roomPerimeterMm(verts: List<Point2D>): Double {
        if (verts.size < 2) return 0.0
        var sum = 0.0
        val n = verts.size
        for (i in 0 until n) {
            val a = verts[i]
            val b = verts[(i + 1) % n]
            sum += hypot(b.xMm - a.xMm, b.yMm - a.yMm)
        }
        return sum
    }

    /** Angle of a text along the direction ([dx], [dy]) that is never upside down. */
    private fun readableAngleDeg(dx: Double, dy: Double): Float {
        val angle = (atan2(dy, dx) * 180.0 / PI).toFloat()
        return when {
            angle > 90f -> angle - 180f
            angle < -90f -> angle + 180f
            else -> angle
        }
    }

    private fun screenAngleDeg(dx: Double, dy: Double): Double =
        normalizeDeg(atan2(dy, dx) * 180.0 / PI)

    private fun normalizeDeg(deg: Double): Double {
        val mod = deg % 360.0
        return if (mod < 0.0) mod + 360.0 else mod
    }

    private fun formatCzech(value: Double, decimals: Int): String =
        String.format(Locale.US, "%.${decimals}f", value).replace('.', ',')

    private fun formatLength(mm: Double, unit: DisplayUnit): String = when (unit) {
        DisplayUnit.METERS -> "${formatCzech(mm / 1000.0, 2)} m"
        DisplayUnit.CENTIMETERS -> "${formatCzech(mm / 10.0, 1)} cm"
        DisplayUnit.MILLIMETERS -> "${Math.round(mm)} mm"
    }

    private fun formatLengthCompact(mm: Double, unit: DisplayUnit): String = when (unit) {
        DisplayUnit.METERS -> formatCzech(mm / 1000.0, 2)
        DisplayUnit.CENTIMETERS -> formatCzech(mm / 10.0, 0)
        DisplayUnit.MILLIMETERS -> "${Math.round(mm)}"
    }

    /** Length without the unit for a row of dimensions, where every millimetre must add up: 120, 87,5. */
    private fun formatChainLength(mm: Double, unit: DisplayUnit): String = when (unit) {
        DisplayUnit.METERS -> formatCzech(mm / 1000.0, 2)
        DisplayUnit.CENTIMETERS -> formatCzech(mm / 10.0, 1).removeSuffix(",0")
        DisplayUnit.MILLIMETERS -> "${Math.round(mm)}"
    }

    /** Shortens [text] with an ellipsis until it fits [maxWidth] when drawn with [paint]. */
    private fun fitText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + paint.measureText("…") > maxWidth) {
            end--
        }
        return text.take(end).trimEnd() + "…"
    }

    private fun ellipsize(text: String, maxChars: Int): String =
        if (text.length <= maxChars) text else text.take(maxChars - 1) + "…"
}
