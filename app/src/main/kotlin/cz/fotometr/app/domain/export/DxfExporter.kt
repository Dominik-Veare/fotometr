package cz.fotometr.app.domain.export

import cz.fotometr.app.domain.geometry.ApartmentEditing
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.WallLayout
import cz.fotometr.app.domain.geometry.WallSpan
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class DxfUnit(
    val labelCs: String,
    val scaleFromMm: Double,
    val insUnitsCode: Int
) {
    MILLIMETERS("Milimetry (mm)", 1.0, 4),
    METERS("Metry (m)", 0.001, 6)
}

/**
 * Pure-Kotlin ASCII DXF (AC1009 / R12-compatible) exporter for Fotometr floor plans.
 * Flips Y axis (dxfY = -worldY) so plans are upright in CAD software.
 */
object DxfExporter {

    const val LAYER_WALLS = "WALLS"
    const val LAYER_DOORS = "DOORS"
    const val LAYER_WINDOWS = "WINDOWS"
    const val LAYER_ELEMENTS = "ELEMENTS"
    const val LAYER_DIMENSIONS = "DIMENSIONS"
    const val LAYER_TEXT = "TEXT"

    /** R12 text has no Unicode, the header names the Central European code page instead. */
    private val CHARSET: Charset = Charset.forName("windows-1250")

    private data class LayerDef(val name: String, val colorIndex: Int)

    private val LAYERS = listOf(
        LayerDef(LAYER_WALLS, 7),       // White
        LayerDef(LAYER_DOORS, 3),       // Green
        LayerDef(LAYER_WINDOWS, 5),     // Blue
        LayerDef(LAYER_ELEMENTS, 6),    // Magenta
        LayerDef(LAYER_DIMENSIONS, 1),  // Red
        LayerDef(LAYER_TEXT, 2)         // Yellow
    )

    /** File content in the code page announced in the header. */
    fun exportBytes(apartment: Apartment, unit: DxfUnit = DxfUnit.MILLIMETERS): ByteArray =
        export(apartment, unit).toByteArray(CHARSET)

    fun export(
        apartment: Apartment,
        unit: DxfUnit = DxfUnit.MILLIMETERS
    ): String {
        val w = DxfWriter(unit)

        // HEADER
        w.sectionStart("HEADER")
        w.pair(9, "\$ACADVER")
        w.pair(1, "AC1009")
        w.pair(9, "\$DWGCODEPAGE")
        w.pair(3, "ANSI_1250")
        w.pair(9, "\$INSUNITS")
        w.pair(70, unit.insUnitsCode)
        w.sectionEnd()

        // TABLES
        w.sectionStart("TABLES")
        w.ltypeTable()
        w.layerTable(LAYERS)
        w.sectionEnd()

        // ENTITIES
        w.sectionStart("ENTITIES")
        for (room in ApartmentEditing.repairDoorLinks(apartment).rooms) {
            emitRoom(w, RoomGeometry.roomInWorld(room), unit)
        }
        w.sectionEnd()

        w.pair(0, "EOF")
        return w.toString()
    }

