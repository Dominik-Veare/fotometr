package cz.fotometr.app.domain.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfLayoutMathTest {

    // A4 landscape drawing area is roughly 480 x 440 pt after margins, header and side panel.
    private val availW = 480f
    private val availH = 440f

    @Test
    fun `auto scale picks the smallest standard scale that fits`() {
        // 8 m wide: 8000 mm * 2.8346 pt/mm / 480 pt = 47.2 -> 1:50
        assertEquals(50, PdfLayoutMath.resolveScaleDenominator(8000.0, 5000.0, availW, availH, null))
        // 12 m wide needs 70.9 -> 1:75
        assertEquals(75, PdfLayoutMath.resolveScaleDenominator(12000.0, 5000.0, availW, availH, null))
    }

    @Test
    fun `fixed scale is kept when the plan fits`() {
        assertEquals(50, PdfLayoutMath.resolveScaleDenominator(8000.0, 5000.0, availW, availH, 50))
        // A larger denominator than necessary is the user's choice and always fits
        assertEquals(100, PdfLayoutMath.resolveScaleDenominator(8000.0, 5000.0, availW, availH, 100))
    }

    @Test
    fun `fixed scale that would crop the plan falls back to a scale that fits`() {
        assertEquals(75, PdfLayoutMath.resolveScaleDenominator(12000.0, 5000.0, availW, availH, 50))
        // Height can be the limiting side as well: 20 m * 2.8346 / 440 = 128.8 -> 1:150
        assertEquals(150, PdfLayoutMath.resolveScaleDenominator(5000.0, 20000.0, availW, availH, 100))
    }

    @Test
    fun `huge plans beyond the standard list round up to the next ten`() {
        // 100 m * 2.8346 / 480 = 590.5 -> 600
        assertEquals(600, PdfLayoutMath.resolveScaleDenominator(100000.0, 5000.0, availW, availH, null))
    }

    @Test
    fun `empty plan uses fixed scale or 1 to 50`() {
        assertEquals(50, PdfLayoutMath.resolveScaleDenominator(0.0, 0.0, availW, availH, null))
        assertEquals(100, PdfLayoutMath.resolveScaleDenominator(0.0, 0.0, availW, availH, 100))
    }

    @Test
    fun `table shows all rows when they fit and reserves a note row when they do not`() {
        assertEquals(5, PdfLayoutMath.visibleRowCount(totalRows = 5, rowCapacity = 5))
        assertEquals(5, PdfLayoutMath.visibleRowCount(totalRows = 5, rowCapacity = 12))
        assertEquals(11, PdfLayoutMath.visibleRowCount(totalRows = 20, rowCapacity = 12))
        assertEquals(0, PdfLayoutMath.visibleRowCount(totalRows = 3, rowCapacity = 1))
        assertEquals(0, PdfLayoutMath.visibleRowCount(totalRows = 3, rowCapacity = 0))
    }

    @Test
    fun `table capacity keeps the reserved totals rows free`() {
        // 160 pt of 16 pt rows = 10 slots, 3 of them for the totals
        assertEquals(7, PdfLayoutMath.tableRowCapacity(160f, 16f, reservedRows = 3))
        assertEquals(9, PdfLayoutMath.tableRowCapacity(160f, 16f, reservedRows = 1))
        // A partly fitting row does not count
        assertEquals(6, PdfLayoutMath.tableRowCapacity(159f, 16f, reservedRows = 3))
        assertEquals(0, PdfLayoutMath.tableRowCapacity(40f, 16f, reservedRows = 3))
        assertEquals(0, PdfLayoutMath.tableRowCapacity(-5f, 16f, reservedRows = 3))
        assertEquals(0, PdfLayoutMath.tableRowCapacity(160f, 0f, reservedRows = 3))
    }

    @Test
    fun `overview table with totals never needs more rows than fit`() {
        for (rooms in 0..40) {
            val capacity = PdfLayoutMath.tableRowCapacity(200f, 16f, reservedRows = 3)
            val visible = PdfLayoutMath.visibleRowCount(rooms, capacity)
            val overflowRow = if (visible < rooms && capacity > 0) 1 else 0
            assertTrue((visible + overflowRow + 3) * 16f <= 200f)
        }
    }

    // One unit per character makes widths easy to reason about.
    private val charWidth: (String) -> Float = { it.length.toFloat() }

    @Test
    fun `wrap breaks between words and keeps every line within the width`() {
        val lines = PdfLayoutMath.wrapText("Stěna u okna je vlhká, nutná sanace", 12f, 10, charWidth)
        assertEquals(listOf("Stěna u okna", "je vlhká,", "nutná sanace"), lines)
    }

    @Test
    fun `wrap keeps explicit line breaks and inner blank lines`() {
        val lines = PdfLayoutMath.wrapText("\n první řádek\r\ndruhý\n\nčtvrtý  \n\n", 40f, 10, charWidth)
        assertEquals(listOf("první řádek", "druhý", "", "čtvrtý"), lines)
    }

    @Test
    fun `wrap splits a word that is wider than a line`() {
        val lines = PdfLayoutMath.wrapText("ab nejneobhospodařovávatelnější", 10f, 10, charWidth)
        assertEquals(listOf("ab", "nejneobhos", "podařováva", "telnější"), lines)
    }

    @Test
    fun `wrap ends the last allowed line with an ellipsis when text is cut`() {
        val lines = PdfLayoutMath.wrapText("jedna dva tři čtyři pět šest sedm osm", 9f, 2, charWidth)
        assertEquals(2, lines.size)
        assertEquals("jedna dva", lines[0])
        assertTrue(lines[1].endsWith("…"))
        assertTrue(lines.all { it.length <= 9 })
        // Nothing was cut here, so no ellipsis
        assertEquals(listOf("jedna dva", "tři"), PdfLayoutMath.wrapText("jedna dva tři", 9f, 2, charWidth))
        // Cut exactly at a paragraph boundary
        assertEquals(listOf("a", "b…"), PdfLayoutMath.wrapText("a\nb\nc", 9f, 2, charWidth))
    }

    @Test
    fun `wrap of nothing is empty`() {
        assertEquals(emptyList<String>(), PdfLayoutMath.wrapText("  \n \n", 20f, 5, charWidth))
        assertEquals(emptyList<String>(), PdfLayoutMath.wrapText("text", 20f, 0, charWidth))
        assertEquals(emptyList<String>(), PdfLayoutMath.wrapText("text", 0f, 5, charWidth))
    }

    @Test
    fun `aspect fit keeps the ratio and touches the limiting side`() {
        // Landscape photo in a wide box: height limits
        val wide = PdfLayoutMath.aspectFit(1600f, 1200f, 270f, 150f)!!
        assertEquals(200f, wide.width, 0.01f)
        assertEquals(150f, wide.height, 0.01f)
        // Portrait photo: height limits, width follows
        val tall = PdfLayoutMath.aspectFit(900f, 1200f, 270f, 190f)!!
        assertEquals(142.5f, tall.width, 0.01f)
        assertEquals(190f, tall.height, 0.01f)
        // Width limits, small pictures are scaled up
        val small = PdfLayoutMath.aspectFit(40f, 10f, 200f, 190f)!!
        assertEquals(200f, small.width, 0.01f)
        assertEquals(50f, small.height, 0.01f)
        assertNull(PdfLayoutMath.aspectFit(0f, 10f, 200f, 190f))
        assertNull(PdfLayoutMath.aspectFit(40f, 10f, 200f, 0f))
    }

    private fun noteAndPhoto(available: Float, lines: Int, hasPhoto: Boolean) =
        PdfLayoutMath.layoutNoteAndPhoto(
            availableHeightPt = available,
            noteLineCount = lines,
            noteLineHeightPt = 10f,
            noteHeaderHeightPt = 16f,
            hasPhoto = hasPhoto,
            photoMaxHeightPt = 190f,
            photoMinHeightPt = 70f,
            gapPt = 8f
        )

    @Test
    fun `note and photo get everything they ask for when there is room`() {
        val layout = noteAndPhoto(400f, lines = 10, hasPhoto = true)
        assertEquals(10, layout.noteLines)
        assertEquals(190f, layout.photoHeightPt, 0.01f)
        assertEquals(116f + 8f + 190f, layout.totalHeightPt, 0.01f)
    }

    @Test
    fun `photo box shrinks before the note is shortened`() {
        // 116 note + 8 gap leaves 96 for the photo
        val layout = noteAndPhoto(220f, lines = 10, hasPhoto = true)
        assertEquals(10, layout.noteLines)
        assertEquals(96f, layout.photoHeightPt, 0.01f)
        assertEquals(220f, layout.totalHeightPt, 0.01f)
    }

    @Test
    fun `note is shortened only once the photo is at its minimum`() {
        // 160 - 8 gap - 70 photo = 82 for the note -> heading + 6 lines
        val layout = noteAndPhoto(160f, lines = 10, hasPhoto = true)
        assertEquals(6, layout.noteLines)
        assertTrue(layout.photoHeightPt >= 70f)
        assertTrue(layout.totalHeightPt <= 160f)
    }

    @Test
    fun `photo is left out when not even a short note fits beside it`() {
        val layout = noteAndPhoto(100f, lines = 10, hasPhoto = true)
        assertEquals(0f, layout.photoHeightPt, 0.01f)
        assertEquals(8, layout.noteLines)
        assertTrue(layout.totalHeightPt <= 100f)
    }

    @Test
    fun `note or photo alone`() {
        val noteOnly = noteAndPhoto(400f, lines = 4, hasPhoto = false)
        assertEquals(4, noteOnly.noteLines)
        assertEquals(0f, noteOnly.photoHeightPt, 0.01f)
        assertEquals(56f, noteOnly.totalHeightPt, 0.01f)

        val photoOnly = noteAndPhoto(120f, lines = 0, hasPhoto = true)
        assertEquals(0, photoOnly.noteLines)
        assertEquals(120f, photoOnly.photoHeightPt, 0.01f)
        assertEquals(120f, photoOnly.totalHeightPt, 0.01f)

        val nothing = noteAndPhoto(400f, lines = 0, hasPhoto = false)
        assertEquals(0f, nothing.totalHeightPt, 0.01f)
    }

    @Test
    fun `photos fill the page`() {
        fun columns(count: Int, width: Float, height: Float) = PdfLayoutMath.photoColumns(count, width, height, gapPt = 12f, captionPt = 16f)
        assertEquals(listOf(1, 2, 2, 2, 3, 3), (1..6).map { columns(it, 786f, 483f) })
        assertEquals(listOf(1, 1, 1, 2, 2, 2), (1..6).map { columns(it, 539f, 730f) })
        assertEquals(1, columns(0, 539f, 730f))
    }
}
