package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallLayoutTest {

    private fun element(type: WallElementType, offset: Int, width: Int) =
        WallElement(wallIndex = 0, type = type, offsetFromStartMm = offset, widthMm = width, heightMm = 1400)

    private val room = RoomGeometry.createRectangleRoom("Pokoj", 4000, 3000).copy(
        wallElements = listOf(
            element(WallElementType.WINDOW, 2000, 1200),
            element(WallElementType.DOOR, 300, 800),
            element(WallElementType.RADIATOR, 2100, 1000)
        )
    )

    @Test
    fun wallIsInterruptedOnlyByDoorsAndWindows() {
        assertEquals(
            listOf(WallSpan(-150.0, 300.0), WallSpan(1100.0, 2000.0), WallSpan(3200.0, 4150.0)),
            WallLayout.solidSpans(room, 0, -150.0, 4150.0)
        )
        assertEquals(listOf(WallSpan(0.0, 3000.0)), WallLayout.solidSpans(room, 1, 0.0, 3000.0))
    }

    @Test
    fun openingDimensionsAddUpToTheWall() {
        val chain = WallLayout.openingDimensions(room, 0)
        assertEquals(listOf(300.0, 800.0, 900.0, 1200.0, 800.0), chain.map { it.lengthMm })
        assertEquals(4000.0, chain.sumOf { it.lengthMm }, 1e-9)
        assertTrue(WallLayout.openingDimensions(room, 1).isEmpty())
    }

    @Test
    fun outerCornersJoinWallsOfDifferentThickness() {
        val corners = WallLayout.outerCorners(room.vertices) { if (it == 0) 300 else 150 }
        assertEquals(Point2D(-150.0, -300.0), corners[0].first)
        assertEquals(Point2D(4150.0, -300.0), corners[0].second)
        corners.indices.forEach { i -> assertEquals(corners[i].second, corners[(i + 1) % corners.size].first) }
    }

    @Test
    fun outerCornersOfWallSplitInOneLineDoNotJump() {
        val split = RoomEditing.splitWall(RoomGeometry.createRectangleRoom("Pokoj", 4000, 3000), 0)
        val corners = WallLayout.outerCorners(split.vertices) { 150 }
        assertEquals(Point2D(2000.0, -150.0), corners[0].second)
        assertEquals(Point2D(2000.0, -150.0), corners[1].first)
    }

    @Test
    fun doorLeafFollowsHingeSideAndDirection() {
        val start = Point2D(300.0, 0.0)
        val end = Point2D(1100.0, 0.0)
        val outward = Point2D(0.0, -1.0)
        fun leaf(swing: DoorSwing) = WallLayout.doorLeaf(start, end, outward, swing)

        assertEquals(DoorLeaf(start, end, Point2D(300.0, 800.0)), leaf(DoorSwing.INWARD_LEFT))
        assertEquals(DoorLeaf(end, start, Point2D(1100.0, 800.0)), leaf(DoorSwing.INWARD_RIGHT))
        assertEquals(DoorLeaf(start, end, Point2D(300.0, -800.0)), leaf(DoorSwing.OUTWARD_LEFT))
        assertEquals(DoorLeaf(end, start, Point2D(1100.0, -800.0)), leaf(DoorSwing.OUTWARD_RIGHT))
        assertNull(leaf(DoorSwing.SLIDING))
    }

    @Test
    fun labelStaysInsideAnLShapedRoom() {
        val narrowL = listOf(
            Point2D(0.0, 0.0), Point2D(5000.0, 0.0), Point2D(5000.0, 1000.0),
            Point2D(1000.0, 1000.0), Point2D(1000.0, 5000.0), Point2D(0.0, 5000.0)
        )
        assertTrue(RoomGeometry.contains(narrowL, WallLayout.labelPoint(narrowL)))
        val rectangle = RoomGeometry.createRectangleRoom("A", 4000, 3000).vertices
        assertEquals(RoomGeometry.centroid(rectangle), WallLayout.labelPoint(rectangle))
    }
}
