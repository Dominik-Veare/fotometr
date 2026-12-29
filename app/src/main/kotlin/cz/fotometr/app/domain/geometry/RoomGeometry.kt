package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.RoomPhoto
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

data class BoundingBox(
    val minX: Double,
    val minY: Double,
    val maxX: Double,
    val maxY: Double
) {
    val width: Double get() = maxX - minX
    val height: Double get() = maxY - minY
    val centerX: Double get() = (minX + maxX) / 2.0
    val centerY: Double get() = (minY + maxY) / 2.0
}

/**
 * Bounding box aligned to the dominant wall orientation across one or more rooms
 * (parallel to the longest wall of a room or shared parallel walls across rooms).
 */
data class OrientedBoundingBox(
    val topLeft: Point2D,
    val topRight: Point2D,
    val bottomLeft: Point2D,
    val widthMm: Double,
    val heightMm: Double,
    val upDirX: Double,
    val upDirY: Double,
    val leftDirX: Double,
    val leftDirY: Double,
    val angleRad: Double
)

data class ApartmentSummary(
    val roomCount: Int,
    /** Net floor area of all rooms, m2. */
    val floorAreaSqM: Double,
    /** Sum of all room perimeters (skirting-board length), mm. */
    val perimeterMm: Double,
    /** Paintable wall area of all rooms without doors and windows, m2. */
    val wallAreaSqM: Double
)

data class DoorSnapMatch(
    val movingElementId: String,
    val targetRoomId: String,
    val targetElementId: String
)

data class SnapResult(
    val offsetXMm: Double,
    val offsetYMm: Double,
    val snapped: Boolean,
    val doorMatch: DoorSnapMatch? = null,
    val rotationDeg: Double? = null
)

data class VertexSnapResult(
    val point: Point2D,
    val snappedRightAngle: Boolean = false,
    val matchedWallLengthMm: Double? = null,
    val guideLines: List<Pair<Point2D, Point2D>> = emptyList()
)

object RoomGeometry {

    private const val EPS = 1e-6
    private val ONE_ABOVE_THE_OTHER = setOf(WallElementType.RADIATOR, WallElementType.WINDOW)

    fun distanceMm(a: Point2D, b: Point2D): Double =
        hypot(b.xMm - a.xMm, b.yMm - a.yMm)

    /**
     * Returns `true` if [candidate] takes the place of another of the [elements] on the same wall.
     * A radiator under a window does not, and outlets may sit above each other, in a niche or
     * behind a radiator, just not in a door or a window.
     */
    fun hasWallElementOverlap(elements: List<WallElement>, candidate: WallElement): Boolean = elements.any { other ->
        other.id != candidate.id &&
            other.wallIndex == candidate.wallIndex &&
            candidate.offsetFromStartMm < other.offsetFromStartMm + other.widthMm &&
            other.offsetFromStartMm < candidate.offsetFromStartMm + candidate.widthMm &&
            excludeEachOther(candidate, other)
    }

    /** Whether two elements at the same distance from a corner would be in each other's way. */
    private fun excludeEachOther(a: WallElement, b: WallElement): Boolean {
        if (!a.type.isOutlet && !b.type.isOutlet) return setOf(a.type, b.type) != ONE_ABOVE_THE_OTHER
        val sameKindOrOpening = listOf(a, b).all { it.type.isOutlet || it.type == WallElementType.DOOR || it.type == WallElementType.WINDOW }
        return sameKindOrOpening && a.elevationMm < b.elevationMm + b.heightMm && b.elevationMm < a.elevationMm + a.heightMm
    }

    fun wallLengthMm(room: Room, wallIndex: Int): Double {
        val n = room.vertices.size
        if (n < 2) return 0.0
        val idx = ((wallIndex % n) + n) % n
        return distanceMm(room.vertices[idx], room.vertices[(idx + 1) % n])
    }

    fun allWallLengthsMm(room: Room): List<Double> {
        val n = room.vertices.size
        if (n < 2) return emptyList()
        return List(n) { i -> wallLengthMm(room, i) }
    }

    fun perimeterMm(room: Room): Double = allWallLengthsMm(room).sum()

    fun polygonAreaSqM(vertices: List<Point2D>): Double {
        if (vertices.size < 3) return 0.0
        return abs(signedArea2Mm2(vertices)) * 0.5 / 1_000_000.0
    }

    fun netFloorAreaSqM(room: Room): Double {
        val baseArea = polygonAreaSqM(room.vertices)
        val nichesArea = room.wallElements
            .filter { it.type == WallElementType.NICHE && it.elevationMm == 0 }
            .sumOf { it.widthMm.toDouble() * it.depthMm.toDouble() / 1_000_000.0 }
        val pillarsArea = room.interiorElements.sumOf { elem ->
            when (elem.shape) {
                PillarShape.RECTANGULAR ->
                    elem.widthMm.toDouble() * elem.depthMm.toDouble() / 1_000_000.0
                PillarShape.CIRCULAR -> {
                    val radius = elem.widthMm / 2.0
                    PI * radius * radius / 1_000_000.0
                }
            }
        }
        return max(0.0, baseArea + nichesArea - pillarsArea)
    }

    /**
     * Paintable wall area of [room] in m2: perimeter x ceiling height minus doors and windows
     * (clipped to the ceiling height).
     */
    fun wallAreaSqM(room: Room): Double {
        if (room.vertices.size < 3) return 0.0
        val gross = perimeterMm(room) * room.ceilingHeightMm
        val openings = room.wallElements
            .filter { it.type == WallElementType.DOOR || it.type == WallElementType.WINDOW }
            .sumOf { elem ->
                val top = min(elem.elevationMm + elem.heightMm, room.ceilingHeightMm)
                val visibleHeight = max(0, top - max(0, elem.elevationMm))
                elem.widthMm.toDouble() * visibleHeight
            }
        return max(0.0, gross - openings) / 1_000_000.0
    }

    /** Totals over all rooms of [apartment]. */
    fun apartmentSummary(apartment: Apartment): ApartmentSummary = ApartmentSummary(
        roomCount = apartment.rooms.size,
        floorAreaSqM = apartment.rooms.sumOf { netFloorAreaSqM(it) },
        perimeterMm = apartment.rooms.sumOf { perimeterMm(it) },
        wallAreaSqM = apartment.rooms.sumOf { wallAreaSqM(it) }
    )

    /**
     * Lengths of the two diagonals of a four-cornered room (corner 0-2 and corner 1-3), or
     * `null` for any other shape. Equal diagonals + equal opposite walls = a true rectangle.
     */
    fun diagonalsMm(room: Room): Pair<Double, Double>? {
        if (room.vertices.size != 4) return null
        return distanceMm(room.vertices[0], room.vertices[2]) to distanceMm(room.vertices[1], room.vertices[3])
    }

    /**
     * Scales the floor plan of [room] by [factor] (walls, wall elements along the walls, pillars).
     * Heights are left alone. Used to correct an AR scan against one tape-measured wall.
     */
    fun scaleRoom(room: Room, factor: Double): Room {
        if (factor <= 0.0 || abs(factor - 1.0) < 1e-9) return room
        val scaled = room.copy(
            vertices = room.vertices.map { Point2D(it.xMm * factor, it.yMm * factor) },
            wallElements = room.wallElements.map { elem ->
                if (elem.type.isOutlet) {
                    // The frame has a fixed size, only its centre moves.
                    elem.copy(offsetFromStartMm = (elem.centerOffsetMm * factor).roundToInt() - elem.widthMm / 2)
                } else {
                    elem.copy(
                        offsetFromStartMm = (elem.offsetFromStartMm * factor).roundToInt(),
                        widthMm = max(1, (elem.widthMm * factor).roundToInt())
                    )
                }
            },
            interiorElements = room.interiorElements.map { elem ->
                elem.copy(center = Point2D(elem.center.xMm * factor, elem.center.yMm * factor))
            }
        )
        return fitWallElementsToWalls(scaled)
    }

    /**
     * Corrects an AR-scanned room so that wall [wallIndex] is exactly [measuredLengthMm] long,
     * scaling the whole plan by the same ratio. Returns `null` when the correction is implausible
     * (more than +-[MAX_CALIBRATION_DEVIATION], i.e. the wrong wall or a typo).
     */
    fun calibrateRoomToWall(room: Room, wallIndex: Int, measuredLengthMm: Double): Room? {
        if (room.vertices.size < 3 || wallIndex !in room.vertices.indices) return null
        val current = wallLengthMm(room, wallIndex)
        if (current < 1.0 || measuredLengthMm < 1.0) return null
        val factor = measuredLengthMm / current
        if (abs(factor - 1.0) > MAX_CALIBRATION_DEVIATION) return null
        return scaleRoom(room, factor)
    }

