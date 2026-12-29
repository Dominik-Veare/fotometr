package cz.fotometr.app.ui.room

import android.graphics.Paint
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.fotometr.app.domain.geometry.LabelBox
import cz.fotometr.app.domain.geometry.LabelLayout
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.RoomMeasuring
import cz.fotometr.app.domain.geometry.VertexSnapResult
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.Motion
import cz.fotometr.app.ui.common.PlanFit
import cz.fotometr.app.ui.common.PlanTransform
import cz.fotometr.app.ui.common.PlanView
import cz.fotometr.app.ui.common.detectPlanGestures
import cz.fotometr.app.ui.common.drawOutletSymbol
import cz.fotometr.app.ui.common.pointToSegmentDistance
import cz.fotometr.app.ui.common.rememberReduceMotion
import cz.fotometr.app.ui.theme.CanvasBackdropColors
import cz.fotometr.app.ui.theme.CanvasBackdropTheme
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** What is under the finger on the plan. */
sealed interface RoomHit {
    data class Dimension(val wallIndex: Int) : RoomHit
    data class Pillar(val pillar: InteriorElement) : RoomHit
    data class Corner(val index: Int) : RoomHit
    data class Element(val element: WallElement) : RoomHit
    data class Wall(val index: Int) : RoomHit
}

/** Something being dragged; [room] is the draft that is shown until the finger is lifted. */
data class PlanDrag(
    val hit: RoomHit,
    val room: Room,
    /** Finger position in the plan, or distance along the wall for wall elements. No snapping. */
    val rawPoint: Point2D,
    val snap: VertexSnapResult? = null
)

/**
 * View and drag draft of the plan. Read them in draw code, gesture handlers and derived states of
 * small composables only, so that a drag or a pinch never recomposes the whole screen.
 */
@Stable
class RoomPlanState {
    var view by mutableStateOf(PlanView())
    var drag by mutableStateOf<PlanDrag?>(null)
}

private val HIT_RADIUS = 32.dp
private val DIMENSION_DISTANCE = 28.dp
private val PILL_HEIGHT = 26.dp
private val SMALL_PILL_HEIGHT = 24.dp
private val PILL_PADDING = 16.dp
private val OUTLET_RADIUS = 9.dp
private val OUTLET_SPACING = 23.dp

private val DoorColor = Color(0xFF059669)
private val DiagonalColor = Color(0xFFC2185B)
private val PillarColor = Color(0xFF475569)

