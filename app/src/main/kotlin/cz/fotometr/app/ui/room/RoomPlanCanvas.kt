package cz.fotometr.app.ui.room

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.fotometr.app.domain.geometry.LabelLayout
import cz.fotometr.app.domain.geometry.RoomEditing
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.VertexSnapResult
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.ui.common.PlanColors
import cz.fotometr.app.ui.common.PlanFit
import cz.fotometr.app.ui.common.PlanTransform
import cz.fotometr.app.ui.common.PlanView
import cz.fotometr.app.ui.common.detectPlanGestures
import cz.fotometr.app.ui.common.drawDimensionLine
import cz.fotometr.app.ui.common.drawPill
import cz.fotometr.app.ui.common.drawPillar
import cz.fotometr.app.ui.common.drawWallElement
import cz.fotometr.app.ui.common.drawWallLine
import cz.fotometr.app.ui.common.elementEnds
import cz.fotometr.app.ui.common.pillBox
import cz.fotometr.app.ui.common.planTextPaint
import cz.fotometr.app.ui.common.pointToSegmentDistance
import kotlin.math.max
import kotlin.math.roundToInt

/** What a finger hit in the room plan. */
sealed interface RoomHit {
    data class Pillar(val pillar: InteriorElement) : RoomHit
    data class Corner(val index: Int) : RoomHit
    data class Element(val element: WallElement) : RoomHit
    data class Wall(val index: Int) : RoomHit
}

/** Room being changed by the finger. It is not saved until the finger is lifted. */
private data class RoomDragState(
    val hit: RoomHit,
    val room: Room,
    /** Finger position in the plan, or distance along the wall for wall elements. No snapping. */
    val rawPoint: Point2D,
    val snap: VertexSnapResult? = null
)

private val HIT_RADIUS = 32.dp

/** Interactive 2D plan of one room: tap to select, drag corners, pillars and wall elements. */
@Composable
fun RoomPlanCanvas(
    room: Room,
    displayUnit: DisplayUnit,
    view: PlanView,
    onViewChange: (PlanView) -> Unit,
    snapEnabled: Boolean,
    highlightedWall: Int?,
    measuredWalls: Set<Int>,
    editable: Boolean,
    onHit: (RoomHit) -> Unit,
    onRoomChange: (Room) -> Unit,
    modifier: Modifier = Modifier
) {
    var drag by remember { mutableStateOf<RoomDragState?>(null) }
    val density = LocalDensity.current

    val latestRoom by rememberUpdatedState(room)
    val latestView by rememberUpdatedState(view)
    val latestSnapEnabled by rememberUpdatedState(snapEnabled)
    val latestEditable by rememberUpdatedState(editable)
    val latestOnViewChange by rememberUpdatedState(onViewChange)
    val latestOnHit by rememberUpdatedState(onHit)
    val latestOnRoomChange by rememberUpdatedState(onRoomChange)

    val colors = MaterialTheme.colorScheme
    val floorFill = colors.primaryContainer.copy(alpha = 0.28f)

    Canvas(
        modifier = modifier.pointerInput(Unit) {
            val hitRadius = HIT_RADIUS.toPx()
            detectPlanGestures(
                onTap = { position ->
                    val current = latestRoom
                    val hit = hitTest(current, transformOf(current, latestView, size, density), position, hitRadius)
                    if (hit != null) latestOnHit(hit)
                },
                onDragStart = { position ->
                    val current = latestRoom
                    val hit = if (latestEditable) {
                        hitTest(current, transformOf(current, latestView, size, density), position, hitRadius)
                    } else {
                        null
                    }
                    drag = when (hit) {
                        is RoomHit.Pillar -> RoomDragState(hit, current, hit.pillar.center)
                        is RoomHit.Corner -> RoomDragState(hit, current, current.vertices[hit.index])
                        is RoomHit.Element -> RoomDragState(hit, current, Point2D(hit.element.offsetFromStartMm.toDouble(), 0.0))
                        is RoomHit.Wall, null -> null
                    }
                },
                onDrag = { delta ->
                    val state = drag
                    if (state == null) {
                        latestOnViewChange(latestView.copy(pan = latestView.pan + delta))
                    } else {
                        // The view stays fitted to the saved room, so it does not jump under the finger.
                        val by = transformOf(latestRoom, latestView, size, density).screenDeltaToWorld(delta)
                        drag = dragBy(state, by, latestSnapEnabled)
                    }
                },
                onDragEnd = {
                    drag?.let { state ->
                        val settled = settle(state)
                        if (!latestView.isDefault) {
                            latestOnViewChange(latestView.keptFor(fitOf(latestRoom, size, density), fitOf(settled, size, density)))
                        }
                        latestOnRoomChange(settled)
                    }
                    drag = null
                },
                onDragCancel = { drag = null },
                onTransform = { centroid, pan, zoom, rotation ->
                    latestOnViewChange(latestView.transformBy(centroid, pan, zoom, rotation, size))
                }
            )
        }
    ) {
        val shown = drag?.room ?: room
        if (shown.vertices.size < 3) return@Canvas
        val transform = transformOf(room, view, IntSize(size.width.toInt(), size.height.toInt()), this)

        val floor = Path().apply {
            shown.vertices.forEachIndexed { i, p ->
                val s = transform.worldToScreen(p)
                if (i == 0) moveTo(s.x, s.y) else lineTo(s.x, s.y)
            }
            close()
        }
        drawPath(floor, color = floorFill)

        val draggedElementId = (drag?.hit as? RoomHit.Element)?.element?.id
        for (i in shown.vertices.indices) {
            val wallColor = when (i) {
                highlightedWall -> colors.primary
                in measuredWalls -> colors.secondary
                else -> colors.onBackground
            }
            drawWallLine(shown, i, transform, wallColor)
        }
        shown.wallElements.forEach { drawWallElement(shown, it, transform, gapColor = colors.surface) }
        shown.interiorElements.forEach { drawPillar(it, transform, colors.onSurfaceVariant) }
        drawWallDimensions(
            room = shown,
            transform = transform,
            unit = displayUnit,
            highlightedWall = highlightedWall,
            measuredWalls = measuredWalls,
            line = colors.outline,
            fill = colors.surface,
            text = colors.onSurface,
            highlight = colors.primary,
            onHighlight = colors.onPrimary,
            measured = colors.secondaryContainer,
            onMeasured = colors.onSecondaryContainer
        )
        shown.wallElements.firstOrNull { it.id == draggedElementId }?.let {
            drawElementDistances(shown, it, transform, displayUnit)
        }
        drag?.snap?.let { drawSnapGuides(it, transform, displayUnit) }

        val draggedCorner = (drag?.hit as? RoomHit.Corner)?.index
        shown.vertices.forEachIndexed { i, p ->
            val center = transform.worldToScreen(p)
            val dragged = i == draggedCorner
            drawCircle(colors.surface, radius = (if (dragged) 9 else 6).dp.toPx(), center = center)
            drawCircle(
                if (dragged) PlanColors.Radiator else colors.primary,
                radius = (if (dragged) 7 else 4.5f).toFloat().dp.toPx(),
                center = center
            )
        }
    }
}

