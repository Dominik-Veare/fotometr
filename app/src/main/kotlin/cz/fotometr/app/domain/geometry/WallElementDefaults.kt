package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.WallElementType

data class WallElementSize(val widthMm: Int, val heightMm: Int, val elevationMm: Int, val depthMm: Int)

/** Usual size of a new element, always below the ceiling. */
fun defaultSizeOf(type: WallElementType, ceilingHeightMm: Int): WallElementSize {
    val size = when (type) {
        WallElementType.DOOR -> WallElementSize(800, 1970, 0, 0)
        WallElementType.WINDOW -> WallElementSize(1200, 1400, 900, 0)
        WallElementType.RADIATOR -> WallElementSize(1000, 600, 150, 120)
        WallElementType.NICHE -> WallElementSize(1000, 2200, 0, 400)
        WallElementType.CUSTOM -> WallElementSize(600, 600, 1000, 100)
        WallElementType.SOCKET, WallElementType.SWITCH, WallElementType.WATER, WallElementType.DRAIN, WallElementType.GAS ->
            WallElementSize(Outlets.FRAME_MM, Outlets.FRAME_MM, Outlets.usualHeightsMm(type).first() - Outlets.FRAME_MM / 2, 0)
    }
    return if (type.isOutlet) size else size.copy(heightMm = size.heightMm.coerceIn(100, (ceilingHeightMm - size.elevationMm).coerceAtLeast(100)))
}

/**
 * Size of an element captured by two points on a wall. When the points are opposite corners, their
 * heights above the floor give also the height of the element, otherwise the usual one is used.
 */
fun measuredSizeOf(type: WallElementType, widthMm: Int, heightAMm: Int, heightBMm: Int, ceilingHeightMm: Int): WallElementSize {
    val usual = defaultSizeOf(type, ceilingHeightMm).copy(widthMm = widthMm)
    val bottom = (minOf(heightAMm, heightBMm).coerceAtLeast(0) + 5) / 10 * 10
    val top = (maxOf(heightAMm, heightBMm).coerceAtMost(ceilingHeightMm) + 5) / 10 * 10
    if (type == WallElementType.DOOR || top - bottom < MIN_MEASURED_HEIGHT_MM) return usual
    // Nobody hits the floor line exactly
    val elevation = if (bottom < FLOOR_TOLERANCE_MM) 0 else bottom
    return usual.copy(heightMm = top - elevation, elevationMm = elevation)
}

private const val MIN_MEASURED_HEIGHT_MM = 200
private const val FLOOR_TOLERANCE_MM = 60