/** Interactive 2D plan of one room: tap to select, drag corners, pillars and wall elements. */
@Composable
fun RoomPlanCanvas(
    room: Room,
    displayUnit: DisplayUnit,
    backdrop: CanvasBackdropTheme,
    state: RoomPlanState,
    snapEnabled: Boolean,
    showDiagonals: Boolean,
    highlightedWall: Int?,
    measuredWalls: Set<Int>,
    editable: Boolean,
    onHit: (RoomHit) -> Unit,
    onRoomChange: (Room) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val latestRoom by rememberUpdatedState(room)
    val latestSnapEnabled by rememberUpdatedState(snapEnabled)
    val latestEditable by rememberUpdatedState(editable)
    val latestOnHit by rememberUpdatedState(onHit)
    val latestOnRoomChange by rememberUpdatedState(onRoomChange)

    val colors = MaterialTheme.colorScheme
    val backgroundColor by animateColorAsState(
        targetValue = when (backdrop) {
            CanvasBackdropTheme.GARDEN -> CanvasBackdropColors.GardenGrass2D
            CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintBg2D
            CanvasBackdropTheme.ARCHITECT -> colors.background
        },
        animationSpec = Motion.quick(rememberReduceMotion()),
        label = "room_bg_color"
    )
    val wallColor = when (backdrop) {
        CanvasBackdropTheme.GARDEN -> Color(0xFF1F2937)
        CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintWall
        CanvasBackdropTheme.ARCHITECT -> colors.onBackground
    }
    val floorFill = when (backdrop) {
        CanvasBackdropTheme.GARDEN -> CanvasBackdropColors.GardenFloorGray
        CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintFloor
        CanvasBackdropTheme.ARCHITECT -> colors.primaryContainer.copy(alpha = 0.28f)
    }
    val labelColor = when (backdrop) {
        CanvasBackdropTheme.GARDEN -> Color(0xFF0F172A)
        CanvasBackdropTheme.BLUEPRINT -> Color.White
        CanvasBackdropTheme.ARCHITECT -> colors.onSurfaceVariant
    }

    // Objects reused across frames: the draw lambda runs on every drag and pinch event.
    val cache = remember { RoomDrawCache() }
    val dimensionPaint = remember { labelPaint() }
    val smallPaint = remember { labelPaint() }
    val outletPaint = remember { labelPaint() }
    val outerWallPath = remember { Path() }
    val floorPath = remember { Path() }
    val scratchPath = remember { Path() }
    val snapGuideDash = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f) }
    val diagonalDash = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()), 0f) }
    }

    Canvas(
        modifier = modifier
            .background(backgroundColor)
            .pointerInput(Unit) {
                val hitRadius = HIT_RADIUS.toPx()
                detectPlanGestures(
                    onTap = { position ->
                        val current = latestRoom
                        val transform = transformOf(current, state.view, size, this)
                        // What is really under the finger wins over the larger touch area of a dimension.
                        val hit = cache.pillAt(position, 0f, PILL_HEIGHT.toPx() / 2f)?.let(RoomHit::Dimension)
                            ?: openingAt(current, transform, position)?.let(RoomHit::Element)
                            ?: cache.pillAt(position, 46.dp.toPx(), 24.dp.toPx())?.let(RoomHit::Dimension)
                            ?: hitTest(current, transform, position, hitRadius, this, cache)
                        if (hit != null) latestOnHit(hit)
                    },
                    onDragStart = { position ->
                        val current = latestRoom
                        val hit = if (latestEditable) {
                            hitTest(current, transformOf(current, state.view, size, this), position, hitRadius, this, cache)
                        } else {
                            null
                        }
                        state.drag = when (hit) {
                            is RoomHit.Pillar -> PlanDrag(hit, current, hit.pillar.center)
                            is RoomHit.Corner -> PlanDrag(hit, current, current.vertices[hit.index])
                            is RoomHit.Element -> PlanDrag(hit, current, Point2D(hit.element.offsetFromStartMm.toDouble(), 0.0))
                            is RoomHit.Wall, is RoomHit.Dimension, null -> null
                        }
                    },
                    onDrag = { delta ->
                        val drag = state.drag
                        if (drag == null) {
                            state.view = state.view.copy(pan = state.view.pan + delta)
                        } else {
                            // The view stays fitted to the saved room, so it does not jump under the finger.
                            val by = transformOf(latestRoom, state.view, size, this).screenDeltaToWorld(delta)
                            state.drag = dragBy(drag, by, latestSnapEnabled)
                        }
                    },
                    onDragEnd = {
                        state.drag?.let { drag ->
                            val settled = settle(drag)
                            if (!state.view.isDefault) {
                                state.view = state.view.keptFor(fitOf(latestRoom, size, this), fitOf(settled, size, this))
                            }
                            latestOnRoomChange(settled)
                        }
                        state.drag = null
                    },
                    onDragCancel = { state.drag = null },
                    onTransform = { centroid, pan, zoom, rotation ->
                        state.view = state.view.transformBy(centroid, pan, zoom, rotation, size)
                    }
                )
            }
    ) {
        val drag = state.drag
        val shown = drag?.room ?: room
        val n = shown.vertices.size
        if (n < 3) return@Canvas
        val transform = transformOf(room, state.view, IntSize(size.width.toInt(), size.height.toInt()), this)
        fun toScreen(p: Point2D) = transform.worldToScreen(p)

        // The paints are shared across frames, so every frame starts from the same state.
        dimensionPaint.textSize = 14.sp.toPx()
        smallPaint.textSize = 12.sp.toPx()
        smallPaint.color = labelColor.toArgb()
        // While measuring, the walls carry the numbers used in the panel.
        cache.ensure(shown, displayUnit, numbered = !editable)

        // 1. Mitered outer wall polygon with the floor on top of it
        outerWallPath.setPolygon(cache.outerVertices, transform)
        drawPath(outerWallPath, color = wallColor)
        floorPath.setPolygon(shown.vertices, transform)
        drawPath(floorPath, color = colors.surface)
        drawPath(floorPath, color = floorFill)

        // 2. Walls with their elements and dimension lines
        for (i in 0 until n) {
            val a = shown.vertices[i]
            val b = shown.vertices[(i + 1) % n]
            if (RoomGeometry.distanceMm(a, b) < 1.0) continue
            val sa = toScreen(a)
            val sb = toScreen(b)
            val highlighted = i == highlightedWall
            if (highlighted) {
                val outerA = toScreen(cache.outerVertices[i])
                val outerB = toScreen(cache.outerVertices[(i + 1) % n])
                scratchPath.rewind()
                scratchPath.moveTo(sa.x, sa.y)
                scratchPath.lineTo(sb.x, sb.y)
                scratchPath.lineTo(outerB.x, outerB.y)
                scratchPath.lineTo(outerA.x, outerA.y)
                scratchPath.close()
                drawPath(scratchPath, color = colors.primary)
            }
            cache.elementsByWall[i].forEach { drawWallElement(shown, it, cache.normals[i], transform, colors.surface, scratchPath) }
            val outward = transform.worldDirToScreen(cache.normals[i].xMm, cache.normals[i].yMm)
            drawDimensionLine(sa, sb, outward, if (highlighted) colors.primary else colors.outline)
        }

        // 3. Wall lengths, drawn after all walls so that none of them is covered
        cache.ensurePills(shown, transform, highlightedWall, size.width, this) { dimensionPaint.measureText(it) + PILL_PADDING.toPx() }
        for (i in 0 until n) {
            val box = cache.pills[i] ?: continue
            val measured = i in measuredWalls
            val highlighted = i == highlightedWall
            drawPill(
                text = cache.wallLabels[i],
                center = Offset(box.centerX, box.centerY),
                height = PILL_HEIGHT.toPx(),
                paint = dimensionPaint,
                fill = if (highlighted) colors.primary else if (measured) colors.secondaryContainer else colors.surface,
                textColor = if (highlighted) colors.onPrimary else if (measured) colors.onSecondaryContainer else colors.onSurface,
                border = if (highlighted) colors.primary else colors.outline
            )
        }

        // Outlets keep one size on the screen, so that they can be read and tapped at any zoom
        cache.ensureOutletRows(OUTLET_SPACING.toPx() / transform.scale)
        for (i in 0 until n) {
            cache.elementsByWall[i].forEach { elem ->
                if (!elem.type.isOutlet) return@forEach
                val center = outletCenter(shown, elem, cache.normals[i], cache.outletRows[elem.id] ?: 0, transform) ?: return@forEach
                drawOutletSymbol(elem.type, center, OUTLET_RADIUS.toPx(), elem.count, outletPaint)
            }
        }

        // 4. Freestanding pillars, turned both by their own rotation and by the rotation of the view
        shown.interiorElements.forEach { drawPillar(it, transform, smallPaint, scratchPath) }

        // 5. Help while dragging: distances of a wall element, guides of a snapped corner
        (drag?.hit as? RoomHit.Element)?.let { hit ->
            shown.wallElements.firstOrNull { it.id == hit.element.id }?.let {
                drawElementDistances(shown, it, transform, displayUnit, smallPaint)
            }
        }
        drag?.snap?.let { drawSnapGuides(it, transform, displayUnit, smallPaint, snapGuideDash) }

        // 6. Control diagonals for four-corner rooms. Labels sit off-centre on opposite sides,
        // so they never cover each other at the crossing.
        if (showDiagonals && n == 4) {
            for (d in 0..1) {
                val start = toScreen(shown.vertices[d])
                val end = toScreen(shown.vertices[d + 2])
                drawLine(DiagonalColor, start, end, strokeWidth = 1.5.dp.toPx(), pathEffect = diagonalDash)
                drawPill(
                    text = cache.diagonalLabels[d],
                    center = start + (end - start) * (if (d == 0) 0.3f else 0.7f),
                    height = SMALL_PILL_HEIGHT.toPx(),
                    paint = smallPaint,
                    fill = DiagonalColor,
                    textColor = Color.White
                )
            }
        }

        // 7. Corner handles
        val draggedCorner = (drag?.hit as? RoomHit.Corner)?.index
        shown.vertices.forEachIndexed { i, p ->
            val center = toScreen(p)
            val dragged = i == draggedCorner
            drawCircle(colors.surface, radius = (if (dragged) 9.dp else 6.dp).toPx(), center = center)
            drawCircle(
                color = if (dragged) Color(0xFFD97706) else colors.primary,
                radius = (if (dragged) 7.dp else 4.5.dp).toPx(),
                center = center
            )
        }
    }
}