    /** Largest accepted AR correction: 15 %. */
    const val MAX_CALIBRATION_DEVIATION = 0.15

    /**
     * Independent copy of [room]: new ids for the room and all its elements, shared-door links
     * and the photos dropped (they belong to the original).
     */
    fun duplicateRoom(room: Room, newName: String): Room = room.copy(
        id = java.util.UUID.randomUUID().toString(),
        name = newName,
        wallElements = room.wallElements.map {
            it.copy(id = java.util.UUID.randomUUID().toString(), linkedElementId = null)
        },
        interiorElements = room.interiorElements.map { it.copy(id = java.util.UUID.randomUUID().toString()) },
        photos = emptyList()
    )

    /**
     * In screen/plan coordinates (+X right, +Y down), a positive shoelace sum corresponds
     * to a clockwise polygon winding.
     */
    fun isClockwise(vertices: List<Point2D>): Boolean = signedArea2Mm2(vertices) > 0.0

    /** Distance of a wall element from the left corner of its wall as seen from inside the room. */
    fun leftDistanceMm(room: Room, element: WallElement): Int {
        val offset = if (isClockwise(room.vertices)) {
            element.offsetFromStartMm
        } else {
            wallLengthMm(room, element.wallIndex).roundToInt() - element.offsetFromStartMm - element.widthMm
        }
        return offset.coerceAtLeast(0)
    }

    fun outwardNormal(vertices: List<Point2D>, wallIndex: Int): Point2D {
        val n = vertices.size
        if (n < 2) return Point2D(0.0, 0.0)
        val idx = ((wallIndex % n) + n) % n
        val a = vertices[idx]
        val b = vertices[(idx + 1) % n]
        val dx = b.xMm - a.xMm
        val dy = b.yMm - a.yMm
        val len = hypot(dx, dy)
        if (len < EPS) return Point2D(0.0, 0.0)
        val ux = dx / len
        val uy = dy / len
        return if (isClockwise(vertices)) {
            Point2D(uy, -ux)
        } else {
            Point2D(-uy, ux)
        }
    }

    /**
     * Aligns near-horizontal/near-vertical or near-90° sequential edges to exact 90°
     * while keeping edge lengths close to original and closing the polygon cleanly.
     */
    fun autoOrthogonalize(vertices: List<Point2D>, toleranceDeg: Double = 5.0): List<Point2D> {
        val n = vertices.size
        if (n < 3) return vertices

        val tolRad = Math.toRadians(toleranceDeg)
        val halfPi = PI / 2.0

        val rawLengths = DoubleArray(n)
        val rawAngles = DoubleArray(n)
        var longestIdx = 0
        for (i in 0 until n) {
            val a = vertices[i]
            val b = vertices[(i + 1) % n]
            val dx = b.xMm - a.xMm
            val dy = b.yMm - a.yMm
            rawLengths[i] = hypot(dx, dy)
            rawAngles[i] = atan2(dy, dx)
            if (rawLengths[i] > rawLengths[longestIdx]) {
                longestIdx = i
            }
        }

        // Prefer axis-aligned reference (0 rad) if any edge is within tolerance of a cardinal axis.
        val hasAxisAlignedEdge = (0 until n).any { i ->
            rawLengths[i] > EPS && abs(angleDiffToNearestQuarterTurn(rawAngles[i], 0.0)) <= tolRad
        }
        val baseAngle = if (hasAxisAlignedEdge) {
            0.0
        } else {
            val a = rawAngles[longestIdx]
            a - round(a / halfPi) * halfPi
        }

        // Compute edge displacements in the baseAngle-aligned local frame so snapped edges
        // are strictly horizontal or vertical.
        val localDx = DoubleArray(n)
        val localDy = DoubleArray(n)
        var anySnapped = false
        for (i in 0 until n) {
            val len = rawLengths[i]
            if (len < EPS) continue
            val relAngle = rawAngles[i] - baseAngle
            val nearestCardinal = round(relAngle / halfPi) * halfPi
            val diff = normalizeAngle(relAngle - nearestCardinal)
            val finalRelAngle = if (abs(diff) <= tolRad) {
                anySnapped = true
                nearestCardinal
            } else {
                relAngle
            }
            val c = cos(finalRelAngle)
            val s = sin(finalRelAngle)
            localDx[i] = if (abs(c) < 1e-12) 0.0 else len * c
            localDy[i] = if (abs(s) < 1e-12) 0.0 else len * s
        }

        if (!anySnapped) return vertices

        // Distribute closure residuals proportionally along edges that actually contribute
        // to each axis, preserving exact 0°/90° orientations on snapped edges.
        val errX = localDx.sum()
        val weightX = localDx.sumOf { abs(it) }
        if (weightX > EPS && abs(errX) > EPS) {
            for (i in 0 until n) {
                val w = abs(localDx[i])
                if (w > EPS) {
                    localDx[i] -= errX * (w / weightX)
                }
            }
        }

        val errY = localDy.sum()
        val weightY = localDy.sumOf { abs(it) }
        if (weightY > EPS && abs(errY) > EPS) {
            for (i in 0 until n) {
                val w = abs(localDy[i])
                if (w > EPS) {
                    localDy[i] -= errY * (w / weightY)
                }
            }
        }

        val cosB = cos(baseAngle)
        val sinB = sin(baseAngle)
        val result = ArrayList<Point2D>(n)
        var curX = vertices[0].xMm
        var curY = vertices[0].yMm
        result.add(Point2D(curX, curY))
        for (i in 0 until n - 1) {
            val wx = localDx[i] * cosB - localDy[i] * sinB
            val wy = localDx[i] * sinB + localDy[i] * cosB
            curX += wx
            curY += wy
            result.add(Point2D(curX, curY))
        }
        return result
    }

    /**
     * Updates the length of [wallIndex] to [newLengthMm].
     * When adjacent edges are orthogonal (within ±5° of 90°), propagates the displacement
     * across connected perpendicular edges until a parallel edge absorbs the delta, keeping
     * rectangles, L-shapes, and T-shapes orthogonal.
     */
    fun updateWallLength(room: Room, wallIndex: Int, newLengthMm: Double): Room {
        val n = room.vertices.size
        if (n < 3 || newLengthMm <= 1.0) return room
        val idx = ((wallIndex % n) + n) % n
        val nextIdx = (idx + 1) % n

        val start = room.vertices[idx]
        val end = room.vertices[nextIdx]
        val currentLen = distanceMm(start, end)
        if (currentLen < EPS) return room

        val ux = (end.xMm - start.xMm) / currentLen
        val uy = (end.yMm - start.yMm) / currentLen
        val delta = newLengthMm - currentLen
        if (abs(delta) < EPS) return room

        // Prefer moving the end of the wall. If that would flip or collapse the wall that has to
        // absorb the change (e.g. lengthening an L-shape arm past its notch), move the start
        // side instead. If neither gives a sound polygon, leave the room untouched.
        val updatedVertices = sequenceOf(true, false)
            .map { moveEnd -> propagateWallLengthChange(room.vertices, idx, ux * delta, uy * delta, moveEnd) }
            .firstOrNull { candidate -> isShapePreservingEdit(room.vertices, candidate) }
            ?: return room

        return fitWallElementsToWalls(room.copy(vertices = updatedVertices))
    }

    /**
     * Shifts one end of wall [idx] by `(shiftX, shiftY)` and carries the shift along the chain of
     * walls perpendicular (±5°) to it, until a non-perpendicular wall absorbs the change.
     * [moveEnd] = true moves the end vertex and walks forward; false moves the start vertex by the
     * opposite shift and walks backward.
     */
    private fun propagateWallLengthChange(
        vertices: List<Point2D>,
        idx: Int,
        shiftX: Double,
        shiftY: Double,
        moveEnd: Boolean
    ): List<Point2D> {
        val n = vertices.size
        val nextIdx = (idx + 1) % n
        val wallLen = distanceMm(vertices[idx], vertices[nextIdx])
        val ux = (vertices[nextIdx].xMm - vertices[idx].xMm) / wallLen
        val uy = (vertices[nextIdx].yMm - vertices[idx].yMm) / wallLen
        val orthoSinTol = sin(Math.toRadians(5.0))
        val sx = if (moveEnd) shiftX else -shiftX
        val sy = if (moveEnd) shiftY else -shiftY
        val step = if (moveEnd) 1 else n - 1
        val stopAt = if (moveEnd) idx else nextIdx

        val updated = vertices.toMutableList()
        var cur = if (moveEnd) nextIdx else idx
        updated[cur] = Point2D(vertices[cur].xMm + sx, vertices[cur].yMm + sy)
        while (true) {
            val neighbour = (cur + step) % n
            if (neighbour == stopAt) break
            val pA = vertices[cur]
            val pB = vertices[neighbour]
            val edgeLen = distanceMm(pA, pB)
            if (edgeLen < EPS) break
            val ex = (pB.xMm - pA.xMm) / edgeLen
            val ey = (pB.yMm - pA.yMm) / edgeLen
            if (abs(ex * ux + ey * uy) > orthoSinTol) break
            updated[neighbour] = Point2D(pB.xMm + sx, pB.yMm + sy)
            cur = neighbour
        }
        return updated
    }

