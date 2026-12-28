package cz.fotometr.app.ui.apartment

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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.ApartmentEditing
import cz.fotometr.app.domain.geometry.LabelBox
import cz.fotometr.app.domain.geometry.LabelLayout
import cz.fotometr.app.domain.geometry.RoomDrag
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.RoomTurn
import cz.fotometr.app.domain.geometry.SnapResult
import cz.fotometr.app.domain.geometry.DoorSnapMatch
import cz.fotometr.app.domain.geometry.WallLayout
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.ui.common.PlanFit
import cz.fotometr.app.ui.common.PlanTransform
import cz.fotometr.app.ui.common.PlanView
import cz.fotometr.app.ui.common.detectPlanGestures
import cz.fotometr.app.ui.common.drawCenteredText
import cz.fotometr.app.ui.common.drawDimensionLine
import cz.fotometr.app.ui.common.drawPill
import cz.fotometr.app.ui.common.drawPillar
import cz.fotometr.app.ui.common.drawWallElement
import cz.fotometr.app.ui.common.drawWallLine
import cz.fotometr.app.ui.common.pillBox
import cz.fotometr.app.ui.common.planTextPaint
import cz.fotometr.app.ui.common.pointToSegmentDistance
import kotlin.math.max

/** Room moved or turned by fingers. It is not saved until the fingers are lifted. */
private data class MovingRoom(
    val room: Room,
    val drag: RoomDrag? = null,
    val turn: RoomTurn? = null,
    val snapped: Boolean = false,
    val doorMatch: DoorSnapMatch? = null
) {
    fun withSnap(result: SnapResult): MovingRoom = copy(
        room = room.copy(
            offsetXMm = result.offsetXMm,
            offsetYMm = result.offsetYMm,
            rotationDeg = result.rotationDeg ?: room.rotationDeg
        ),
        snapped = result.snapped,
        doorMatch = result.doorMatch
    )
}

