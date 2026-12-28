package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElementType
import kotlin.math.abs
import kotlin.math.sin

/** Part of a wall, measured in mm from the start corner of the wall. */
data class WallSpan(val startMm: Double, val endMm: Double) {
    val lengthMm: Double get() = endMm - startMm
}

/** Door leaf in plan: it turns around [hinge] from [latch] (closed) to [open]. */
data class DoorLeaf(val hinge: Point2D, val latch: Point2D, val open: Point2D)

/** How walls, openings and doors are laid out in drawings. Shared by the canvas, PDF and DXF. */
object WallLayout {

    /** Doors and windows on a wall as non-overlapping spans, ordered from the start corner. */
    fun openings(room: Room, wallIndex: Int): List<WallSpan> {
        val length = RoomGeometry.wallLengthMm(room, wallIndex)
        val spans = room.wallElements
            .filter { it.wallIndex == wallIndex && (it.type == WallElementType.DOOR || it.type == WallElementType.WINDOW) }
            .map {
                val start = it.offsetFromStartMm.toDouble().coerceIn(0.0, length)
                WallSpan(start, (start + it.widthMm).coerceAtMost(length))
            }
            .filter { it.lengthMm >= 1.0 }
            .sortedBy { it.startMm }
        val merged = mutableListOf<WallSpan>()
        for (span in spans) {
            val last = merged.lastOrNull()
            if (last != null && span.startMm < last.endMm) {
                merged[merged.lastIndex] = WallSpan(last.startMm, maxOf(last.endMm, span.endMm))
            } else {
                merged += span
            }
        }
        return merged
    }

    /** Parts of the line [from]..[to] along the wall that are not interrupted by an opening. */
    fun solidSpans(room: Room, wallIndex: Int, from: Double, to: Double): List<WallSpan> {
        val result = mutableListOf<WallSpan>()
        var cursor = from
        for (opening in openings(room, wallIndex)) {
            if (opening.startMm - cursor >= 1.0) result += WallSpan(cursor, opening.startMm)
            cursor = maxOf(cursor, opening.endMm)
        }
        if (to - cursor >= 1.0) result += WallSpan(cursor, to)
        return result
    }

    /**
     * Dimension chain of a wall with openings: corner to opening, opening, gap, … up to the other
     * corner. Empty when the wall has no door or window.
     */
    fun openingDimensions(room: Room, wallIndex: Int): List<WallSpan> {
        val openings = openings(room, wallIndex)
        if (openings.isEmpty()) return emptyList()
        val length = RoomGeometry.wallLengthMm(room, wallIndex)
        val stops = (listOf(0.0) + openings.flatMap { listOf(it.startMm, it.endMm) } + length).distinct()
        return stops.zipWithNext { a, b -> WallSpan(a, b) }.filter { it.lengthMm >= 1.0 }
    }

    /**
     * Outer corners of the walls: `first` belongs to the start and `second` to the end of each wall.
     * Neighbouring walls meet in one point even when their thickness differs.
     */
    fun outerCorners(vertices: List<Point2D>, thicknessMm: (Int) -> Int): List<Pair<Point2D, Point2D>> {
        val n = vertices.size
        if (n < 3) return emptyList()
        val offset = List(n) { i ->
            val normal = RoomGeometry.outwardNormal(vertices, i)
            val t = thicknessMm(i)
            fun shift(p: Point2D) = Point2D(p.xMm + normal.xMm * t, p.yMm + normal.yMm * t)
            shift(vertices[i]) to shift(vertices[(i + 1) % n])
        }
        // Corner between wall i-1 and wall i, null when the walls continue in one line or the tip would be too long.
        val joined = List(n) { i ->
            val before = offset[(i - 1 + n) % n]
            val after = offset[i]
            RoomEditing.lineIntersection(before.first, before.second, after.first, after.second)?.takeIf {
                val thickest = maxOf(thicknessMm((i - 1 + n) % n), thicknessMm(i))
                RoomGeometry.distanceMm(it, vertices[i]) <= thickest * MITER_LIMIT
            }
        }
        return List(n) { i -> (joined[i] ?: offset[i].first) to (joined[(i + 1) % n] ?: offset[i].second) }
    }

    /**
     * Leaf of a hinged door between [start] and [end] (in the direction of the wall),
     * or null for a sliding door.
     */
    fun doorLeaf(start: Point2D, end: Point2D, outward: Point2D, swing: DoorSwing): DoorLeaf? {
        if (swing == DoorSwing.SLIDING) return null
        val inward = swing == DoorSwing.INWARD_LEFT || swing == DoorSwing.INWARD_RIGHT
        val hingeAtStart = swing == DoorSwing.INWARD_LEFT || swing == DoorSwing.OUTWARD_LEFT
        val hinge = if (hingeAtStart) start else end
        val latch = if (hingeAtStart) end else start
        val reach = RoomGeometry.distanceMm(start, end) * if (inward) -1.0 else 1.0
        return DoorLeaf(hinge, latch, Point2D(hinge.xMm + outward.xMm * reach, hinge.yMm + outward.yMm * reach))
    }

    /**
     * Point for the room label: the centroid when it is comfortably inside the room, otherwise
     * the inner point furthest from all walls (an L-shaped room can have its centroid outside).
     */
    fun labelPoint(vertices: List<Point2D>): Point2D {
        val box = RoomGeometry.boundingBox(vertices)
        val centroid = RoomGeometry.centroid(vertices)
        val inside = (0 until LABEL_GRID * LABEL_GRID).map {
            Point2D(
                box.minX + box.width * (it % LABEL_GRID + 0.5) / LABEL_GRID,
                box.minY + box.height * (it / LABEL_GRID + 0.5) / LABEL_GRID
            )
        }.filter { RoomGeometry.contains(vertices, it) }
        val best = inside.maxByOrNull { distanceToWalls(vertices, it) } ?: return centroid
        val centroidIsFine = RoomGeometry.contains(vertices, centroid) &&
            distanceToWalls(vertices, centroid) >= distanceToWalls(vertices, best) * 0.7
        return if (centroidIsFine) centroid else best
    }

    private fun distanceToWalls(vertices: List<Point2D>, p: Point2D): Double = vertices.indices.minOf { i ->
        val a = vertices[i]
        val b = vertices[(i + 1) % vertices.size]
        val dx = b.xMm - a.xMm
        val dy = b.yMm - a.yMm
        val lengthSq = dx * dx + dy * dy
        val t = if (lengthSq < 1e-9) 0.0 else (((p.xMm - a.xMm) * dx + (p.yMm - a.yMm) * dy) / lengthSq).coerceIn(0.0, 1.0)
        RoomGeometry.distanceMm(p, Point2D(a.xMm + dx * t, a.yMm + dy * t))
    }

    private const val LABEL_GRID = 15
    private val MITER_LIMIT = 1.0 / abs(sin(Math.toRadians(15.0)))
}