    /**
     * `true` if [after] is still the same shape as [before]: no wall collapsed or reversed
     * direction, and the outline does not cross itself.
     */
    private fun isShapePreservingEdit(before: List<Point2D>, after: List<Point2D>): Boolean {
        val n = before.size
        if (after.size != n) return false
        for (i in 0 until n) {
            val oldDx = before[(i + 1) % n].xMm - before[i].xMm
            val oldDy = before[(i + 1) % n].yMm - before[i].yMm
            val newDx = after[(i + 1) % n].xMm - after[i].xMm
            val newDy = after[(i + 1) % n].yMm - after[i].yMm
            if (hypot(newDx, newDy) < 1.0) return false
            if (hypot(oldDx, oldDy) >= EPS && oldDx * newDx + oldDy * newDy <= 0.0) return false
        }
        for (i in 0 until n) {
            for (j in i + 2 until n) {
                if (i == 0 && j == n - 1) continue // adjacent via the closing edge
                if (segmentsProperlyIntersect(after[i], after[(i + 1) % n], after[j], after[(j + 1) % n])) {
                    return false
                }
            }
        }
        return true
    }

    /**
     * Extra points (in the same coordinate space as [verts]) covered by things drawn outside the
     * room polygon: door swing arcs and wall niches. Add them to the polygon when computing how
     * much space a drawing of the room needs, so these parts are not cropped.
     */
    fun elementExtentPoints(verts: List<Point2D>, room: Room): List<Point2D> {
        val n = verts.size
        if (n < 3) return emptyList()
        val points = ArrayList<Point2D>()
        for (elem in room.wallElements) {
            if (elem.wallIndex !in 0 until n) continue
            val a = verts[elem.wallIndex]
            val b = verts[(elem.wallIndex + 1) % n]
            val len = distanceMm(a, b)
            if (len < 1.0) continue
            val tx = (b.xMm - a.xMm) / len
            val ty = (b.yMm - a.yMm) / len
            val out = outwardNormal(verts, elem.wallIndex)
            val start = elem.offsetFromStartMm.toDouble().coerceIn(0.0, len)
            val end = (start + elem.widthMm).coerceIn(start, len)
            val width = end - start

            val (nx, ny, reach) = when (elem.type) {
                WallElementType.DOOR -> {
                    if (elem.doorSwing == cz.fotometr.app.domain.model.DoorSwing.SLIDING) continue
                    val inward = elem.doorSwing == cz.fotometr.app.domain.model.DoorSwing.INWARD_LEFT ||
                        elem.doorSwing == cz.fotometr.app.domain.model.DoorSwing.INWARD_RIGHT
                    val sign = if (inward) -1.0 else 1.0
                    // Outward doors hinge on the outer wall face, so add the wall thickness.
                    val reach = width + if (inward) 0.0 else room.thicknessForWall(elem.wallIndex).toDouble()
                    Triple(out.xMm * sign, out.yMm * sign, reach)
                }
                WallElementType.NICHE ->
                    Triple(out.xMm, out.yMm, (if (elem.depthMm > 0) elem.depthMm else 150).toDouble())
                else -> continue
            }
            points.add(Point2D(a.xMm + tx * start + nx * reach, a.yMm + ty * start + ny * reach))
            points.add(Point2D(a.xMm + tx * end + nx * reach, a.yMm + ty * end + ny * reach))
        }
        return points
    }

    /**
     * Guarantees every wall element lies fully on an existing wall without overlapping its
     * neighbours. Call after any edit that can shorten, move or re-index walls.
     * - Elements on a non-existent wall are dropped.
     * - Width is reduced to the wall length, offset is clamped into `[0, wallLength - width]`.
     * - Overlapping elements on one wall are pushed apart; if the wall is too short to hold
     *   all of them, the ones furthest along the wall are dropped. Radiators are fitted on their
     *   own, because they usually hang under a window. Outlets only move onto the wall.
     * A room that is already valid is returned unchanged (same instance).
     */
    fun fitWallElementsToWalls(room: Room): Room {
        val n = room.vertices.size
        if (room.wallElements.isEmpty()) return room
        if (n < 2) return room.copy(wallElements = emptyList())

        val fitted = HashMap<String, WallElement>()
        val (outlets, others) = room.wallElements.partition { it.type.isOutlet }
        for (outlet in outlets) {
            if (outlet.wallIndex !in 0 until n) continue
            val lenMm = wallLengthMm(room, outlet.wallIndex).roundToInt()
            if (lenMm < outlet.widthMm) continue
            val offset = outlet.offsetFromStartMm.coerceIn(0, lenMm - outlet.widthMm)
            fitted[outlet.id] = if (offset == outlet.offsetFromStartMm) outlet else outlet.copy(offsetFromStartMm = offset)
        }
        for ((place, onWall) in others.groupBy { it.wallIndex to (it.type == WallElementType.RADIATOR) }) {
            val wallIndex = place.first
            if (wallIndex !in 0 until n) continue
            val lenMm = wallLengthMm(room, wallIndex).roundToInt()
            if (lenMm <= 0) continue

            // Clamp each element to the wall on its own.
            var placed = onWall
                .sortedBy { it.offsetFromStartMm }
                .map { elem ->
                    val width = elem.widthMm.coerceIn(1, lenMm)
                    val offset = elem.offsetFromStartMm.coerceIn(0, lenMm - width)
                    if (width == elem.widthMm && offset == elem.offsetFromStartMm) {
                        elem
                    } else {
                        elem.copy(widthMm = width, offsetFromStartMm = offset)
                    }
                }

            // Drop trailing elements until the remaining ones can physically fit side by side.
            while (placed.sumOf { it.widthMm } > lenMm) {
                placed = placed.dropLast(1)
            }

            // Forward pass: push each element past the end of the previous one.
            val offsets = IntArray(placed.size)
            var cursor = 0
            for (k in placed.indices) {
                offsets[k] = max(placed[k].offsetFromStartMm, cursor)
                cursor = offsets[k] + placed[k].widthMm
            }
            // Backward pass: pull elements back so the last one ends on the wall.
            var limit = lenMm
            for (k in placed.indices.reversed()) {
                offsets[k] = min(offsets[k], limit - placed[k].widthMm)
                limit = offsets[k]
            }
            for (k in placed.indices) {
                val elem = placed[k]
                fitted[elem.id] = if (offsets[k] == elem.offsetFromStartMm) {
                    elem
                } else {
                    elem.copy(offsetFromStartMm = offsets[k])
                }
            }
        }

        // Preserve the original list order.
        val result = room.wallElements.mapNotNull { fitted[it.id] }
        return if (result == room.wallElements) room else room.copy(wallElements = result)
    }

    /**
     * `true` if the two doors sit opposite each other across one partition wall, i.e. they can be
     * the same physical door: walls back-to-back (within 5 degrees), a wall-thickness gap between
     * them (+-250 mm) and door centres no more than 300 mm apart along the wall.
     */
    fun areDoorsFacing(roomA: Room, doorA: WallElement, roomB: Room, doorB: WallElement): Boolean {
        val vertsA = roomWorldVertices(roomA)
        val vertsB = roomWorldVertices(roomB)
        if (vertsA.size < 3 || vertsB.size < 3) return false
        if (doorA.wallIndex !in vertsA.indices || doorB.wallIndex !in vertsB.indices) return false

        fun centre(verts: List<Point2D>, door: WallElement): Point2D? {
            val a = verts[door.wallIndex]
            val b = verts[(door.wallIndex + 1) % verts.size]
            val len = distanceMm(a, b)
            if (len < EPS) return null
            val along = door.offsetFromStartMm + door.widthMm / 2.0
            return Point2D(a.xMm + (b.xMm - a.xMm) / len * along, a.yMm + (b.yMm - a.yMm) / len * along)
        }
        val centreA = centre(vertsA, doorA) ?: return false
        val centreB = centre(vertsB, doorB) ?: return false
        val normalA = outwardNormal(vertsA, doorA.wallIndex)
        val normalB = outwardNormal(vertsB, doorB.wallIndex)
        if (normalA.xMm * normalB.xMm + normalA.yMm * normalB.yMm > -cos(Math.toRadians(5.0))) return false

        val dx = centreB.xMm - centreA.xMm
        val dy = centreB.yMm - centreA.yMm
        val gap = dx * normalA.xMm + dy * normalA.yMm
        val sideways = abs(dx * -normalA.yMm + dy * normalA.xMm)
        val wallThickness = max(
            roomA.thicknessForWall(doorA.wallIndex),
            roomB.thicknessForWall(doorB.wallIndex)
        ).toDouble()
        return abs(gap - wallThickness) <= 250.0 && sideways <= 300.0
    }

