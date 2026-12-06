package cz.fotometr.app.domain.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import cz.fotometr.app.domain.geometry.RoomGeometry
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
import kotlin.math.ceil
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

    private const val PT_PER_MM = PdfLayoutMath.PT_PER_MM
    private const val PAGE_MARGIN_PT = 28f
    private const val HEADER_HEIGHT_PT = 46f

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

    fun export(
        apartment: Apartment,
        outputFile: File,
        paperSize: PdfPaperSize = PdfPaperSize.A4_LANDSCAPE,
        scaleOption: PdfScaleOption = PdfScaleOption.AUTO,
        displayUnit: DisplayUnit = DisplayUnit.METERS
    ): File {
        val document = PdfDocument()
        // PdfDocument.close() refuses to run while a page is still open, which would mask the
        // real drawing error and leak the native document.
        var openPage: PdfDocument.Page? = null
        val dateStr = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date())

        try {
            // Page 1: Apartment overview
            val overviewInfo = PdfDocument.PageInfo.Builder(
                paperSize.widthPt,
                paperSize.heightPt,
                1
            ).create()
            val overviewPage = document.startPage(overviewInfo)
            openPage = overviewPage
            drawOverviewPage(
                canvas = overviewPage.canvas,
                apartment = apartment,
                paperSize = paperSize,
                scaleOption = scaleOption,
                displayUnit = displayUnit,
                dateStr = dateStr
            )
            document.finishPage(overviewPage)
            openPage = null

            // Pages 2..N: Per-room detailed sheets
            apartment.rooms.forEachIndexed { index, room ->
                val pageInfo = PdfDocument.PageInfo.Builder(
                    paperSize.widthPt,
                    paperSize.heightPt,
                    index + 2
                ).create()
                val page = document.startPage(pageInfo)
                openPage = page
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

        // Compute world bounding box across all rooms
        val allRoomWorldVerts = apartment.rooms.map { room ->
            room to room.vertices.map { toWorld(it, room) }
        }
        val bounds = computeBounds(allRoomWorldVerts.flatMap { it.second })

        // Reserve inner padding for exterior bounding dimensions
        val innerPad = 36f
        val availW = max(40f, drawRect.width() - innerPad * 2f)
        val availH = max(40f, drawRect.height() - innerPad * 2f)

        val scaleDenom = resolveScaleDenominator(
            boundsWidthMm = bounds.width,
            boundsHeightMm = bounds.height,
            availWidthPt = availW,
            availHeightPt = availH,
            option = scaleOption
        )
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

            // 2. Walls & elements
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
        // Net floor area, identical to what the app shows (niches added, pillars subtracted)
        val areaM2 = RoomGeometry.netFloorAreaSqM(room)
        val perimeterMm = roomPerimeterMm(localVerts)
        val bounds = computeBounds(localVerts)

        // Large padding so wall dimension lines and labels never clip or overlap
        val innerPad = 56f
        val availW = max(40f, drawRect.width() - innerPad * 2f)
        val availH = max(40f, drawRect.height() - innerPad * 2f)

        val scaleDenom = resolveScaleDenominator(
            boundsWidthMm = bounds.width,
            boundsHeightMm = bounds.height,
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
            drawRoomWallsAndElements(
                canvas = canvas,
                room = room,
                verts = localVerts,
                originX = originX,
                originY = originY,
                ptPerMm = ptPerMm,
                deduplicateSharedDoors = false,
                drawElementWidthLabels = true,
                displayUnit = displayUnit
            )
            drawWallDimensionsForDetail(
                canvas = canvas,
                verts = localVerts,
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

    private fun drawRoomWallsAndElements(
        canvas: Canvas,
        room: Room,
        verts: List<Point2D>,
        originX: Float,
        originY: Float,
        ptPerMm: Float,
        deduplicateSharedDoors: Boolean,
        drawElementWidthLabels: Boolean,
        displayUnit: DisplayUnit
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

        // First draw all wall segments
        for (i in 0 until n) {
            val a = verts[i]
            val b = verts[(i + 1) % n]
            val thicknessPt = (room.thicknessForWall(i) * ptPerMm).coerceIn(2.2f, 8.5f)
            wallPaint.strokeWidth = thicknessPt
            canvas.drawLine(
                originX + (a.xMm * ptPerMm).toFloat(),
                originY + (a.yMm * ptPerMm).toFloat(),
                originX + (b.xMm * ptPerMm).toFloat(),
                originY + (b.yMm * ptPerMm).toFloat(),
                wallPaint
            )
        }

        // Then draw wall elements on top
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
            val thicknessPt = (room.thicknessForWall(i) * ptPerMm).coerceIn(2.2f, 8.5f)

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

        when (elem.type) {
            WallElementType.DOOR -> {
                gapPaint.strokeWidth = thicknessPt + 1.4f
                canvas.drawLine(sx, sy, ex, ey, gapPaint)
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
        compact: Boolean
    ) {
        val signedArea2 = polygonSignedArea2(verts)
        val areaM2 = RoomGeometry.netFloorAreaSqM(room)
        val centroid = polygonCentroid(verts, signedArea2)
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
        canvas.drawText("v = ${formatCzech(room.ceilingHeightMm / 1000.0, 2)} m", cx, cy + lineH * 1.45f, infoPaint)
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

    private fun drawWallDimensionsForDetail(
        canvas: Canvas,
        verts: List<Point2D>,
        originX: Float,
        originY: Float,
        ptPerMm: Float,
        displayUnit: DisplayUnit
    ) {
        val signedArea2 = polygonSignedArea2(verts)
        val cwSign = if (signedArea2 >= 0.0) 1.0 else -1.0
        val n = verts.size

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

            val label = "S${i + 1}: ${formatLength(len, displayUnit)}"
            drawDimensionSegment(
                canvas = canvas,
                x1 = x1,
                y1 = y1,
                x2 = x2,
                y2 = y2,
                outX = outX,
                outY = outY,
                offsetPt = 22f,
                label = label,
                textSizePt = 8.5f
            )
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
        textSizePt: Float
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

        val extGap = 4f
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
        if (segLen > 1.0) {
            val tx = (x2 - x1) / segLen
            val ty = (y2 - y1) / segLen
            val tick = 3.5
            val vx = ((tx + outX) * 0.70710678 * tick).toFloat()
            val vy = ((ty + outY) * 0.70710678 * tick).toFloat()
            canvas.drawLine(dx1 - vx, dy1 - vy, dx1 + vx, dy1 + vy, dimPaint)
            canvas.drawLine(dx2 - vx, dy2 - vy, dx2 + vx, dy2 + vy, dimPaint)
        }

        // Rotated readable label outside the dimension line
        val midX = (dx1 + dx2) / 2f + (outX * 8f).toFloat()
        val midY = (dy1 + dy2) / 2f + (outY * 8f).toFloat()
        var angle = (atan2((dy2 - dy1).toDouble(), (dx2 - dx1).toDouble()) * 180.0 / PI).toFloat()
        if (angle > 90f) angle -= 180f
        if (angle < -90f) angle += 180f

        canvas.save()
        canvas.translate(midX, midY)
        canvas.rotate(angle)
        canvas.drawText(label, 0f, textSizePt * 0.35f, textPaint)
        canvas.restore()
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

        var totalArea = 0.0
        var totalPerimeter = 0.0

        // Rows that fit above the "Celkem" row. If not all rooms fit, the last slot is used for
        // an explicit "+ N more" note instead of dropping rooms silently.
        val rowCapacity = max(0, ((maxBottom - y - rowH) / rowH).toInt())
        val visibleRooms = PdfLayoutMath.visibleRowCount(rooms.size, rowCapacity)

        rooms.forEachIndexed { index, room ->
            val area = RoomGeometry.netFloorAreaSqM(room)
            val perim = roomPerimeterMm(room.vertices) / 1000.0
            totalArea += area
            totalPerimeter += perim

            if (index >= visibleRooms) return@forEachIndexed

            canvas.drawText(ellipsize(room.name, 16), col1, y + 11f, cellPaint)
            canvas.drawText("${formatCzech(area, 2)} m²", col2, y + 11f, cellPaint)
            canvas.drawText("${formatCzech(room.ceilingHeightMm / 1000.0, 2)} m", col3, y + 11f, cellPaint)
            canvas.drawText("${formatCzech(perim, 2)} m", col4, y + 11f, cellPaint)
            y += rowH
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        val hiddenRooms = rooms.size - visibleRooms
        if (hiddenRooms > 0 && rowCapacity > 0) {
            canvas.drawText(
                "… a dalších $hiddenRooms (viz detailní stránky místností)",
                col1, y + 11f, cellPaint
            )
            y += rowH
            canvas.drawLine(left, y, right, y, gridPaint)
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
            // Keep room for the pillar section below, and never drop rows without saying so.
            val pillarReserve = if (room.interiorElements.isEmpty()) {
                0f
            } else {
                20f + rowH * (1 + min(room.interiorElements.size, 3))
            }
            val elementCapacity = max(0, ((bottom - 20f - pillarReserve - y) / rowH).toInt())
            val visibleElements = PdfLayoutMath.visibleRowCount(sortedElements.size, elementCapacity)
            for (elem in sortedElements.take(visibleElements)) {
                val name = elem.label.ifBlank { elem.type.labelCs }
                val sizeStr = "${formatLengthCompact(elem.widthMm.toDouble(), displayUnit)}×${formatLengthCompact(elem.heightMm.toDouble(), displayUnit)}"
                val offsetStr = formatLengthCompact(elem.offsetFromStartMm.toDouble(), displayUnit)
                val sillStr = if (elem.elevationMm > 0) {
                    formatLengthCompact(elem.elevationMm.toDouble(), displayUnit)
                } else {
                    "—"
                }

                canvas.drawText("S${elem.wallIndex + 1}", cWall, y + 10.5f, cellPaint)
                canvas.drawText(ellipsize(name, 13), cType, y + 10.5f, cellPaint)
                canvas.drawText(sizeStr, cSize, y + 10.5f, cellPaint)
                canvas.drawText(offsetStr, cOffset, y + 10.5f, cellPaint)
                canvas.drawText(sillStr, cSill, y + 10.5f, cellPaint)
                y += rowH
                canvas.drawLine(left, y, right, y, gridPaint)
            }
            val hiddenElements = sortedElements.size - visibleElements
            if (hiddenElements > 0 && elementCapacity > 0) {
                canvas.drawText("… a dalších $hiddenElements prvků (nevešly se na stránku)", cWall, y + 10.5f, cellPaint)
                y += rowH
                canvas.drawLine(left, y, right, y, gridPaint)
            }
        }

        // Interior pillars section if any
        if (room.interiorElements.isNotEmpty() && y + 40f < bottom) {
            y += 14f
            canvas.drawText("Volně stojící prvky (sloupy)", left, y, titlePaint)
            y += 6f

            canvas.drawRect(left, y, right, y + rowH, headerBg)
            canvas.drawText("Název", cWall, y + 10.5f, headerPaint)
            canvas.drawText("Tvar", left + width * 0.35f, y + 10.5f, headerPaint)
            canvas.drawText("Rozměry", left + width * 0.65f, y + 10.5f, headerPaint)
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
                canvas.drawText(pillar.shape.labelCs, left + width * 0.35f, y + 10.5f, cellPaint)
                canvas.drawText(dimStr, left + width * 0.65f, y + 10.5f, cellPaint)
                y += rowH
                canvas.drawLine(left, y, right, y, gridPaint)
            }
            if (hiddenPillars > 0 && pillarCapacity > 0) {
                canvas.drawText("… a dalších $hiddenPillars (nevešly se na stránku)", cWall, y + 10.5f, cellPaint)
            }
        }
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

    private fun polygonCentroid(verts: List<Point2D>, signedArea2: Double): Point2D {
        if (abs(signedArea2) < 1e-6) {
            return Point2D(verts.map { it.xMm }.average(), verts.map { it.yMm }.average())
        }
        var cx = 0.0
        var cy = 0.0
        val n = verts.size
        for (i in 0 until n) {
            val a = verts[i]
            val b = verts[(i + 1) % n]
            val cross = a.xMm * b.yMm - b.xMm * a.yMm
            cx += (a.xMm + b.xMm) * cross
            cy += (a.yMm + b.yMm) * cross
        }
        val factor = 1.0 / (3.0 * signedArea2)
        return Point2D(cx * factor, cy * factor)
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

    private fun ellipsize(text: String, maxChars: Int): String =
        if (text.length <= maxChars) text else text.take(maxChars - 1) + "…"
}
