package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class RoomEditingTest {

    private val rectangle = RoomGeometry.createRectangleRoom("Pokoj", widthMm = 4000, heightMm = 3000)
    private val lShape = RoomGeometry.createLShapeRoom("Chodba", 5200, 4100, 2000, 1500)

    private fun element(id: String, wall: Int, offset: Int, width: Int, type: WallElementType = WallElementType.WINDOW) =
        WallElement(id = id, wallIndex = wall, type = type, offsetFromStartMm = offset, widthMm = width, heightMm = 1400)

    private fun Room.elem(id: String) = wallElements.single { it.id == id }

    private fun Room.centerOf(id: String): Point2D {
        val e = elem(id)
        val a = vertices[e.wallIndex]
        val b = vertices[(e.wallIndex + 1) % vertices.size]
        val t = (e.offsetFromStartMm + e.widthMm / 2.0) / RoomGeometry.distanceMm(a, b)
        return Point2D(a.xMm + (b.xMm - a.xMm) * t, a.yMm + (b.yMm - a.yMm) * t)
    }

    private fun assertSamePlace(before: Room, after: Room, id: String) {
        val distance = RoomGeometry.distanceMm(before.centerOf(id), after.centerOf(id))
        assertTrue("Element $id moved by $distance mm", distance <= 1.0)
    }

    @Test
    fun splitWallKeepsElementsOnBothHalvesInPlace() {
        val room = rectangle.copy(
            wallElements = listOf(element("left", 0, 300, 900), element("right", 0, 2600, 1200), element("side", 2, 500, 800)),
            wallThicknessMm = mapOf(0 to 300, 2 to 100)
        )
        val split = RoomEditing.splitWall(room, 0)

        assertEquals(5, split.vertices.size)
        assertEquals(listOf(0, 1, 3), listOf("left", "right", "side").map { split.elem(it).wallIndex })
        listOf("left", "right", "side").forEach { assertSamePlace(room, split, it) }
        assertEquals(mapOf(0 to 300, 1 to 300, 3 to 100), split.wallThicknessMm)
    }

    @Test
    fun splitWallDoesNotCutThroughAnElement() {
        val room = rectangle.copy(
            wallElements = listOf(element("window", 0, 1500, 1200), element("radiator", 0, 1400, 1000, WallElementType.RADIATOR))
        )
        val split = RoomEditing.splitWall(room, 0)

        assertEquals(1400.0, split.vertices[1].xMm, 1e-6)
        listOf("window", "radiator").forEach { assertSamePlace(room, split, it) }
    }

    @Test
    fun removeVertexReversesSplit() {
        val room = rectangle.copy(
            wallElements = listOf(element("left", 0, 300, 900), element("right", 0, 2600, 1200), element("side", 2, 500, 800)),
            wallThicknessMm = mapOf(0 to 300, 2 to 100)
        )
        assertEquals(room, RoomEditing.removeVertex(RoomEditing.splitWall(room, 0), 1))
    }

    @Test
    fun removeVertexKeepsElementsOfOtherWallsInPlace() {
        for (removed in lShape.vertices.indices) {
            val n = lShape.vertices.size
            val room = lShape.copy(
                wallElements = lShape.vertices.indices.map { element("w$it", it, 200, 600) },
                wallThicknessMm = lShape.vertices.indices.associateWith { 100 + it }
            )
            val result = RoomEditing.removeVertex(room, removed)

            assertEquals(n - 1, result.vertices.size)
            val touched = setOf((removed - 1 + n) % n, removed)
            for (wall in lShape.vertices.indices - touched) {
                assertSamePlace(room, result, "w$wall")
                assertEquals(100 + wall, result.thicknessForWall(result.elem("w$wall").wallIndex))
            }
            assertEquals(1, touched.map { result.elem("w$it").wallIndex }.toSet().size)
        }
    }

    @Test
    fun triangleCannotLoseAnotherCorner() {
        val triangle = rectangle.copy(vertices = rectangle.vertices.take(3))
        assertSame(triangle, RoomEditing.removeVertex(triangle, 0))
    }

    @Test
    fun settledVertexKeepsRightAngleWithUnroundedNeighbours() {
        val vertices = listOf(
            Point2D(1.7, 2.3), Point2D(4003.4, 2.3), Point2D(4003.4, 3011.8), Point2D(1.7, 3011.8)
        )
        val snap = RoomGeometry.snapDraggedVertex(vertices, 2, Point2D(4030.0, 3260.0))
        val settled = RoomEditing.settleDraggedVertex(vertices, 2, snap)

        assertEquals(4003.4, settled.xMm, 1e-9)
        assertEquals("Wall length is rounded to whole centimeters", 0.0, (settled.yMm - 2.3) % 10.0, 1e-6)
    }

    @Test
    fun settledVertexRoundsFreePositionToCentimeters() {
        val free = RoomEditing.settleDraggedVertex(rectangle.vertices, 2, VertexSnapResult(Point2D(3523.0, 2478.0)))
        assertEquals(Point2D(3520.0, 2480.0), free)
    }

    @Test
    fun movedVertexPullsElementsBackOntoShorterWall() {
        val room = rectangle.copy(wallElements = listOf(element("door", 0, 3000, 900, WallElementType.DOOR)))
        val moved = RoomEditing.moveVertex(room, 1, Point2D(2000.0, 0.0))
        assertEquals(1100, moved.elem("door").offsetFromStartMm)
    }

    @Test
    fun alignToAxesStraightensRotatedOutline() {
        val angle = Math.toRadians(33.0)
        val rotated = lShape.vertices.map {
            Point2D(it.xMm * cos(angle) - it.yMm * sin(angle), it.xMm * sin(angle) + it.yMm * cos(angle))
        }
        val aligned = RoomEditing.alignToAxes(rotated)
        for (i in aligned.indices) {
            val a = aligned[i]
            val b = aligned[(i + 1) % aligned.size]
            assertTrue(minOf(abs(a.xMm - b.xMm), abs(a.yMm - b.yMm)) < 1e-6)
        }
        assertEquals(RoomGeometry.polygonAreaSqM(lShape.vertices), RoomGeometry.polygonAreaSqM(aligned), 1e-9)
    }

    @Test
    fun hiddenCornerIsWhereTheTwoWallsMeet() {
        val corner = RoomEditing.lineIntersection(
            Point2D(500.0, 0.0), Point2D(2500.0, 0.0), Point2D(4000.0, 900.0), Point2D(4000.0, 2500.0)
        )
        assertNotNull(corner)
        assertEquals(4000.0, corner!!.xMm, 1e-6)
        assertEquals(0.0, corner.yMm, 1e-6)
        assertNull(
            "Nearly parallel walls have no usable corner",
            RoomEditing.lineIntersection(Point2D(0.0, 0.0), Point2D(1000.0, 0.0), Point2D(0.0, 500.0), Point2D(1000.0, 600.0))
        )
    }

    @Test
    fun rectangleNeedsOnlyTwoMeasuredWalls() {
        assertEquals(emptySet<Int>(), RoomEditing.wallsGivenByOthers(rectangle, emptySet()))
        assertEquals(setOf(2), RoomEditing.wallsGivenByOthers(rectangle, setOf(0)))
        assertEquals(setOf(2, 3), RoomEditing.wallsGivenByOthers(rectangle, setOf(0, 1)))
    }

    @Test
    fun measuringWallsInOrderNeverChangesAnAlreadyMeasuredOne() {
        val rooms = listOf(rectangle, lShape, RoomGeometry.createTShapeRoom("Hala", 4000, 2000, 1500, 3000))
        for (start in rooms) {
            var room = start
            val measured = linkedMapOf<Int, Double>()
            for (wall in start.vertices.indices) {
                if (wall in RoomEditing.wallsGivenByOthers(room, measured.keys)) continue
                val length = RoomGeometry.wallLengthMm(room, wall) + 37.0
                room = RoomGeometry.updateWallLength(room, wall, length)
                measured[wall] = length
            }
            assertEquals(start.vertices.size - 2, measured.size)
            measured.forEach { (wall, length) -> assertEquals(length, RoomGeometry.wallLengthMm(room, wall), 1e-6) }
        }
    }

    @Test
    fun hiddenCornerIsWhereTheWallsMeet() {
        val points = listOf(Point2D(1000.0, 0.0), Point2D(2500.0, 0.0), Point2D(4000.0, 900.0), Point2D(4000.0, 2200.0))
        val corner = RoomEditing.hiddenCorner(points)!!
        assertEquals(4000.0, corner.xMm, 1e-6)
        assertEquals(0.0, corner.yMm, 1e-6)
    }

    @Test
    fun hiddenCornerNeedsWallsThatMeetNearby() {
        val parallel = listOf(Point2D(0.0, 0.0), Point2D(1000.0, 0.0), Point2D(0.0, 3000.0), Point2D(1000.0, 3050.0))
        assertNull(RoomEditing.hiddenCorner(parallel))
        val farAway = listOf(Point2D(0.0, 0.0), Point2D(1000.0, 0.0), Point2D(9000.0, 9000.0), Point2D(9000.0, 8000.0))
        assertNull(RoomEditing.hiddenCorner(farAway))
        assertFalse(RoomEditing.isLongEnoughBase(Point2D(0.0, 0.0), Point2D(150.0, 0.0)))
    }

    @Test
    fun measuringGoesAroundAndSkipsWallsGivenByOthers() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000)
        assertEquals(0, RoomEditing.nextWallToMeasure(room, emptySet(), emptySet()))
        assertEquals(1, RoomEditing.nextWallToMeasure(room, setOf(0), emptySet(), after = 0))
        assertNull(RoomEditing.nextWallToMeasure(room, setOf(0, 1), emptySet(), after = 1))
        assertEquals(3, RoomEditing.nextWallToMeasure(room, setOf(0), setOf(1), after = 1))
    }
}
