package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElementType

/** Part of a wall, measured in mm from the start corner of the wall. */
data class WallSpan(val startMm: Double, val endMm: Double) {
    val lengthMm: Double get() = endMm - startMm
}

/** Positions of doors and windows along a wall. Shared by PDF and DXF. */
object WallOpenings {

    /** Doors and windows on a wall as non-overlapping spans, ordered from the start corner. */
    fun spans(room: Room, wallIndex: Int): List<WallSpan> {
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

    /**
     * Dimension chain of a wall with openings: corner to opening, opening, gap, … up to the other
     * corner. Empty when the wall has no door or window.
     */
    fun dimensionChain(room: Room, wallIndex: Int): List<WallSpan> {
        val openings = spans(room, wallIndex)
        if (openings.isEmpty()) return emptyList()
        val length = RoomGeometry.wallLengthMm(room, wallIndex)
        val stops = (listOf(0.0) + openings.flatMap { listOf(it.startMm, it.endMm) } + length).distinct()
        return stops.zipWithNext { a, b -> WallSpan(a, b) }.filter { it.lengthMm >= 1.0 }
    }
}