private fun labelPaint() = Paint().apply {
    isAntiAlias = true
    textAlign = Paint.Align.CENTER
    isFakeBoldText = true
}

private fun Path.setPolygon(points: List<Point2D>, transform: PlanTransform) {
    rewind()
    points.forEachIndexed { i, p ->
        val s = transform.worldToScreen(p)
        if (i == 0) moveTo(s.x, s.y) else lineTo(s.x, s.y)
    }
    close()
}

private fun fitOf(room: Room, size: IntSize, density: Density): PlanFit = PlanFit(
    box = RoomGeometry.boundingBox(room.vertices),
    size = size,
    // Less space around a plan squeezed above the keyboard
    paddingPx = with(density) { 78.dp.toPx() }.coerceAtMost(min(size.width, size.height) * 0.28f),
    minWorldMm = 500.0
)

private fun transformOf(room: Room, view: PlanView, size: IntSize, density: Density): PlanTransform =
    view.transformFor(fitOf(room, size, density))

/** Both ends of a wall element on the inner face of its wall, or null when the wall does not exist. */
private fun elementEnds(room: Room, elem: WallElement): Pair<Point2D, Point2D>? {
    val a = room.vertices.getOrNull(elem.wallIndex) ?: return null
    val b = room.vertices[(elem.wallIndex + 1) % room.vertices.size]
    val length = RoomGeometry.distanceMm(a, b)
    if (length < 1.0) return null
    fun at(mm: Int) = Point2D(a.xMm + (b.xMm - a.xMm) * mm / length, a.yMm + (b.yMm - a.yMm) * mm / length)
    return at(elem.offsetFromStartMm) to at(elem.offsetFromStartMm + elem.widthMm)
}

