package cz.fotometr.app.domain.export

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.geometry.OutletGlyph
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.WallOpenings
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import java.text.Normalizer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class DxfUnit(
    val scaleFromMm: Double,
    val insUnitsCode: Int
) {
    MILLIMETERS(1.0, 4),
    METERS(0.001, 6)
}

/**
 * Pure-Kotlin ASCII DXF (AC1009 / R12-compatible) exporter for Fotometr floor plans.
 * Self-contained math helpers; flips Y axis (dxfY = -worldY) so plans are upright in CAD software.
 */
object DxfExporter {

    const val LAYER_WALLS = "WALLS"
    const val LAYER_DOORS = "DOORS"
    const val LAYER_WINDOWS = "WINDOWS"
    const val LAYER_ELEMENTS = "ELEMENTS"
    const val LAYER_OUTLETS = "OUTLETS"
    const val LAYER_DIMENSIONS = "DIMENSIONS"
    const val LAYER_TEXT = "TEXT"

    private const val CHAIN_TEXT_HEIGHT_MM = 90.0
    private const val OUTLET_RADIUS_MM = 60.0
    private const val OUTLET_SPACING_MM = 150.0

    private data class LayerDef(val name: String, val colorIndex: Int)

    private val LAYERS = listOf(
        LayerDef(LAYER_WALLS, 7),       // White
        LayerDef(LAYER_DOORS, 3),       // Green
        LayerDef(LAYER_WINDOWS, 5),     // Blue
        LayerDef(LAYER_ELEMENTS, 6),    // Magenta
        LayerDef(LAYER_OUTLETS, 4),     // Cyan
        LayerDef(LAYER_DIMENSIONS, 1),  // Red
        LayerDef(LAYER_TEXT, 2)         // Yellow
    )

    fun export(
        apartment: Apartment,
        unit: DxfUnit = DxfUnit.MILLIMETERS,
        labels: DxfLabels = DxfLabels.Default
    ): String {
        val w = DxfWriter(unit)

        // HEADER
        w.sectionStart("HEADER")
        w.pair(9, "\$ACADVER")
        w.pair(1, "AC1009")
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
        for (room in apartment.rooms) {
            emitRoom(w, room, unit, labels)
        }
        w.sectionEnd()

        w.pair(0, "EOF")
        return w.toString()
    }

