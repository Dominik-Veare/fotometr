package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Edits of a single room that have to keep wall elements and wall thicknesses attached
 * to the right wall when the number or length of walls changes.
 */
object RoomEditing {

    private const val MIN_BASE_MM = 200.0
    private const val MAX_HIDDEN_DISTANCE_MM = 5000.0
    const val MIN_WALL_MM = 100.0
    private const val EPS = 1e-6

    /** Shifts elements back inside their wall after the wall got shorter. */
    fun clampElementsToWalls(room: Room): Room =
        room.copy(wallElements = room.wallElements.map { clampToWall(it, RoomGeometry.wallLengthMm(room, it.wallIndex)) })

    fun moveVertex(room: Room, vertexIndex: Int, point: Point2D): Room {
        if (vertexIndex !in room.vertices.indices) return room
        val vertices = room.vertices.toMutableList().apply { set(vertexIndex, point) }
        return clampElementsToWalls(room.copy(vertices = vertices))
    }

    /**
     * Removes a corner. The two walls meeting there merge into one, their elements keep their
     * relative position along it and all following walls are renumbered.
     */
    fun removeVertex(room: Room, vertexIndex: Int): Room {
        val n = room.vertices.size
        if (n <= 3 || vertexIndex !in 0 until n) return room

        val wallBefore = (vertexIndex - 1 + n) % n
        val wallAfter = vertexIndex
        val lengthBefore = RoomGeometry.wallLengthMm(room, wallBefore)
        val lengthAfter = RoomGeometry.wallLengthMm(room, wallAfter)
        val mergedIndex = if (vertexIndex == 0) n - 2 else vertexIndex - 1
        fun newIndex(old: Int) = when {
            old == wallBefore || old == wallAfter -> mergedIndex
            old > vertexIndex -> old - 1
            else -> old
        }

        val vertices = room.vertices.filterIndexed { i, _ -> i != vertexIndex }
        val mergedLength = RoomGeometry.distanceMm(vertices[mergedIndex], vertices[(mergedIndex + 1) % vertices.size])
        val ratio = if (lengthBefore + lengthAfter > EPS) mergedLength / (lengthBefore + lengthAfter) else 0.0

        val elements = room.wallElements.filter { it.wallIndex in 0 until n }.map { elem ->
            if (elem.wallIndex != wallBefore && elem.wallIndex != wallAfter) {
                elem.copy(wallIndex = newIndex(elem.wallIndex))
            } else {
                val pathStart = if (elem.wallIndex == wallAfter) lengthBefore else 0.0
                val center = (pathStart + elem.offsetFromStartMm + elem.widthMm / 2.0) * ratio
                clampToWall(
                    elem.copy(wallIndex = mergedIndex, offsetFromStartMm = (center - elem.widthMm / 2.0).roundToInt()),
                    mergedLength
                )
            }
        }

        val thickness = room.wallThicknessMm
            .filterKeys { it in 0 until n && it != wallBefore && it != wallAfter }
            .mapKeys { newIndex(it.key) }
            .toMutableMap()
        room.wallThicknessMm[if (lengthBefore >= lengthAfter) wallBefore else wallAfter]?.let { thickness[mergedIndex] = it }

        return room.copy(vertices = vertices, wallElements = elements, wallThicknessMm = thickness)
    }

