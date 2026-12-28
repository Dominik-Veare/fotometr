package cz.fotometr.app.ui.common

import android.graphics.Paint
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.fotometr.app.domain.geometry.LabelBox
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.WallLayout
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

object PlanColors {
    val Door = Color(0xFF059669)
    val Window = Color(0xFF0284C7)
    val Radiator = Color(0xFFD97706)
    val Niche = Color(0xFF7C3AED)
    val Custom = Color(0xFF9333EA)
    val Pillar = Color(0xFF475569)
}

fun DrawScope.planTextPaint(size: TextUnit, color: Color, bold: Boolean = true): Paint = Paint().apply {
    isAntiAlias = true
    this.color = color.toArgb()
    textSize = size.toPx()
    textAlign = Paint.Align.CENTER
    isFakeBoldText = bold
}

/** Both ends of [elem] on the canvas, or null when its wall does not exist. */
fun elementEnds(room: Room, elem: WallElement, transform: PlanTransform): Pair<Offset, Offset>? {
    if (elem.wallIndex !in room.vertices.indices) return null
    val length = RoomGeometry.wallLengthMm(room, elem.wallIndex)
    if (length < 1.0) return null
    val a = room.vertices[elem.wallIndex]
    val b = room.vertices[(elem.wallIndex + 1) % room.vertices.size]
    fun at(mm: Double): Offset {
        val t = (mm / length).coerceIn(0.0, 1.0)
        return transform.worldToScreen(Point2D(a.xMm + (b.xMm - a.xMm) * t, a.yMm + (b.yMm - a.yMm) * t))
    }
    return at(elem.offsetFromStartMm.toDouble()) to at((elem.offsetFromStartMm + elem.widthMm).toDouble())
}

private fun DrawScope.wallWidthPx(room: Room, index: Int, transform: PlanTransform): Float =
    max(2.dp.toPx(), room.thicknessForWall(index) * transform.scale)

fun DrawScope.drawWallLine(room: Room, index: Int, transform: PlanTransform, color: Color) {
    val a = transform.worldToScreen(room.vertices[index])
    val b = transform.worldToScreen(room.vertices[(index + 1) % room.vertices.size])
    if ((b - a).getDistance() < 0.5f) return
    drawLine(color, a, b, strokeWidth = wallWidthPx(room, index, transform), cap = StrokeCap.Square)
}

/** Door, window or another element on a wall. With [gapOnly] just the opening of a door drawn elsewhere. */
fun DrawScope.drawWallElement(
    room: Room,
    elem: WallElement,
    transform: PlanTransform,
    gapColor: Color,
    gapOnly: Boolean = false
) {
    val (start, end) = elementEnds(room, elem, transform) ?: return
    val normal = RoomGeometry.outwardNormal(room.vertices, elem.wallIndex)
    val outward = transform.worldDirToScreen(normal.xMm, normal.yMm)
    val gapWidth = wallWidthPx(room, elem.wallIndex, transform) + 2f
    if (elem.type == WallElementType.DOOR || elem.type == WallElementType.WINDOW) {
        drawLine(gapColor, start, end, strokeWidth = gapWidth)
    }
    if (gapOnly) return
    when (elem.type) {
        WallElementType.DOOR -> drawDoorLeaf(start, end, outward, elem.doorSwing)
        WallElementType.WINDOW -> drawLine(PlanColors.Window, start, end, strokeWidth = 2.5.dp.toPx())
        WallElementType.RADIATOR -> drawLine(PlanColors.Radiator, start, end, strokeWidth = 4.dp.toPx())
        WallElementType.NICHE -> {
            val depth = outward * (max(100, elem.depthMm) * transform.scale)
            val path = Path().apply {
                moveTo(start.x, start.y)
                lineTo(start.x + depth.x, start.y + depth.y)
                lineTo(end.x + depth.x, end.y + depth.y)
                lineTo(end.x, end.y)
            }
            drawPath(path, PlanColors.Niche, style = Stroke(1.5.dp.toPx()))
        }
        WallElementType.CUSTOM -> drawLine(PlanColors.Custom, start, end, strokeWidth = 3.dp.toPx())
    }
}

fun DrawScope.drawPillar(pillar: InteriorElement, transform: PlanTransform, labelColor: Color?) {
    val center = transform.worldToScreen(pillar.center)
    val top: Float
    if (pillar.shape == PillarShape.CIRCULAR) {
        val radius = max(5.dp.toPx(), pillar.widthMm / 2f * transform.scale)
        drawCircle(PlanColors.Pillar, radius, center)
        top = center.y - radius
    } else {
        val rad = Math.toRadians(pillar.rotationDeg)
        val c = cos(rad)
        val s = sin(rad)
        val hw = pillar.widthMm / 2.0
        val hd = pillar.depthMm / 2.0
        val corners = listOf(-hw to -hd, hw to -hd, hw to hd, -hw to hd).map { (x, y) ->
            transform.worldToScreen(Point2D(pillar.center.xMm + x * c - y * s, pillar.center.yMm + x * s + y * c))
        }
        val path = Path().apply {
            corners.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
            close()
        }
        drawPath(path, PlanColors.Pillar)
        top = corners.minOf { it.y }
    }
    if (labelColor != null) {
        drawCenteredText(pillar.label, center.x, top - 10.dp.toPx(), planTextPaint(12.sp, labelColor))
    }
}