/** Window or door drawn in the wall exactly at [position]. */
private fun openingAt(room: Room, transform: PlanTransform, position: Offset): WallElement? = room.wallElements.firstOrNull { elem ->
    if (elem.type != WallElementType.WINDOW && elem.type != WallElementType.DOOR) return@firstOrNull false
    val (a, b) = elementEnds(room, elem) ?: return@firstOrNull false
    val normal = RoomGeometry.outwardNormal(room.vertices, elem.wallIndex)
    val half = room.thicknessForWall(elem.wallIndex) / 2.0
    fun middle(p: Point2D) = transform.worldToScreen(Point2D(p.xMm + normal.xMm * half, p.yMm + normal.yMm * half))
    pointToSegmentDistance(position, middle(a), middle(b)) <= half * transform.scale
}

/** Place of the symbol of an outlet: inside the room, further from the wall when another one is in the way. */
private fun Density.outletCenter(room: Room, elem: WallElement, normal: Point2D, row: Int, transform: PlanTransform): Offset? {
    val (a, b) = elementEnds(room, elem) ?: return null
    val onWall = (transform.worldToScreen(a) + transform.worldToScreen(b)) / 2f
    return onWall - transform.worldDirToScreen(normal.xMm, normal.yMm) * (OUTLET_SPACING.toPx() * (row + 0.6f))
}

private fun hitTest(
    room: Room,
    transform: PlanTransform,
    position: Offset,
    radius: Float,
    density: Density,
    cache: RoomDrawCache
): RoomHit? {
    room.interiorElements.firstOrNull {
        val reach = max(radius, it.widthMm / 2f * transform.scale)
        (transform.worldToScreen(it.center) - position).getDistance() <= reach
    }?.let { return RoomHit.Pillar(it) }

    fun <T> nearest(items: List<Pair<T, Float>>) = items.filter { it.second <= radius }.minByOrNull { it.second }
    val corners = room.vertices.map(transform::worldToScreen)
    val corner = nearest(corners.mapIndexed { i, c -> i to (c - position).getDistance() })
    val wall = nearest(corners.mapIndexed { i, c -> i to pointToSegmentDistance(position, c, corners[(i + 1) % corners.size]) })
    val element = nearest(
        room.wallElements.mapNotNull { elem ->
            if (elem.type.isOutlet) {
                val normal = RoomGeometry.outwardNormal(room.vertices, elem.wallIndex)
                val center = density.outletCenter(room, elem, normal, cache.outletRows[elem.id] ?: 0, transform)
                return@mapNotNull center?.let { elem to (it - position).getDistance() }
            }
            elementEnds(room, elem)?.let { (a, b) ->
                elem to pointToSegmentDistance(position, transform.worldToScreen(a), transform.worldToScreen(b))
            }
        }
    )

    if (corner != null && (element == null || corner.second <= element.second)) return RoomHit.Corner(corner.first)
    // Next to an element the wall itself stays reachable.
    if (element != null && (wall == null || element.second <= wall.second + radius * 0.6f)) return RoomHit.Element(element.first)
    return wall?.let { RoomHit.Wall(it.first) }
}

