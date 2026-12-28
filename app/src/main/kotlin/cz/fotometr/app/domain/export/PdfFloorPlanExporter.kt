package cz.fotometr.app.domain.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import cz.fotometr.app.domain.geometry.ApartmentEditing
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.WallLayout
import cz.fotometr.app.domain.geometry.WallSpan
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class PdfPaperSize(
    val labelCs: String,
    val widthPt: Int,
    val heightPt: Int
) {
    A4_LANDSCAPE("A4 na šířku", 842, 595),
    A4_PORTRAIT("A4 na výšku", 595, 842),
    A3_LANDSCAPE("A3 na šířku", 1191, 842)
}

enum class PdfScaleOption(
    val labelCs: String,
    val denominator: Int?
) {
    AUTO("Automaticky", null),
    SCALE_1_50("1 : 50", 50),
    SCALE_1_100("1 : 100", 100)
}

/**
 * Multi-page architectural PDF exporter using native Android [PdfDocument].
 * - Page 1: Apartment overview (scaled plan, room summary table, symbol legend, exterior dimensions).
 * - Pages 2..N: Dedicated per-room detail pages with wall dimensions and element tables.
 */
object PdfFloorPlanExporter {

    private const val PT_PER_MM = 72.0 / 25.4
    private const val PAGE_MARGIN_PT = 28f
    private const val HEADER_HEIGHT_PT = 46f
    private const val OVERVIEW_PADDING_PT = 36f
    private const val DETAIL_PADDING_PT = 58f
    private const val MIN_ROW_PT = 10.5f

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

    /** Scale denominator used for the overview page. A requested scale that does not fit is replaced. */
    fun overviewScale(apartment: Apartment, paperSize: PdfPaperSize, scaleOption: PdfScaleOption): Int {
        val drawRect = overviewLayout(paperSize).first
        val bounds = computeBounds(apartment.rooms.flatMap { RoomGeometry.roomWorldVertices(it) })
        return PlanScale.denominator(
            widthMm = bounds.width,
            heightMm = bounds.height,
            availableWidthPt = drawRect.width() - OVERVIEW_PADDING_PT * 2f,
            availableHeightPt = drawRect.height() - OVERVIEW_PADDING_PT * 2f,
            requested = scaleOption.denominator
        )
    }

    /** Places of the drawing and of the panel with the table on the overview page. */
    private fun overviewLayout(paperSize: PdfPaperSize): Pair<RectF, RectF> {
        val left = PAGE_MARGIN_PT
        val top = PAGE_MARGIN_PT + HEADER_HEIGHT_PT + 10f
        val right = paperSize.widthPt - PAGE_MARGIN_PT
        val bottom = paperSize.heightPt - PAGE_MARGIN_PT
        return if (paperSize.widthPt >= paperSize.heightPt) {
            val panelWidth = min(255f, (right - left) * 0.32f)
            RectF(left, top, right - panelWidth - 14f, bottom) to RectF(right - panelWidth, top, right, bottom)
        } else {
            val panelHeight = min(240f, (bottom - top) * 0.35f)
            RectF(left, top, right, bottom - panelHeight - 14f) to RectF(left, bottom - panelHeight, right, bottom)
        }
    }

    fun export(
        apartment: Apartment,
        outputFile: File,
        paperSize: PdfPaperSize = PdfPaperSize.A4_LANDSCAPE,
        scaleOption: PdfScaleOption = PdfScaleOption.AUTO,
        displayUnit: DisplayUnit = DisplayUnit.METERS
    ): File {
        return write(ApartmentEditing.repairDoorLinks(apartment), outputFile, paperSize, scaleOption, displayUnit)
    }

    private fun write(
        apartment: Apartment,
        outputFile: File,
        paperSize: PdfPaperSize,
        scaleOption: PdfScaleOption,
        displayUnit: DisplayUnit
    ): File {
        val document = PdfDocument()
        val dateStr = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date())