    /**
     * Adds a corner to a wall. The cut is in the middle unless an element is there, then it moves
     * next to that element. Elements behind the cut move to the new wall.
     */
    fun splitWall(room: Room, wallIndex: Int): Room {
        val n = room.vertices.size
        if (n < 3 || wallIndex !in 0 until n) return room
        val length = RoomGeometry.wallLengthMm(room, wallIndex)
        if (length < 2 * MIN_WALL_MM) return room

        val cut = cutPosition(room.wallElements.filter { it.wallIndex == wallIndex }, length)
        val a = room.vertices[wallIndex]
        val b = room.vertices[(wallIndex + 1) % n]
        val t = cut / length
        val corner = Point2D(a.xMm + (b.xMm - a.xMm) * t, a.yMm + (b.yMm - a.yMm) * t)

        val elements = room.wallElements.map { elem ->
            when {
                elem.wallIndex > wallIndex -> elem.copy(wallIndex = elem.wallIndex + 1)
                elem.wallIndex < wallIndex -> elem
                elem.offsetFromStartMm + elem.widthMm / 2.0 < cut -> clampToWall(elem, cut)
                else -> clampToWall(
                    elem.copy(
                        wallIndex = wallIndex + 1,
                        offsetFromStartMm = (elem.offsetFromStartMm - cut).roundToInt()
                    ),
                    length - cut
                )
            }
        }
        val thickness = buildMap {
            room.wallThicknessMm.forEach { (index, mm) ->
                if (index <= wallIndex) put(index, mm)
                if (index >= wallIndex) put(index + 1, mm)
            }
        }
        return room.copy(
            vertices = room.vertices.toMutableList().apply { add(wallIndex + 1, corner) },
            wallElements = elements,
            wallThicknessMm = thickness
        )
    }

    fun replaceElement(room: Room, element: WallElement): Room = room.copy(
        wallElements = room.wallElements.map {
            if (it.id == element.id) clampToWall(element, RoomGeometry.wallLengthMm(room, element.wallIndex)) else it
        }
    )

    /**
     * Final position of a dragged corner. Rounds to [stepMm] only in the directions that are not
     * snapped, so a snapped right angle stays exactly 90°.
     */
    fun settleDraggedVertex(
        vertices: List<Point2D>,
        vertexIndex: Int,
        snap: VertexSnapResult,
        stepMm: Double = 10.0
    ): Point2D {
        val n = vertices.size
        val p = snap.point
        if (n < 3 || vertexIndex !in 0 until n) return p
        val neighbours = listOf(vertices[(vertexIndex - 1 + n) % n], vertices[(vertexIndex + 1) % n])
        val alignedX = neighbours.firstOrNull { abs(it.xMm - p.xMm) < EPS }
        val alignedY = neighbours.firstOrNull { abs(it.yMm - p.yMm) < EPS }
        if (snap.matchedWallLengthMm != null && (alignedX != null || alignedY != null)) return p

        fun roundFrom(origin: Double, value: Double) = origin + round((value - origin) / stepMm) * stepMm
        return Point2D(
            xMm = if (alignedX != null) p.xMm else roundFrom(alignedY?.xMm ?: 0.0, p.xMm),
            yMm = if (alignedY != null) p.yMm else roundFrom(alignedX?.yMm ?: 0.0, p.yMm)
        )
    }

    /** Rotates a scanned outline so that its longest wall is horizontal or vertical, whichever is closer. */
    fun alignToAxes(vertices: List<Point2D>): List<Point2D> {
        val n = vertices.size
        if (n < 3) return vertices
        val longest = vertices.indices.maxBy { RoomGeometry.distanceMm(vertices[it], vertices[(it + 1) % n]) }
        val a = vertices[longest]
        val b = vertices[(longest + 1) % n]
        val angle = atan2(b.yMm - a.yMm, b.xMm - a.xMm)
        val quarter = Math.PI / 2.0
        val correction = round(angle / quarter) * quarter - angle
        if (abs(correction) < 1e-9) return vertices
        val origin = vertices[0]
        val c = cos(correction)
        val s = sin(correction)
        return vertices.map {
            val dx = it.xMm - origin.xMm
            val dy = it.yMm - origin.yMm
            Point2D(origin.xMm + dx * c - dy * s, origin.yMm + dx * s + dy * c)
        }
    }

    /** Two points on one wall have to be far enough from each other to give its direction. */
    fun isLongEnoughBase(a: Point2D, b: Point2D): Boolean = RoomGeometry.distanceMm(a, b) >= MIN_BASE_MM

