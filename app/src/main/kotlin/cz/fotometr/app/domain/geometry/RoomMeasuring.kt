package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sin

/** Dragging a corner, corners hidden behind furniture and measuring walls one by one. */
object RoomMeasuring {

    private const val MIN_BASE_MM = 200.0
    private const val MAX_HIDDEN_DISTANCE_MM = 5000.0
    private const val EPS = 1e-6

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
}