    /** [room] is already placed in apartment coordinates. */
    private fun emitRoom(w: DxfWriter, room: Room, unit: DxfUnit) {
        if (room.vertices.size < 3) return

        val worldVerts = room.vertices
        val outerCorners = WallLayout.outerCorners(worldVerts) { room.thicknessForWall(it) }
        val n = worldVerts.size
        for (i in 0 until n) {
            val a = worldVerts[i]
            val b = worldVerts[(i + 1) % n]
            val dx = b.xMm - a.xMm
            val dy = b.yMm - a.yMm
            val len = hypot(dx, dy)
            if (len < 1.0) continue

            val tx = dx / len
            val ty = dy / len
            // Inward & outward unit normals in world coords (+X right, +Y down)
            val outward = RoomGeometry.outwardNormal(worldVerts, i)
            val outX = outward.xMm
            val outY = outward.yMm
            val inX = -outX
            val inY = -outY

            val thickness = room.thicknessForWall(i).toDouble()

            // Inner wall face, interrupted by doors and windows
            for (span in WallLayout.solidSpans(room, i, 0.0, len)) {
                w.line(
                    LAYER_WALLS,
                    a.xMm + tx * span.startMm, a.yMm + ty * span.startMm,
                    a.xMm + tx * span.endMm, a.yMm + ty * span.endMm
                )
            }

            // Outer wall face up to the corners shared with the neighbouring walls
            val (outerStart, outerEnd) = outerCorners[i]
            fun along(p: Point2D) = (p.xMm - a.xMm) * tx + (p.yMm - a.yMm) * ty
            for (span in WallLayout.solidSpans(room, i, along(outerStart), along(outerEnd))) {
                w.line(
                    LAYER_WALLS,
                    a.xMm + tx * span.startMm + outX * thickness, a.yMm + ty * span.startMm + outY * thickness,
                    a.xMm + tx * span.endMm + outX * thickness, a.yMm + ty * span.endMm + outY * thickness
                )
            }
            val nextOuterStart = outerCorners[(i + 1) % n].first
            if (RoomGeometry.distanceMm(outerEnd, nextOuterStart) >= 1.0) {
                w.line(LAYER_WALLS, outerEnd.xMm, outerEnd.yMm, nextOuterStart.xMm, nextOuterStart.yMm)
            }

            // Wall elements anchored to wall i
            val elementsOnWall = room.wallElements.filter { it.wallIndex == i }
            for (elem in elementsOnWall) {
                emitWallElement(
                    w = w,
                    elem = elem,
                    wallStart = a,
                    wallLen = len,
                    tx = tx,
                    ty = ty,
                    inX = inX,
                    inY = inY,
                    outX = outX,
                    outY = outY,
                    thickness = thickness
                )
            }

            // Openings are dimensioned closer to the wall, the whole wall further out
            fun dimension(span: WallSpan, offset: Double) {
                val from = Point2D(a.xMm + tx * span.startMm, a.yMm + ty * span.startMm)
                val to = Point2D(a.xMm + tx * span.endMm, a.yMm + ty * span.endMm)
                emitDimension(w, unit, from, to, outward, gapMm = thickness + 40.0, offsetMm = thickness + offset)
            }
            val openingSpans = WallLayout.openingDimensions(room, i)
            openingSpans.forEach { dimension(it, OPENING_DIMENSION_OFFSET_MM) }
            dimension(
                WallSpan(0.0, len),
                if (openingSpans.isEmpty()) OPENING_DIMENSION_OFFSET_MM else WALL_DIMENSION_OFFSET_MM
            )
        }

        // Interior freestanding elements (pillars)
        for (pillar in room.interiorElements) {
            emitInteriorElement(w, pillar)
        }

        val centroid = WallLayout.labelPoint(worldVerts)
        val textHeightMm = 140.0
        val lineSpacingMm = 210.0

        val areaText = "${formatCzech(RoomGeometry.netFloorAreaSqM(room), 2)} m²"
        val heightText = "v = ${formatCzech(room.ceilingHeightMm / 1000.0, 2)} m"

        w.centeredText(
            layer = LAYER_TEXT,
            xMm = centroid.xMm,
            yMm = centroid.yMm - lineSpacingMm,
            heightMm = textHeightMm * 1.15,
            rotationDeg = 0.0,
            text = room.name
        )
        w.centeredText(
            layer = LAYER_TEXT,
            xMm = centroid.xMm,
            yMm = centroid.yMm,
            heightMm = textHeightMm,
            rotationDeg = 0.0,
            text = areaText
        )
        w.centeredText(
            layer = LAYER_TEXT,
            xMm = centroid.xMm,
            yMm = centroid.yMm + lineSpacingMm,
            heightMm = textHeightMm * 0.9,
            rotationDeg = 0.0,
            text = heightText
        )
    }