    /**
     * Unlinks shared doors that no longer face each other (a room was dragged away, rotated, or
     * the door was moved along its wall). A stale link would make every drawing skip one of the
     * two doors, so that room would appear to have no door at all.
     * Returns the same instance when nothing needs fixing.
     */
    fun clearSeparatedDoorLinks(apartment: Apartment): Apartment {
        val owners = HashMap<String, Pair<Room, WallElement>>()
        for (room in apartment.rooms) for (elem in room.wallElements) owners[elem.id] = room to elem

        val stale = HashSet<String>()
        for ((room, elem) in owners.values) {
            val partner = elem.linkedElementId?.let { owners[it] } ?: continue
            if (!areDoorsFacing(room, elem, partner.first, partner.second)) {
                stale.add(elem.id)
                stale.add(partner.second.id)
            }
        }
        if (stale.isEmpty()) return apartment

        return apartment.copy(
            rooms = apartment.rooms.map { room ->
                if (room.wallElements.none { it.id in stale }) {
                    room
                } else {
                    room.copy(
                        wallElements = room.wallElements.map { elem ->
                            if (elem.id in stale) elem.copy(linkedElementId = null) else elem
                        }
                    )
                }
            }
        )
    }

    /**
     * Clears `linkedElementId` on every element that is not one side of a pair of doors pointing at
     * each other (partner deleted, dropped with its wall, turned into a window or linked elsewhere).
     * Returns the same instance when nothing needs fixing.
     */
    fun clearDanglingDoorLinks(apartment: Apartment): Apartment {
        val elements = apartment.rooms.flatMap { it.wallElements }.associateBy { it.id }
        fun isBroken(elem: WallElement): Boolean {
            val partner = elements[elem.linkedElementId ?: return false]
            return elem.type != WallElementType.DOOR || partner?.type != WallElementType.DOOR || partner.linkedElementId != elem.id
        }
        if (elements.values.none(::isBroken)) return apartment
        return apartment.copy(
            rooms = apartment.rooms.map { room ->
                if (room.wallElements.none(::isBroken)) {
                    room
                } else {
                    room.copy(wallElements = room.wallElements.map { if (isBroken(it)) it.copy(linkedElementId = null) else it })
                }
            }
        )
    }

    /**
     * Removes corner [vertexIndex], merging its two adjacent walls into one. Elements and wall
     * thicknesses on later walls are re-indexed; elements on the two merged walls are kept on
     * the merged wall (measured from the vertex they were nearest to). Returns [room] unchanged
     * if the polygon would drop below 3 corners.
     */
    fun removeVertex(room: Room, vertexIndex: Int): Room {
        val n = room.vertices.size
        if (n <= 3 || vertexIndex !in 0 until n) return room

        val prevWall = (vertexIndex - 1 + n) % n
        val newVertices = room.vertices.toMutableList().apply { removeAt(vertexIndex) }
        val mergedWall = if (vertexIndex == 0) n - 2 else vertexIndex - 1
        val oldSecondLen = wallLengthMm(room, vertexIndex)
        val mergedLen = distanceMm(
            room.vertices[prevWall],
            room.vertices[(vertexIndex + 1) % n]
        )

        fun remapWall(oldIndex: Int): Int = when {
            oldIndex == prevWall || oldIndex == vertexIndex -> mergedWall
            oldIndex > vertexIndex -> oldIndex - 1
            else -> oldIndex
        }

        val newElements = room.wallElements
            .filter { it.wallIndex in 0 until n }
            .map { elem ->
                when (elem.wallIndex) {
                    // First merged wall shares its start vertex with the merged wall.
                    prevWall -> elem.copy(wallIndex = mergedWall)
                    // Second merged wall shares its end vertex: keep the distance from that end.
                    vertexIndex -> {
                        val distFromEnd = oldSecondLen - elem.offsetFromStartMm - elem.widthMm
                        elem.copy(
                            wallIndex = mergedWall,
                            offsetFromStartMm = (mergedLen - distFromEnd - elem.widthMm).roundToInt()
                        )
                    }
                    else -> elem.copy(wallIndex = remapWall(elem.wallIndex))
                }
            }

        val newThickness = HashMap<Int, Int>()
        for ((oldIndex, thickness) in room.wallThicknessMm) {
            if (oldIndex !in 0 until n) continue
            if (oldIndex == vertexIndex && room.wallThicknessMm.containsKey(prevWall)) continue
            newThickness[remapWall(oldIndex)] = thickness
        }

        return fitWallElementsToWalls(
            room.copy(
                vertices = newVertices,
                wallElements = newElements,
                wallThicknessMm = newThickness,
                photos = room.photos.map { photo -> photo.copy(wallIndex = photo.wallIndex?.let(::remapWall)) }
            )
        )
    }

    /**
     * Splits [wallIndex] by inserting a new corner: at its midpoint, or next to the elements that
     * are there, so that nothing on the wall is cut or moved. Elements and wall thicknesses on later
     * walls are re-indexed; elements on the split wall move to whichever part holds their centre,
     * and both parts inherit the original wall thickness.
     */
    fun splitWall(room: Room, wallIndex: Int): Room {
        val n = room.vertices.size
        if (n < 2 || wallIndex !in 0 until n) return room

        val a = room.vertices[wallIndex]
        val b = room.vertices[(wallIndex + 1) % n]
        val length = distanceMm(a, b)
        val cut = splitPosition(room.wallElements.filter { it.wallIndex == wallIndex }, length)
        val t = if (length > 0.0) cut / length else 0.5
        val corner = Point2D(a.xMm + (b.xMm - a.xMm) * t, a.yMm + (b.yMm - a.yMm) * t)
        val newVertices = room.vertices.toMutableList().apply { add(wallIndex + 1, corner) }

        val newElements = room.wallElements.map { elem ->
            when {
                elem.wallIndex > wallIndex -> elem.copy(wallIndex = elem.wallIndex + 1)
                elem.wallIndex == wallIndex -> {
                    val center = elem.offsetFromStartMm + elem.widthMm / 2.0
                    if (center <= cut) {
                        elem
                    } else {
                        elem.copy(
                            wallIndex = wallIndex + 1,
                            offsetFromStartMm = (elem.offsetFromStartMm - cut).roundToInt()
                        )
                    }
                }
                else -> elem
            }
        }

        val newThickness = HashMap<Int, Int>()
        for ((oldIndex, thickness) in room.wallThicknessMm) {
            when {
                oldIndex > wallIndex -> newThickness[oldIndex + 1] = thickness
                oldIndex == wallIndex -> {
                    newThickness[wallIndex] = thickness
                    newThickness[wallIndex + 1] = thickness
                }
                else -> newThickness[oldIndex] = thickness
            }
        }

        return fitWallElementsToWalls(
            room.copy(
                vertices = newVertices,
                wallElements = newElements,
                wallThicknessMm = newThickness,
                photos = room.photos.map { photo ->
                    if (photo.wallIndex != null && photo.wallIndex > wallIndex) photo.copy(wallIndex = photo.wallIndex + 1) else photo
                }
            )
        )
    }

    private fun splitPosition(elements: List<WallElement>, length: Double): Double {
        val middle = length / 2.0
        var from = middle
        var to = middle
        // Elements can overlap (a radiator under a window), so widen the blocked range until it is stable.
        do {
            val before = from to to
            for (elem in elements) {
                val start = elem.offsetFromStartMm.toDouble()
                val end = start + elem.widthMm
                if (start < to && end > from) {
                    from = min(from, start)
                    to = max(to, end)
                }
            }
        } while (before != from to to)
        val shortest = LengthLimits.WALL.first.toDouble()
        return listOf(from, to)
            .filter { it >= shortest && it <= length - shortest }
            .minByOrNull { abs(it - middle) }
            ?: middle
    }

    /**
     * Repairs a project saved by an older version or read from a backup: elements stored behind the
     * end of their wall, where no drawing showed them, and links between doors that do not meet.
     * The single photo of older versions becomes the first one in [Room.photos].
     */
    fun repairStoredApartment(apartment: Apartment): Apartment {
        val fitted = apartment.copy(rooms = apartment.rooms.map { fitWallElementsToWalls(withPhotosInList(it)) })
        return clearSeparatedDoorLinks(clearDanglingDoorLinks(fitted))
    }

    private fun withPhotosInList(room: Room): Room {
        val single = room.photoFileName ?: return room
        val known = single.isBlank() || room.photos.any { it.fileName == single }
        return room.copy(photoFileName = null, photos = if (known) room.photos else listOf(RoomPhoto(single)) + room.photos)
    }

