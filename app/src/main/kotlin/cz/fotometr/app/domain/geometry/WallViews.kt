package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType

/** One wall as seen from inside the room; x runs from its left corner, y from the floor up. */
class WallView(val wallIndex: Int, val lengthMm: Double, val heightMm: Int, val items: List<Item>) {

    class Item(val element: WallElement, val leftMm: Double) {
        val rightMm: Double get() = leftMm + element.widthMm
        val centerMm: Double get() = leftMm + element.widthMm / 2.0
    }

    /**
     * Rows of dimensions under the wall, the one closest to it first: doors and windows, other
     * elements, centres of outlets. Every row runs from corner to corner; the total length is not included.
     */
    val dimensionRows: List<List<WallSpan>> by lazy {
        val (outlets, others) = items.partition { it.element.type.isOutlet }
        val (openings, rest) = others.partition { it.element.type == WallElementType.DOOR || it.element.type == WallElementType.WINDOW }
        listOf(
            openings.flatMap { listOf(it.leftMm, it.rightMm) },
            rest.flatMap { listOf(it.leftMm, it.rightMm) },
            outlets.map { it.centerMm }
        ).filter { it.isNotEmpty() }.map(::chain)
    }

    private fun chain(stops: List<Double>): List<WallSpan> =
        (stops.map { it.coerceIn(0.0, lengthMm) } + 0.0 + lengthMm)
            .sorted()
            .fold(emptyList<Double>()) { kept, stop -> if (kept.isEmpty() || stop - kept.last() >= 1.0) kept + stop else kept }
            .zipWithNext(::WallSpan)
}

object WallViews {

    /** Views of the walls that have something on them. */
    fun of(room: Room): List<WallView> {
        val clockwise = RoomGeometry.isClockwise(room.vertices)
        val byWall = room.wallElements.groupBy { it.wallIndex }
        return room.vertices.indices.mapNotNull { wall ->
            val length = RoomGeometry.wallLengthMm(room, wall)
            val elements = byWall[wall]
            if (elements == null || length < 1.0) return@mapNotNull null
            WallView(
                wallIndex = wall,
                lengthMm = length,
                heightMm = room.ceilingHeightMm,
                items = elements.map { element ->
                    val offset = element.offsetFromStartMm.toDouble()
                    WallView.Item(element, if (clockwise) offset else length - offset - element.widthMm)
                }.sortedBy { it.leftMm }
            )
        }
    }
}