/** Dimension line parallel to [a]–[b], moved by [distance] outwards. Returns its middle for the label. */
fun DrawScope.drawDimensionLine(a: Offset, b: Offset, outward: Offset, distance: Float, color: Color): Offset {
    val along = (b - a) / (b - a).getDistance().coerceAtLeast(0.01f)
    val dimA = a + outward * distance
    val dimB = b + outward * distance
    val overhang = outward * 6.dp.toPx()
    drawLine(color.copy(alpha = 0.55f), a + overhang, dimA + overhang, strokeWidth = 1.dp.toPx())
    drawLine(color.copy(alpha = 0.55f), b + overhang, dimB + overhang, strokeWidth = 1.dp.toPx())
    drawLine(color, dimA, dimB, strokeWidth = 1.5.dp.toPx())
    val slash = (along + outward) * (3.dp.toPx())
    drawLine(color, dimA - slash, dimA + slash, strokeWidth = 1.8.dp.toPx())
    drawLine(color, dimB - slash, dimB + slash, strokeWidth = 1.8.dp.toPx())
    return (dimA + dimB) / 2f
}

/** Door leaf between [start] and [end] in canvas pixels, including hinge side and direction. */
private fun DrawScope.drawDoorLeaf(start: Offset, end: Offset, outward: Offset, swing: DoorSwing) {
    val stroke = 1.5.dp.toPx()
    val leaf = WallLayout.doorLeaf(start.toPoint(), end.toPoint(), outward.toPoint(), swing)
    if (leaf == null) {
        // Sliding door: two overlapping panels
        val shift = outward * (2.dp.toPx())
        val overlap = (end - start) * 0.56f
        drawLine(PlanColors.Door, start + shift, start + shift + overlap, strokeWidth = stroke)
        drawLine(PlanColors.Door, end - shift, end - shift - overlap, strokeWidth = stroke)
        return
    }
    val hinge = leaf.hinge.toOffset()
    val open = leaf.open.toOffset()
    val latch = leaf.latch.toOffset()
    drawLine(PlanColors.Door, hinge, open, strokeWidth = stroke)
    val latchAngle = angleDeg(hinge, latch)
    var sweep = angleDeg(hinge, open) - latchAngle
    if (sweep > 180f) sweep -= 360f
    if (sweep < -180f) sweep += 360f
    val radius = (latch - hinge).getDistance()
    drawArc(
        color = PlanColors.Door.copy(alpha = 0.7f),
        startAngle = latchAngle,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = Offset(hinge.x - radius, hinge.y - radius),
        size = Size(radius * 2f, radius * 2f),
        style = Stroke(width = 1.dp.toPx())
    )
}

/** Size of a pill with [text], centered on [center] and allowed to move towards [outward]. */
fun DrawScope.pillBox(text: String, paint: Paint, center: Offset, outward: Offset = Offset(0f, -1f)): LabelBox = LabelBox(
    centerX = center.x,
    centerY = center.y,
    width = paint.measureText(text) + 16.dp.toPx(),
    height = paint.descent() - paint.ascent() + 8.dp.toPx(),
    outX = outward.x,
    outY = outward.y
)

fun DrawScope.drawPill(text: String, box: LabelBox, paint: Paint, fill: Color, textColor: Color, border: Color? = null) {
    val topLeft = Offset(box.centerX - box.width / 2f, box.centerY - box.height / 2f)
    val size = Size(box.width, box.height)
    val radius = CornerRadius(box.height / 2f, box.height / 2f)
    drawRoundRect(fill, topLeft, size, radius)
    if (border != null) drawRoundRect(border, topLeft, size, radius, style = Stroke(1.4.dp.toPx()))
    paint.color = textColor.toArgb()
    drawCenteredText(text, box.centerX, box.centerY, paint)
}

fun DrawScope.drawCenteredText(text: String, x: Float, y: Float, paint: Paint) {
    drawContext.canvas.nativeCanvas.drawText(text, x, y - (paint.descent() + paint.ascent()) / 2f, paint)
}

private fun Offset.toPoint() = Point2D(x.toDouble(), y.toDouble())
private fun Point2D.toOffset() = Offset(xMm.toFloat(), yMm.toFloat())

private fun angleDeg(from: Offset, to: Offset): Float =
    Math.toDegrees(atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble())).toFloat()