        try {
            // Page 1: Apartment overview
            val overviewInfo = PdfDocument.PageInfo.Builder(
                paperSize.widthPt,
                paperSize.heightPt,
                1
            ).create()
            val overviewPage = document.startPage(overviewInfo)
            drawOverviewPage(
                canvas = overviewPage.canvas,
                apartment = apartment,
                paperSize = paperSize,
                scaleOption = scaleOption,
                displayUnit = displayUnit,
                dateStr = dateStr
            )
            document.finishPage(overviewPage)

            // Pages 2..N: Per-room detailed sheets
            apartment.rooms.forEachIndexed { index, room ->
                val pageInfo = PdfDocument.PageInfo.Builder(
                    paperSize.widthPt,
                    paperSize.heightPt,
                    index + 2
                ).create()
                val page = document.startPage(pageInfo)
                drawRoomDetailPage(
                    canvas = page.canvas,
                    apartment = apartment,
                    room = room,
                    roomIndex = index,
                    totalRooms = apartment.rooms.size,
                    paperSize = paperSize,
                    displayUnit = displayUnit,
                    dateStr = dateStr
                )
                document.finishPage(page)
            }

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos ->
                document.writeTo(fos)
            }
            return outputFile
        } finally {
            document.close()
        }
    }

    // -------------------------------------------------------------------------
    // Page 1: Apartment Overview
    // -------------------------------------------------------------------------

    private fun drawOverviewPage(
        canvas: Canvas,
        apartment: Apartment,
        paperSize: PdfPaperSize,
        scaleOption: PdfScaleOption,
        displayUnit: DisplayUnit,
        dateStr: String
    ) {
        val w = paperSize.widthPt.toFloat()
        val h = paperSize.heightPt.toFloat()
        val isLandscape = w >= h

        canvas.drawColor(Color.WHITE)

        val contentLeft = PAGE_MARGIN_PT
        val contentRight = w - PAGE_MARGIN_PT
        val (drawRect, panelRect) = overviewLayout(paperSize)

        // Compute world bounding box across all rooms
        val allRoomWorldVerts = apartment.rooms.map { room ->
            room to RoomGeometry.roomWorldVertices(room)
        }
        val bounds = computeBounds(allRoomWorldVerts.flatMap { it.second })

        val scaleDenom = overviewScale(apartment, paperSize, scaleOption)
        val ptPerMm = (PT_PER_MM / scaleDenom).toFloat()

        // Total floor area
        val totalAreaM2 = apartment.rooms.sumOf { RoomGeometry.netFloorAreaSqM(it) }

        // Header
        drawTitleBlock(
            canvas = canvas,
            left = contentLeft,
            top = PAGE_MARGIN_PT,
            right = contentRight,
            title = apartment.name.ifBlank { "Půdorys bytu" },
            subtitle = "Přehled půdorysu bytu",
            rightLines = listOf(
                "Datum: $dateStr   |   Měřítko 1 : $scaleDenom",
                "Celková plocha: ${formatCzech(totalAreaM2, 2)} m²   |   Místností: ${apartment.rooms.size}"
            )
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
            val planW = (bounds.width * ptPerMm).toFloat()
            val planH = (bounds.height * ptPerMm).toFloat()
            val originX = drawRect.left + (drawRect.width() - planW) / 2f - (bounds.minX * ptPerMm).toFloat()
            val originY = drawRect.top + (drawRect.height() - planH) / 2f - (bounds.minY * ptPerMm).toFloat()

            canvas.save()
            canvas.clipRect(drawRect)

            // 1. Room fills
            for ((_, verts) in allRoomWorldVerts) {
                if (verts.size < 3) continue
                drawPolygonFill(canvas, verts, originX, originY, ptPerMm)
            }

            // 2. Walls & elements, walls of all rooms first so that they do not cover shared doors
            val drawable = allRoomWorldVerts.filter { it.second.size >= 3 }
            for ((room, verts) in drawable) drawRoomWalls(canvas, room, verts, originX, originY, ptPerMm)
            for ((room, verts) in drawable) drawOpeningGaps(canvas, room, verts, originX, originY, ptPerMm)
            for ((room, verts) in drawable) {
                drawRoomElements(
                    canvas = canvas,
                    room = room,
                    verts = verts,
                    originX = originX,
                    originY = originY,
                    ptPerMm = ptPerMm,
                    isOverview = true,
                    displayUnit = displayUnit
                )
            }

            // 3. Room labels
            for ((room, verts) in allRoomWorldVerts) {
                if (verts.size < 3) continue
                drawRoomCenterLabel(canvas, room, verts, originX, originY, ptPerMm, compact = true)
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
                "Žádné změřené místnosti",
                drawRect.centerX(),
                drawRect.centerY(),
                emptyPaint
            )
        }

        // Right/Bottom panel: Room summary table + Legend
        if (isLandscape) {
            val tableBottom = drawRoomSummaryTable(
                canvas = canvas,
                rooms = apartment.rooms,
                left = panelRect.left,
                top = panelRect.top,
                right = panelRect.right,
                maxBottom = panelRect.bottom - 115f
            )
            drawSymbolLegend(
                canvas = canvas,
                left = panelRect.left,
                top = max(tableBottom + 12f, panelRect.bottom - 108f),
                right = panelRect.right
            )
        } else {
            val splitX = panelRect.left + panelRect.width() * 0.66f
            drawRoomSummaryTable(
                canvas = canvas,
                rooms = apartment.rooms,
                left = panelRect.left,
                top = panelRect.top,
                right = splitX - 10f,
                maxBottom = panelRect.bottom
            )
            drawSymbolLegend(
                canvas = canvas,
                left = splitX + 4f,
                top = panelRect.top,
                right = panelRect.right
            )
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
        dateStr: String
    ) {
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
        val areaM2 = RoomGeometry.netFloorAreaSqM(room)
        val perimeterMm = RoomGeometry.perimeterMm(room)
        val bounds = computeBounds(localVerts)

        // Large padding so wall dimension lines and labels never clip or overlap
        val scaleDenom = PlanScale.denominator(
            widthMm = bounds.width,
            heightMm = bounds.height,
            availableWidthPt = drawRect.width() - DETAIL_PADDING_PT * 2f,
            availableHeightPt = drawRect.height() - DETAIL_PADDING_PT * 2f
        )
        val ptPerMm = (PT_PER_MM / scaleDenom).toFloat()

        // Title block
        drawTitleBlock(
            canvas = canvas,
            left = contentLeft,
            top = PAGE_MARGIN_PT,
            right = contentRight,
            title = room.name.ifBlank { "Místnost ${roomIndex + 1}" },
            subtitle = "Detail místnosti (${roomIndex + 1}/$totalRooms) — ${apartment.name.ifBlank { "Byt" }}",
            rightLines = listOf(
                "Datum: $dateStr   |   Měřítko 1 : $scaleDenom",
                "Plocha: ${formatCzech(areaM2, 2)} m²   |   Výška stropu: ${formatCzech(room.ceilingHeightMm / 1000.0, 2)} m   |   Obvod: ${formatCzech(perimeterMm / 1000.0, 2)} m"
            )
        )

        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_BORDER
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        canvas.drawRect(drawRect, framePaint)

        if (localVerts.size >= 3) {
            val planW = (bounds.width * ptPerMm).toFloat()
            val planH = (bounds.height * ptPerMm).toFloat()
            val originX = drawRect.left + (drawRect.width() - planW) / 2f - (bounds.minX * ptPerMm).toFloat()
            val originY = drawRect.top + (drawRect.height() - planH) / 2f - (bounds.minY * ptPerMm).toFloat()

            canvas.save()
            canvas.clipRect(drawRect)

            drawPolygonFill(canvas, localVerts, originX, originY, ptPerMm)
            drawRoomWalls(canvas, room, localVerts, originX, originY, ptPerMm)
            drawRoomElements(
                canvas = canvas,
                room = room,
                verts = localVerts,
                originX = originX,
                originY = originY,
                ptPerMm = ptPerMm,
                isOverview = false,
                displayUnit = displayUnit
            )
            drawWallDimensionsForDetail(
                canvas = canvas,
                room = room,
                originX = originX,
                originY = originY,
                ptPerMm = ptPerMm,
                displayUnit = displayUnit
            )
            drawRoomCenterLabel(canvas, room, localVerts, originX, originY, ptPerMm, compact = false)

            canvas.restore()
        }

        // Right/bottom panel: Detailed element table
        drawRoomElementsTable(
            canvas = canvas,
            room = room,
            left = tableRect.left,
            top = tableRect.top,
            right = tableRect.right,
            bottom = tableRect.bottom,
            displayUnit = displayUnit
        )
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
        rightLines: List<String>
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

        canvas.drawText(title, left, top + 16f, titlePaint)
        canvas.drawText(subtitle, left, top + 31f, subtitlePaint)

        var ry = top + 15f
        for (line in rightLines) {
            canvas.drawText(line, right, ry, rightPaint)
            ry += 14f
        }

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            strokeWidth = 1.2f
        }
        canvas.drawLine(left, top + HEADER_HEIGHT_PT, right, top + HEADER_HEIGHT_PT, linePaint)
    }

    private fun drawPolygonFill(
        canvas: Canvas,
        verts: List<Point2D>,
        originX: Float,
        originY: Float,
        ptPerMm: Float
    ) {
        val path = Path()
        verts.forEachIndexed { idx, p ->
            val sx = originX + (p.xMm * ptPerMm).toFloat()
            val sy = originY + (p.yMm * ptPerMm).toFloat()
            if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
        }
        path.close()
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_ROOM_FILL
            style = Paint.Style.FILL
        }
        canvas.drawPath(path, fillPaint)
    }

    private fun wallThicknessPt(room: Room, wallIndex: Int, ptPerMm: Float): Float =
        (room.thicknessForWall(wallIndex) * ptPerMm).coerceIn(2.2f, 8.5f)

    private fun gapPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }

    private fun drawRoomWalls(
        canvas: Canvas,
        room: Room,
        verts: List<Point2D>,
        originX: Float,
        originY: Float,
        ptPerMm: Float
    ) {
        val n = verts.size
        val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.SQUARE
        }
        for (i in 0 until n) {
            val a = verts[i]
            val b = verts[(i + 1) % n]
            wallPaint.strokeWidth = wallThicknessPt(room, i, ptPerMm)
            canvas.drawLine(
                originX + (a.xMm * ptPerMm).toFloat(),
                originY + (a.yMm * ptPerMm).toFloat(),
                originX + (b.xMm * ptPerMm).toFloat(),
                originY + (b.yMm * ptPerMm).toFloat(),
                wallPaint
            )
        }

    }

    /** Openings of doors and windows, needed also where the shared door itself belongs to the other room. */
    private fun drawOpeningGaps(
        canvas: Canvas,
        room: Room,
        verts: List<Point2D>,
        originX: Float,
        originY: Float,
        ptPerMm: Float
    ) {
        val paint = gapPaint()
        for (i in verts.indices) {
            val a = verts[i]
            val b = verts[(i + 1) % verts.size]
            val len = RoomGeometry.distanceMm(a, b)
            paint.strokeWidth = wallThicknessPt(room, i, ptPerMm) + 1.4f
            for (span in WallLayout.openings(room, i)) {
                fun x(mm: Double) = originX + ((a.xMm + (b.xMm - a.xMm) * mm / len) * ptPerMm).toFloat()
                fun y(mm: Double) = originY + ((a.yMm + (b.yMm - a.yMm) * mm / len) * ptPerMm).toFloat()
                canvas.drawLine(x(span.startMm), y(span.startMm), x(span.endMm), y(span.endMm), paint)
            }
        }
    }

    private fun drawRoomElements(
        canvas: Canvas,
        room: Room,
        verts: List<Point2D>,
        originX: Float,
        originY: Float,
        ptPerMm: Float,
        isOverview: Boolean,
        displayUnit: DisplayUnit
    ) {
        val n = verts.size
        val gapPaint = gapPaint()
        for (i in 0 until n) {
            val a = verts[i]
            val b = verts[(i + 1) % n]
            val dx = b.xMm - a.xMm
            val dy = b.yMm - a.yMm
            val len = hypot(dx, dy)
            if (len < 1.0) continue

            val tx = dx / len
            val ty = dy / len
            val outward = RoomGeometry.outwardNormal(verts, i)
            val outX = outward.xMm
            val outY = outward.yMm
            val inX = -outX
            val inY = -outY
            val thicknessPt = wallThicknessPt(room, i, ptPerMm)

            val elements = room.wallElements.filter { it.wallIndex == i }
            for (elem in elements) {
                // A shared door is drawn once in the overview
                if (elem.type == WallElementType.DOOR && isOverview) {
                    val linkedId = elem.linkedElementId
                    if (linkedId != null && elem.id >= linkedId) continue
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
                    // Doors and windows have their own dimension chain
                    drawWidthLabel = !isOverview && elem.type != WallElementType.DOOR && elem.type != WallElementType.WINDOW,
                    displayUnit = displayUnit
                )
            }
        }

        // Draw interior pillars
        for (pillar in room.interiorElements) {
            drawInteriorPillar(canvas, room, pillar, isOverview, originX, originY, ptPerMm)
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
        displayUnit: DisplayUnit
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

        when (elem.type) {
            WallElementType.DOOR -> {
                gapPaint.strokeWidth = thicknessPt + 1.4f
                canvas.drawLine(sx, sy, ex, ey, gapPaint)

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
                    val off = thicknessPt * 0.25f
                    canvas.drawLine(
                        sx + (outX * off).toFloat(), sy + (outY * off).toFloat(),
                        ex + (outX * off).toFloat(), ey + (outY * off).toFloat(),
                        doorPaint
                    )
                    canvas.drawLine(
                        sx - (outX * off).toFloat(), sy - (outY * off).toFloat(),
                        ex - (outX * off).toFloat(), ey - (outY * off).toFloat(),
                        doorPaint
                    )
                } else {
                    val isInward = elem.doorSwing == DoorSwing.INWARD_LEFT ||
                        elem.doorSwing == DoorSwing.INWARD_RIGHT
                    val isLeftHinge = elem.doorSwing == DoorSwing.INWARD_LEFT ||
                        elem.doorSwing == DoorSwing.OUTWARD_LEFT
                    val swingX = if (isInward) inX else outX
                    val swingY = if (isInward) inY else outY

                    val hx = if (isLeftHinge) sx else ex
                    val hy = if (isLeftHinge) sy else ey
                    val lx = if (isLeftHinge) ex else sx
                    val ly = if (isLeftHinge) ey else sy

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
                canvas.drawLine(sx, sy, ex, ey, gapPaint)

                val winPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_WINDOW
                    style = Paint.Style.STROKE
                    strokeWidth = 1.2f
                }
                val off = thicknessPt * 0.28f
                canvas.drawLine(
                    sx + (outX * off).toFloat(), sy + (outY * off).toFloat(),
                    ex + (outX * off).toFloat(), ey + (outY * off).toFloat(),
                    winPaint
                )
                canvas.drawLine(
                    sx - (outX * off).toFloat(), sy - (outY * off).toFloat(),
                    ex - (outX * off).toFloat(), ey - (outY * off).toFloat(),
                    winPaint
                )
                // Jamb ticks
                val jamb = thicknessPt * 0.5f
                canvas.drawLine(
                    sx - (outX * jamb).toFloat(), sy - (outY * jamb).toFloat(),
                    sx + (outX * jamb).toFloat(), sy + (outY * jamb).toFloat(),
                    winPaint
                )
                canvas.drawLine(
                    ex - (outX * jamb).toFloat(), ey - (outY * jamb).toFloat(),
                    ex + (outX * jamb).toFloat(), ey + (outY * jamb).toFloat(),
                    winPaint
                )
            }

            WallElementType.RADIATOR -> {
                val depthPt = max(4f, ((if (elem.depthMm > 0) elem.depthMm else 120) * ptPerMm).toFloat())
                drawWallBox(canvas, sx, sy, ex, ey, inX, inY, depthPt, COLOR_RADIATOR, fillAlpha = 45)
            }

            WallElementType.NICHE -> {
                val depthPt = max(4f, ((if (elem.depthMm > 0) elem.depthMm else 150) * ptPerMm).toFloat())
                drawWallBox(canvas, sx, sy, ex, ey, outX, outY, depthPt, COLOR_NICHE, fillAlpha = 35)
            }

            WallElementType.CUSTOM -> {
                val depthPt = max(4f, ((if (elem.depthMm > 0) elem.depthMm else 100) * ptPerMm).toFloat())
                drawWallBox(canvas, sx, sy, ex, ey, inX, inY, depthPt, COLOR_CUSTOM, fillAlpha = 35)
            }
        }

        // Optional width label on detail pages (placed slightly inside the wall)
        if (drawWidthLabel && widthPt >= 16f) {
            val midX = (sx + ex) / 2f + (inX * 11f).toFloat()
            val midY = (sy + ey) / 2f + (inY * 11f).toFloat()
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = when (elem.type) {
                    WallElementType.DOOR -> COLOR_DOOR
                    WallElementType.WINDOW -> COLOR_WINDOW
                    WallElementType.RADIATOR -> COLOR_RADIATOR
                    WallElementType.NICHE -> COLOR_NICHE
                    WallElementType.CUSTOM -> COLOR_CUSTOM
                }
                textSize = 7.5f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText(formatLength(widthMm, displayUnit), midX, midY + 2.5f, labelPaint)
        }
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
        val center = if (useWorld) RoomGeometry.roomLocalToWorld(pillar.center, room) else pillar.center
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
        compact: Boolean
    ) {
        val areaM2 = RoomGeometry.netFloorAreaSqM(room)
        val centroid = WallLayout.labelPoint(verts)
        val cx = originX + (centroid.xMm * ptPerMm).toFloat()
        val cy = originY + (centroid.yMm * ptPerMm).toFloat()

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
        val height = "v = ${formatCzech(room.ceilingHeightMm / 1000.0, 2)} m"
        val roomWidth = (computeBounds(verts).width * ptPerMm).toFloat()
        // Every room is also in the table, a tiny one has no place for the third line
        if (infoPaint.measureText(height) <= roomWidth * 0.8f) canvas.drawText(height, cx, cy + lineH * 1.45f, infoPaint)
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

        drawDimensions(
            canvas,
            listOf(
                Dimension(
                    x1 = leftX,
                    y1 = bottomY,
                    x2 = rightX,
                    y2 = bottomY,
                    outX = 0.0,
                    outY = 1.0,
                    offsetPt = 18f,
                    label = formatLength(bounds.width, displayUnit),
                    textSizePt = 8.5f
                ),
                Dimension(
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
            )
        )
    }

    /** Doors and windows are dimensioned closer to the wall, the whole wall further out. */
    private fun drawWallDimensionsForDetail(
        canvas: Canvas,
        room: Room,
        originX: Float,
        originY: Float,
        ptPerMm: Float,
        displayUnit: DisplayUnit
    ) {
        val verts = room.vertices
        val dimensions = mutableListOf<Dimension>()
        for (i in verts.indices) {
            val a = verts[i]
            val b = verts[(i + 1) % verts.size]
            val len = RoomGeometry.distanceMm(a, b)
            if (len < 1.0) continue
            val outward = RoomGeometry.outwardNormal(verts, i)

            fun dimension(span: WallSpan, offsetPt: Float, label: String, textSizePt: Float) {
                fun x(mm: Double) = originX + ((a.xMm + (b.xMm - a.xMm) * mm / len) * ptPerMm).toFloat()
                fun y(mm: Double) = originY + ((a.yMm + (b.yMm - a.yMm) * mm / len) * ptPerMm).toFloat()
                dimensions += Dimension(
                    x1 = x(span.startMm),
                    y1 = y(span.startMm),
                    x2 = x(span.endMm),
                    y2 = y(span.endMm),
                    outX = outward.xMm,
                    outY = outward.yMm,
                    offsetPt = offsetPt,
                    label = label,
                    textSizePt = textSizePt
                )
            }

            val openings = WallLayout.openingDimensions(room, i)
            openings.forEach { dimension(it, 21f, formatLengthCompact(it.lengthMm, displayUnit), 7f) }
            dimension(
                span = WallSpan(0.0, len),
                offsetPt = if (openings.isEmpty()) 22f else 40f,
                label = "S${i + 1}: ${formatLength(len, displayUnit)}",
                textSizePt = 8.5f
            )
        }
        drawDimensions(canvas, dimensions)
    }

    /** Dimension of the segment 1-2, drawn [offsetPt] away from it in the outward direction. */
    private class Dimension(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val outX: Double,
        val outY: Double,
        val offsetPt: Float,
        val label: String,
        val textSizePt: Float
    ) {
        val lineX1 = x1 + (outX * offsetPt).toFloat()
        val lineY1 = y1 + (outY * offsetPt).toFloat()
        val lineX2 = x2 + (outX * offsetPt).toFloat()
        val lineY2 = y2 + (outY * offsetPt).toFloat()
        val length = hypot(x2 - x1, y2 - y1)

        val lineBox = RectF(min(lineX1, lineX2), min(lineY1, lineY2), max(lineX1, lineX2), max(lineY1, lineY2))
            .apply { inset(-0.5f, -0.5f) }
    }

    /** Lines first, then labels moved along their lines so that they do not cover each other at inner corners. */
    private fun drawDimensions(canvas: Canvas, dimensions: List<Dimension>) {
        dimensions.forEach { drawDimensionLines(canvas, it) }
        val labels = mutableListOf<RectF>()
        dimensions.forEach { dimension ->
            val otherLines = dimensions.filter { it !== dimension }.map { it.lineBox }
            labels += drawDimensionLabel(canvas, dimension, otherLines + labels)
        }
    }

    private fun drawDimensionLines(canvas: Canvas, dimension: Dimension) = with(dimension) {
        val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DIM
            strokeWidth = 0.75f
            style = Paint.Style.STROKE
        }
        val extGap = 4f
        val extOver = 5f
        canvas.drawLine(
            x1 + (outX * extGap).toFloat(), y1 + (outY * extGap).toFloat(),
            lineX1 + (outX * extOver).toFloat(), lineY1 + (outY * extOver).toFloat(),
            dimPaint
        )
        canvas.drawLine(
            x2 + (outX * extGap).toFloat(), y2 + (outY * extGap).toFloat(),
            lineX2 + (outX * extOver).toFloat(), lineY2 + (outY * extOver).toFloat(),
            dimPaint
        )

        // Main dimension line
        canvas.drawLine(lineX1, lineY1, lineX2, lineY2, dimPaint)

        // 45-degree ticks
        if (length > 1f) {
            val tx = (x2 - x1) / length
            val ty = (y2 - y1) / length
            val tick = 3.5
            val vx = ((tx + outX) * 0.70710678 * tick).toFloat()
            val vy = ((ty + outY) * 0.70710678 * tick).toFloat()
            canvas.drawLine(lineX1 - vx, lineY1 - vy, lineX1 + vx, lineY1 + vy, dimPaint)
            canvas.drawLine(lineX2 - vx, lineY2 - vy, lineX2 + vx, lineY2 + vy, dimPaint)
        }
    }

    /** Returns the place taken by the label. */
    private fun drawDimensionLabel(canvas: Canvas, dimension: Dimension, occupied: List<RectF>): RectF = with(dimension) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DIM
            textSize = textSizePt
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val textWidth = textPaint.measureText(label)

        // Outside the dimension line, or inside when it is wider than its dimension
        val shift = textSizePt * if (textWidth <= length || length > 60f) 0.94f else -0.94f
        val angleRad = atan2((lineY2 - lineY1).toDouble(), (lineX2 - lineX1).toDouble())
        val halfWidth = ((abs(cos(angleRad)) * textWidth + abs(sin(angleRad)) * textSizePt) / 2.0).toFloat()
        val halfHeight = ((abs(sin(angleRad)) * textWidth + abs(cos(angleRad)) * textSizePt) / 2.0).toFloat()
        fun boxAt(t: Float): RectF {
            val x = lineX1 + (lineX2 - lineX1) * t + (outX * shift).toFloat()
            val y = lineY1 + (lineY2 - lineY1) * t + (outY * shift).toFloat()
            return RectF(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
        }

        val margin = if (length > 0f) min(0.5f, (textWidth / 2f + 2f) / length) else 0.5f
        val box = listOf(0.5f, 0.35f, 0.65f, margin, 1f - margin)
            .filter { it in margin..(1f - margin) }
            .map(::boxAt)
            .minBy { box ->
                val withGap = RectF(box).apply { inset(-2f, -2f) }
                occupied.count { RectF.intersects(it, withGap) }
            }

        // Readable from the bottom or from the right
        var angle = Math.toDegrees(angleRad).toFloat()
        if (angle > 90f) angle -= 180f
        if (angle < -90f) angle += 180f

        canvas.save()
        canvas.translate(box.centerX(), box.centerY())
        canvas.rotate(angle)
        canvas.drawText(label, 0f, textSizePt * 0.35f, textPaint)
        canvas.restore()
        box
    }

    // -------------------------------------------------------------------------
    // Tables & Legend
    // -------------------------------------------------------------------------

    private fun drawRoomSummaryTable(
        canvas: Canvas,
        rooms: List<Room>,
        left: Float,
        top: Float,
        right: Float,
        maxBottom: Float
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
        canvas.drawText("Přehled místností", left, y, titlePaint)
        y += 6f

        val rowH = 16f
        val col1 = left + 4f
        val col2 = left + width * 0.44f
        val col3 = left + width * 0.65f
        val col4 = left + width * 0.84f

        // Header row
        canvas.drawRect(left, y, right, y + rowH, headerBgPaint)
        canvas.drawText("Místnost", col1, y + 11f, headerTextPaint)
        canvas.drawText("Plocha", col2, y + 11f, headerTextPaint)
        canvas.drawText("Výška", col3, y + 11f, headerTextPaint)
        canvas.drawText("Obvod", col4, y + 11f, headerTextPaint)
        y += rowH
        canvas.drawLine(left, y, right, y, gridPaint)

        val totalArea = rooms.sumOf { RoomGeometry.netFloorAreaSqM(it) }
        val totalPerimeter = rooms.sumOf { RoomGeometry.perimeterMm(it) } / 1000.0

        val fit = fitRows(rooms.size, maxBottom - rowH - y, rowH)
        cellPaint.textSize = min(8f, fit.rowPt * 0.72f)
        for (room in rooms.take(fit.shown)) {
            val baseline = y + fit.rowPt * 0.69f
            canvas.drawText(ellipsize(room.name, 16), col1, baseline, cellPaint)
            canvas.drawText("${formatCzech(RoomGeometry.netFloorAreaSqM(room), 2)} m²", col2, baseline, cellPaint)
            canvas.drawText("${formatCzech(room.ceilingHeightMm / 1000.0, 2)} m", col3, baseline, cellPaint)
            canvas.drawText("${formatCzech(RoomGeometry.perimeterMm(room) / 1000.0, 2)} m", col4, baseline, cellPaint)
            y += fit.rowPt
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        if (fit.shown < rooms.size) {
            canvas.drawText("+ ${rooms.size - fit.shown} dalších, viz další strany", col1, y + fit.rowPt * 0.69f, cellPaint)
            y += fit.rowPt
        }

        // Total row
        canvas.drawRect(left, y, right, y + rowH, headerBgPaint)
        canvas.drawText("Celkem", col1, y + 11f, boldCellPaint)
        canvas.drawText("${formatCzech(totalArea, 2)} m²", col2, y + 11f, boldCellPaint)
        canvas.drawText("—", col3, y + 11f, boldCellPaint)
        canvas.drawText("${formatCzech(totalPerimeter, 2)} m", col4, y + 11f, boldCellPaint)
        y += rowH

        return y
    }

    private fun drawSymbolLegend(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float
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
        canvas.drawText("Legenda prvků", left, top + 10f, titlePaint)
        canvas.drawRect(left, boxTop, right, boxBottom, borderPaint)

        val items = listOf(
            "Dveře" to COLOR_DOOR,
            "Okno" to COLOR_WINDOW,
            "Radiátor" to COLOR_RADIATOR,
            "Výklenek" to COLOR_NICHE,
            "Sloup" to COLOR_INK
        )

        var y = boxTop + 15f
        for ((name, color) in items) {
            val sx = left + 10f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
            }
            when (name) {
                "Dveře" -> {
                    canvas.drawLine(sx, y, sx, y - 9f, paint)
                    canvas.drawArc(RectF(sx - 9f, y - 9f, sx + 9f, y + 9f), -90f, 90f, false, paint)
                }

                "Okno" -> {
                    canvas.drawLine(sx, y - 5f, sx + 14f, y - 5f, paint)
                    canvas.drawLine(sx, y - 2f, sx + 14f, y - 2f, paint)
                }

                "Radiátor", "Výklenek" -> {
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
    }

    private fun drawRoomElementsTable(
        canvas: Canvas,
        room: Room,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        displayUnit: DisplayUnit
    ) {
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
        canvas.drawText("Prvky na stěnách", left, y, titlePaint)
        y += 6f

        val rowH = 15f
        val cWall = left + 3f
        val cType = left + width * 0.14f
        val cSize = left + width * 0.43f
        val cOffset = left + width * 0.68f
        val cSill = left + width * 0.85f

        canvas.drawRect(left, y, right, y + rowH, headerBg)
        canvas.drawText("Stěna", cWall, y + 10.5f, headerPaint)
        canvas.drawText("Prvek", cType, y + 10.5f, headerPaint)
        canvas.drawText("Š × V", cSize, y + 10.5f, headerPaint)
        canvas.drawText("Od rohu", cOffset, y + 10.5f, headerPaint)
        canvas.drawText("Parapet", cSill, y + 10.5f, headerPaint)
        y += rowH
        canvas.drawLine(left, y, right, y, gridPaint)

        val sortedElements = room.wallElements.sortedWith(
            compareBy<WallElement> { it.wallIndex }.thenBy { it.offsetFromStartMm }
        )

        if (sortedElements.isEmpty()) {
            canvas.drawText("Žádné prvky na stěnách", left + 4f, y + 13f, mutedPaint)
            y += 20f
        } else {
            val pillarRows = room.interiorElements.size
            val pillarsPt = if (pillarRows == 0) 0f else 20f + rowH + MIN_ROW_PT * min(pillarRows, 4)
            val fit = fitRows(sortedElements.size, bottom - pillarsPt - y, rowH)
            cellPaint.textSize = min(7.5f, fit.rowPt * 0.68f)
            for (elem in sortedElements.take(fit.shown)) {
                val baseline = y + fit.rowPt * 0.7f
                val name = elem.label.ifBlank { elem.type.labelCs }
                val sizeStr = "${formatLengthCompact(elem.widthMm.toDouble(), displayUnit)}×${formatLengthCompact(elem.heightMm.toDouble(), displayUnit)}"
                val offsetStr = formatLengthCompact(elem.offsetFromStartMm.toDouble(), displayUnit)
                val sillStr = if (elem.elevationMm > 0) {
                    formatLengthCompact(elem.elevationMm.toDouble(), displayUnit)
                } else {
                    "—"
                }

                canvas.drawText("S${elem.wallIndex + 1}", cWall, baseline, cellPaint)
                canvas.drawText(ellipsize(name, 13), cType, baseline, cellPaint)
                canvas.drawText(sizeStr, cSize, baseline, cellPaint)
                canvas.drawText(offsetStr, cOffset, baseline, cellPaint)
                canvas.drawText(sillStr, cSill, baseline, cellPaint)
                y += fit.rowPt
                canvas.drawLine(left, y, right, y, gridPaint)
            }
            if (fit.shown < sortedElements.size) {
                canvas.drawText("+ ${sortedElements.size - fit.shown} dalších prvků", cWall, y + fit.rowPt * 0.7f, cellPaint)
                y += fit.rowPt
            }
        }

        // Interior pillars section if any
        if (room.interiorElements.isNotEmpty()) {
            y += 14f
            canvas.drawText("Volně stojící prvky (sloupy)", left, y, titlePaint)
            y += 6f

            canvas.drawRect(left, y, right, y + rowH, headerBg)
            canvas.drawText("Název", cWall, y + 10.5f, headerPaint)
            canvas.drawText("Tvar", left + width * 0.35f, y + 10.5f, headerPaint)
            canvas.drawText("Rozměry", left + width * 0.65f, y + 10.5f, headerPaint)
            y += rowH
            canvas.drawLine(left, y, right, y, gridPaint)

            val fit = fitRows(room.interiorElements.size, bottom - y, rowH)
            cellPaint.textSize = min(7.5f, fit.rowPt * 0.68f)
            for (pillar in room.interiorElements.take(fit.shown)) {
                val baseline = y + fit.rowPt * 0.7f
                val dimStr = when (pillar.shape) {
                    PillarShape.CIRCULAR -> "Ø ${formatLength(pillar.widthMm.toDouble(), displayUnit)}"
                    PillarShape.RECTANGULAR -> "${formatLengthCompact(pillar.widthMm.toDouble(), displayUnit)}×${formatLength(pillar.depthMm.toDouble(), displayUnit)}"
                }
                canvas.drawText(ellipsize(pillar.label, 14), cWall, baseline, cellPaint)
                canvas.drawText(pillar.shape.labelCs, left + width * 0.35f, baseline, cellPaint)
                canvas.drawText(dimStr, left + width * 0.65f, baseline, cellPaint)
                y += fit.rowPt
                canvas.drawLine(left, y, right, y, gridPaint)
            }
            if (fit.shown < room.interiorElements.size) {
                canvas.drawText("+ ${room.interiorElements.size - fit.shown} dalších sloupů", cWall, y + fit.rowPt * 0.7f, cellPaint)
            }
        }
    }

    private class RowFit(val rowPt: Float, val shown: Int)

    /** Lowers the rows so that all of them fit. When even that is not enough, one row is left for a note. */
    private fun fitRows(count: Int, availablePt: Float, preferredPt: Float): RowFit {
        val rowPt = if (count == 0) preferredPt else (availablePt / count).coerceIn(MIN_ROW_PT, preferredPt)
        val capacity = (availablePt / rowPt + 0.01f).toInt()
        return RowFit(rowPt, if (count <= capacity) count else max(0, capacity - 1))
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
        DisplayUnit.CENTIMETERS -> formatCzech(mm / 10.0, 1).removeSuffix(",0")
        DisplayUnit.MILLIMETERS -> "${Math.round(mm)}"
    }

    private fun ellipsize(text: String, maxChars: Int): String =
        if (text.length <= maxChars) text else text.take(maxChars - 1) + "…"
}
