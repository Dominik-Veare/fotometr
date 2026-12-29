package cz.fotometr.app.domain.export

import cz.fotometr.app.domain.geometry.Outlets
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

    @Test
    fun `R12 DXF transliterates Czech diacritics and superscripts to pure ASCII`() {
        val room = rectRoom(name = "Obývák – přízemí (Ložnice)")
        val apartment = Apartment(id = "apt-cz", name = "Řadový dům", rooms = listOf(room))

        val dxf = DxfExporter.export(apartment, DxfUnit.MILLIMETERS)

        assertTrue("Expected transliterated room name in DXF", dxf.contains("1\nObyvak - prizemi (Loznice)\n"))
        assertTrue("Expected ASCII m2 instead of superscript", dxf.contains("12.00 m2") || dxf.contains("12,00 m2"))
        assertTrue(
            "All characters in AC1009 DXF must be 7-bit ASCII",
            dxf.all { it.code in 0x0A..0x7E }
        )
    }

    @Test
    fun `room label uses the English height symbol by default`() {
        val dxf = DxfExporter.export(Apartment(id = "a", name = "Flat", rooms = listOf(rectRoom())), DxfUnit.MILLIMETERS)
        assertTrue("Expected English ceiling height label", dxf.contains("1\nh = 2,65 m\n"))
        assertFalse("Czech height symbol must not be hard-coded", dxf.contains("1\nv = 2,65 m\n"))
    }

    @Test
    fun `Czech labels with diacritics are transliterated and keep the file pure ASCII`() {
        val labels = DxfLabels(ceilingHeightSymbol = "Výška stropu – světlá (měřeno) ²")
        val room = rectRoom(name = "Dětský pokoj")
        val apartment = Apartment(id = "apt-cz", name = "Žluťoučký byt", rooms = listOf(room))

        for (unit in DxfUnit.values()) {
            val dxf = DxfExporter.export(apartment, unit, labels)
            assertTrue(
                "Expected transliterated label in DXF ($unit)",
                dxf.contains("1\nVyska stropu - svetla (mereno) 2 = 2,65 m\n")
            )
            assertTrue("Expected transliterated room name ($unit)", dxf.contains("1\nDetsky pokoj\n"))
            assertTrue(
                "All characters in AC1009 DXF must be 7-bit ASCII ($unit)",
                dxf.all { it.code in 0x0A..0x7E }
            )
            assertEquals(dxf, String(dxf.toByteArray(Charsets.US_ASCII), Charsets.US_ASCII))
        }
    }

    private fun wallLine(x1: Int, y1: Int, x2: Int, y2: Int) =
        "0\nLINE\n8\nWALLS\n10\n$x1\n20\n$y1\n30\n0\n11\n$x2\n21\n$y2\n31\n0\n"

    @Test
    fun `outer wall faces meet at mitered corners`() {
        // Default wall thickness 400 mm -> outer rectangle from (-400,-400) to (4400,3400); DXF flips Y
        val dxf = DxfExporter.export(Apartment(id = "a", name = "Byt", rooms = listOf(rectRoom())), DxfUnit.MILLIMETERS)

        assertTrue(dxf.contains(wallLine(-400, 400, 4400, 400)))
        assertTrue(dxf.contains(wallLine(4400, 400, 4400, -3400)))
        assertTrue(dxf.contains(wallLine(4400, -3400, -400, -3400)))
        assertTrue(dxf.contains(wallLine(-400, -3400, -400, 400)))
    }

    @Test
    fun `wall faces are interrupted across door and window openings`() {
        val door = WallElement(
            id = "door", wallIndex = 0, type = WallElementType.DOOR,
            offsetFromStartMm = 1000, widthMm = 800, heightMm = 1970
        )
        val window = WallElement(
            id = "window", wallIndex = 0, type = WallElementType.WINDOW,
            offsetFromStartMm = 2500, widthMm = 1000, heightMm = 1400, elevationMm = 900
        )
        val radiator = WallElement(
            id = "rad", wallIndex = 2, type = WallElementType.RADIATOR,
            offsetFromStartMm = 1000, widthMm = 1000, heightMm = 600
        )
        val room = rectRoom(wallElements = listOf(door, window, radiator))
        val dxf = DxfExporter.export(Apartment(id = "a", name = "Byt", rooms = listOf(room)), DxfUnit.MILLIMETERS)

        // Inner face of wall 0 is split into three pieces around the two openings
        assertFalse(dxf.contains(wallLine(0, 0, 4000, 0)))
        assertTrue(dxf.contains(wallLine(0, 0, 1000, 0)))
        assertTrue(dxf.contains(wallLine(1800, 0, 2500, 0)))
        assertTrue(dxf.contains(wallLine(3500, 0, 4000, 0)))
        // Outer face likewise (offset 400 mm outward = +400 in flipped DXF Y)
        assertFalse(dxf.contains(wallLine(-400, 400, 4400, 400)))
        assertTrue(dxf.contains(wallLine(-400, 400, 1000, 400)))
        assertTrue(dxf.contains(wallLine(1800, 400, 2500, 400)))
        assertTrue(dxf.contains(wallLine(3500, 400, 4400, 400)))
        // A radiator is not an opening: wall 2 stays in one piece
        assertTrue(dxf.contains(wallLine(4000, -3000, 0, -3000)))
    }

    @Test
    fun `meter dimension labels keep millimetre precision`() {
        val room = rectRoom(widthMm = 3454.0, heightMm = 3000.0)
        val dxf = DxfExporter.export(Apartment(id = "a", name = "Byt", rooms = listOf(room)), DxfUnit.METERS)
        assertTrue(dxf.contains("1\n3.454\n"))
        assertFalse(dxf.contains("1\n3.45\n"))
    }

    @Test
    fun `room label uses net floor area with pillars subtracted`() {
        val pillar = InteriorElement(
            id = "p", shape = PillarShape.RECTANGULAR, center = Point2D(2000.0, 1500.0),
            widthMm = 1000, depthMm = 1000
        )
        val room = rectRoom(interiorElements = listOf(pillar))
        val dxf = DxfExporter.export(Apartment(id = "a", name = "Byt", rooms = listOf(room)), DxfUnit.MILLIMETERS)
        assertTrue(dxf.contains("11.00 m2") || dxf.contains("11,00 m2"))
        assertFalse(dxf.contains("12.00 m2") || dxf.contains("12,00 m2"))
    }

    @Test
    fun `wall with a window is dimensioned as a whole and from corner to opening`() {
        val room = rectRoom(
            wallElements = listOf(
                WallElement(id = "w", wallIndex = 0, type = WallElementType.WINDOW, offsetFromStartMm = 1000, widthMm = 1250, heightMm = 1400)
            )
        )

        val texts = dimensionTexts(DxfExporter.export(Apartment(name = "Byt", rooms = listOf(room)), DxfUnit.MILLIMETERS))

        assertEquals(listOf("4000", "1000", "1250", "1750", "3000", "4000", "3000"), texts)
    }

    @Test
    fun `outlets are symbols on their own layer with count and height`() {
        val sockets = Outlets.place(WallElementType.SOCKET, 0, 1000, 300, 2, wallLengthMm = 4000, ceilingHeightMm = 2650)
        val dxf = DxfExporter.export(Apartment(name = "Byt", rooms = listOf(rectRoom(wallElements = listOf(sockets)))), DxfUnit.MILLIMETERS)

        assertTrue(dxf.contains("0\nCIRCLE\n8\nOUTLETS\n"))
        assertTrue(dxf.contains("\n1\n2x 300\n"))
        // Outlets are not openings, the wall is dimensioned only as a whole.
        assertEquals(listOf("4000", "3000", "4000", "3000"), dimensionTexts(dxf))
        assertTrue(dxf.all { it.code < 128 })
    }

    private fun dimensionTexts(dxf: String): List<String> =
        dxf.split("0\nTEXT\n").drop(1)
            .filter { it.startsWith("8\nDIMENSIONS\n") }
            .map { it.substringAfter("\n1\n").substringBefore("\n") }
}
