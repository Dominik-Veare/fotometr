package cz.fotometr.app.domain.export

import kotlin.math.ceil
import kotlin.math.max

/**
 * Pure (Android-free) layout maths used by [PdfFloorPlanExporter], kept separate so it can be
 * unit-tested on the JVM.
 */
object PdfLayoutMath {

    const val PT_PER_MM = 72.0 / 25.4

    val STANDARD_SCALES = listOf(10, 20, 25, 50, 75, 100, 125, 150, 200, 250, 500)

    /**
     * Returns the drawing scale denominator (the `N` in `1 : N`).
     *
     * A [fixedDenominator] is honoured only when the whole plan fits the available area at that
     * scale. Otherwise the drawing would be silently cropped, so the smallest standard scale that
     * fits is used instead.
     */
    fun resolveScaleDenominator(
        boundsWidthMm: Double,
        boundsHeightMm: Double,
        availWidthPt: Float,
        availHeightPt: Float,
        fixedDenominator: Int?
    ): Int {
        if (boundsWidthMm <= 1.0 && boundsHeightMm <= 1.0) return fixedDenominator ?: 50

        val neededForW = if (boundsWidthMm > 0.0) (boundsWidthMm * PT_PER_MM) / availWidthPt else 1.0
        val neededForH = if (boundsHeightMm > 0.0) (boundsHeightMm * PT_PER_MM) / availHeightPt else 1.0
        val minDenom = max(neededForW, neededForH)

        if (fixedDenominator != null && fixedDenominator >= minDenom) return fixedDenominator

        return STANDARD_SCALES.firstOrNull { it >= minDenom }
            ?: max(10, ceil(minDenom / 10.0).toInt() * 10)
    }

    /**
     * How many of [totalRows] data rows to print when only [rowCapacity] rows fit. If not all
     * rows fit, one slot is reserved for an explicit "… and N more" line, so nothing is dropped
     * without telling the reader.
     */
    fun visibleRowCount(totalRows: Int, rowCapacity: Int): Int =
        if (totalRows <= rowCapacity) totalRows else max(0, rowCapacity - 1)
}