    private fun emitWallElement(
        w: DxfWriter,
        elem: WallElement,
        wallStart: Point2D,
        wallLen: Double,
        tx: Double,
        ty: Double,
        inX: Double,
        inY: Double,
        outX: Double,
        outY: Double,
        thickness: Double
    ) {
        val start = elem.offsetFromStartMm.toDouble().coerceIn(0.0, wallLen)
        val end = (start + elem.widthMm.toDouble()).coerceIn(start, wallLen)
        val width = end - start
        if (width < 1.0) return

        val sx = wallStart.xMm + tx * start
        val sy = wallStart.yMm + ty * start
        val ex = wallStart.xMm + tx * end
        val ey = wallStart.yMm + ty * end

        when (elem.type) {
            WallElementType.DOOR -> {
                // Deduplicate linked shared doors deterministically
                val linkedId = elem.linkedElementId
                if (linkedId != null && elem.id >= linkedId) {
                    return
                }

                // Jamb lines across wall thickness
                w.line(LAYER_DOORS, sx, sy, sx + outX * thickness, sy + outY * thickness)
                w.line(LAYER_DOORS, ex, ey, ex + outX * thickness, ey + outY * thickness)

                if (elem.doorSwing == DoorSwing.SLIDING) {
                    val midOff = thickness * 0.5
                    val gap = thickness * 0.15
                    w.line(
                        LAYER_DOORS,
                        sx + outX * (midOff - gap), sy + outY * (midOff - gap),
                        ex + outX * (midOff - gap), ey + outY * (midOff - gap)
                    )
                    w.line(
                        LAYER_DOORS,
                        sx + outX * (midOff + gap), sy + outY * (midOff + gap),
                        ex + outX * (midOff + gap), ey + outY * (midOff + gap)
                    )
                } else {
                    val inward = elem.doorSwing == DoorSwing.INWARD_LEFT || elem.doorSwing == DoorSwing.INWARD_RIGHT
                    val face = if (inward) 0.0 else thickness
                    val leaf = WallLayout.doorLeaf(
                        start = Point2D(sx + outX * face, sy + outY * face),
                        end = Point2D(ex + outX * face, ey + outY * face),
                        outward = Point2D(outX, outY),
                        swing = elem.doorSwing
                    ) ?: return
                    val hinge = leaf.hinge
                    w.line(LAYER_DOORS, hinge.xMm, hinge.yMm, leaf.open.xMm, leaf.open.yMm)

                    // 90-degree swing arc in DXF coordinates (Y is flipped)
                    val angleLatch = dxfAngleDeg(leaf.latch.xMm - hinge.xMm, hinge.yMm - leaf.latch.yMm)
                    val angleOpen = dxfAngleDeg(leaf.open.xMm - hinge.xMm, hinge.yMm - leaf.open.yMm)
                    val ccwDelta = normalizeDeg(angleOpen - angleLatch)
                    val (arcStart, arcEnd) = if (ccwDelta <= 180.0) {
                        angleLatch to angleOpen
                    } else {
                        angleOpen to angleLatch
                    }
                    w.arc(LAYER_DOORS, hinge.xMm, hinge.yMm, width, arcStart, arcEnd)
                }
            }

            WallElementType.WINDOW -> {
                val off1 = thickness * 0.25
                val off2 = thickness * 0.75
                // Double glass lines
                w.line(
                    LAYER_WINDOWS,
                    sx + outX * off1, sy + outY * off1,
                    ex + outX * off1, ey + outY * off1
                )
                w.line(
                    LAYER_WINDOWS,
                    sx + outX * off2, sy + outY * off2,
                    ex + outX * off2, ey + outY * off2
                )
                // Frame jambs
                w.line(LAYER_WINDOWS, sx, sy, sx + outX * thickness, sy + outY * thickness)
                w.line(LAYER_WINDOWS, ex, ey, ex + outX * thickness, ey + outY * thickness)
            }

            WallElementType.RADIATOR -> {
                val depth = (if (elem.depthMm > 0) elem.depthMm else 120).toDouble()
                emitRectOnWall(w, LAYER_ELEMENTS, sx, sy, ex, ey, inX, inY, depth)
                // Center fin line
                w.line(
                    LAYER_ELEMENTS,
                    sx + inX * (depth * 0.5), sy + inY * (depth * 0.5),
                    ex + inX * (depth * 0.5), ey + inY * (depth * 0.5)
                )
            }

            WallElementType.NICHE -> {
                val depth = (if (elem.depthMm > 0) elem.depthMm else 150).toDouble()
                emitRectOnWall(w, LAYER_ELEMENTS, sx, sy, ex, ey, outX, outY, depth)
            }

            WallElementType.CUSTOM -> {
                val depth = (if (elem.depthMm > 0) elem.depthMm else 100).toDouble()
                emitRectOnWall(w, LAYER_ELEMENTS, sx, sy, ex, ey, inX, inY, depth)
            }
        }
    }

    private fun emitRectOnWall(
        w: DxfWriter,
        layer: String,
        sx: Double,
        sy: Double,
        ex: Double,
        ey: Double,
        nx: Double,
        ny: Double,
        depth: Double
    ) {
        val sx2 = sx + nx * depth
        val sy2 = sy + ny * depth
        val ex2 = ex + nx * depth
        val ey2 = ey + ny * depth
        w.line(layer, sx, sy, ex, ey)
        w.line(layer, ex, ey, ex2, ey2)
        w.line(layer, ex2, ey2, sx2, sy2)
        w.line(layer, sx2, sy2, sx, sy)
    }