    private fun emitRoom(w: DxfWriter, room: Room, unit: DxfUnit, labels: DxfLabels) {
        if (room.vertices.size < 3) return

        val worldVerts = room.vertices.map { toWorld(it, room) }
        val signedArea2 = polygonSignedArea2(worldVerts)
        // In screen coords (+X right, +Y down), CW has signedArea2 > 0
        val cwSign = if (signedArea2 >= 0.0) 1.0 else -1.0
        // Same net floor area the app shows on screen (niches added, pillars subtracted).
        val areaM2 = RoomGeometry.netFloorAreaSqM(room)

        val n = worldVerts.size
        // Watertight outer wall corners (no notches at convex corners, no crossing at concave ones).
        val outerVerts = RoomGeometry.miteredOuterVertices(worldVerts, room)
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
            val inX = -ty * cwSign
            val inY = tx * cwSign
            val outX = ty * cwSign
            val outY = -tx * cwSign

            // Matches the minimum thickness used by RoomGeometry.miteredOuterVertices.
            val thickness = room.thicknessForWall(i).toDouble().coerceAtLeast(50.0)
            val elementsOnWall = room.wallElements.filter { it.wallIndex == i }

            // Doors and windows are real openings: both wall faces are interrupted across them.
            val openings = WallOpenings.spans(room, i)

            // Inner wall face
            var curX = a.xMm
            var curY = a.yMm
            for ((gapStart, gapEnd) in openings) {
                w.lineIfNotDegenerate(LAYER_WALLS, curX, curY, a.xMm + tx * gapStart, a.yMm + ty * gapStart)
                curX = a.xMm + tx * gapEnd
                curY = a.yMm + ty * gapEnd
            }
            w.lineIfNotDegenerate(LAYER_WALLS, curX, curY, b.xMm, b.yMm)

            // Outer wall face between the mitered corners
            val outerStart = outerVerts[i]
            val outerEnd = outerVerts[(i + 1) % n]
            curX = outerStart.xMm
            curY = outerStart.yMm
            for ((gapStart, gapEnd) in openings) {
                w.lineIfNotDegenerate(
                    LAYER_WALLS, curX, curY,
                    a.xMm + tx * gapStart + outX * thickness, a.yMm + ty * gapStart + outY * thickness
                )
                curX = a.xMm + tx * gapEnd + outX * thickness
                curY = a.yMm + ty * gapEnd + outY * thickness
            }
            w.lineIfNotDegenerate(LAYER_WALLS, curX, curY, outerEnd.xMm, outerEnd.yMm)

            // Wall elements anchored to wall i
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

            val outletRows = Outlets.symbolRows(elementsOnWall, OUTLET_SPACING_MM)
            for (outlet in elementsOnWall) {
                val row = outletRows[outlet.id] ?: continue
                val along = outlet.centerOffsetMm.toDouble().coerceIn(0.0, len)
                val distance = OUTLET_RADIUS_MM + 20.0 + row * OUTLET_SPACING_MM
                emitOutlet(w, outlet, a.xMm + tx * along + inX * distance, a.yMm + ty * along + inY * distance, unit)
            }

            // Wall length, and closer to the wall a row with corner to opening, opening, gap, … to the corner
            val chain = WallOpenings.dimensionChain(room, i)
            emitDimension(
                w, unit, a, b, tx, ty, outX, outY,
                fromFace = thickness,
                dimOffset = thickness + if (chain.isEmpty()) 300.0 else 560.0,
                textHeightMm = 110.0,
                textOffsetMm = 110.0
            )
            var previousInside = false
            for (span in chain) {
                // A label wider than its span goes to the other side of the line, away from its neighbours.
                val fits = span.lengthMm >= dimensionLabel(span.lengthMm, unit).length * CHAIN_TEXT_HEIGHT_MM * 0.9
                val inside = !fits && !previousInside
                previousInside = inside
                emitDimension(
                    w, unit,
                    Point2D(a.xMm + tx * span.startMm, a.yMm + ty * span.startMm),
                    Point2D(a.xMm + tx * span.endMm, a.yMm + ty * span.endMm),
                    tx, ty, outX, outY,
                    fromFace = thickness,
                    dimOffset = thickness + 300.0,
                    textHeightMm = CHAIN_TEXT_HEIGHT_MM,
                    textOffsetMm = if (inside) -CHAIN_TEXT_HEIGHT_MM else CHAIN_TEXT_HEIGHT_MM
                )
            }
        }

        // Interior freestanding elements (pillars)
        for (pillar in room.interiorElements) {
            emitInteriorElement(w, room, pillar)
        }

        // Room labels at a point inside the room, also for L-shaped ones
        val labelPoint = RoomGeometry.labelPoint(worldVerts)
        val textHeightMm = 140.0
        val lineSpacingMm = 210.0

        val areaText = "${formatCzech(areaM2, 2)} m²"
        val heightText = "${labels.ceilingHeightSymbol} = ${formatCzech(room.ceilingHeightMm / 1000.0, 2)} m"

