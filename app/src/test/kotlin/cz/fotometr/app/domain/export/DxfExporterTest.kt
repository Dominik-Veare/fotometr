package cz.fotometr.app.domain.export

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DoorSwing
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

class DxfExporterTest {

    private fun rectRoom(
        id: String = "room-1",
        name: String = "Obývák",
        widthMm: Double = 4000.0,
        heightMm: Double = 3000.0,
        offsetXMm: Double = 0.0,
        offsetYMm: Double = 0.0,
        wallElements: List<WallElement> = emptyList(),
        interiorElements: List<InteriorElement> = emptyList()
    ): Room = Room(
        id = id,
        name = name,
        vertices = listOf(
            Point2D(0.0, 0.0),
            Point2D(widthMm, 0.0),
            Point2D(widthMm, heightMm),
            Point2D(0.0, heightMm)
        ),
        ceilingHeightMm = 2650,
        wallElements = wallElements,
        interiorElements = interiorElements,
        offsetXMm = offsetXMm,
        offsetYMm = offsetYMm
    )

    @Test
    fun `export produces valid R12 structure with all required layers and EOF`() {
        val room = rectRoom(
            wallElements = listOf(
                WallElement(
                    id = "win-1",
                    wallIndex = 0,
                    type = WallElementType.WINDOW,
                    offsetFromStartMm = 1000,
                    widthMm = 1200,
                    heightMm = 1400,
                    elevationMm = 900
                ),
                WallElement(
                    id = "rad-1",
                    wallIndex = 0,
                    type = WallElementType.RADIATOR,
                    offsetFromStartMm = 1100,
                    widthMm = 1000,
                    heightMm = 600,
                    depthMm = 120
                ),
                WallElement(
                    id = "door-1",
                    wallIndex = 2,
                    type = WallElementType.DOOR,
                    offsetFromStartMm = 500,
                    widthMm = 800,
                    heightMm = 2000,
                    doorSwing = DoorSwing.INWARD_LEFT
                )
            )
        )
        val apartment = Apartment(id = "apt-1", name = "Byt 2+kk", rooms = listOf(room))

        val dxf = DxfExporter.export(apartment, DxfUnit.MILLIMETERS)

        assertTrue("DXF should start with 0\\nSECTION", dxf.startsWith("0\nSECTION\n"))
        assertTrue("DXF should contain HEADER section", dxf.contains("2\nHEADER\n"))
        assertTrue("DXF should contain AC1009 version", dxf.contains("\$ACADVER\n1\nAC1009\n"))
        assertTrue("DXF should contain TABLES section", dxf.contains("2\nTABLES\n"))
        assertTrue("DXF should contain ENTITIES section", dxf.contains("2\nENTITIES\n"))
        assertTrue("DXF should end with EOF", dxf.trimEnd().endsWith("0\nEOF"))

        val requiredLayers = listOf("WALLS", "DOORS", "WINDOWS", "ELEMENTS", "DIMENSIONS", "TEXT")
        for (layer in requiredLayers) {
            assertTrue(
                "Missing layer definition for $layer",
                dxf.contains("0\nLAYER\n2\n$layer\n")
            )
        }
    }

    @Test
    fun `coordinates and INSUNITS scale correctly between MILLIMETERS and METERS`() {
        val apartment = Apartment(
            id = "apt-scale",
            name = "Test",
            rooms = listOf(rectRoom(widthMm = 4000.0, heightMm = 3000.0))
        )

        val dxfMm = DxfExporter.export(apartment, DxfUnit.MILLIMETERS)
        val dxfM = DxfExporter.export(apartment, DxfUnit.METERS)

        // INSUNITS header code
        assertTrue(dxfMm.contains("\$INSUNITS\n70\n4\n"))
        assertTrue(dxfM.contains("\$INSUNITS\n70\n6\n"))

        // Wall 0: (0, 0) -> (4000, 0) in mm vs (0, 0) -> (4, 0) in m
        assertTrue(dxfMm.contains("0\nLINE\n8\nWALLS\n10\n0\n20\n0\n30\n0\n11\n4000\n21\n0\n31\n0\n"))
        assertTrue(dxfM.contains("0\nLINE\n8\nWALLS\n10\n0\n20\n0\n30\n0\n11\n4\n21\n0\n31\n0\n"))

        // Wall 1: (4000, 0) -> (4000, -3000) in DXF (Y is flipped)
        assertTrue(dxfMm.contains("0\nLINE\n8\nWALLS\n10\n4000\n20\n0\n30\n0\n11\n4000\n21\n-3000\n31\n0\n"))
        assertTrue(dxfM.contains("0\nLINE\n8\nWALLS\n10\n4\n20\n0\n30\n0\n11\n4\n21\n-3\n31\n0\n"))

        // Millimeter coordinate must not appear in meters output
        assertFalse(dxfM.contains("11\n4000\n"))
    }