    /** Dimension of the part [a]–[b] of a wall, drawn [offsetMm] outside of the inner wall face. */
    private fun emitDimension(
        w: DxfWriter,
        unit: DxfUnit,
        a: Point2D,
        b: Point2D,
        outward: Point2D,
        gapMm: Double,
        offsetMm: Double
    ) {
        val extOverhang = 80.0
        val tickHalf = 55.0
        val textHeight = 110.0
        val outX = outward.xMm
        val outY = outward.yMm
        val len = RoomGeometry.distanceMm(a, b)
        val tx = (b.xMm - a.xMm) / len
        val ty = (b.yMm - a.yMm) / len

        val daX = a.xMm + outX * offsetMm
        val daY = a.yMm + outY * offsetMm
        val dbX = b.xMm + outX * offsetMm
        val dbY = b.yMm + outY * offsetMm

        // Extension lines
        for (p in listOf(a, b)) {
            w.line(
                LAYER_DIMENSIONS,
                p.xMm + outX * gapMm, p.yMm + outY * gapMm,
                p.xMm + outX * (offsetMm + extOverhang), p.yMm + outY * (offsetMm + extOverhang)
            )
        }

        // Dimension line
        w.line(LAYER_DIMENSIONS, daX, daY, dbX, dbY)

        // 45-degree architectural ticks
        val diagX = (tx + outX) * 0.70710678 * tickHalf
        val diagY = (ty + outY) * 0.70710678 * tickHalf
        w.line(LAYER_DIMENSIONS, daX - diagX, daY - diagY, daX + diagX, daY + diagY)
        w.line(LAYER_DIMENSIONS, dbX - diagX, dbY - diagY, dbX + diagX, dbY + diagY)

        val label = when (unit) {
            DxfUnit.MILLIMETERS -> "${Math.round(len)}"
            DxfUnit.METERS -> String.format(Locale.US, "%.2f", len / 1000.0)
        }
        // A label wider than its dimension goes to the other side of the line, away from its neighbours
        val fits = label.length * textHeight * 0.8 <= len
        val labelShift = if (fits) textHeight else -textHeight
        val rawAngle = dxfAngleDeg(b.xMm - a.xMm, -(b.yMm - a.yMm))
        val readableAngle = when {
            rawAngle > 90.0 && rawAngle <= 270.0 -> normalizeDeg(rawAngle + 180.0)
            else -> rawAngle
        }
        w.centeredText(
            layer = LAYER_DIMENSIONS,
            xMm = (daX + dbX) * 0.5 + outX * labelShift,
            yMm = (daY + dbY) * 0.5 + outY * labelShift,
            heightMm = textHeight,
            rotationDeg = readableAngle,
            text = label
        )
    }

    private fun emitInteriorElement(w: DxfWriter, pillar: InteriorElement) {
        val center = pillar.center
        when (pillar.shape) {
            PillarShape.CIRCULAR -> {
                val radiusMm = pillar.widthMm / 2.0
                if (radiusMm > 0.0) {
                    w.circle(LAYER_ELEMENTS, center.xMm, center.yMm, radiusMm)
                }
            }

            PillarShape.RECTANGULAR -> {
                val hw = pillar.widthMm / 2.0
                val hd = pillar.depthMm / 2.0
                if (hw <= 0.0 || hd <= 0.0) return
                val rad = Math.toRadians(pillar.rotationDeg)
                val cos = cos(rad)
                val sin = sin(rad)
                val localCorners = listOf(
                    -hw to -hd,
                    hw to -hd,
                    hw to hd,
                    -hw to hd
                )
                val worldCorners = localCorners.map { (lx, ly) ->
                    Point2D(
                        center.xMm + lx * cos - ly * sin,
                        center.yMm + lx * sin + ly * cos
                    )
                }
                for (i in 0 until 4) {
                    val c1 = worldCorners[i]
                    val c2 = worldCorners[(i + 1) % 4]
                    w.line(LAYER_ELEMENTS, c1.xMm, c1.yMm, c2.xMm, c2.yMm)
                }
            }
        }
    }

    private fun dxfAngleDeg(dx: Double, dy: Double): Double =
        normalizeDeg(atan2(dy, dx) * 180.0 / PI)

    private fun normalizeDeg(deg: Double): Double {
        val mod = deg % 360.0
        return if (mod < 0.0) mod + 360.0 else mod
    }