    fun roomLocalToWorld(point: Point2D, room: Room): Point2D {
        val rad = Math.toRadians(room.rotationDeg)
        val c = cos(rad)
        val s = sin(rad)
        return Point2D(
            xMm = point.xMm * c - point.yMm * s + room.offsetXMm,
            yMm = point.xMm * s + point.yMm * c + room.offsetYMm
        )
    }

    fun roomWorldVertices(room: Room): List<Point2D> =
        room.vertices.map { roomLocalToWorld(it, room) }

    /**
     * Computes watertight mitered outer wall vertices for a room polygon (in local or world space),
     * eliminating corner notches in both 2D and 3D rendering.
     */
    fun miteredOuterVertices(verts: List<Point2D>, room: Room): List<Point2D> {
        val n = verts.size
        if (n < 3) return verts
        return List(n) { i ->
            val prevIdx = (i - 1 + n) % n
            val nPrev = outwardNormal(verts, prevIdx)
            val nCurr = outwardNormal(verts, i)
            val tPrev = room.thicknessForWall(prevIdx).toDouble().coerceAtLeast(50.0)
            val tCurr = room.thicknessForWall(i).toDouble().coerceAtLeast(50.0)

            val aPrev = verts[prevIdx]
            val bPrev = verts[i]
            val d1x = bPrev.xMm - aPrev.xMm
            val d1y = bPrev.yMm - aPrev.yMm
            val p1x = bPrev.xMm + nPrev.xMm * tPrev
            val p1y = bPrev.yMm + nPrev.yMm * tPrev

            val aCurr = verts[i]
            val bCurr = verts[(i + 1) % n]
            val d2x = bCurr.xMm - aCurr.xMm
            val d2y = bCurr.yMm - aCurr.yMm
            val p2x = aCurr.xMm + nCurr.xMm * tCurr
            val p2y = aCurr.yMm + nCurr.yMm * tCurr

            val denom = d1x * d2y - d1y * d2x
            if (abs(denom) > 1e-3) {
                val s = ((p2x - p1x) * d2y - (p2y - p1y) * d2x) / denom
                val ix = p1x + d1x * s
                val iy = p1y + d1y * s
                val dist = hypot(ix - aCurr.xMm, iy - aCurr.yMm)
                if (dist <= max(tPrev, tCurr) * 2.2) {
                    Point2D(ix, iy)
                } else {
                    Point2D(
                        aCurr.xMm + (nPrev.xMm * tPrev + nCurr.xMm * tCurr) * 0.5,
                        aCurr.yMm + (nPrev.yMm * tPrev + nCurr.yMm * tCurr) * 0.5
                    )
                }
            } else {
                Point2D(aCurr.xMm + nCurr.xMm * tCurr, aCurr.yMm + nCurr.yMm * tCurr)
            }
        }
    }

    fun boundingBox(points: List<Point2D>): BoundingBox {
        if (points.isEmpty()) return BoundingBox(0.0, 0.0, 0.0, 0.0)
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
        return BoundingBox(minX, minY, maxX, maxY)
    }

    fun apartmentBoundingBox(apartment: Apartment): BoundingBox {
        val allPoints = apartment.rooms.flatMap { roomWorldVertices(it) }
        return boundingBox(allPoints)
    }

    /**
     * Rotates a captured room polygon so its longest straight wall is horizontal (0°),
     * then shifts the bounding box to start at (0, 0). Preserves vertex order and wall indices.
     */
    fun alignVerticesToLongestWall(vertices: List<Point2D>): List<Point2D> {
        if (vertices.size < 3) return vertices
        var bestLen = 0.0
        var bestAngle = 0.0
        val n = vertices.size
        for (i in 0 until n) {
            val a = vertices[i]
            val b = vertices[(i + 1) % n]
            val dx = b.xMm - a.xMm
            val dy = b.yMm - a.yMm
            val len = hypot(dx, dy)
            if (len > bestLen) {
                bestLen = len
                bestAngle = atan2(dy, dx)
            }
        }
        if (bestLen < EPS) return vertices

        val cosA = cos(-bestAngle)
        val sinA = sin(-bestAngle)
        val rotated = vertices.map { p ->
            Point2D(
                xMm = p.xMm * cosA - p.yMm * sinA,
                yMm = p.xMm * sinA + p.yMm * cosA
            )
        }
        val box = boundingBox(rotated)
        return rotated.map { p ->
            Point2D(
                xMm = p.xMm - box.minX,
                yMm = p.yMm - box.minY
            )
        }
    }

    /**
     * Finds the dominant wall axis angle in `(-PI/4, PI/4]` across all [polygons].
     * Parallel walls (within ±3°, modulo 90°) pool their lengths so a single room aligns
     * with its longest straight wall and multiple aligned rooms reinforce their shared axis.
     */
    fun dominantWallAngleRad(polygons: List<List<Point2D>>): Double {
        data class WallSample(val foldedRad: Double, val lengthMm: Double)

        val samples = ArrayList<WallSample>()
        val halfPi = PI / 2.0
        val quarterPi = PI / 4.0
        for (poly in polygons) {
            val n = poly.size
            if (n < 2) continue
            for (i in 0 until n) {
                val a = poly[i]
                val b = poly[(i + 1) % n]
                val dx = b.xMm - a.xMm
                val dy = b.yMm - a.yMm
                val len = hypot(dx, dy)
                if (len < 1.0) continue
                var angle = atan2(dy, dx) % halfPi
                if (angle <= -quarterPi) angle += halfPi
                if (angle > quarterPi) angle -= halfPi
                samples.add(WallSample(angle, len))
            }
        }
        if (samples.isEmpty()) return 0.0

        val clusterTolRad = Math.toRadians(3.0)
        var bestWeight = -1.0
        var bestAngle = 0.0
        for (seed in samples) {
            var sumWeight = 0.0
            var sumSin = 0.0
            var sumCos = 0.0
            for (other in samples) {
                var diff = other.foldedRad - seed.foldedRad
                if (diff > quarterPi) diff -= halfPi
                if (diff < -quarterPi) diff += halfPi
                if (abs(diff) <= clusterTolRad) {
                    sumWeight += other.lengthMm
                    // Double the angle modulo PI/2 -> 4x so circular mean wraps cleanly at ±45°
                    sumSin += sin(other.foldedRad * 4.0) * other.lengthMm
                    sumCos += cos(other.foldedRad * 4.0) * other.lengthMm
                }
            }
            if (sumWeight > bestWeight) {
                bestWeight = sumWeight
                bestAngle = atan2(sumSin, sumCos) / 4.0
            }
        }
        return if (abs(bestAngle) < Math.toRadians(0.25)) 0.0 else bestAngle
    }