private fun dragBy(drag: PlanDrag, by: Point2D, snapEnabled: Boolean): PlanDrag {
    val room = drag.room
    return when (val hit = drag.hit) {
        is RoomHit.Corner -> {
            val raw = Point2D(drag.rawPoint.xMm + by.xMm, drag.rawPoint.yMm + by.yMm)
            val snap = if (snapEnabled) RoomGeometry.snapDraggedVertex(room.vertices, hit.index, raw) else VertexSnapResult(raw)
            val vertices = room.vertices.toMutableList().apply { set(hit.index, snap.point) }
            drag.copy(room = room.copy(vertices = vertices), rawPoint = raw, snap = snap)
        }
        is RoomHit.Pillar -> {
            val raw = Point2D(drag.rawPoint.xMm + by.xMm, drag.rawPoint.yMm + by.yMm)
            val pillars = room.interiorElements.map { if (it.id == hit.pillar.id) it.copy(center = raw) else it }
            drag.copy(room = room.copy(interiorElements = pillars), rawPoint = raw)
        }
        is RoomHit.Element -> {
            val elem = hit.element
            val length = RoomGeometry.wallLengthMm(room, elem.wallIndex)
            if (length < 1.0) return drag
            val a = room.vertices[elem.wallIndex]
            val b = room.vertices[(elem.wallIndex + 1) % room.vertices.size]
            val along = (by.xMm * (b.xMm - a.xMm) + by.yMm * (b.yMm - a.yMm)) / length
            val raw = drag.rawPoint.xMm + along
            val offset = raw.coerceIn(0.0, max(0.0, length - elem.widthMm)).roundToInt()
            // Waits in front of another element until the finger gets past it
            val moved = room.wallElements.firstOrNull { it.id == elem.id }?.copy(offsetFromStartMm = offset) ?: return drag
            val elements = if (RoomGeometry.hasWallElementOverlap(room.wallElements, moved)) {
                room.wallElements
            } else {
                room.wallElements.map { if (it.id == elem.id) moved else it }
            }
            drag.copy(room = room.copy(wallElements = elements), rawPoint = Point2D(raw, 0.0))
        }
        is RoomHit.Wall, is RoomHit.Dimension -> drag
    }
}

/** Rounds the dragged thing to whole centimeters without breaking snapped angles. */
private fun settle(drag: PlanDrag): Room {
    val room = drag.room
    return when (val hit = drag.hit) {
        is RoomHit.Corner -> {
            val snap = drag.snap ?: return room
            val settled = RoomMeasuring.settleDraggedVertex(room.vertices, hit.index, snap)
            room.copy(vertices = room.vertices.toMutableList().apply { set(hit.index, settled) })
        }
        is RoomHit.Element -> {
            val maxOffset = max(0, RoomGeometry.wallLengthMm(room, hit.element.wallIndex).roundToInt() - hit.element.widthMm)
            room.copy(
                wallElements = room.wallElements.map {
                    if (it.id == hit.element.id) {
                        it.copy(offsetFromStartMm = ((it.offsetFromStartMm / 10.0).roundToInt() * 10).coerceIn(0, maxOffset))
                    } else {
                        it
                    }
                }
            )
        }
        is RoomHit.Pillar, is RoomHit.Wall, is RoomHit.Dimension -> room
    }
}