    private fun formatCzech(value: Double, decimals: Int): String =
        String.format(Locale.US, "%.${decimals}f", value).replace('.', ',')

    /** Characters missing in the code page are written as a \U+XXXX sequence, which CAD programs decode. */
    private fun escapeText(text: String): String {
        val encoder = CHARSET.newEncoder()
        return buildString {
            for (c in text.replace('\n', ' ')) {
                if (encoder.canEncode(c)) append(c) else append(String.format(Locale.US, "\\U+%04X", c.code))
            }
        }
    }

    private const val OPENING_DIMENSION_OFFSET_MM = 300.0
    private const val WALL_DIMENSION_OFFSET_MM = 620.0

    // ---- Low-level DXF writer ----

    private class DxfWriter(private val unit: DxfUnit) {
        private val sb = StringBuilder(16_384)
        private val scale = unit.scaleFromMm

        fun pair(code: Int, value: String) {
            sb.append(code).append('\n').append(value).append('\n')
        }

        fun pair(code: Int, value: Int) {
            sb.append(code).append('\n').append(value).append('\n')
        }

        fun pair(code: Int, value: Double) {
            sb.append(code).append('\n').append(formatNum(value)).append('\n')
        }

        fun sectionStart(name: String) {
            pair(0, "SECTION")
            pair(2, name)
        }

        fun sectionEnd() {
            pair(0, "ENDSEC")
        }

        fun ltypeTable() {
            pair(0, "TABLE")
            pair(2, "LTYPE")
            pair(70, 1)
            pair(0, "LTYPE")
            pair(2, "CONTINUOUS")
            pair(70, 0)
            pair(3, "Solid line")
            pair(72, 65)
            pair(73, 0)
            pair(40, 0.0)
            pair(0, "ENDTAB")
        }

        fun layerTable(layers: List<LayerDef>) {
            pair(0, "TABLE")
            pair(2, "LAYER")
            pair(70, layers.size)
            for (layer in layers) {
                pair(0, "LAYER")
                pair(2, layer.name)
                pair(70, 0)
                pair(62, layer.colorIndex)
                pair(6, "CONTINUOUS")
            }
            pair(0, "ENDTAB")
        }

        fun line(layer: String, x1Mm: Double, y1Mm: Double, x2Mm: Double, y2Mm: Double) {
            pair(0, "LINE")
            pair(8, layer)
            pair(10, x1Mm * scale)
            pair(20, -y1Mm * scale)
            pair(30, 0.0)
            pair(11, x2Mm * scale)
            pair(21, -y2Mm * scale)
            pair(31, 0.0)
        }

        fun arc(
            layer: String,
            cxMm: Double,
            cyMm: Double,
            radiusMm: Double,
            startAngleDeg: Double,
            endAngleDeg: Double
        ) {
            pair(0, "ARC")
            pair(8, layer)
            pair(10, cxMm * scale)
            pair(20, -cyMm * scale)
            pair(30, 0.0)
            pair(40, radiusMm * scale)
            pair(50, startAngleDeg)
            pair(51, endAngleDeg)
        }

        fun circle(layer: String, cxMm: Double, cyMm: Double, radiusMm: Double) {
            pair(0, "CIRCLE")
            pair(8, layer)
            pair(10, cxMm * scale)
            pair(20, -cyMm * scale)
            pair(30, 0.0)
            pair(40, radiusMm * scale)
        }

        fun centeredText(
            layer: String,
            xMm: Double,
            yMm: Double,
            heightMm: Double,
            rotationDeg: Double,
            text: String
        ) {
            val dxfX = xMm * scale
            val dxfY = -yMm * scale
            pair(0, "TEXT")
            pair(8, layer)
            pair(10, dxfX)
            pair(20, dxfY)
            pair(30, 0.0)
            pair(40, heightMm * scale)
            pair(1, escapeText(text))
            pair(50, rotationDeg)
            pair(72, 1) // Horizontal center
            pair(73, 2) // Vertical middle
            pair(11, dxfX)
            pair(21, dxfY)
            pair(31, 0.0)
        }

        private fun formatNum(value: Double): String {
            val clean = if (abs(value) < 1e-9) 0.0 else value
            return String.format(Locale.US, "%.4f", clean)
                .trimEnd('0')
                .trimEnd('.')
                .ifEmpty { "0" }
        }

        override fun toString(): String = sb.toString()
    }
}