private fun fitOf(room: Room, size: IntSize, density: Density): PlanFit = PlanFit(
    box = RoomGeometry.boundingBox(room.vertices),
    size = size,
    paddingPx = with(density) { 78.dp.toPx() }.coerceAtMost(minOf(size.width, size.height) * 0.28f),
    minWorldMm = 500.0
)

private fun transformOf(room: Room, view: PlanView, size: IntSize, density: Density): PlanTransform =
    view.transformFor(fitOf(room, size, density))

private fun hitTest(room: Room, transform: PlanTransform, position: Offset, radius: Float): RoomHit? {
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
            elementEnds(room, elem, transform)?.let { (a, b) -> elem to pointToSegmentDistance(position, a, b) }
        }
    )

    if (corner != null && (element == null || corner.second <= element.second)) return RoomHit.Corner(corner.first)
    // Next to an element the wall itself stays reachable.
    if (element != null && (wall == null || element.second <= wall.second + radius * 0.6f)) return RoomHit.Element(element.first)
    return wall?.let { RoomHit.Wall(it.first) }
}

private fun dragBy(state: RoomDragState, by: Point2D, snapEnabled: Boolean): RoomDragState {
    val room = state.room
    return when (val hit = state.hit) {
        is RoomHit.Corner -> {
            val raw = Point2D(state.rawPoint.xMm + by.xMm, state.rawPoint.yMm + by.yMm)
            val snap = if (snapEnabled) RoomGeometry.snapDraggedVertex(room.vertices, hit.index, raw) else VertexSnapResult(raw)
            val vertices = room.vertices.toMutableList().apply { set(hit.index, snap.point) }
            state.copy(room = room.copy(vertices = vertices), rawPoint = raw, snap = snap)
        }
        is RoomHit.Pillar -> {
            val raw = Point2D(state.rawPoint.xMm + by.xMm, state.rawPoint.yMm + by.yMm)
            val pillars = room.interiorElements.map { if (it.id == hit.pillar.id) it.copy(center = raw) else it }
            state.copy(room = room.copy(interiorElements = pillars), rawPoint = raw)
        }
        is RoomHit.Element -> {
            val elem = hit.element
            val length = RoomGeometry.wallLengthMm(room, elem.wallIndex)
            if (length < 1.0) return state
            val a = room.vertices[elem.wallIndex]
            val b = room.vertices[(elem.wallIndex + 1) % room.vertices.size]
            val along = (by.xMm * (b.xMm - a.xMm) + by.yMm * (b.yMm - a.yMm)) / length
            val raw = state.rawPoint.xMm + along
            val offset = raw.coerceIn(0.0, max(0.0, length - elem.widthMm)).roundToInt()
            val elements = room.wallElements.map { if (it.id == elem.id) it.copy(offsetFromStartMm = offset) else it }
            state.copy(room = room.copy(wallElements = elements), rawPoint = Point2D(raw, 0.0))
        }
        is RoomHit.Wall -> state
    }
}