    /**
     * Corner hidden behind furniture: [points] hold two points at the foot of one wall and two at the
     * foot of the other one. Null when the walls are almost parallel or meet too far away.
     */
    fun hiddenCorner(points: List<Point2D>): Point2D? {
        if (points.size != 4) return null
        val corner = lineIntersection(points[0], points[1], points[2], points[3]) ?: return null
        return corner.takeIf { points.minOf { p -> RoomGeometry.distanceMm(p, corner) } <= MAX_HIDDEN_DISTANCE_MM }
    }

    /**
     * Intersection of the infinite lines a1-a2 and b1-b2, or null when the lines are closer
     * than 15° to parallel and the result would be unreliable.
     */
    fun lineIntersection(a1: Point2D, a2: Point2D, b1: Point2D, b2: Point2D): Point2D? {
        val lengthA = RoomGeometry.distanceMm(a1, a2)
        val lengthB = RoomGeometry.distanceMm(b1, b2)
        if (lengthA < EPS || lengthB < EPS) return null
        val dax = (a2.xMm - a1.xMm) / lengthA
        val day = (a2.yMm - a1.yMm) / lengthA
        val dbx = (b2.xMm - b1.xMm) / lengthB
        val dby = (b2.yMm - b1.yMm) / lengthB
        val cross = dax * dby - day * dbx
        if (abs(cross) < sin(Math.toRadians(15.0))) return null
        val t = ((b1.xMm - a1.xMm) * dby - (b1.yMm - a1.yMm) * dbx) / cross
        return Point2D(a1.xMm + dax * t, a1.yMm + day * t)
    }

    /**
     * Walls that no longer need measuring: changing any of them would change a wall
     * from [measured] too, because the outline has to stay closed.
     */
    fun wallsGivenByOthers(room: Room, measured: Set<Int>): Set<Int> =
        room.vertices.indices.filterTo(mutableSetOf()) { wall ->
            wall !in measured &&
                wallsChangedBy(room, wall, RoomGeometry.wallLengthMm(room, wall) + 100.0).any { it in measured }
        }

    /**
     * Next wall to measure after [after] going around the room, or null when the rest
     * is measured, skipped or given by the measured walls.
     */
    fun nextWallToMeasure(room: Room, measured: Set<Int>, skipped: Set<Int>, after: Int = -1): Int? {
        val n = room.vertices.size
        val done = measured + skipped + wallsGivenByOthers(room, measured)
        return (1..n).map { (after + it + n) % n }.firstOrNull { it !in done }
    }

    /** Walls other than [wallIndex] whose length changes when [wallIndex] is set to [newLengthMm]. */
    fun wallsChangedBy(room: Room, wallIndex: Int, newLengthMm: Double): Set<Int> {
        val updated = RoomGeometry.updateWallLength(room, wallIndex, newLengthMm)
        return room.vertices.indices.filterTo(mutableSetOf()) {
            it != wallIndex && abs(RoomGeometry.wallLengthMm(updated, it) - RoomGeometry.wallLengthMm(room, it)) > 0.5
        }
    }

    private fun clampToWall(elem: WallElement, wallLengthMm: Double): WallElement {
        val maxOffset = (wallLengthMm.roundToInt() - elem.widthMm).coerceAtLeast(0)
        val offset = elem.offsetFromStartMm.coerceIn(0, maxOffset)
        return if (offset == elem.offsetFromStartMm) elem else elem.copy(offsetFromStartMm = offset)
    }

    private fun cutPosition(elements: List<WallElement>, length: Double): Double {
        val middle = length / 2.0
        var from = middle
        var to = middle
        // Elements can overlap (a radiator under a window), so widen the blocked range until it is stable.
        do {
            val before = from to to
            elements.forEach {
                val start = it.offsetFromStartMm.toDouble()
                val end = start + it.widthMm
                if (start < to && end > from) {
                    from = minOf(from, start)
                    to = maxOf(to, end)
                }
            }
        } while (before != from to to)
        return listOf(from, to)
            .filter { it >= MIN_WALL_MM && it <= length - MIN_WALL_MM }
            .minByOrNull { abs(it - middle) }
            ?: middle
    }
}
