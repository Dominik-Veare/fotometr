package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.export.WallViewSheets
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallViewsTest {

    private fun element(type: WallElementType, wall: Int, offset: Int, width: Int) =
        WallElement(wallIndex = wall, type = type, offsetFromStartMm = offset, widthMm = width, heightMm = 1000)

    private val room = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(
        wallElements = listOf(
            element(WallElementType.WINDOW, 0, 1000, 1500),
            element(WallElementType.DOOR, 0, 3000, 800),
            Outlets.place(WallElementType.SOCKET, 0, 500, 300, 1, 4000, 2600),
            element(WallElementType.DOOR, 2, 100, 900)
        )
    )

    @Test
    fun onlyWallsWithSomethingOnThemAreDrawn() {
        assertEquals(listOf(0, 2), WallViews.of(room).map { it.wallIndex })
    }

    @Test
    fun wallIsSeenFromInsideWhateverTheDirectionOfItsCorners() {
        val clockwise = WallViews.of(room).first()
        // The same room with corners in the opposite order: wall 0 now runs right to left.
        val reversed = room.copy(
            vertices = listOf(room.vertices[1], room.vertices[0], room.vertices[3], room.vertices[2]),
            wallElements = room.wallElements.filter { it.wallIndex == 0 }
                .map { it.copy(offsetFromStartMm = 4000 - it.offsetFromStartMm - it.widthMm) }
        )
        assertEquals(clockwise.items.map { it.leftMm }, WallViews.of(reversed).first().items.map { it.leftMm })
        assertEquals(500.0, clockwise.items.first().centerMm, 0.01)
    }

    @Test
    fun everyDimensionRowRunsFromCornerToCorner() {
        val view = WallViews.of(room).first()
        assertEquals(
            listOf(listOf(1000.0, 1500.0, 500.0, 800.0, 200.0), listOf(500.0, 3500.0)),
            view.dimensionRows.map { row -> row.map { it.lengthMm } }
        )
        for (row in view.dimensionRows) assertEquals(view.lengthMm, row.sumOf { it.lengthMm }, 0.01)
    }

    @Test
    fun viewsNeverOverlapAndStayOnThePage() {
        val width = 780f
        val height = 480f
        val many = (0 until 5).flatMap { WallViews.of(room) }
        val sheets = WallViewSheets.layout(many, width, height)
        assertEquals(many.size, sheets.pages.sumOf { it.size })
        val ptPerMm = 72.0 / 25.4 / sheets.scaleDenominator
        for (page in sheets.pages) {
            val boxes = page.map { listOf(it.x.toDouble(), it.floorY - it.view.heightMm * ptPerMm, it.x + it.view.lengthMm * ptPerMm, it.floorY.toDouble()) }
            for ((i, a) in boxes.withIndex()) {
                assertTrue(a[0] >= 0 && a[1] >= 0 && a[2] <= width && a[3] <= height)
                for (b in boxes.drop(i + 1)) assertTrue(a[2] <= b[0] || b[2] <= a[0] || a[3] <= b[1] || b[3] <= a[1])
            }
        }
    }

    @Test
    fun roomWithoutElementsHasNoSheets() {
        assertTrue(WallViewSheets.layout(WallViews.of(room.copy(wallElements = emptyList())), 780f, 480f).pages.isEmpty())
    }
}