/** Interactive plan of the whole apartment: tap to select a room, drag or turn the selected one. */
@Composable
fun ApartmentPlanCanvas(
    apartment: Apartment,
    displayUnit: DisplayUnit,
    view: PlanView,
    onViewChange: (PlanView) -> Unit,
    selectedRoomId: String?,
    onSelectRoom: (String?) -> Unit,
    showDimensions: Boolean,
    onOpenRoom: (String) -> Unit,
    onPlaceRoom: (Room, DoorSnapMatch?) -> Unit,
    modifier: Modifier = Modifier
) {
    var moving by remember { mutableStateOf<MovingRoom?>(null) }
    var transforming by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    val latestApartment by rememberUpdatedState(apartment)
    val latestView by rememberUpdatedState(view)
    val latestSelectedId by rememberUpdatedState(selectedRoomId)
    val latestOnViewChange by rememberUpdatedState(onViewChange)
    val latestOnSelectRoom by rememberUpdatedState(onSelectRoom)
    val latestOnOpenRoom by rememberUpdatedState(onOpenRoom)
    val latestOnPlaceRoom by rememberUpdatedState(onPlaceRoom)

    val labelPoints = remember(apartment.rooms) {
        apartment.rooms.filter { it.vertices.size >= 3 }.associate { it.id to WallLayout.labelPoint(it.vertices) }
    }
    val doorsJoined = stringResource(R.string.doors_joined)
    val colors = MaterialTheme.colorScheme
    val selectedFill = colors.primaryContainer.copy(alpha = 0.45f)
    val roomFill = colors.surfaceVariant.copy(alpha = 0.45f)

    fun save(size: IntSize) {
        val changed = moving ?: return
        moving = null
        val before = latestApartment.rooms.firstOrNull { it.id == changed.room.id } ?: return
        if (changed.room == before) return
        val after = latestApartment.copy(rooms = latestApartment.rooms.map { if (it.id == before.id) changed.room else it })
        if (!latestView.isDefault) {
            latestOnViewChange(latestView.keptFor(fitOf(latestApartment, size, density), fitOf(after, size, density)))
        }
        latestOnPlaceRoom(changed.room, changed.doorMatch)
    }

    Canvas(
        modifier = modifier.pointerInput(Unit) {
            fun transform() = latestView.transformFor(fitOf(latestApartment, size, density))
            fun roomAt(position: Offset): Room? {
                val point = transform().screenToWorld(position)
                return latestApartment.rooms.lastOrNull { RoomGeometry.contains(RoomGeometry.roomWorldVertices(it), point) }
            }
            fun selectedRoomAt(position: Offset): Room? {
                val room = latestApartment.rooms.firstOrNull { it.id == latestSelectedId } ?: return null
                val outline = RoomGeometry.roomWorldVertices(room)
                val screen = outline.map(transform()::worldToScreen)
                val near = RoomGeometry.contains(outline, transform().screenToWorld(position)) ||
                    screen.indices.any { pointToSegmentDistance(position, screen[it], screen[(it + 1) % screen.size]) <= 28.dp.toPx() }
                return room.takeIf { near }
            }

            detectPlanGestures(
                onTap = { latestOnSelectRoom(roomAt(it)?.id) },
                onDoubleTap = { position -> roomAt(position)?.let { latestOnOpenRoom(it.id) } },
                onDragStart = { position ->
                    moving = selectedRoomAt(position)?.let { room ->
                        MovingRoom(room, drag = RoomDrag(room, latestApartment.rooms.filterNot { it.id == room.id }))
                    }
                },
                onDrag = { delta ->
                    val current = moving
                    if (current?.drag == null) {
                        latestOnViewChange(latestView.copy(pan = latestView.pan + delta))
                    } else {
                        val by = transform().screenDeltaToWorld(delta)
                        val next = current.withSnap(current.drag.moveBy(by.xMm, by.yMm))
                        if (next.snapped && !current.snapped) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        moving = next
                    }
                },
                onDragEnd = { save(size) },
                onDragCancel = { moving = null },
                onTransform = { centroid, pan, zoom, rotation ->
                    if (!transforming) {
                        transforming = true
                        moving = selectedRoomAt(centroid)?.let { MovingRoom(it, turn = RoomTurn(it)) }
                    }
                    val turned = moving
                    if (turned?.turn != null) {
                        moving = turned.copy(room = turned.turn.turnBy(rotation.toDouble()))
                        latestOnViewChange(latestView.transformBy(centroid, pan, zoom, 0f, size))
                    } else {
                        latestOnViewChange(latestView.transformBy(centroid, pan, zoom, rotation, size))
                    }
                },
                onTransformEnd = {
                    transforming = false
                    save(size)
                }
            )
        }
    ) {
        val canvasSize = IntSize(size.width.toInt(), size.height.toInt())
        // Fitted to the saved apartment, so the plan does not move under the finger.
        val transform = view.transformFor(fitOf(apartment, canvasSize, density))
        val changed = moving?.room
        val rooms = apartment.rooms
            .map { if (it.id == changed?.id) changed else it }
            .filter { it.vertices.size >= 3 }
        val shown = ApartmentEditing.repairDoorLinks(apartment.copy(rooms = rooms.map(RoomGeometry::roomInWorld)))

        shown.rooms.forEach { drawFloor(it, transform, if (it.id == selectedRoomId) selectedFill else roomFill) }
        shown.rooms.forEach { room ->
            val color = if (room.id == selectedRoomId) colors.primary else colors.onBackground
            room.vertices.indices.forEach { drawWallLine(room, it, transform, color) }
        }
        // All openings first, otherwise the wall of one room would cover a door leading there from another one.
        shown.rooms.forEach { room ->
            room.wallElements.forEach { drawWallElement(room, it, transform, gapColor = colors.surface, gapOnly = true) }
        }
        val drawnDoors = mutableSetOf<String>()
        shown.rooms.forEach { room ->
            room.wallElements.forEach { elem ->
                if (elem.linkedElementId !in drawnDoors) drawWallElement(room, elem, transform, gapColor = colors.surface)
                drawnDoors += elem.id
            }
            room.interiorElements.forEach { drawPillar(it, transform, labelColor = null) }
        }

        val nameBoxes = drawRoomNames(rooms, labelPoints, transform, displayUnit, colors.onSurface, colors.onSurfaceVariant)
        if (showDimensions) {
            val overall = drawOverallDimensions(shown, transform, displayUnit, colors.outline, colors.surface, colors.onSurface)
            shown.rooms.firstOrNull { it.id == selectedRoomId }?.let {
                drawRoomDimensions(it, transform, displayUnit, nameBoxes + overall, colors.primary, colors.onPrimary)
            }
        }
        if (moving?.doorMatch != null) {
            val paint = planTextPaint(14.sp, Color.White)
            val center = Offset(size.width / 2f, 36.dp.toPx())
            drawPill(doorsJoined, pillBox(doorsJoined, paint, center), paint, Color(0xFF00796B), Color.White)
        }
    }
}

private fun fitOf(apartment: Apartment, size: IntSize, density: Density): PlanFit = PlanFit(
    box = RoomGeometry.apartmentBoundingBox(apartment),
    size = size,
    paddingPx = with(density) { 78.dp.toPx() }.coerceAtMost(minOf(size.width, size.height) * 0.28f),
    minWorldMm = 1000.0
)