    /**
     * Computes an [OrientedBoundingBox] enclosing all [polygons] aligned to [dominantWallAngleRad],
     * so overall project dimension rulers run parallel to the longest / shared straight walls.
     */
    fun orientedBoundingBox(polygons: List<List<Point2D>>): OrientedBoundingBox? {
        var any = false
        for (p in polygons) {
            if (p.isNotEmpty()) {
                any = true
                break
            }
        }
        if (!any) return null

        val theta = dominantWallAngleRad(polygons)
        val ux = cos(theta)
        val uy = sin(theta)
        val vx = -uy
        val vy = ux

        var minU = Double.POSITIVE_INFINITY
        var maxU = Double.NEGATIVE_INFINITY
        var minV = Double.POSITIVE_INFINITY
        var maxV = Double.NEGATIVE_INFINITY
        for (poly in polygons) {
            for (p in poly) {
                val u = p.xMm * ux + p.yMm * uy
                val v = p.xMm * vx + p.yMm * vy
                if (u < minU) minU = u
                if (u > maxU) maxU = u
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
        }

        fun toWorldPt(u: Double, v: Double) = Point2D(u * ux + v * vx, u * uy + v * vy)
        return OrientedBoundingBox(
            topLeft = toWorldPt(minU, minV),
            topRight = toWorldPt(maxU, minV),
            bottomLeft = toWorldPt(minU, maxV),
            widthMm = maxU - minU,
            heightMm = maxV - minV,
            upDirX = -vx,
            upDirY = -vy,
            leftDirX = -ux,
            leftDirY = -uy,
            angleRad = theta
        )
    }

    /**
     * Checks opposite-facing parallel walls between [movingRoom] and [otherRooms] in world space.
     * Priority 1: Door-to-door snapping — aligns opposite doors dead-on across a shared partition wall
     * and returns [SnapResult.doorMatch] so they can be auto-linked as shared doors.
     * Priority 2: Wall-to-wall snapping at partition thickness gap + optional endpoint alignment.
     */
    fun snapRoomToApartment(
        movingRoom: Room,
        otherRooms: List<Room>,
        snapThresholdMm: Double = 220.0
    ): SnapResult {
        val movingVerts = roomWorldVertices(movingRoom)
        if (movingVerts.size < 2 || otherRooms.isEmpty()) {
            return SnapResult(movingRoom.offsetXMm, movingRoom.offsetYMm, snapped = false)
        }
        // The other rooms do not move during a snap: transform each of them once, not per wall.
        val otherVertsByRoom = otherRooms.map { roomWorldVertices(it) }

        // Priority 1: Door-to-door magnetic snap with rigid angle alignment (±25°)
        // Never bends any wall — rigidly rotates the moving room so the two door walls become 100% parallel.
        val doorGapTol = snapThresholdMm * 1.7
        val doorTanTol = 500.0
        val doorAngleTolDeg = 25.0
        var bestDoorScore = Double.POSITIVE_INFINITY
        var bestDoorShiftX = 0.0
        var bestDoorShiftY = 0.0
        var bestDoorRotDeg = movingRoom.rotationDeg
        var bestDoorMatch: DoorSnapMatch? = null

        val movingDoors = movingRoom.wallElements.filter {
            it.type == WallElementType.DOOR && it.wallIndex in movingVerts.indices
        }
        if (movingDoors.isNotEmpty()) {
            for (mDoor in movingDoors) {
                val i = mDoor.wallIndex
                val a1Raw = movingVerts[i]
                val a2Raw = movingVerts[(i + 1) % movingVerts.size]
                if (distanceMm(a1Raw, a2Raw) < EPS) continue

                val n1Raw = outwardNormal(movingVerts, i)
                val ang1Deg = Math.toDegrees(atan2(n1Raw.yMm, n1Raw.xMm))
                val thick1 = movingRoom.thicknessForWall(i)

                for ((otherIdx, other) in otherRooms.withIndex()) {
                    val otherVerts = otherVertsByRoom[otherIdx]
                    if (otherVerts.size < 2) continue
                    val otherDoors = other.wallElements.filter {
                        it.type == WallElementType.DOOR && it.wallIndex in otherVerts.indices
                    }
                    for (oDoor in otherDoors) {
                        // Never snap to a door that is already linked to a different room/door!
                        if (oDoor.linkedElementId != null && oDoor.linkedElementId != mDoor.id) continue
                        if (mDoor.linkedElementId != null && mDoor.linkedElementId != oDoor.id) continue
                        val j = oDoor.wallIndex
                        val b1 = otherVerts[j]
                        val b2 = otherVerts[(j + 1) % otherVerts.size]
                        val len2 = distanceMm(b1, b2)
                        if (len2 < EPS) continue

                        val n2 = outwardNormal(otherVerts, j)
                        val ang2Deg = Math.toDegrees(atan2(n2.yMm, n2.xMm))
                        // Moving wall's outward normal must oppose other wall's outward normal (ang2 + 180°)
                        val rotDelta = normalizeSignedDegrees((ang2Deg + 180.0) - ang1Deg)
                        if (abs(rotDelta) > doorAngleTolDeg) continue

                        val candidateRotDeg = ((movingRoom.rotationDeg + rotDelta) % 360.0 + 360.0) % 360.0
                        val rotatedRoom = movingRoom.copy(rotationDeg = candidateRotDeg)
                        val rotVerts = roomWorldVertices(rotatedRoom)
                        val a1 = rotVerts[i]
                        val a2 = rotVerts[(i + 1) % rotVerts.size]
                        val len1 = distanceMm(a1, a2)
                        if (len1 < EPS) continue

                        val n1 = outwardNormal(rotVerts, i)
                        val t1x = (a2.xMm - a1.xMm) / len1
                        val t1y = (a2.yMm - a1.yMm) / len1
                        val mCenterDist = mDoor.offsetFromStartMm + mDoor.widthMm / 2.0
                        val mCenterRot = Point2D(a1.xMm + t1x * mCenterDist, a1.yMm + t1y * mCenterDist)

                        // Rotate about the moving door itself, not about the room's local origin:
                        // otherwise a door on a far wall swings metres away before the tolerance
                        // check and two visually touching doors fail to snap.
                        val rawLen = distanceMm(a1Raw, a2Raw)
                        val mCenter = Point2D(
                            a1Raw.xMm + (a2Raw.xMm - a1Raw.xMm) / rawLen * mCenterDist,
                            a1Raw.yMm + (a2Raw.yMm - a1Raw.yMm) / rawLen * mCenterDist
                        )
                        val pivotX = mCenter.xMm - mCenterRot.xMm
                        val pivotY = mCenter.yMm - mCenterRot.yMm

                        val t2x = (b2.xMm - b1.xMm) / len2
                        val t2y = (b2.yMm - b1.yMm) / len2
                        val oCenterDist = oDoor.offsetFromStartMm + oDoor.widthMm / 2.0
                        val oCenter = Point2D(b1.xMm + t2x * oCenterDist, b1.yMm + t2y * oCenterDist)

                        val currentGap = (b1.xMm - mCenter.xMm) * n1.xMm + (b1.yMm - mCenter.yMm) * n1.yMm
                        val targetGap = max(thick1, other.thicknessForWall(j)).toDouble()
                        val gapDelta = currentGap - targetGap
                        val tanDelta = (oCenter.xMm - mCenter.xMm) * t1x + (oCenter.yMm - mCenter.yMm) * t1y

                        if (abs(gapDelta) <= doorGapTol && abs(tanDelta) <= doorTanTol) {
                            val score = hypot(gapDelta, tanDelta) + abs(rotDelta) * 2.0
                            if (score < bestDoorScore) {
                                bestDoorScore = score
                                bestDoorShiftX = pivotX + n1.xMm * gapDelta + t1x * tanDelta
                                bestDoorShiftY = pivotY + n1.yMm * gapDelta + t1y * tanDelta
                                bestDoorRotDeg = candidateRotDeg
                                bestDoorMatch = DoorSnapMatch(
                                    movingElementId = mDoor.id,
                                    targetRoomId = other.id,
                                    targetElementId = oDoor.id
                                )
                            }
                        }
                    }
                }
            }
        }

        if (bestDoorMatch != null) {
            return SnapResult(
                offsetXMm = movingRoom.offsetXMm + bestDoorShiftX,
                offsetYMm = movingRoom.offsetYMm + bestDoorShiftY,
                snapped = true,
                doorMatch = bestDoorMatch,
                rotationDeg = bestDoorRotDeg
            )
        }

        // Priority 2: Standard wall-to-wall snap
        var bestGapError = Double.POSITIVE_INFINITY
        var bestShiftX = 0.0
        var bestShiftY = 0.0
        var found = false

        for (i in movingVerts.indices) {
            val a1 = movingVerts[i]
            val a2 = movingVerts[(i + 1) % movingVerts.size]
            val len1 = distanceMm(a1, a2)
            if (len1 < EPS) continue

            val n1 = outwardNormal(movingVerts, i)
            val t1x = (a2.xMm - a1.xMm) / len1
            val t1y = (a2.yMm - a1.yMm) / len1
            val thick1 = movingRoom.thicknessForWall(i)

            val projA1 = a1.xMm * t1x + a1.yMm * t1y
            val projA2 = a2.xMm * t1x + a2.yMm * t1y
            val aMin = min(projA1, projA2)
            val aMax = max(projA1, projA2)

            for ((otherIdx, other) in otherRooms.withIndex()) {
                val otherVerts = otherVertsByRoom[otherIdx]
                if (otherVerts.size < 2) continue
                for (j in otherVerts.indices) {
                    val b1 = otherVerts[j]
                    val b2 = otherVerts[(j + 1) % otherVerts.size]
                    val len2 = distanceMm(b1, b2)
                    if (len2 < EPS) continue

                    val n2 = outwardNormal(otherVerts, j)
                    val normalDot = n1.xMm * n2.xMm + n1.yMm * n2.yMm
                    if (normalDot > -0.985) continue // must be opposite-facing & parallel

                    val projB1 = b1.xMm * t1x + b1.yMm * t1y
                    val projB2 = b2.xMm * t1x + b2.yMm * t1y
                    val bMin = min(projB1, projB2)
                    val bMax = max(projB1, projB2)

                    // Require lateral overlap (or proximity within snapThresholdMm).
                    if (max(aMin, bMin) > min(aMax, bMax) + snapThresholdMm) continue

                    val currentGap = (b1.xMm - a1.xMm) * n1.xMm + (b1.yMm - a1.yMm) * n1.yMm
                    val targetGap = max(thick1, other.thicknessForWall(j)).toDouble()
                    val gapDelta = currentGap - targetGap
                    val absErr = abs(gapDelta)

                    if (absErr <= snapThresholdMm && absErr < bestGapError) {
                        bestGapError = absErr
                        var sx = n1.xMm * gapDelta
                        var sy = n1.yMm * gapDelta

                        // Optional endpoint alignment along wall tangent.
                        val alignCandidates = doubleArrayOf(
                            bMin - aMin,
                            bMax - aMax,
                            bMin - aMax,
                            bMax - aMin
                        )
                        var bestTangential = 0.0
                        var bestTangentialAbs = Double.POSITIVE_INFINITY
                        for (cand in alignCandidates) {
                            val ac = abs(cand)
                            if (ac <= snapThresholdMm && ac < bestTangentialAbs) {
                                bestTangentialAbs = ac
                                bestTangential = cand
                            }
                        }
                        if (bestTangentialAbs <= snapThresholdMm) {
                            sx += t1x * bestTangential
                            sy += t1y * bestTangential
                        }

                        bestShiftX = sx
                        bestShiftY = sy
                        found = true
                    }
                }
            }
        }

        return if (found) {
            SnapResult(
                offsetXMm = movingRoom.offsetXMm + bestShiftX,
                offsetYMm = movingRoom.offsetYMm + bestShiftY,
                snapped = true,
                rotationDeg = movingRoom.rotationDeg
            )
        } else {
            SnapResult(
                movingRoom.offsetXMm,
                movingRoom.offsetYMm,
                snapped = false,
                rotationDeg = movingRoom.rotationDeg
            )
        }
    }

    private fun normalizeSignedDegrees(deg: Double): Double {
        var a = deg % 360.0
        if (a > 180.0) a -= 360.0
        if (a <= -180.0) a += 360.0
        return a
    }

    /**
     * Returns `true` if the interior polygons of [roomA] and [roomB] overlap in world space
     * (prevents dragging one room inside another room). Rooms merely touching across a shared wall
     * return `false`.
     */
    fun roomsOverlap(roomA: Room, roomB: Room): Boolean =
        polygonsOverlap(roomWorldVertices(roomA), roomWorldVertices(roomB))

    /** Whether one of the rooms reaches into a wall of the other one. A shared wall is fine. */
    fun roomReachesIntoWalls(roomA: Room, roomB: Room): Boolean {
        val innerA = roomWorldVertices(roomA)
        val innerB = roomWorldVertices(roomB)
        return polygonsOverlap(innerA, miteredOuterVertices(innerB, roomB)) ||
            polygonsOverlap(innerB, miteredOuterVertices(innerA, roomA))
    }

    private fun polygonsOverlap(polyA: List<Point2D>, polyB: List<Point2D>): Boolean {
        if (polyA.size < 3 || polyB.size < 3) return false

        // Quick bounding-box reject (shrink by 20 mm so touching faces don't trigger)
        val boxA = boundingBox(polyA)
        val boxB = boundingBox(polyB)
        val tol = 20.0
        if (boxA.maxX - tol <= boxB.minX || boxB.maxX - tol <= boxA.minX ||
            boxA.maxY - tol <= boxB.minY || boxB.maxY - tol <= boxA.minY
        ) {
            return false
        }

        // Check centroid & shrunken vertices of A inside B and vice versa
        val shrunkA = shrinkPolygonTowardCentroid(polyA, 25.0)
        val shrunkB = shrinkPolygonTowardCentroid(polyB, 25.0)
        if (shrunkA.any { isPointInPolygon(it, polyB) }) return true
        if (shrunkB.any { isPointInPolygon(it, polyA) }) return true
        // The bounding-box centre is only meaningful when it actually lies inside its own room:
        // for L/T/U shapes it can fall in the notch, where another room may legitimately sit.
        val centerA = Point2D(boxA.centerX, boxA.centerY)
        val centerB = Point2D(boxB.centerX, boxB.centerY)
        if (isPointInPolygon(centerA, polyA) && isPointInPolygon(centerA, polyB)) return true
        if (isPointInPolygon(centerB, polyB) && isPointInPolygon(centerB, polyA)) return true

        // Check strict edge intersections of shrunken polygons (handles cross-shaped overlaps)
        for (i in shrunkA.indices) {
            val a1 = shrunkA[i]
            val a2 = shrunkA[(i + 1) % shrunkA.size]
            for (j in shrunkB.indices) {
                val b1 = shrunkB[j]
                val b2 = shrunkB[(j + 1) % shrunkB.size]
                if (segmentsProperlyIntersect(a1, a2, b1, b2)) return true
            }
        }
        return false
    }

    /** Area centroid of an outline, or the average of its corners when the outline has no area. */
    fun centroid(vertices: List<Point2D>): Point2D {
        val signedArea2 = signedArea2Mm2(vertices)
        if (abs(signedArea2) < 1e-6) {
            return Point2D(vertices.map { it.xMm }.average(), vertices.map { it.yMm }.average())
        }
        var cx = 0.0
        var cy = 0.0
        for (i in vertices.indices) {
            val a = vertices[i]
            val b = vertices[(i + 1) % vertices.size]
            val cross = a.xMm * b.yMm - b.xMm * a.yMm
            cx += (a.xMm + b.xMm) * cross
            cy += (a.yMm + b.yMm) * cross
        }
        return Point2D(cx / (3.0 * signedArea2), cy / (3.0 * signedArea2))
    }

    /**
     * Point for the room label: the centroid when it is comfortably inside the room, otherwise the
     * inner point furthest from all walls (an L-shaped room can have its centroid outside).
     */
    fun labelPoint(vertices: List<Point2D>): Point2D {
        val centroid = centroid(vertices)
        if (vertices.size < 3) return centroid
        fun toWalls(p: Point2D) = vertices.indices.minOf { i ->
            val a = vertices[i]
            val b = vertices[(i + 1) % vertices.size]
            val dx = b.xMm - a.xMm
            val dy = b.yMm - a.yMm
            val lengthSq = dx * dx + dy * dy
            val t = if (lengthSq < 1e-9) 0.0 else (((p.xMm - a.xMm) * dx + (p.yMm - a.yMm) * dy) / lengthSq).coerceIn(0.0, 1.0)
            distanceMm(p, Point2D(a.xMm + dx * t, a.yMm + dy * t))
        }
        val box = boundingBox(vertices)
        val best = (0 until LABEL_GRID * LABEL_GRID).map {
            Point2D(
                box.minX + box.width * (it % LABEL_GRID + 0.5) / LABEL_GRID,
                box.minY + box.height * (it / LABEL_GRID + 0.5) / LABEL_GRID
            )
        }.filter { isPointInPolygon(it, vertices) }.maxByOrNull(::toWalls) ?: return centroid
        val centroidIsFine = isPointInPolygon(centroid, vertices) && toWalls(centroid) >= toWalls(best) * 0.7
        return if (centroidIsFine) centroid else best
    }

    private const val LABEL_GRID = 15

    private fun shrinkPolygonTowardCentroid(poly: List<Point2D>, insetMm: Double): List<Point2D> {
        val cx = poly.sumOf { it.xMm } / poly.size
        val cy = poly.sumOf { it.yMm } / poly.size
        return poly.map { p ->
            val dx = cx - p.xMm
            val dy = cy - p.yMm
            val len = hypot(dx, dy)
            if (len > insetMm * 2.0) {
                Point2D(p.xMm + dx / len * insetMm, p.yMm + dy / len * insetMm)
            } else {
                p
            }
        }
    }

    private fun isPointInPolygon(pt: Point2D, poly: List<Point2D>): Boolean {
        var inside = false
        var j = poly.lastIndex
        for (i in poly.indices) {
            val xi = poly[i].xMm
            val yi = poly[i].yMm
            val xj = poly[j].xMm
            val yj = poly[j].yMm
            val intersect = ((yi > pt.yMm) != (yj > pt.yMm)) &&
                (pt.xMm < (xj - xi) * (pt.yMm - yi) / ((yj - yi).takeIf { abs(it) > 1e-9 } ?: 1e-9) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    private fun segmentsProperlyIntersect(a1: Point2D, a2: Point2D, b1: Point2D, b2: Point2D): Boolean {
        fun cross(o: Point2D, p: Point2D, q: Point2D) =
            (p.xMm - o.xMm) * (q.yMm - o.yMm) - (p.yMm - o.yMm) * (q.xMm - o.xMm)
        val d1 = cross(a1, a2, b1)
        val d2 = cross(a1, a2, b2)
        val d3 = cross(b1, b2, a1)
        val d4 = cross(b1, b2, a2)
        return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) &&
            ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
    }

    /**
     * Gentle predictive snapping while dragging a room corner in 2D:
     * 1) Snaps X/Y to align at 90° with adjacent vertices within [axisSnapThresholdMm].
     * 2) Snaps wall length to match another wall (e.g. opposite wall) within [lengthSnapThresholdMm].
     */
    fun snapDraggedVertex(
        vertices: List<Point2D>,
        draggingIndex: Int,
        rawPoint: Point2D,
        axisSnapThresholdMm: Double = 80.0,
        lengthSnapThresholdMm: Double = 60.0
    ): VertexSnapResult {
        val n = vertices.size
        if (n < 3 || draggingIndex !in 0 until n) return VertexSnapResult(rawPoint)

        val prev = vertices[(draggingIndex - 1 + n) % n]
        val next = vertices[(draggingIndex + 1) % n]

        var x = rawPoint.xMm
        var y = rawPoint.yMm
        var snappedAxisX = false
        var snappedAxisY = false
        val guides = mutableListOf<Pair<Point2D, Point2D>>()

        // 1. Axis / right-angle alignment to adjacent vertices.
        // Remember WHICH neighbour each axis snapped to: the wall towards that neighbour is the
        // one that became axis-aligned, so it is the wall whose length we can match below.
        var xAnchor: Point2D? = null
        var yAnchor: Point2D? = null
        val dxPrev = abs(x - prev.xMm)
        val dxNext = abs(x - next.xMm)
        if (dxPrev <= axisSnapThresholdMm && dxPrev <= dxNext) {
            xAnchor = prev
        } else if (dxNext <= axisSnapThresholdMm) {
            xAnchor = next
        }
        xAnchor?.let { anchor ->
            x = anchor.xMm
            snappedAxisX = true
            guides.add(anchor to Point2D(x, y))
        }

        val dyPrev = abs(y - prev.yMm)
        val dyNext = abs(y - next.yMm)
        if (dyPrev <= axisSnapThresholdMm && dyPrev <= dyNext) {
            yAnchor = prev
        } else if (dyNext <= axisSnapThresholdMm) {
            yAnchor = next
        }
        yAnchor?.let { anchor ->
            y = anchor.yMm
            snappedAxisY = true
            guides.add(anchor to Point2D(x, y))
        }

        // 2. Equal-length snap against non-adjacent walls (e.g. opposite wall)
        val otherWallLengths = (0 until n)
            .filter { wIdx ->
                val wEnd = (wIdx + 1) % n
                wIdx != draggingIndex && wEnd != draggingIndex
            }
            .map { wIdx -> distanceMm(vertices[wIdx], vertices[(wIdx + 1) % n]) }
            .filter { it >= 100.0 }

        var matchedLen: Double? = null
        if (otherWallLengths.isNotEmpty()) {
            val xAnchorPt = xAnchor
            val yAnchorPt = yAnchor
            if (xAnchorPt != null && yAnchorPt == null) {
                // Wall anchor->dragged is vertical: its length is the Y distance to that anchor
                val curLen = abs(y - xAnchorPt.yMm)
                val target = otherWallLengths.minByOrNull { abs(it - curLen) }
                if (target != null && abs(target - curLen) <= lengthSnapThresholdMm) {
                    val sign = if (y >= xAnchorPt.yMm) 1.0 else -1.0
                    y = xAnchorPt.yMm + sign * target
                    matchedLen = target
                }
            } else if (yAnchorPt != null && xAnchorPt == null) {
                // Wall anchor->dragged is horizontal: its length is the X distance to that anchor
                val curLen = abs(x - yAnchorPt.xMm)
                val target = otherWallLengths.minByOrNull { abs(it - curLen) }
                if (target != null && abs(target - curLen) <= lengthSnapThresholdMm) {
                    val sign = if (x >= yAnchorPt.xMm) 1.0 else -1.0
                    x = yAnchorPt.xMm + sign * target
                    matchedLen = target
                }
            } else if (xAnchorPt == null && yAnchorPt == null) {
                // Free-drag radial equal-length snap along prev->raw direction
                val curLen = hypot(x - prev.xMm, y - prev.yMm)
                val target = otherWallLengths.minByOrNull { abs(it - curLen) }
                if (target != null && curLen > 10.0 && abs(target - curLen) <= lengthSnapThresholdMm) {
                    val scale = target / curLen
                    x = prev.xMm + (x - prev.xMm) * scale
                    y = prev.yMm + (y - prev.yMm) * scale
                    matchedLen = target
                }
            }
        }

        val finalPt = Point2D(x, y)
        val finalGuides = guides.map { (anchor, _) -> anchor to finalPt }
        return VertexSnapResult(
            point = finalPt,
            snappedRightAngle = snappedAxisX || snappedAxisY,
            matchedWallLengthMm = matchedLen,
            guideLines = finalGuides
        )
    }

    fun createRectangleRoom(
        name: String,
        widthMm: Int,
        heightMm: Int,
        ceilingHeightMm: Int = 2500
    ): Room {
        val w = widthMm.coerceAtLeast(100).toDouble()
        val h = heightMm.coerceAtLeast(100).toDouble()
        return Room(
            name = name,
            vertices = listOf(
                Point2D(0.0, 0.0),
                Point2D(w, 0.0),
                Point2D(w, h),
                Point2D(0.0, h)
            ),
            ceilingHeightMm = ceilingHeightMm
        )
    }

    fun createLShapeRoom(
        name: String,
        totalWidthMm: Int,
        totalHeightMm: Int,
        cutWidthMm: Int,
        cutHeightMm: Int,
        ceilingHeightMm: Int = 2500
    ): Room {
        val totalW = totalWidthMm.coerceAtLeast(200).toDouble()
        val totalH = totalHeightMm.coerceAtLeast(200).toDouble()
        val cutW = cutWidthMm.toDouble().coerceIn(100.0, totalW - 100.0)
        val cutH = cutHeightMm.toDouble().coerceIn(100.0, totalH - 100.0)
        return Room(
            name = name,
            vertices = listOf(
                Point2D(0.0, 0.0),
                Point2D(totalW - cutW, 0.0),
                Point2D(totalW - cutW, cutH),
                Point2D(totalW, cutH),
                Point2D(totalW, totalH),
                Point2D(0.0, totalH)
            ),
            ceilingHeightMm = ceilingHeightMm
        )
    }

    fun createTShapeRoom(
        name: String,
        topWidthMm: Int,
        topDepthMm: Int,
        stemWidthMm: Int,
        stemDepthMm: Int,
        ceilingHeightMm: Int = 2500
    ): Room {
        val topW = topWidthMm.coerceAtLeast(300).toDouble()
        val topD = topDepthMm.coerceAtLeast(100).toDouble()
        val stemW = stemWidthMm.toDouble().coerceIn(100.0, topW - 100.0)
        val stemD = stemDepthMm.coerceAtLeast(100).toDouble()
        val side = (topW - stemW) / 2.0
        return Room(
            name = name,
            vertices = listOf(
                Point2D(0.0, 0.0),
                Point2D(topW, 0.0),
                Point2D(topW, topD),
                Point2D(side + stemW, topD),
                Point2D(side + stemW, topD + stemD),
                Point2D(side, topD + stemD),
                Point2D(side, topD),
                Point2D(0.0, topD)
            ),
            ceilingHeightMm = ceilingHeightMm
        )
    }

    fun formatLength(mm: Double, unit: DisplayUnit): String = when (unit) {
        DisplayUnit.METERS -> {
            val formatted = String.format(Locale.US, "%.2f", mm / 1000.0).replace('.', ',')
            "$formatted m"
        }
        DisplayUnit.CENTIMETERS -> {
            val cm = mm / 10.0
            val rounded = cm.roundToLong()
            if (abs(cm - rounded) < 0.05) {
                "$rounded cm"
            } else {
                val formatted = String.format(Locale.US, "%.1f", cm).replace('.', ',')
                "$formatted cm"
            }
        }
        DisplayUnit.MILLIMETERS -> "${mm.roundToLong()} mm"
    }

    fun formatArea(sqM: Double): String {
        val formatted = String.format(Locale.US, "%.2f", sqM).replace('.', ',')
        return "$formatted m²"
    }

    private fun signedArea2Mm2(vertices: List<Point2D>): Double {
        if (vertices.size < 3) return 0.0
        var sum = 0.0
        for (i in vertices.indices) {
            val a = vertices[i]
            val b = vertices[(i + 1) % vertices.size]
            sum += a.xMm * b.yMm - b.xMm * a.yMm
        }
        return sum
    }

    private fun angleDiffToNearestQuarterTurn(angle: Double, baseAngle: Double): Double {
        val halfPi = PI / 2.0
        val rel = angle - baseAngle
        val nearest = round(rel / halfPi) * halfPi
        return normalizeAngle(rel - nearest)
    }

    private fun normalizeAngle(angle: Double): Double {
        var a = angle
        while (a > PI) a -= 2.0 * PI
        while (a < -PI) a += 2.0 * PI
        return a
    }
}
