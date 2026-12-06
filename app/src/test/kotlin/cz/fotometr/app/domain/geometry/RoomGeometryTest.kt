package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class RoomGeometryTest {

    @Test
    fun rectangleAreaAndPerimeter() {
        val room = RoomGeometry.createRectangleRoom("Obývák", widthMm = 4500, heightMm = 3200)
        assertEquals(14.40, RoomGeometry.polygonAreaSqM(room.vertices), 1e-6)
        assertEquals(15400.0, RoomGeometry.perimeterMm(room), 1e-6)
        assertEquals(listOf(4500.0, 3200.0, 4500.0, 3200.0), RoomGeometry.allWallLengthsMm(room))
        assertTrue(RoomGeometry.isClockwise(room.vertices))

        // Outward normals for clockwise rectangle in +X right, +Y down
        val topNormal = RoomGeometry.outwardNormal(room.vertices, 0)
        val rightNormal = RoomGeometry.outwardNormal(room.vertices, 1)
        assertEquals(0.0, topNormal.xMm, 1e-6)
        assertEquals(-1.0, topNormal.yMm, 1e-6)
        assertEquals(1.0, rightNormal.xMm, 1e-6)
        assertEquals(0.0, rightNormal.yMm, 1e-6)
    }

    @Test
    fun lShapeAndTShapeAreas() {
        // 5m x 4m = 20 m², cut 2m x 1.5m = 3 m² -> 17 m²
        val lRoom = RoomGeometry.createLShapeRoom(
            name = "Chodba",
            totalWidthMm = 5000,
            totalHeightMm = 4000,
            cutWidthMm = 2000,
            cutHeightMm = 1500
        )
        assertEquals(17.0, RoomGeometry.polygonAreaSqM(lRoom.vertices), 1e-6)

        // Top 4m x 2m = 8 m², stem 1.5m x 3m = 4.5 m² -> 12.5 m²
        val tRoom = RoomGeometry.createTShapeRoom(
            name = "Hala",
            topWidthMm = 4000,
            topDepthMm = 2000,
            stemWidthMm = 1500,
            stemDepthMm = 3000
        )
        assertEquals(12.5, RoomGeometry.polygonAreaSqM(tRoom.vertices), 1e-6)
    }

    @Test
    fun netFloorAreaIncludesFloorNicheAndSubtractsPillars() {
        val baseRoom = RoomGeometry.createRectangleRoom("Kuchyně", widthMm = 4000, heightMm = 3000)
        val room = baseRoom.copy(
            wallElements = listOf(
                // Floor-level niche (elevation = 0): +1.0m * 0.5m = +0.50 m²
                WallElement(
                    wallIndex = 0,
                    type = WallElementType.NICHE,
                    offsetFromStartMm = 500,
                    widthMm = 1000,
                    heightMm = 2200,
                    elevationMm = 0,
                    depthMm = 500
                ),
                // Wall niche above floor (elevation = 900): should NOT add to floor area
                WallElement(
                    wallIndex = 1,
                    type = WallElementType.NICHE,
                    offsetFromStartMm = 500,
                    widthMm = 800,
                    heightMm = 800,
                    elevationMm = 900,
                    depthMm = 300
                )
            ),
            interiorElements = listOf(
                // Rectangular pillar: -0.4m * 0.5m = -0.20 m²
                InteriorElement(
                    label = "Sloup 1",
                    shape = PillarShape.RECTANGULAR,
                    center = Point2D(1500.0, 1500.0),
                    widthMm = 400,
                    depthMm = 500
                ),
                // Circular pillar diameter 600mm (r = 300mm): -PI * 0.09 m²
                InteriorElement(
                    label = "Sloup 2",
                    shape = PillarShape.CIRCULAR,
                    center = Point2D(2800.0, 1500.0),
                    widthMm = 600
                )
            )
        )

        val expected = 12.0 + 0.50 - 0.20 - (PI * 0.3 * 0.3)
        assertEquals(expected, RoomGeometry.netFloorAreaSqM(room), 1e-6)
    }

    @Test
    fun autoOrthogonalizeAlignsSlightlySkewedRectangleToExact90Degrees() {
        val skewed = listOf(
            Point2D(0.0, 0.0),
            Point2D(4000.0, 140.0),   // ~2.0° off horizontal
            Point2D(3910.0, 3060.0),  // ~1.8° off vertical
            Point2D(-70.0, 2970.0)    // ~1.3° off horizontal
        )

        val ortho = RoomGeometry.autoOrthogonalize(skewed, toleranceDeg = 5.0)
        assertEquals(4, ortho.size)

        // All adjacent edges should be orthogonal (dot product ~ 0)
        for (i in ortho.indices) {
            val a = ortho[i]
            val b = ortho[(i + 1) % ortho.size]
            val c = ortho[(i + 2) % ortho.size]
            val v1x = b.xMm - a.xMm
            val v1y = b.yMm - a.yMm
            val v2x = c.xMm - b.xMm
            val v2y = c.yMm - b.yMm
            val dot = v1x * v2x + v1y * v2y
            assertEquals("Corner $i should be 90°", 0.0, dot, 1e-3)
        }

        // Edge lengths remain close to original ~4000 mm and ~3000 mm
        val len0 = RoomGeometry.distanceMm(ortho[0], ortho[1])
        val len1 = RoomGeometry.distanceMm(ortho[1], ortho[2])
        assertTrue(abs(len0 - 4000.0) < 100.0)
        assertTrue(abs(len1 - 3000.0) < 100.0)
    }

    @Test
    fun updateWallLengthPreservesRectangleOrthogonalityAndClampsElements() {
        val door = WallElement(
            wallIndex = 0,
            type = WallElementType.DOOR,
            offsetFromStartMm = 3000,
            widthMm = 900,
            heightMm = 2000
        )
        val room = RoomGeometry.createRectangleRoom("Ložnice", widthMm = 4000, heightMm = 3000)
            .copy(wallElements = listOf(door))

        // Shorten top wall from 4000 mm to 3500 mm
        val updated = RoomGeometry.updateWallLength(room, wallIndex = 0, newLengthMm = 3500.0)

        assertEquals(3500.0, RoomGeometry.wallLengthMm(updated, 0), 1e-6)
        assertEquals(3000.0, RoomGeometry.wallLengthMm(updated, 1), 1e-6)
        assertEquals(3500.0, RoomGeometry.wallLengthMm(updated, 2), 1e-6)
        assertEquals(3000.0, RoomGeometry.wallLengthMm(updated, 3), 1e-6)

        // Verify right angles remain intact (no trapezoid)
        assertEquals(3500.0, updated.vertices[1].xMm, 1e-6)
        assertEquals(0.0, updated.vertices[1].yMm, 1e-6)
        assertEquals(3500.0, updated.vertices[2].xMm, 1e-6)
        assertEquals(3000.0, updated.vertices[2].yMm, 1e-6)

        // Door at offset 3000 + width 900 = 3900 > 3500 -> clamped to offset 2600
        val updatedDoor = updated.wallElements.single()
        assertEquals(2600, updatedDoor.offsetFromStartMm)
        assertTrue(updatedDoor.offsetFromStartMm + updatedDoor.widthMm <= 3500)
    }

    @Test
    fun snapRoomToApartmentAlignsWithPartitionGap() {
        val roomA = RoomGeometry.createRectangleRoom("Pokoj A", widthMm = 4000, heightMm = 3000)
        // Room B placed ~460 mm to the right of Room A and 40 mm off in Y (default wall thickness = 400 mm)
        val roomB = RoomGeometry.createRectangleRoom("Pokoj B", widthMm = 3000, heightMm = 3000)
            .copy(offsetXMm = 4460.0, offsetYMm = 40.0)

        val snap = RoomGeometry.snapRoomToApartment(roomB, listOf(roomA), snapThresholdMm = 220.0)
        assertTrue(snap.snapped)
        assertEquals(4400.0, snap.offsetXMm, 1e-6) // 4000 + 400 mm default wall gap
        assertEquals(0.0, snap.offsetYMm, 1e-6)    // endpoints aligned in Y

        // Far away room should not snap
        val farRoom = roomB.copy(offsetXMm = 5400.0, offsetYMm = 0.0)
        val noSnap = RoomGeometry.snapRoomToApartment(farRoom, listOf(roomA), snapThresholdMm = 220.0)
        assertFalse(noSnap.snapped)
        assertEquals(5400.0, noSnap.offsetXMm, 1e-6)
    }

    @Test
    fun snapRoomToApartmentAlignsSharedDoors() {
        // Room A: 4000x3000 with door on right wall (wallIndex 1: x=4000, y=0->3000) centered at y=1500
        val doorA = WallElement(
            id = "door-a",
            wallIndex = 1,
            type = WallElementType.DOOR,
            offsetFromStartMm = 1100,
            widthMm = 800,
            heightMm = 1970
        )
        val roomA = RoomGeometry.createRectangleRoom("Pokoj", widthMm = 4000, heightMm = 3000)
            .copy(wallElements = listOf(doorA))

        // Room B (Chodba): 2000x3000 with door on left wall (wallIndex 3: x=0, y=3000->0) centered at y=1000
        val doorB = WallElement(
            id = "door-b",
            wallIndex = 3,
            type = WallElementType.DOOR,
            offsetFromStartMm = 1600, // from y=3000 upward -> 3000 - 1600 - 400 = y=1000
            widthMm = 800,
            heightMm = 1970
        )
        // Placed ~450 mm to the right of Room A, slightly crooked (11°), and off in Y
        val roomB = RoomGeometry.createRectangleRoom("Chodba", widthMm = 2000, heightMm = 3000)
            .copy(wallElements = listOf(doorB), offsetXMm = 4450.0, offsetYMm = 300.0, rotationDeg = 11.0)

        val snap = RoomGeometry.snapRoomToApartment(roomB, listOf(roomA))
        assertTrue(snap.snapped)
        val match = snap.doorMatch
        assertTrue(match != null)
        assertEquals("door-b", match!!.movingElementId)
        assertEquals("door-a", match.targetElementId)
        assertEquals(0.0, snap.rotationDeg!!, 1e-4)  // crooked 11° room snapped rigidly straight to 0°
        assertEquals(4400.0, snap.offsetXMm, 1e-4)   // exact 400 mm default shared wall
        assertEquals(500.0, snap.offsetYMm, 1e-4)    // door B center aligns dead-on with door A center
    }

    @Test
    fun snapDraggedVertexSnapsRightAngleAndEqualLength() {
        val verts = listOf(
            Point2D(0.0, 0.0),
            Point2D(4000.0, 0.0),
            Point2D(4000.0, 3000.0),
            Point2D(0.0, 3000.0)
        )
        // Drag vertex 2 slightly off from (4000, 3000) -> (4035, 3025)
        val res = RoomGeometry.snapDraggedVertex(verts, draggingIndex = 2, rawPoint = Point2D(4035.0, 3025.0))
        assertTrue(res.snappedRightAngle)
        assertEquals(4000.0, res.point.xMm, 1e-6)
        assertEquals(3000.0, res.point.yMm, 1e-6)
    }

    @Test
    fun roomsOverlapPreventsRoomInsideRoomAndSkipsLinkedDoors() {
        val roomA = RoomGeometry.createRectangleRoom("Pokoj A", widthMm = 4000, heightMm = 3000)
        val roomInside = RoomGeometry.createRectangleRoom("Uvnitř", widthMm = 2000, heightMm = 1500)
            .copy(offsetXMm = 500.0, offsetYMm = 500.0)
        val roomAdjacent = RoomGeometry.createRectangleRoom("Vedle", widthMm = 2000, heightMm = 3000)
            .copy(offsetXMm = 4400.0, offsetYMm = 0.0)

        assertTrue(RoomGeometry.roomsOverlap(roomA, roomInside))
        assertFalse(RoomGeometry.roomsOverlap(roomA, roomAdjacent))

        // Already-linked door must not be hijacked by a third room's door
        val linkedDoorA = WallElement(
            id = "door-a",
            wallIndex = 1,
            type = WallElementType.DOOR,
            offsetFromStartMm = 1100,
            widthMm = 800,
            heightMm = 1970,
            linkedElementId = "door-other"
        )
        val roomAWithLinked = roomA.copy(wallElements = listOf(linkedDoorA))
        val thirdDoor = WallElement(
            id = "door-third",
            wallIndex = 3,
            type = WallElementType.DOOR,
            offsetFromStartMm = 1100,
            widthMm = 800,
            heightMm = 1970
        )
        val thirdRoom = RoomGeometry.createRectangleRoom("Třetí", widthMm = 2000, heightMm = 3000)
            .copy(wallElements = listOf(thirdDoor), offsetXMm = 4450.0, offsetYMm = 0.0)
        val snap = RoomGeometry.snapRoomToApartment(thirdRoom, listOf(roomAWithLinked))
        assertEquals(null, snap.doorMatch)
    }

    @Test
    fun czechUnitFormatting() {
        assertEquals("3,45 m", RoomGeometry.formatLength(3450.0, DisplayUnit.METERS))
        assertEquals("345 cm", RoomGeometry.formatLength(3450.0, DisplayUnit.CENTIMETERS))
        assertEquals("345,5 cm", RoomGeometry.formatLength(3455.0, DisplayUnit.CENTIMETERS))
        assertEquals("3450 mm", RoomGeometry.formatLength(3450.0, DisplayUnit.MILLIMETERS))
        assertEquals("18,45 m²", RoomGeometry.formatArea(18.45))
    }
}