        w.centeredText(
            layer = LAYER_TEXT,
            xMm = labelPoint.xMm,
            yMm = labelPoint.yMm - lineSpacingMm,
            heightMm = textHeightMm * 1.15,
            rotationDeg = 0.0,
            text = room.name
        )
        w.centeredText(
            layer = LAYER_TEXT,
            xMm = labelPoint.xMm,
            yMm = labelPoint.yMm,
            heightMm = textHeightMm,
            rotationDeg = 0.0,
            text = areaText
        )
        w.centeredText(
            layer = LAYER_TEXT,
            xMm = labelPoint.xMm,
            yMm = labelPoint.yMm + lineSpacingMm,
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
                    val isInward = elem.doorSwing == DoorSwing.INWARD_LEFT ||
                        elem.doorSwing == DoorSwing.INWARD_RIGHT
                    val isLeftHinge = elem.doorSwing == DoorSwing.INWARD_LEFT ||
                        elem.doorSwing == DoorSwing.OUTWARD_LEFT

                    val swingX = if (isInward) inX else outX
                    val swingY = if (isInward) inY else outY

                    val hingeOffset = if (isInward) 0.0 else thickness
                    val hx = (if (isLeftHinge) sx else ex) + outX * hingeOffset
                    val hy = (if (isLeftHinge) sy else ey) + outY * hingeOffset
                    val lx = (if (isLeftHinge) ex else sx) + outX * hingeOffset
                    val ly = (if (isLeftHinge) ey else sy) + outY * hingeOffset

                    val openX = hx + swingX * width
                    val openY = hy + swingY * width

                    // Door leaf
                    w.line(LAYER_DOORS, hx, hy, openX, openY)

                    // 90-degree swing arc in DXF coordinates (Y is flipped)
                    val angleLatch = dxfAngleDeg(lx - hx, -(ly - hy))
                    val angleOpen = dxfAngleDeg(openX - hx, -(openY - hy))
                    val ccwDelta = normalizeDeg(angleOpen - angleLatch)
                    val (arcStart, arcEnd) = if (ccwDelta <= 180.0) {
                        angleLatch to angleOpen
                    } else {
                        angleOpen to angleLatch
                    }
                    w.arc(LAYER_DOORS, hx, hy, width, arcStart, arcEnd)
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

            // Symbols of a fixed size, see emitOutlet
            else -> Unit
        }
    }

    /** Symbol with the number of outlets and the height of their centre above the floor. */
    private fun emitOutlet(w: DxfWriter, outlet: WallElement, x: Double, y: Double, unit: DxfUnit) {
        w.circle(LAYER_OUTLETS, x, y, OUTLET_RADIUS_MM)
        val glyph = OutletGlyph.of(outlet.type)
        for (line in glyph.lines) {
            for (i in 0 until line.size - 2 step 2) {
                w.line(
                    LAYER_OUTLETS,
                    x + line[i] * OUTLET_RADIUS_MM, y + line[i + 1] * OUTLET_RADIUS_MM,
                    x + line[i + 2] * OUTLET_RADIUS_MM, y + line[i + 3] * OUTLET_RADIUS_MM
                )
            }
        }
        for (dot in glyph.dots) {
            w.circle(LAYER_OUTLETS, x + dot[0] * OUTLET_RADIUS_MM, y + dot[1] * OUTLET_RADIUS_MM, dot[2] * OUTLET_RADIUS_MM)
        }
        val height = dimensionLabel(outlet.centerHeightMm.toDouble(), unit)
        w.centeredText(
            layer = LAYER_OUTLETS,
            xMm = x,
            yMm = y - OUTLET_RADIUS_MM - 30.0,
            heightMm = 45.0,
            rotationDeg = 0.0,
            text = if (outlet.count > 1) "${outlet.count}x $height" else height
        )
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

    /** Dimension of the part of a wall from [a] to [b]; both lie on the inner wall face. */
    private fun emitDimension(
        w: DxfWriter,
        unit: DxfUnit,
        a: Point2D,
        b: Point2D,
        tx: Double,
        ty: Double,
        outX: Double,
        outY: Double,
        fromFace: Double,
        dimOffset: Double,
        textHeightMm: Double,
        textOffsetMm: Double
    ) {
        val extOverhang = 80.0
        val tickHalf = 55.0

        val daX = a.xMm + outX * dimOffset
        val daY = a.yMm + outY * dimOffset
        val dbX = b.xMm + outX * dimOffset
        val dbY = b.yMm + outY * dimOffset

        // Extension lines
        w.line(
            LAYER_DIMENSIONS,
            a.xMm + outX * (fromFace + 40.0), a.yMm + outY * (fromFace + 40.0),
            a.xMm + outX * (dimOffset + extOverhang), a.yMm + outY * (dimOffset + extOverhang)
        )
        w.line(
            LAYER_DIMENSIONS,
            b.xMm + outX * (fromFace + 40.0), b.yMm + outY * (fromFace + 40.0),
            b.xMm + outX * (dimOffset + extOverhang), b.yMm + outY * (dimOffset + extOverhang)
        )

        // Dimension line
        w.line(LAYER_DIMENSIONS, daX, daY, dbX, dbY)

        // 45-degree architectural ticks
        val diagX = (tx + outX) * 0.70710678 * tickHalf
        val diagY = (ty + outY) * 0.70710678 * tickHalf
        w.line(LAYER_DIMENSIONS, daX - diagX, daY - diagY, daX + diagX, daY + diagY)
        w.line(LAYER_DIMENSIONS, dbX - diagX, dbY - diagY, dbX + diagX, dbY + diagY)

        // Dimension label
        val midX = (daX + dbX) * 0.5 + outX * textOffsetMm
        val midY = (daY + dbY) * 0.5 + outY * textOffsetMm
        val rawAngle = dxfAngleDeg(b.xMm - a.xMm, -(b.yMm - a.yMm))
        val readableAngle = when {
            rawAngle > 90.0 && rawAngle <= 270.0 -> normalizeDeg(rawAngle + 180.0)
            else -> rawAngle
        }
        w.centeredText(
            layer = LAYER_DIMENSIONS,
            xMm = midX,
            yMm = midY,
            heightMm = textHeightMm,
            rotationDeg = readableAngle,
            text = dimensionLabel(hypot(b.xMm - a.xMm, b.yMm - a.yMm), unit)
        )
    }

    private fun dimensionLabel(lengthMm: Double, unit: DxfUnit): String = when (unit) {
        DxfUnit.MILLIMETERS -> "${Math.round(lengthMm)}"
        // 3 decimals = full millimetre precision (2 decimals would round 3454 mm to "3.45")
        DxfUnit.METERS -> String.format(Locale.US, "%.3f", lengthMm / 1000.0)
    }

    private fun emitInteriorElement(w: DxfWriter, room: Room, pillar: InteriorElement) {
        val center = toWorld(pillar.center, room)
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
                val rad = Math.toRadians(room.rotationDeg + pillar.rotationDeg)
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

    // ---- Pure local geometry helpers ----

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
        var sum = 0.0
        val n = verts.size
        for (i in 0 until n) {
            val a = verts[i]
            val b = verts[(i + 1) % n]
            sum += a.xMm * b.yMm - b.xMm * a.yMm
        }
        return sum
    }

    private fun dxfAngleDeg(dx: Double, dy: Double): Double =
        normalizeDeg(atan2(dy, dx) * 180.0 / PI)

    private fun normalizeDeg(deg: Double): Double {
        val mod = deg % 360.0
        return if (mod < 0.0) mod + 360.0 else mod
    }

    private fun formatCzech(value: Double, decimals: Int): String =
        String.format(Locale.US, "%.${decimals}f", value).replace('.', ',')

    // ---- Low-level DXF writer ----

    /**
     * Transliterates Czech/Unicode text into 7-bit ASCII safe for DXF R12 (AC1009) readers
     * such as AutoCAD and LibreCAD, avoiding mojibake on diacritics and superscripts.
     */
    internal fun sanitizeDxfText(raw: String): String {
        val preReplaced = raw
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace("²", "2")
            .replace("³", "3")
            .replace("°", " deg")
            .replace('–', '-')
            .replace('—', '-')
            .replace('•', '-')
        val decomposed = Normalizer.normalize(preReplaced, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        val sb = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            if (ch.code in 0x20..0x7E) {
                sb.append(ch)
            } else {
                sb.append(' ')
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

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

        /** Emits a LINE unless both end points coincide (within 0.5 mm). */
        fun lineIfNotDegenerate(layer: String, x1Mm: Double, y1Mm: Double, x2Mm: Double, y2Mm: Double) {
            if (hypot(x2Mm - x1Mm, y2Mm - y1Mm) >= 0.5) line(layer, x1Mm, y1Mm, x2Mm, y2Mm)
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
            pair(1, sanitizeDxfText(text))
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