private fun DrawScope.drawFloor(room: Room, transform: PlanTransform, color: Color) {
    val path = Path().apply {
        room.vertices.forEachIndexed { i, p ->
            val s = transform.worldToScreen(p)
            if (i == 0) moveTo(s.x, s.y) else lineTo(s.x, s.y)
        }
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawRoomNames(
    rooms: List<Room>,
    labelPoints: Map<String, Point2D>,
    transform: PlanTransform,
    unit: DisplayUnit,
    nameColor: Color,
    detailColor: Color
): List<LabelBox> {
    val namePaint = planTextPaint(14.sp, nameColor)
    val detailPaint = planTextPaint(12.sp, detailColor, bold = false)
    val nameHeight = namePaint.descent() - namePaint.ascent()
    val detailHeight = detailPaint.descent() - detailPaint.ascent()

    val details = rooms.map { room ->
        val area = RoomGeometry.formatArea(RoomGeometry.netFloorAreaSqM(room))
        val text = "$area • v = ${RoomGeometry.formatLength(room.ceilingHeightMm.toDouble(), unit)}"
        val onScreen = RoomGeometry.roomWorldVertices(room).map(transform::worldToScreen)
        val width = onScreen.maxOf { it.x } - onScreen.minOf { it.x }
        // Small rooms show just the most important value.
        if (detailPaint.measureText(text) <= width * 0.8f) text else area
    }
    val boxes = rooms.mapIndexed { i, room ->
        val center = transform.worldToScreen(RoomGeometry.roomLocalToWorld(labelPoints[room.id] ?: room.vertices.first(), room))
        LabelBox(
            centerX = center.x,
            centerY = center.y,
            width = max(namePaint.measureText(room.name), detailPaint.measureText(details[i])),
            height = nameHeight + detailHeight
        )
    }
    val placed = LabelLayout.arrange(boxes, gap = 2.dp.toPx())
    placed.forEachIndexed { i, box ->
        val top = box.centerY - box.height / 2f
        drawCenteredText(rooms[i].name, box.centerX, top + nameHeight / 2f, namePaint)
        drawCenteredText(details[i], box.centerX, top + nameHeight + detailHeight / 2f, detailPaint)
    }
    return placed
}

/** Total width and length of the apartment. */
private fun DrawScope.drawOverallDimensions(
    apartment: Apartment,
    transform: PlanTransform,
    unit: DisplayUnit,
    line: Color,
    fill: Color,
    text: Color
): List<LabelBox> {
    val box = RoomGeometry.apartmentBoundingBox(apartment)
    if (box.width <= 10.0 || box.height <= 10.0) return emptyList()
    val paint = planTextPaint(13.sp, text)
    val topLeft = transform.worldToScreen(Point2D(box.minX, box.minY))
    val topRight = transform.worldToScreen(Point2D(box.maxX, box.minY))
    val bottomLeft = transform.worldToScreen(Point2D(box.minX, box.maxY))
    val distance = 40.dp.toPx()
    return listOf(
        Triple(topRight, transform.worldDirToScreen(0.0, -1.0), box.width),
        Triple(bottomLeft, transform.worldDirToScreen(-1.0, 0.0), box.height)
    ).map { (end, outward, lengthMm) ->
        val middle = drawDimensionLine(topLeft, end, outward, distance, line)
        val label = RoomGeometry.formatLength(lengthMm, unit)
        pillBox(label, paint, middle, outward).also { drawPill(label, it, paint, fill, text, border = line) }
    }
}

/** Wall lengths of the selected room only, the plan stays readable. */
private fun DrawScope.drawRoomDimensions(
    room: Room,
    transform: PlanTransform,
    unit: DisplayUnit,
    occupied: List<LabelBox>,
    fill: Color,
    text: Color
) {
    val paint = planTextPaint(12.sp, text)
    val walls = room.vertices.indices
        .filter { RoomGeometry.wallLengthMm(room, it) >= 1.0 }
        .sortedByDescending { RoomGeometry.wallLengthMm(room, it) }
    val texts = walls.map { RoomGeometry.formatLength(RoomGeometry.wallLengthMm(room, it), unit) }
    val boxes = walls.mapIndexed { order, i ->
        val a = transform.worldToScreen(room.vertices[i])
        val b = transform.worldToScreen(room.vertices[(i + 1) % room.vertices.size])
        val normal = RoomGeometry.outwardNormal(room.vertices, i)
        val outward = transform.worldDirToScreen(normal.xMm, normal.yMm)
        pillBox(texts[order], paint, (a + b) / 2f + outward * 16.dp.toPx(), outward)
    }
    LabelLayout.arrange(boxes, occupied, gap = 2.dp.toPx()).forEachIndexed { order, box ->
        drawPill(texts[order], box, paint, fill, text)
    }
}