/** Wall element drawn through the thickness of its wall. */
private fun DrawScope.drawWallElement(
    room: Room,
    elem: WallElement,
    normal: Point2D,
    transform: PlanTransform,
    openingColor: Color,
    path: Path
) {
    val (p1, p2) = elementEnds(room, elem) ?: return
    val halfThickness = room.thicknessForWall(elem.wallIndex) / 2.0
    val thicknessPx = max(6f, room.thicknessForWall(elem.wallIndex) * transform.scale)
    fun out(p: Point2D, mm: Double) = transform.worldToScreen(Point2D(p.xMm + normal.xMm * mm, p.yMm + normal.yMm * mm))
    val middle1 = out(p1, halfThickness)
    val middle2 = out(p2, halfThickness)
    when (elem.type) {
        WallElementType.DOOR -> {
            // Opening through the whole wall and the swing of the door
            drawLine(openingColor, middle1, middle2, strokeWidth = thicknessPx + 3f)
            if (elem.doorSwing == DoorSwing.SLIDING) {
                drawLine(DoorColor, middle1, middle2, strokeWidth = 5f)
                return
            }
            val hingeAtEnd = elem.doorSwing == DoorSwing.INWARD_RIGHT || elem.doorSwing == DoorSwing.OUTWARD_RIGHT
            val inward = elem.doorSwing == DoorSwing.INWARD_LEFT || elem.doorSwing == DoorSwing.INWARD_RIGHT
            val hingeMm = if (hingeAtEnd) p2 else p1
            val hinge = transform.worldToScreen(hingeMm)
            val latch = transform.worldToScreen(if (hingeAtEnd) p1 else p2)
            val leaf = out(hingeMm, if (inward) -elem.widthMm.toDouble() else elem.widthMm.toDouble())
            drawLine(DoorColor, hinge, leaf, strokeWidth = 4f)
            val radius = elem.widthMm * transform.scale
            val startAngle = Math.toDegrees(atan2((latch.y - hinge.y).toDouble(), (latch.x - hinge.x).toDouble())).toFloat()
            val leafAngle = Math.toDegrees(atan2((leaf.y - hinge.y).toDouble(), (leaf.x - hinge.x).toDouble())).toFloat()
            var sweep = leafAngle - startAngle
            while (sweep > 180f) sweep -= 360f
            while (sweep < -180f) sweep += 360f
            drawArc(
                color = DoorColor.copy(alpha = 0.7f),
                startAngle = startAngle,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(hinge.x - radius, hinge.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = 3f)
            )
        }
        WallElementType.WINDOW -> {
            drawLine(openingColor, middle1, middle2, strokeWidth = thicknessPx + 3f)
            drawLine(Color(0xFF0284C7), middle1, middle2, strokeWidth = 6f)
        }
        WallElementType.RADIATOR ->
            drawLine(Color(0xFFD97706), transform.worldToScreen(p1), transform.worldToScreen(p2), strokeWidth = 10f)
        WallElementType.NICHE -> {
            val depth = max(100, elem.depthMm).toDouble()
            path.rewind()
            transform.worldToScreen(p1).let { path.moveTo(it.x, it.y) }
            out(p1, depth).let { path.lineTo(it.x, it.y) }
            out(p2, depth).let { path.lineTo(it.x, it.y) }
            transform.worldToScreen(p2).let { path.lineTo(it.x, it.y) }
            drawPath(path, color = Color(0xFF7C3AED), style = Stroke(width = 4f))
        }
        WallElementType.CUSTOM -> drawLine(Color(0xFF9333EA), middle1, middle2, strokeWidth = 8f)
        // Drawn above everything else as symbols of a fixed size
        else -> Unit
    }
}

/** Dimension line along the wall with extension lines and 45° ticks. */
private fun DrawScope.drawDimensionLine(a: Offset, b: Offset, outward: Offset, color: Color) {
    val distance = DIMENSION_DISTANCE.toPx()
    val gap = 6.dp.toPx()
    val extension = color.copy(alpha = 0.55f)
    val aDim = a + outward * distance
    val bDim = b + outward * distance
    drawLine(extension, a + outward * gap, a + outward * (distance + gap), strokeWidth = 1.dp.toPx())
    drawLine(extension, b + outward * gap, b + outward * (distance + gap), strokeWidth = 1.dp.toPx())
    drawLine(color, aDim, bDim, strokeWidth = 1.5.dp.toPx())
    val along = (b - a) / max(1f, (b - a).getDistance())
    val tick = (along + outward) * (4.dp.toPx() * 0.707f)
    drawLine(color, aDim - tick, aDim + tick, strokeWidth = 1.8.dp.toPx())
    drawLine(color, bDim - tick, bDim + tick, strokeWidth = 1.8.dp.toPx())
}

private fun DrawScope.drawPill(
    text: String,
    center: Offset,
    height: Float,
    paint: Paint,
    fill: Color,
    textColor: Color,
    border: Color? = null
) {
    val width = paint.measureText(text) + PILL_PADDING.toPx()
    val topLeft = Offset(center.x - width / 2f, center.y - height / 2f)
    val radius = CornerRadius(height / 2f, height / 2f)
    drawRoundRect(fill, topLeft, Size(width, height), radius)
    if (border != null) drawRoundRect(border, topLeft, Size(width, height), radius, style = Stroke(width = 1.4.dp.toPx()))
    val previousColor = paint.color
    paint.color = textColor.toArgb()
    drawContext.canvas.nativeCanvas.drawText(text, center.x, center.y - (paint.descent() + paint.ascent()) / 2f, paint)
    paint.color = previousColor
}

