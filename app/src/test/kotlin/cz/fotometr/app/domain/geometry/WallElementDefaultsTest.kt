package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Test

class WallElementDefaultsTest {

    @Test
    fun oppositeCornersGiveHeightAndSill() {
        val size = measuredSizeOf(WallElementType.WINDOW, 1500, 2204, 851, 2600)
        assertEquals(WallElementSize(1500, 1350, 850, 0), size)
    }

    @Test
    fun pointsAtTheSameHeightKeepTheUsualSize() {
        assertEquals(WallElementSize(1500, 1400, 900, 0), measuredSizeOf(WallElementType.WINDOW, 1500, 1000, 1080, 2600))
    }

    @Test
    fun elementStaysBetweenFloorAndCeiling() {
        val niche = measuredSizeOf(WallElementType.NICHE, 1000, 40, 2900, 2500)
        assertEquals(0, niche.elevationMm)
        assertEquals(2500, niche.heightMm)
        assertEquals(1970, measuredSizeOf(WallElementType.DOOR, 800, 0, 1500, 2600).heightMm)
        assertEquals(1300, defaultSizeOf(WallElementType.WINDOW, 2200).heightMm)
    }
}
