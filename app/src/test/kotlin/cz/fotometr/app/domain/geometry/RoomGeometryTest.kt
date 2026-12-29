package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private fun element(
        id: String,
        wallIndex: Int,
        offsetMm: Int,
        widthMm: Int,
        type: WallElementType = WallElementType.WINDOW,
        linkedElementId: String? = null
    ) = WallElement(
        id = id,
        wallIndex = wallIndex,
        type = type,
        offsetFromStartMm = offsetMm,
        widthMm = widthMm,
        heightMm = 1200,
        linkedElementId = linkedElementId
    )

    @Test
    fun shorteningWallShrinksElementWiderThanWall() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000)
            .copy(wallElements = listOf(element("door", 0, 0, 900, WallElementType.DOOR)))
        val updated = RoomGeometry.updateWallLength(room, 0, 500.0)
        val door = updated.wallElements.single()
        assertEquals(0, door.offsetFromStartMm)
        assertEquals(500, door.widthMm)
    }

    @Test
    fun shorteningWallNeverLeavesElementsOverlapping() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(
            wallElements = listOf(element("e1", 0, 500, 900), element("e2", 0, 3000, 900))
        )
        val updated = RoomGeometry.updateWallLength(room, 0, 2000.0)
        val e1 = updated.wallElements.first { it.id == "e1" }
        val e2 = updated.wallElements.first { it.id == "e2" }
        assertEquals(200, e1.offsetFromStartMm)
        assertEquals(1100, e2.offsetFromStartMm)
        assertEquals(2000, e2.offsetFromStartMm + e2.widthMm)
        assertFalse(RoomGeometry.hasWallElementOverlap(updated.wallElements, 0, e1.offsetFromStartMm, e1.widthMm, "e1"))
    }

    @Test
    fun fitDropsElementsThatCannotFitAndOnesOnMissingWalls() {
        val room = RoomGeometry.createRectangleRoom("A", 1000, 3000).copy(
            wallElements = listOf(
                element("a", 0, 0, 600),
                element("b", 0, 600, 600),
                element("ghost", 9, 0, 500)
            )
        )
        val fitted = RoomGeometry.fitWallElementsToWalls(room)
        assertEquals(listOf("a"), fitted.wallElements.map { it.id })
    }

    @Test
    fun fitReturnsSameInstanceWhenRoomIsAlreadyValid() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000)
            .copy(wallElements = listOf(element("a", 0, 100, 800), element("b", 2, 100, 800)))
        assertTrue(RoomGeometry.fitWallElementsToWalls(room) === room)
    }

    @Test
    fun splitWallMovesElementsAndThicknessToCorrectHalves() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(
            wallElements = listOf(
                element("near", 0, 200, 600),
                element("far", 0, 2500, 800),
                element("bottom", 2, 1000, 900),
                element("left", 3, 500, 800)
            ),
            wallThicknessMm = mapOf(0 to 300, 3 to 150)
        )
        val split = RoomGeometry.splitWall(room, 0)

        assertEquals(5, split.vertices.size)
        assertEquals(Point2D(2000.0, 0.0), split.vertices[1])
        fun elem(id: String) = split.wallElements.first { it.id == id }
        assertEquals(0, elem("near").wallIndex)
        assertEquals(200, elem("near").offsetFromStartMm)
        assertEquals(1, elem("far").wallIndex)
        assertEquals(500, elem("far").offsetFromStartMm)
        assertEquals(3, elem("bottom").wallIndex)
        assertEquals(4, elem("left").wallIndex)
        assertEquals(mapOf(0 to 300, 1 to 300, 4 to 150), split.wallThicknessMm)
    }

    @Test
    fun splitWallDoesNotCutThroughOrMoveAnElement() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(
            wallElements = listOf(
                element("window", 0, 1500, 1200),
                element("radiator", 0, 1400, 1000).copy(type = WallElementType.RADIATOR)
            )
        )
        val split = RoomGeometry.splitWall(room, 0)

        fun placeOf(from: Room, id: String): Double {
            val elem = from.wallElements.first { it.id == id }
            return from.vertices[elem.wallIndex].xMm + elem.offsetFromStartMm
        }
        assertEquals(Point2D(1400.0, 0.0), split.vertices[1])
        for (id in listOf("window", "radiator")) assertEquals(placeOf(room, id), placeOf(split, id), 0.0)
        assertEquals(listOf(1200, 1000), split.wallElements.map { it.widthMm })
    }

    @Test
    fun elementStoredBehindTheEndOfItsWallIsRepaired() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(
            wallElements = listOf(element("door", 0, 5200, 900).copy(linkedElementId = "deleted"))
        )
        val repaired = RoomGeometry.repairStoredApartment(Apartment(name = "Byt", rooms = listOf(room)))
        val door = repaired.rooms.single().wallElements.single()

        assertEquals(3100, door.offsetFromStartMm)
        assertNull(door.linkedElementId)
    }

    @Test
    fun removeVertexIsInverseOfSplitWall() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(
            wallElements = listOf(
                element("near", 0, 200, 600),
                element("far", 0, 2500, 800),
                element("bottom", 2, 1000, 900),
                element("left", 3, 500, 800)
            ),
            wallThicknessMm = mapOf(0 to 300, 3 to 150)
        )
        val restored = RoomGeometry.removeVertex(RoomGeometry.splitWall(room, 0), 1)

        assertEquals(room.vertices, restored.vertices)
        assertEquals(room.wallElements, restored.wallElements)
        assertEquals(room.wallThicknessMm, restored.wallThicknessMm)
    }

    @Test
    fun removeFirstVertexReindexesAllWalls() {
        val room = Room(
            name = "Pentagon",
            vertices = listOf(
                Point2D(0.0, 0.0),
                Point2D(2000.0, 0.0),
                Point2D(4000.0, 0.0),
                Point2D(4000.0, 3000.0),
                Point2D(0.0, 3000.0)
            ),
            wallElements = listOf(element("right", 2, 1000, 900), element("left", 4, 1000, 500)),
            wallThicknessMm = mapOf(2 to 150)
        )
        val updated = RoomGeometry.removeVertex(room, 0)

        assertEquals(4, updated.vertices.size)
        assertEquals(Point2D(2000.0, 0.0), updated.vertices[0])
        // Wall (4000,0)->(4000,3000) was index 2, is index 1 now
        assertEquals(1, updated.wallElements.first { it.id == "right" }.wallIndex)
        // Old closing wall 4 merged with old wall 0 into the new closing wall 3
        val left = updated.wallElements.first { it.id == "left" }
        assertEquals(3, left.wallIndex)
        assertEquals(1000, left.offsetFromStartMm)
        assertEquals(mapOf(1 to 150), updated.wallThicknessMm)
    }

    @Test
    fun removeVertexRefusesToGoBelowTriangle() {
        val triangle = Room(
            name = "T",
            vertices = listOf(Point2D(0.0, 0.0), Point2D(3000.0, 0.0), Point2D(0.0, 3000.0))
        )
        assertTrue(RoomGeometry.removeVertex(triangle, 1) === triangle)
    }

    @Test
    fun roomInsideNotchOfLShapeDoesNotCountAsOverlap() {
        val lRoom = RoomGeometry.createLShapeRoom("L", 5000, 4000, cutWidthMm = 3000, cutHeightMm = 2500)
        val inNotch = RoomGeometry.createRectangleRoom("B", 2400, 2100)
            .copy(offsetXMm = 2400.0, offsetYMm = 0.0)
        assertFalse(RoomGeometry.roomsOverlap(lRoom, inNotch))
        assertFalse(RoomGeometry.roomsOverlap(inNotch, lRoom))

        val insideL = RoomGeometry.createRectangleRoom("C", 1000, 1000)
            .copy(offsetXMm = 500.0, offsetYMm = 2800.0)
        assertTrue(RoomGeometry.roomsOverlap(lRoom, insideL))
        assertTrue(RoomGeometry.roomsOverlap(insideL, lRoom))
    }

    @Test
    fun danglingDoorLinksAreClearedButValidOnesKept() {
        val roomA = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(
            wallElements = listOf(
                element("a1", 1, 500, 800, WallElementType.DOOR, linkedElementId = "b1"),
                element("a2", 2, 500, 800, WallElementType.DOOR, linkedElementId = "deleted")
            )
        )
        val roomB = RoomGeometry.createRectangleRoom("B", 4000, 3000).copy(
            wallElements = listOf(element("b1", 3, 500, 800, WallElementType.DOOR, linkedElementId = "a1"))
        )
        val apartment = cz.fotometr.app.domain.model.Apartment(name = "Byt", rooms = listOf(roomA, roomB))

        val cleaned = RoomGeometry.clearDanglingDoorLinks(apartment)
        val elems = cleaned.rooms.flatMap { it.wallElements }.associateBy { it.id }
        assertEquals("b1", elems.getValue("a1").linkedElementId)
        assertEquals("a1", elems.getValue("b1").linkedElementId)
        assertEquals(null, elems.getValue("a2").linkedElementId)

        assertTrue(RoomGeometry.clearDanglingDoorLinks(cleaned) === cleaned)
    }

    @Test
    fun alignVerticesToLongestWallStraightensTiltedArRoom() {
        val angleRad = Math.toRadians(28.0)
        val cosA = kotlin.math.cos(angleRad)
        val sinA = kotlin.math.sin(angleRad)
        val raw = listOf(
            Point2D(0.0, 0.0),
            Point2D(5000.0, 0.0),
            Point2D(5000.0, 3200.0),
            Point2D(0.0, 3200.0)
        ).map { p ->
            Point2D(p.xMm * cosA - p.yMm * sinA + 1234.0, p.xMm * sinA + p.yMm * cosA - 567.0)
        }

        val aligned = RoomGeometry.alignVerticesToLongestWall(raw)
        val box = RoomGeometry.boundingBox(aligned)
        assertEquals(0.0, box.minX, 1e-6)
        assertEquals(0.0, box.minY, 1e-6)
        assertEquals(5000.0, box.width, 1e-3)
        assertEquals(3200.0, box.height, 1e-3)
    }

    @Test
    fun orientedBoundingBoxAlignsRulersWithTiltedRoomAndParallelRooms() {
        val tiltedRoom = RoomGeometry.createRectangleRoom("AR", 4500, 3000)
            .copy(rotationDeg = 22.0)
        val obbSingle = RoomGeometry.orientedBoundingBox(listOf(RoomGeometry.roomWorldVertices(tiltedRoom)))!!
        assertEquals(4500.0, obbSingle.widthMm, 1e-2)
        assertEquals(3000.0, obbSingle.heightMm, 1e-2)

        // Two rooms sharing the same 22° angle side-by-side along their local X axis
        val rad = Math.toRadians(22.0)
        val roomB = RoomGeometry.createRectangleRoom("AR2", 2500, 3000).copy(
            offsetXMm = 4900.0 * kotlin.math.cos(rad),
            offsetYMm = 4900.0 * kotlin.math.sin(rad),
            rotationDeg = 22.0
        )
        val obbPair = RoomGeometry.orientedBoundingBox(
            listOf(RoomGeometry.roomWorldVertices(tiltedRoom), RoomGeometry.roomWorldVertices(roomB))
        )!!
        assertEquals(7400.0, obbPair.widthMm, 1.0)
        assertEquals(3000.0, obbPair.heightMm, 1.0)
    }

    @Test
    fun doorLinkIsClearedWhenTheOtherDoorDoesNotPointBack() {
        val roomA = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(
            wallElements = listOf(element("a1", 1, 500, 800, WallElementType.DOOR, linkedElementId = "b1"))
        )
        val roomB = RoomGeometry.createRectangleRoom("B", 4000, 3000).copy(
            wallElements = listOf(element("b1", 3, 500, 800, WallElementType.WINDOW, linkedElementId = "a1"))
        )
        val apartment = cz.fotometr.app.domain.model.Apartment(name = "Byt", rooms = listOf(roomA, roomB))

        val cleaned = RoomGeometry.clearDanglingDoorLinks(apartment)

        assertTrue(cleaned.rooms.flatMap { it.wallElements }.all { it.linkedElementId == null })
    }

    @Test
    fun leftDistanceIsMeasuredAsSeenFromInsideForBothWindings() {
        val clockwise = RoomGeometry.createRectangleRoom("A", 4000, 3000)
        val window = element("w", 0, 500, 1200, WallElementType.WINDOW)
        assertEquals(500, RoomGeometry.leftDistanceMm(clockwise, window))

        val counterClockwise = clockwise.copy(vertices = clockwise.vertices.reversed())
        val length = RoomGeometry.wallLengthMm(counterClockwise, 0).toInt()
        assertEquals(length - 500 - 1200, RoomGeometry.leftDistanceMm(counterClockwise, window))
    }

    @Test
    fun labelStaysInsideAnLShapedRoom() {
        val narrowL = RoomGeometry.createLShapeRoom("L", 5000, 5000, cutWidthMm = 4000, cutHeightMm = 4000)
        val label = RoomGeometry.labelPoint(narrowL.vertices)
        // The room is a 1 m wide strip along the left and the bottom side.
        assertTrue(label.xMm in 0.0..1000.0 || label.yMm in 4000.0..5000.0)

        val rectangle = RoomGeometry.createRectangleRoom("A", 4000, 3000).vertices
        assertEquals(RoomGeometry.centroid(rectangle), RoomGeometry.labelPoint(rectangle))
    }

    @Test
    fun scannedLShapeWithMeasuringErrorsIsStraightenedAtEveryCorner() {
        // 6.0 x 4.0 m, notch 2.4 x 1.5 m, every corner a few centimetres off as measured by AR
        val scanned = listOf(
            Point2D(0.0, 0.0), Point2D(3625.0, 18.0), Point2D(3580.0, 1522.0),
            Point2D(6021.0, 1480.0), Point2D(5985.0, 4030.0), Point2D(22.0, 3984.0)
        )
        val straight = RoomGeometry.autoOrthogonalize(RoomGeometry.alignVerticesToLongestWall(scanned))

        for (i in straight.indices) {
            val a = straight[(i + 5) % 6]
            val b = straight[i]
            val c = straight[(i + 1) % 6]
            val dot = (b.xMm - a.xMm) * (c.xMm - b.xMm) + (b.yMm - a.yMm) * (c.yMm - b.yMm)
            assertEquals("Corner $i", 0.0, dot, 1.0)
        }
        for (i in scanned.indices) {
            val before = RoomGeometry.distanceMm(scanned[i], scanned[(i + 1) % 6])
            val after = RoomGeometry.distanceMm(straight[i], straight[(i + 1) % 6])
            assertEquals("Wall $i", before, after, 60.0)
        }
    }
}