private fun DrawScope.drawPillar(pillar: InteriorElement, transform: PlanTransform, paint: Paint, path: Path) {
    val center = transform.worldToScreen(pillar.center)
    val top: Float
    if (pillar.shape == PillarShape.CIRCULAR) {
        val radius = max(7.dp.toPx(), pillar.widthMm / 2f * transform.scale)
        drawCircle(PillarColor, radius = radius, center = center)
        top = center.y - radius
    } else {
        val rad = Math.toRadians(pillar.rotationDeg)
        val hw = pillar.widthMm / 2.0
        val hd = pillar.depthMm / 2.0
        var minY = Float.MAX_VALUE
        path.rewind()
        for (k in 0 until 4) {
            val x = if (k == 0 || k == 3) -hw else hw
            val y = if (k < 2) -hd else hd
            val corner = transform.worldToScreen(
                Point2D(pillar.center.xMm + x * cos(rad) - y * sin(rad), pillar.center.yMm + x * sin(rad) + y * cos(rad))
            )
            if (k == 0) path.moveTo(corner.x, corner.y) else path.lineTo(corner.x, corner.y)
            minY = min(minY, corner.y)
        }
        path.close()
        drawPath(path, color = PillarColor)
        drawPath(path, color = Color(0xFF1E293B), style = Stroke(width = 1.5.dp.toPx()))
        top = minY
    }
    drawContext.canvas.nativeCanvas.drawText(pillar.label, center.x, top - 4.dp.toPx(), paint)
}

/** Distances to both corners while a door or window is being dragged. */
private fun DrawScope.drawElementDistances(room: Room, elem: WallElement, transform: PlanTransform, unit: DisplayUnit, paint: Paint) {
    val a = transform.worldToScreen(room.vertices[elem.wallIndex])
    val b = transform.worldToScreen(room.vertices[(elem.wallIndex + 1) % room.vertices.size])
    val normal = RoomGeometry.outwardNormal(room.vertices, elem.wallIndex)
    val rest = RoomGeometry.wallLengthMm(room, elem.wallIndex) - elem.offsetFromStartMm - elem.widthMm
    val parts = if (elem.type.isOutlet) {
        // Outlets are measured to their centre.
        listOf(elem.centerOffsetMm.toDouble(), max(0.0, rest + elem.widthMm / 2.0))
    } else {
        listOf(elem.offsetFromStartMm.toDouble(), elem.widthMm.toDouble(), max(0.0, rest))
    }
    // Read from left to right on the screen, whichever way the wall runs
    val ordered = if (a.x <= b.x) parts else parts.reversed()
    drawPill(
        text = ordered.joinToString("  |  ") { RoomGeometry.formatLength(it, unit) },
        center = (a + b) / 2f - transform.worldDirToScreen(normal.xMm, normal.yMm) * 24.dp.toPx(),
        height = SMALL_PILL_HEIGHT.toPx(),
        paint = paint,
        fill = Color(0xFF0F172A),
        textColor = Color.White
    )
}

private fun DrawScope.drawSnapGuides(
    snap: VertexSnapResult,
    transform: PlanTransform,
    unit: DisplayUnit,
    paint: Paint,
    dash: PathEffect
) {
    snap.guideLines.forEach { (from, to) ->
        drawLine(
            color = Color(0xFF00C2A8),
            start = transform.worldToScreen(from),
            end = transform.worldToScreen(to),
            strokeWidth = 2.dp.toPx(),
            pathEffect = dash
        )
    }
    val label = listOfNotNull(
        "90°".takeIf { snap.snappedRightAngle },
        snap.matchedWallLengthMm?.let { "= ${RoomGeometry.formatLength(it, unit)}" }
    ).joinToString(" • ")
    if (label.isEmpty()) return
    drawPill(
        text = label,
        center = transform.worldToScreen(snap.point) - Offset(0f, 30.dp.toPx()),
        height = SMALL_PILL_HEIGHT.toPx(),
        paint = paint,
        fill = Color(0xFF00796B),
        textColor = Color.White
    )
}

/**
 * Values the canvas needs on every frame. The part derived from the room is rebuilt only when a new
 * room instance is drawn, the places of the wall lengths when the room or the view changes.
 * Touched from draw code and from the tap handler, which needs to know where the lengths were drawn.
 */
