package cz.fotometr.app.domain.export

import org.junit.Assert.assertEquals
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
}
