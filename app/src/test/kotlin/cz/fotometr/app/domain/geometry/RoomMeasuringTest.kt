package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Point2D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class RoomMeasuringTest {

    private val rectangle = RoomGeometry.createRectangleRoom("Pokoj", widthMm = 4000, heightMm = 3000)
    private val lShape = RoomGeometry.createLShapeRoom("Chodba", 5200, 4100, 2000, 1500)

    @Test
    fun settledVertexKeepsRightAngleWithUnroundedNeighbours() {
        val vertices = listOf(
            Point2D(1.7, 2.3), Point2D(4003.4, 2.3), Point2D(4003.4, 3011.8), Point2D(1.7, 3011.8)
        )
        val snap = RoomGeometry.snapDraggedVertex(vertices, 2, Point2D(4030.0, 3260.0))
        val settled = RoomMeasuring.settleDraggedVertex(vertices, 2, snap)

        assertEquals(4003.4, settled.xMm, 1e-9)
        assertEquals("Wall length is rounded to whole centimeters", 0.0, (settled.yMm - 2.3) % 10.0, 1e-6)
    }

    @Test
    fun settledVertexRoundsFreePositionToCentimeters() {
        val free = RoomMeasuring.settleDraggedVertex(rectangle.vertices, 2, VertexSnapResult(Point2D(3523.0, 2478.0)))
        assertEquals(Point2D(3520.0, 2480.0), free)
    }

    @Test
    fun rectangleNeedsOnlyTwoMeasuredWalls() {
        assertEquals(emptySet<Int>(), RoomMeasuring.wallsGivenByOthers(rectangle, emptySet()))
        assertEquals(setOf(2), RoomMeasuring.wallsGivenByOthers(rectangle, setOf(0)))
        assertEquals(setOf(2, 3), RoomMeasuring.wallsGivenByOthers(rectangle, setOf(0, 1)))
    }

    @Test
    fun measuringWallsInOrderNeverChangesAnAlreadyMeasuredOne() {
        val rooms = listOf(rectangle, lShape, RoomGeometry.createTShapeRoom("Hala", 4000, 2000, 1500, 3000))
        for (start in rooms) {
            var room = start
            val measured = linkedMapOf<Int, Double>()
            for (wall in start.vertices.indices) {
                if (wall in RoomMeasuring.wallsGivenByOthers(room, measured.keys)) continue
                val length = RoomGeometry.wallLengthMm(room, wall) + 37.0
                room = RoomGeometry.updateWallLength(room, wall, length)
                measured[wall] = length
            }
            assertEquals(start.vertices.size - 2, measured.size)
            measured.forEach { (wall, length) -> assertEquals(length, RoomGeometry.wallLengthMm(room, wall), 1e-6) }
        }
    }

    @Test
    fun measuringGoesAroundAndSkipsWallsGivenByOthers() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000)
        assertEquals(0, RoomMeasuring.nextWallToMeasure(room, emptySet(), emptySet()))
        assertEquals(1, RoomMeasuring.nextWallToMeasure(room, setOf(0), emptySet(), after = 0))
        assertNull(RoomMeasuring.nextWallToMeasure(room, setOf(0, 1), emptySet(), after = 1))
        assertEquals(3, RoomMeasuring.nextWallToMeasure(room, setOf(0), setOf(1), after = 1))
    }

    @Test
    fun hiddenCornerIsWhereTheWallsMeet() {
        val points = listOf(Point2D(1000.0, 0.0), Point2D(2500.0, 0.0), Point2D(4000.0, 900.0), Point2D(4000.0, 2200.0))
        val corner = RoomMeasuring.hiddenCorner(points)!!
        assertEquals(4000.0, corner.xMm, 1e-6)
        assertEquals(0.0, corner.yMm, 1e-6)
    }

    @Test
    fun hiddenCornerNeedsWallsThatMeetNearby() {
        val parallel = listOf(Point2D(0.0, 0.0), Point2D(1000.0, 0.0), Point2D(0.0, 3000.0), Point2D(1000.0, 3050.0))
        assertNull(RoomMeasuring.hiddenCorner(parallel))
        val farAway = listOf(Point2D(0.0, 0.0), Point2D(1000.0, 0.0), Point2D(9000.0, 9000.0), Point2D(9000.0, 8000.0))
        assertNull(RoomMeasuring.hiddenCorner(farAway))
        assertFalse(RoomMeasuring.isLongEnoughBase(Point2D(0.0, 0.0), Point2D(150.0, 0.0)))
    }
}