private class RoomDrawCache {
    private var room: Room? = null
    private var unit: DisplayUnit? = null
    private var numbered = false
    private var pillTransform: PlanTransform? = null
    private var pillPriorityWall: Int? = null

    var outerVertices: List<Point2D> = emptyList()
        private set
    var normals: List<Point2D> = emptyList()
        private set
    var elementsByWall: List<List<WallElement>> = emptyList()
        private set
    var wallLabels: List<String> = emptyList()
        private set
    var diagonalLabels: List<String> = emptyList()
        private set

    private var outletSpacingMm = 0.0

    /** Row of the symbol of every outlet, see [Outlets.symbolRows]. */
    var outletRows: Map<String, Int> = emptyMap()
        private set

    /** Place of the length of every wall, null for a wall without length. */
    var pills: List<LabelBox?> = emptyList()
        private set

    fun ensure(target: Room, displayUnit: DisplayUnit, numbered: Boolean) {
        if (room === target && unit == displayUnit && this.numbered == numbered) return
        val vertices = target.vertices
        val n = vertices.size
        outerVertices = RoomGeometry.miteredOuterVertices(vertices, target)
        normals = List(n) { RoomGeometry.outwardNormal(vertices, it) }
        val byWall = target.wallElements.groupBy { it.wallIndex }
        elementsByWall = List(n) { byWall[it].orEmpty() }
        wallLabels = List(n) {
            val length = RoomGeometry.formatLength(RoomGeometry.wallLengthMm(target, it), displayUnit)
            if (numbered) "${it + 1}: $length" else length
        }
        diagonalLabels = if (n == 4) {
            List(2) { RoomGeometry.formatLength(RoomGeometry.distanceMm(vertices[it], vertices[it + 2]), displayUnit) }
        } else {
            emptyList()
        }
        room = target
        outletSpacingMm = 0.0
        unit = displayUnit
        this.numbered = numbered
        pillTransform = null
    }

    /** [spacingMm] changes with every step of a pinch, so it is rounded up to whole 5 cm. */
    fun ensureOutletRows(spacingMm: Float) {
        val rounded = ceil(spacingMm / 50.0) * 50.0
        if (rounded == outletSpacingMm) return
        outletSpacingMm = rounded
        outletRows = elementsByWall.fold(emptyMap()) { rows, onWall -> rows + Outlets.symbolRows(onWall, rounded) }
    }

    /** The length of [priorityWall] and of long walls keeps its place, the others give way to them. */
    fun ensurePills(target: Room, transform: PlanTransform, priorityWall: Int?, canvasWidth: Float, density: Density, widthOf: (String) -> Float) {
        if (pillTransform == transform && pillPriorityWall == priorityWall) return
        val n = target.vertices.size
        val order = (0 until n)
            .filter { RoomGeometry.wallLengthMm(target, it) >= 1.0 }
            .sortedWith(compareBy({ it != priorityWall }, { -RoomGeometry.wallLengthMm(target, it) }))
        val placed = with(density) {
            val boxes = order.map { i ->
                val outward = transform.worldDirToScreen(normals[i].xMm, normals[i].yMm)
                val middle = (transform.worldToScreen(target.vertices[i]) + transform.worldToScreen(target.vertices[(i + 1) % n])) / 2f +
                    outward * DIMENSION_DISTANCE.toPx()
                val width = widthOf(wallLabels[i])
                // A long label at the edge moves inwards; a wall outside the canvas keeps its own out of sight.
                val x = if (middle.x in 0f..canvasWidth && width < canvasWidth) middle.x.coerceIn(width / 2f, canvasWidth - width / 2f) else middle.x
                LabelBox(x, middle.y, width, PILL_HEIGHT.toPx(), outward.x, outward.y)
            }
            LabelLayout.arrange(boxes, gap = 2.dp.toPx())
        }
        pills = List(n) { i -> placed.getOrNull(order.indexOf(i)) }
        pillTransform = transform
        pillPriorityWall = priorityWall
    }

    /** Wall whose length was drawn at [position], with a touch area of at least the given half sizes. */
    fun pillAt(position: Offset, minHalfWidth: Float, halfHeight: Float): Int? = pills.indices
        .filter { i ->
            val box = pills[i] ?: return@filter false
            abs(position.x - box.centerX) <= max(minHalfWidth, box.width / 2f) && abs(position.y - box.centerY) <= halfHeight
        }
        .minByOrNull { i -> pills[i]?.let { hypot(position.x - it.centerX, position.y - it.centerY) } ?: Float.MAX_VALUE }
}
