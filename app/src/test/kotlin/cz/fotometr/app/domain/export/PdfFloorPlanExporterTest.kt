package cz.fotometr.app.domain.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.JobInfo
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.RoomPhoto
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Runs the real PDF page drawing code on the JVM against a bitmap canvas (Robolectric cannot
 * create a native PdfDocument, so writing the file itself is not covered here). It catches
 * crashes and blank pages for every paper size, scale and unit, including awkward inputs
 * (no rooms, tiny rooms, very long names, broken geometry).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfFloorPlanExporterTest {

    private fun element(
        id: String,
        wallIndex: Int,
        type: WallElementType,
        offsetMm: Int,
        widthMm: Int,
        swing: DoorSwing = DoorSwing.INWARD_LEFT,
        linkedElementId: String? = null
    ) = WallElement(
        id = id,
        wallIndex = wallIndex,
        type = type,
        offsetFromStartMm = offsetMm,
        widthMm = widthMm,
        heightMm = if (type == WallElementType.DOOR) 2000 else 1400,
        elevationMm = if (type == WallElementType.WINDOW) 900 else 0,
        depthMm = if (type == WallElementType.NICHE || type == WallElementType.RADIATOR) 150 else 0,
        doorSwing = swing,
        linkedElementId = linkedElementId
    )

    private fun fullApartment(name: String = "Byt 3+kk"): Apartment {
        val living = RoomGeometry.createRectangleRoom("Obývací pokoj", 5200, 4100).copy(
            id = "living",
            wallElements = listOf(
                element("w1", 0, WallElementType.WINDOW, 1200, 1800),
                element("r1", 0, WallElementType.RADIATOR, 1300, 1200),
                element("d1", 1, WallElementType.DOOR, 1500, 800, DoorSwing.OUTWARD_RIGHT, linkedElementId = "d2"),
                element("n1", 2, WallElementType.NICHE, 800, 900),
                element("c1", 3, WallElementType.CUSTOM, 500, 600)
            ),
            interiorElements = listOf(
                InteriorElement(center = Point2D(2600.0, 2000.0)),
                InteriorElement(shape = PillarShape.CIRCULAR, center = Point2D(1000.0, 1000.0), rotationDeg = 30.0)
            )
        )
        val hall = RoomGeometry.createLShapeRoom("Chodba", 3000, 4100, 1200, 1500).copy(
            id = "hall",
            offsetXMm = 5600.0,
            wallElements = listOf(
                element("d2", 5, WallElementType.DOOR, 1800, 800, DoorSwing.INWARD_LEFT, linkedElementId = "d1"),
                element("d3", 0, WallElementType.DOOR, 300, 900, DoorSwing.SLIDING)
            )
        )
        val bath = RoomGeometry.createTShapeRoom("Koupelna", 2400, 900, 1000, 1200).copy(
            id = "bath",
            offsetXMm = 1000.0,
            offsetYMm = 4900.0,
            rotationDeg = 37.0
        )
        return Apartment(id = "apt", name = name, rooms = listOf(living, hall, bath))
    }

    /** Text, lines and photos, but not the pale table header bands or light grid lines. */
    private fun isDark(pixel: Int): Boolean =
        Color.red(pixel) + Color.green(pixel) + Color.blue(pixel) < 3 * 150

    /**
     * Draws every page and returns, per page, how many pixels are not white (or, with [darkOnly],
     * how many are dark: in portrait the element table gets narrower when a note or photo is
     * shown, so its pale header band alone would skew a plain non-white comparison).
     */
    private fun exportAndCheck(
        apartment: Apartment,
        paper: PdfPaperSize = PdfPaperSize.A4_LANDSCAPE,
        scale: PdfScaleOption = PdfScaleOption.AUTO,
        unit: DisplayUnit = DisplayUnit.METERS,
        darkOnly: Boolean = false,
        labels: PdfLabels = PdfLabels.Default,
        wallViews: Boolean = true,
        photoLoader: ((String) -> Bitmap?)? = null
    ): List<Int> {
        val pages = PdfFloorPlanExporter.pageCount(apartment, paper, wallViews)
        assertEquals(1 + apartment.rooms.size, PdfFloorPlanExporter.pageCount(apartment, paper, wallViews = false, photoPages = false))
        // Every room with wall elements has at least one page with views of its walls.
        if (wallViews) assertTrue(pages >= 1 + apartment.rooms.size + apartment.rooms.count { it.wallElements.isNotEmpty() })
        return (0 until pages).map { pageIndex ->
            val bitmap = Bitmap.createBitmap(paper.widthPt, paper.heightPt, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            if (photoLoader == null) {
                PdfFloorPlanExporter.drawPage(
                    Canvas(bitmap), apartment, pageIndex, paper, scale, unit, "06.12.2026", labels = labels, wallViews = wallViews
                )
            } else {
                PdfFloorPlanExporter.drawPage(
                    Canvas(bitmap), apartment, pageIndex, paper, scale, unit, "06.12.2026", photoLoader, labels, wallViews
                )
            }
            val pixels = IntArray(paper.widthPt * paper.heightPt)
            bitmap.getPixels(pixels, 0, paper.widthPt, 0, 0, paper.widthPt, paper.heightPt)
            bitmap.recycle()
            val inked = pixels.count { it != Color.WHITE }
            assertTrue("Page ${pageIndex + 1} ($paper, $scale, $unit) is blank", inked > 200)
            if (darkOnly) pixels.count { isDark(it) } else inked
        }
    }

    @Test
    fun exportsEveryPaperSizeScaleAndUnit() {
        val apartment = fullApartment()
        for (paper in PdfPaperSize.values()) {
            for (scale in PdfScaleOption.values()) {
                for (unit in DisplayUnit.values()) {
                    exportAndCheck(apartment, paper, scale, unit)
                }
            }
        }
    }

    @Test
    fun roomPagesContainFarMoreInkThanAnEmptySheet() {
        val emptyOverview = exportAndCheck(Apartment(name = "Byt 3+kk")).single()
        val pages = exportAndCheck(fullApartment(), wallViews = false)
        assertEquals(4, pages.size)
        assertTrue("Overview with rooms must draw more than the empty sheet", pages[0] > emptyOverview + 1000)
        pages.drop(1).forEach { assertTrue("Room page looks empty", it > 3000) }
    }

    @Test
    fun exportsApartmentWithoutRooms() {
        exportAndCheck(Apartment(name = "Prázdný byt"))
    }

    @Test
    fun exportsVeryLongNamesWithoutCrashing() {
        val longName = "Rekonstrukce podkrovního bytu v ulici Nad Vodovodem číslo popisné 1234/56 ".repeat(4)
        val apartment = fullApartment(longName).let { apt ->
            apt.copy(rooms = apt.rooms.map { it.copy(name = "${it.name} $longName") })
        }
        for (paper in PdfPaperSize.values()) exportAndCheck(apartment, paper)
    }

    @Test
    fun exportsTinyRoomWithOutwardDoorAndHugeRoomAtFixedScale() {
        val tiny = RoomGeometry.createRectangleRoom("Komora", 900, 900).copy(
            wallElements = listOf(element("d", 0, WallElementType.DOOR, 50, 800, DoorSwing.OUTWARD_LEFT))
        )
        val huge = RoomGeometry.createRectangleRoom("Hala", 48000, 30000).copy(offsetXMm = 2000.0)
        val apartment = Apartment(name = "Extrémy", rooms = listOf(tiny, huge))
        for (scale in PdfScaleOption.values()) exportAndCheck(apartment, PdfPaperSize.A4_PORTRAIT, scale)
    }

    @Test
    fun exportsMoreRoomsThanTheOverviewTableCanHold() {
        val rooms = (0 until 60).map { i ->
            RoomGeometry.createRectangleRoom("Místnost ${i + 1}", 3000, 2500)
                .copy(offsetXMm = (i % 10) * 3400.0, offsetYMm = (i / 10) * 2900.0)
        }
        exportAndCheck(Apartment(name = "Velký objekt", rooms = rooms))
    }

    private val longNote = listOf(
        "Příliš žluťoučký kůň úpěl ďábelské ódy. Stěna u okna je vlhká, po zimě nutná sanace a nová omítka. ".repeat(6),
        "",
        "Zásuvky: 3× u dveří, 2× pod oknem.\nPodlaha: plovoucí, dilatace 10 mm.",
        "Velmidlouhéslovobezjedinémezerykterésenikdenevejdenajedenřádekanijinam".repeat(5),
        "Poslední odstavec, který se už nejspíš nevejde. ".repeat(20)
    ).joinToString("\n")

    private fun photoBitmap(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 90, 160)) }

    /** [fullApartment] where every room has [note] and, if [withPhoto], a photo file name. */
    private fun apartmentWithExtras(note: String, withPhoto: Boolean): Apartment =
        fullApartment().let { apt ->
            apt.copy(
                rooms = apt.rooms.map { room ->
                    room.copy(note = note, photos = if (withPhoto) listOf(RoomPhoto("${room.id}.jpg")) else emptyList())
                }
            )
        }

    @Test
    fun exportsLongNotesAndPhotosOnEveryPaperSize() {
        val apartment = apartmentWithExtras(longNote, withPhoto = true)
        for (paper in PdfPaperSize.values()) {
            val plain = exportAndCheck(fullApartment(), paper, wallViews = false)
            val plainDark = exportAndCheck(fullApartment(), paper, wallViews = false, darkOnly = true)
            // Landscape and portrait photos
            for ((photoW, photoH) in listOf(1600 to 1200, 900 to 1600)) {
                val withExtras = exportAndCheck(apartment, paper, wallViews = false) { photoBitmap(photoW, photoH) }
                assertEquals("Overview must not change ($paper)", plain[0], withExtras[0])
                for (page in 1 until plain.size) {
                    assertTrue(
                        "Room page ${page + 1} with note and ${photoW}x$photoH photo should have more ink ($paper)",
                        withExtras[page] > plain[page] + 500
                    )
                }
            }
            // Panoramic, tiny and extremely narrow photos
            for ((photoW, photoH) in listOf(2400 to 300, 3 to 2, 60 to 2000)) {
                val withExtras = exportAndCheck(apartment, paper, wallViews = false, darkOnly = true) { photoBitmap(photoW, photoH) }
                for (page in 1 until plainDark.size) {
                    assertTrue(
                        "Room page ${page + 1} with note and ${photoW}x$photoH photo should have more ink ($paper)",
                        withExtras[page] > plainDark[page] + 500
                    )
                }
            }
        }
    }

    @Test
    fun noteAloneAndPhotoAloneEachAddInk() {
        for (paper in PdfPaperSize.values()) {
            val plain = exportAndCheck(fullApartment(), paper, wallViews = false, darkOnly = true)
            val noteOnly = exportAndCheck(
                apartmentWithExtras("Krátká poznámka: žluťoučký kůň", withPhoto = false), paper, wallViews = false, darkOnly = true
            )
            val photoOnly = exportAndCheck(apartmentWithExtras("", withPhoto = true), paper, wallViews = false, darkOnly = true) {
                photoBitmap(800, 600)
            }
            for (page in 1 until plain.size) {
                assertTrue("Note missing on page ${page + 1} ($paper)", noteOnly[page] > plain[page] + 100)
                assertTrue("Photo missing on page ${page + 1} ($paper)", photoOnly[page] > plain[page] + 500)
            }
        }
    }

    @Test
    fun photoLoaderThatThrowsOrReturnsNothingDrawsNoPhoto() {
        val withPhotoNames = apartmentWithExtras("", withPhoto = true)
        for (paper in PdfPaperSize.values()) {
            val plain = exportAndCheck(fullApartment(), paper)
            val throwing = exportAndCheck(withPhotoNames, paper) { throw IllegalStateException("disk gone") }
            val missing = exportAndCheck(withPhotoNames, paper) { null }
            val recycled = exportAndCheck(withPhotoNames, paper) { photoBitmap(40, 30).apply { recycle() } }
            assertEquals(plain, throwing)
            assertEquals(plain, missing)
            assertEquals(plain, recycled)
        }
    }

    @Test
    fun loadsOnlyTheDrawnRoomsPhotoOnceAndRecyclesIt() {
        val apartment = apartmentWithExtras(longNote, withPhoto = true)
        val requested = mutableListOf<String>()
        val handedOut = mutableListOf<Bitmap>()
        exportAndCheck(apartment) { fileName ->
            requested += fileName
            photoBitmap(1600, 1200).also { handedOut += it }
        }
        assertEquals(listOf("living.jpg", "hall.jpg", "bath.jpg"), requested)
        assertTrue("Loaded photos must be recycled after drawing", handedOut.all { it.isRecycled })
    }

    @Test
    fun roomWithoutNoteOrPhotoIgnoresTheLoader() {
        var calls = 0
        val plain = exportAndCheck(fullApartment())
        val withLoader = exportAndCheck(fullApartment()) { calls++; photoBitmap(100, 100) }
        assertEquals(plain, withLoader)
        assertEquals(0, calls)
    }

    @Test
    fun degenerateRoomWithNoteAndPhotoDoesNotBreakExport() {
        val broken = Room(
            name = "Rozbitá",
            vertices = listOf(Point2D(0.0, 0.0), Point2D(1000.0, 0.0)),
            note = longNote,
            photos = listOf(RoomPhoto("x.jpg"), RoomPhoto("y.jpg", wallIndex = 7))
        )
        for (paper in PdfPaperSize.values()) {
            exportAndCheck(Apartment(name = "Vadná data", rooms = listOf(broken)), paper) { photoBitmap(300, 400) }
        }
    }

    /** Czech texts as the app supplies them from resources, with diacritics and long words. */
    private fun czechLabels(calls: MutableList<String> = mutableListOf()) = PdfLabels(
        defaultTitle = "Půdorys bytu",
        overviewSubtitle = "Přehled půdorysu bytu",
        roomDetailSubtitle = "Detail místnosti",
        defaultApartmentName = "Byt",
        defaultRoomName = { calls += "room"; "Místnost $it" },
        date = "Datum",
        scale = "Měřítko",
        totalArea = "Celková plocha",
        roomCount = "Místností",
        ceilingHeight = "Výška stropu",
        area = "Plocha",
        perimeter = "Obvod",
        wallArea = "Plocha stěn",
        noRooms = "Žádné změřené místnosti",
        ceilingHeightSymbol = "v",
        wallPrefix = "S",
        summaryTitle = "Přehled místností",
        columnRoom = "Místnost",
        columnArea = "Plocha",
        columnHeight = "Výška",
        columnPerimeter = "Obvod",
        moreRooms = { calls += "moreRooms"; "… a dalších $it (viz detailní stránky místností)" },
        totalFloorArea = "Podlahová plocha celkem",
        totalPerimeter = "Obvod místností",
        totalWallArea = "Plocha stěn bez oken a dveří nejneobhospodařovávatelnějšími",
        legendTitle = "Legenda prvků",
        legendPillar = "Sloup",
        wallElementsTitle = "Prvky na stěnách",
        columnWall = "Stěna",
        columnElement = "Prvek",
        columnSize = "Š × V",
        columnOffset = "Od rohu",
        columnSill = "Parapet",
        noWallElements = "Žádné prvky na stěnách",
        moreElements = { calls += "moreElements"; "… a dalších $it prvků (nevešly se na stránku)" },
        pillarsTitle = "Volně stojící prvky (sloupy)",
        columnName = "Název",
        columnShape = "Tvar",
        columnDimensions = "Rozměry",
        morePillars = { calls += "morePillars"; "… a dalších $it (nevešly se na stránku)" },
        noteTitle = "Poznámka",
        elementTypeName = { type ->
            calls += "type"
            when (type) {
                WallElementType.DOOR -> "Dveře"
                WallElementType.WINDOW -> "Okno"
                WallElementType.RADIATOR -> "Radiátor"
                WallElementType.NICHE -> "Výklenek"
                WallElementType.CUSTOM -> "Jiný prvek – nejneobhospodařovávatelnější"
                WallElementType.SOCKET -> "Zásuvka"
                WallElementType.SWITCH -> "Vypínač"
                WallElementType.WATER -> "Voda"
                WallElementType.DRAIN -> "Odpad"
                WallElementType.GAS -> "Plyn"
            }
        },
        pillarShapeName = { shape ->
            calls += "shape"
            when (shape) {
                PillarShape.RECTANGULAR -> "Obdélníkový"
                PillarShape.CIRCULAR -> "Kruhový"
            }
        }
    )

    @Test
    fun exportsWithCzechLabelsOnEveryPaperSize() {
        val calls = mutableListOf<String>()
        val labels = czechLabels(calls)
        // Blank names exercise the default title and room name; many rooms, wall elements and
        // pillars exercise the "… and N more" rows.
        val crowded = RoomGeometry.createRectangleRoom("", 6000, 5000).copy(
            note = longNote,
            wallElements = (0 until 40).map { i ->
                element("e$i", i % 4, WallElementType.values()[i % WallElementType.values().size], 100 + i * 90, 80)
            },
            interiorElements = (0 until 40).map { i ->
                InteriorElement(
                    shape = PillarShape.values()[i % 2],
                    center = Point2D(500.0 + i * 120.0, 2500.0)
                )
            }
        )
        val manyRooms = (0 until 60).map { i ->
            RoomGeometry.createRectangleRoom("Místnost ${i + 1}", 3000, 2500)
                .copy(offsetXMm = (i % 10) * 3400.0, offsetYMm = (i / 10 + 3) * 2900.0)
        }
        val apartments = listOf(
            fullApartment(),
            Apartment(name = ""),
            Apartment(name = "", rooms = listOf(crowded) + manyRooms)
        )
        for (paper in PdfPaperSize.values()) {
            for (apartment in apartments) {
                for (unit in DisplayUnit.values()) {
                    exportAndCheck(apartment, paper, unit = unit, labels = labels)
                }
            }
        }
        for (expected in listOf("room", "moreRooms", "moreElements", "type", "shape")) {
            assertTrue("Label function '$expected' was never used", expected in calls)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "cs")
    fun czechResourcesKeepTheOriginalWordingAndDraw() {
        val context = RuntimeEnvironment.getApplication()
        val labels = ExportShareHelper.pdfLabels(context)
        assertEquals("Přehled místností", labels.summaryTitle)
        assertEquals("Místnost 3", labels.defaultRoomName(3))
        assertEquals("Dveře", labels.elementTypeName(WallElementType.DOOR))
        assertEquals("Kruhový", labels.pillarShapeName(PillarShape.CIRCULAR))
        assertEquals("Sloup", labels.legendPillar)
        assertEquals("… a 1 další (viz detailní stránky místností)", labels.moreRooms(1))
        assertEquals("… a další 3 (viz detailní stránky místností)", labels.moreRooms(3))
        assertEquals("… a dalších 12 (viz detailní stránky místností)", labels.moreRooms(12))
        assertEquals("… a dalších 7 prvků (nevešly se na stránku)", labels.moreElements(7))
        assertEquals("… a dalších 5 (nevešly se na stránku)", labels.morePillars(5))
        assertEquals("v", ExportShareHelper.dxfLabels(context).ceilingHeightSymbol)
        for (paper in PdfPaperSize.values()) exportAndCheck(fullApartment(), paper, labels = labels)
    }

    @Test
    fun defaultResourcesMatchTheEnglishDefaults() {
        val context = RuntimeEnvironment.getApplication()
        val labels = ExportShareHelper.pdfLabels(context)
        val defaults = PdfLabels.Default
        assertEquals(defaults.summaryTitle, labels.summaryTitle)
        assertEquals(defaults.totalWallArea, labels.totalWallArea)
        assertEquals(defaults.columnSize, labels.columnSize)
        assertEquals(defaults.legendPillar, labels.legendPillar)
        assertEquals(defaults.defaultRoomName(2), labels.defaultRoomName(2))
        for (count in listOf(1, 2, 11)) {
            assertEquals(defaults.moreRooms(count), labels.moreRooms(count))
            assertEquals(defaults.moreElements(count), labels.moreElements(count))
            assertEquals(defaults.morePillars(count), labels.morePillars(count))
        }
        for (type in WallElementType.values()) {
            assertEquals(defaults.elementTypeName(type), labels.elementTypeName(type))
        }
        for (shape in PillarShape.values()) {
            assertEquals(defaults.pillarShapeName(shape), labels.pillarShapeName(shape))
        }
        assertEquals(DxfLabels.Default, ExportShareHelper.dxfLabels(context))
        for (paper in PdfPaperSize.values()) exportAndCheck(fullApartment(), paper, labels = labels)
    }

    @Test
    fun labelsChangeWhatIsPrinted() {
        for (paper in PdfPaperSize.values()) {
            val english = exportAndCheck(fullApartment(), paper)
            val czech = exportAndCheck(fullApartment(), paper, labels = czechLabels())
            assertTrue("Labels are not reaching the drawing code ($paper)", english != czech)
        }
    }

    @Test
    fun degenerateRoomDoesNotBreakExport() {
        val broken = Room(name = "Rozbitá", vertices = listOf(Point2D(0.0, 0.0), Point2D(1000.0, 0.0)))
        val zeroArea = Room(
            name = "Čára",
            vertices = listOf(Point2D(0.0, 0.0), Point2D(1000.0, 0.0), Point2D(2000.0, 0.0))
        )
        exportAndCheck(Apartment(name = "Vadná data", rooms = listOf(broken, zeroArea)))
    }

    @Test
    fun photosOfWallsGetPagesOfTheirOwn() {
        val photos = listOf(RoomPhoto("wall3.jpg", 3), RoomPhoto("room1.jpg"), RoomPhoto("room2.jpg")) +
            (1..5).map { RoomPhoto("wall1-$it.jpg", 1) }
        val apartment = fullApartment().let { apt -> apt.copy(rooms = apt.rooms.take(1).map { it.copy(photos = photos) }) }
        val requested = mutableListOf<String>()
        val pages = exportAndCheck(apartment, wallViews = false) { requested += it; photoBitmap(1600, 1200) }
        // Overview, room with its first photo, then seven photos on two pages
        assertEquals(4, pages.size)
        assertEquals(
            listOf("room1.jpg", "room2.jpg") + (1..5).map { "wall1-$it.jpg" } + "wall3.jpg",
            requested
        )
        assertEquals(2, PdfFloorPlanExporter.pageCount(apartment, wallViews = false, photoPages = false))
        assertTrue(PdfFloorPlanExporter.hasPhotoPages(apartment))
        assertFalse(PdfFloorPlanExporter.hasPhotoPages(apartmentWithExtras("", withPhoto = true)))
        // A missing file leaves an empty frame instead of breaking the export.
        for (paper in PdfPaperSize.values()) exportAndCheck(apartment, paper) { null }
    }

    @Test
    fun jobDetailsArePrintedOnEveryPage() {
        val plain = fullApartment()
        val longText = "Rekonstrukce bytu po celkové výměně elektroinstalace a rozvodů vody. ".repeat(12)
        val job = JobInfo(client = "Jana Nováková", address = "Dlouhá 12, Praha 1", dateEpochDay = 20_000, note = longText)
        for (paper in PdfPaperSize.values()) {
            val before = exportAndCheck(plain, paper, darkOnly = true)
            val after = exportAndCheck(plain.copy(job = job), paper, darkOnly = true)
            assertEquals(before.size, after.size)
            for (page in before.indices) assertTrue("Page ${page + 1} ($paper)", after[page] > before[page] + 50)
            exportAndCheck(plain.copy(job = job.copy(client = longText, address = longText)), paper)
        }
        assertEquals("04.10.2024", job.dateText)
        // With more rooms than fit on the page
        val rooms = (0 until 60).map { RoomGeometry.createRectangleRoom("Místnost $it", 3000, 2500).copy(offsetXMm = it * 3400.0) }
        exportAndCheck(Apartment(name = "Velký objekt", rooms = rooms, job = job))
    }
}