    @Test
    fun `linked shared doors between two rooms are emitted only once`() {
        val doorInRoomA = WallElement(
            id = "door-a",
            wallIndex = 1,
            type = WallElementType.DOOR,
            offsetFromStartMm = 1000,
            widthMm = 800,
            heightMm = 2000,
            doorSwing = DoorSwing.INWARD_LEFT,
            linkedElementId = "door-b"
        )
        val doorInRoomB = WallElement(
            id = "door-b",
            wallIndex = 3,
            type = WallElementType.DOOR,
            offsetFromStartMm = 1200,
            widthMm = 800,
            heightMm = 2000,
            doorSwing = DoorSwing.OUTWARD_RIGHT,
            linkedElementId = "door-a"
        )

        val roomA = rectRoom(
            id = "room-a",
            name = "Pokoj A",
            offsetXMm = 0.0,
            wallElements = listOf(doorInRoomA)
        )
        val roomB = rectRoom(
            id = "room-b",
            name = "Pokoj B",
            offsetXMm = 4150.0,
            wallElements = listOf(doorInRoomB)
        )

        val apartment = Apartment(id = "apt-shared", name = "Sdílené dveře", rooms = listOf(roomA, roomB))
        val dxf = DxfExporter.export(apartment, DxfUnit.MILLIMETERS)

        val doorArcCount = Regex("0\\nARC\\n8\\nDOORS\\n").findAll(dxf).count()
        assertEquals("Shared linked door pair should emit exactly one door ARC", 1, doorArcCount)
    }

    @Test
    fun `circular pillar emits CIRCLE entity on ELEMENTS layer`() {
        val pillar = InteriorElement(
            id = "pillar-1",
            label = "Kruhový sloup",
            shape = PillarShape.CIRCULAR,
            center = Point2D(2000.0, 1500.0),
            widthMm = 400
        )
        val apartment = Apartment(
            id = "apt-pillar",
            name = "Sloup",
            rooms = listOf(rectRoom(interiorElements = listOf(pillar)))
        )

        val dxf = DxfExporter.export(apartment, DxfUnit.MILLIMETERS)

        assertTrue(
            "Expected CIRCLE entity on ELEMENTS layer with center (2000, -1500) and radius 200",
            dxf.contains("0\nCIRCLE\n8\nELEMENTS\n10\n2000\n20\n-1500\n30\n0\n40\n200\n")
        )
    }

    private val window = WallElement(
        id = "win", wallIndex = 0, type = WallElementType.WINDOW,
        offsetFromStartMm = 1000, widthMm = 1200, heightMm = 1400, elevationMm = 900
    )

    @Test
    fun `wall faces are interrupted by openings and dimensioned`() {
        val dxf = DxfExporter.export(Apartment(name = "Okno", rooms = listOf(rectRoom(wallElements = listOf(window)))))
        assertTrue(dxf.contains("0\nLINE\n8\nWALLS\n10\n0\n20\n0\n30\n0\n11\n1000\n21\n0\n31\n0\n"))
        assertTrue(dxf.contains("0\nLINE\n8\nWALLS\n10\n2200\n20\n0\n30\n0\n11\n4000\n21\n0\n31\n0\n"))
        assertFalse(dxf.contains("0\nLINE\n8\nWALLS\n10\n0\n20\n0\n30\n0\n11\n4000\n21\n0\n31\n0\n"))
        for (label in listOf("1000", "1200", "1800", "4000")) assertTrue(label, dxf.contains("\n1\n$label\n"))
    }

    @Test
    fun `door with a link to a deleted door is still drawn`() {
        val door = WallElement(
            id = "z", wallIndex = 1, type = WallElementType.DOOR, offsetFromStartMm = 500,
            widthMm = 800, heightMm = 1970, linkedElementId = "a"
        )
        val dxf = DxfExporter.export(Apartment(name = "Byt", rooms = listOf(rectRoom(wallElements = listOf(door)))))
        assertEquals(1, Regex("0\\nARC\\n8\\nDOORS\\n").findAll(dxf).count())
    }

    @Test
    fun `czech text is written in the announced code page and area is net`() {
        val pillar = InteriorElement(center = Point2D(2000.0, 1500.0), widthMm = 1000, depthMm = 1000)
        val apartment = Apartment(name = "Byt", rooms = listOf(rectRoom(name = "Ložnice č. 2", interiorElements = listOf(pillar))))
        val text = DxfExporter.exportBytes(apartment).toString(java.nio.charset.Charset.forName("windows-1250"))
        assertTrue(text.contains("\$DWGCODEPAGE\n3\nANSI_1250\n"))
        assertTrue(text.contains("\nLožnice č. 2\n"))
        assertTrue(text.contains("\n11,00 m\\U+00B2\n"))
    }
}