/** Rounds the dragged thing to whole centimeters without breaking snapped angles. */
private fun settle(state: RoomDragState): Room {
    val room = state.room
    return when (val hit = state.hit) {
        is RoomHit.Corner -> {
            val snap = state.snap ?: return room
            RoomEditing.moveVertex(room, hit.index, RoomEditing.settleDraggedVertex(room.vertices, hit.index, snap))
        }
        is RoomHit.Element -> {
            val elem = room.wallElements.firstOrNull { it.id == hit.element.id } ?: return room
            RoomEditing.replaceElement(room, elem.copy(offsetFromStartMm = (elem.offsetFromStartMm / 10.0).roundToInt() * 10))
        }
        is RoomHit.Pillar, is RoomHit.Wall -> room
    }
}

private fun DrawScope.drawWallDimensions(
    room: Room,
    transform: PlanTransform,
    unit: DisplayUnit,
    highlightedWall: Int?,
    measuredWalls: Set<Int>,
    line: Color,
    fill: Color,
    text: Color,
    highlight: Color,
    onHighlight: Color,
    measured: Color,
    onMeasured: Color
) {
    val paint = planTextPaint(14.sp, text)
    val distance = 28.dp.toPx()

    // The highlighted wall and long walls keep their place, labels of short walls give way.
    val walls = room.vertices.indices
        .filter { RoomGeometry.wallLengthMm(room, it) >= 1.0 }
        .sortedWith(compareBy({ it != highlightedWall }, { -RoomGeometry.wallLengthMm(room, it) }))
    val texts = walls.map { RoomGeometry.formatLength(RoomGeometry.wallLengthMm(room, it), unit) }
    val boxes = walls.mapIndexed { order, i ->
        val a = transform.worldToScreen(room.vertices[i])
        val b = transform.worldToScreen(room.vertices[(i + 1) % room.vertices.size])
        val normal = RoomGeometry.outwardNormal(room.vertices, i)
        val outward = transform.worldDirToScreen(normal.xMm, normal.yMm)
        val middle = drawDimensionLine(a, b, outward, distance, if (i == highlightedWall) highlight else line)
        pillBox(texts[order], paint, middle, outward)
    }
    LabelLayout.arrange(boxes, gap = 2.dp.toPx()).forEachIndexed { order, box ->
        when (walls[order]) {
            highlightedWall -> drawPill(texts[order], box, paint, highlight, onHighlight)
            in measuredWalls -> drawPill(texts[order], box, paint, measured, onMeasured, border = line)
            else -> drawPill(texts[order], box, paint, fill, text, border = line)
        }
    }
}

/** Distances to both corners while a door or window is being dragged. */
private fun DrawScope.drawElementDistances(room: Room, elem: WallElement, transform: PlanTransform, unit: DisplayUnit) {
    val a = transform.worldToScreen(room.vertices[elem.wallIndex])
    val b = transform.worldToScreen(room.vertices[(elem.wallIndex + 1) % room.vertices.size])
    val normal = RoomGeometry.outwardNormal(room.vertices, elem.wallIndex)
    val inward = transform.worldDirToScreen(-normal.xMm, -normal.yMm)
    val rest = RoomGeometry.wallLengthMm(room, elem.wallIndex) - elem.offsetFromStartMm - elem.widthMm
    val parts = listOf(elem.offsetFromStartMm.toDouble(), elem.widthMm.toDouble(), max(0.0, rest))
    // Read from left to right on the screen, whichever way the wall runs.
    val ordered = if (a.x <= b.x) parts else parts.reversed()
    val label = ordered.joinToString("  |  ") { RoomGeometry.formatLength(it, unit) }
    val paint = planTextPaint(12.sp, Color.White)
    drawPill(label, pillBox(label, paint, (a + b) / 2f + inward * 30.dp.toPx()), paint, Color(0xFF0F172A), Color.White)
}

private fun DrawScope.drawSnapGuides(snap: VertexSnapResult, transform: PlanTransform, unit: DisplayUnit) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f)
    snap.guideLines.forEach { (from, to) ->
        drawLine(Color(0xFF00C2A8), transform.worldToScreen(from), transform.worldToScreen(to), strokeWidth = 2.dp.toPx(), pathEffect = dash)
    }
    val label = listOfNotNull(
        "90°".takeIf { snap.snappedRightAngle },
        snap.matchedWallLengthMm?.let { "= ${RoomGeometry.formatLength(it, unit)}" }
    ).joinToString(" • ")
    if (label.isEmpty()) return
    val paint = planTextPaint(12.sp, Color.White)
    val center = transform.worldToScreen(snap.point) - Offset(0f, 34.dp.toPx())
    drawPill(label, pillBox(label, paint, center), paint, Color(0xFF00796B), Color.White)
}
