package cz.fotometr.app.domain.export

import kotlin.math.max

/** Choice of the drawing scale. */
object PlanScale {

    private const val PT_PER_MM = 72.0 / 25.4
    private val STANDARD_DENOMINATORS = listOf(10, 20, 25, 50, 75, 100, 125, 150, 200, 250, 500)

    /**
     * Denominator of the scale used on paper. The requested one is kept when the drawing fits,
     * otherwise the nearest standard scale that shows the whole drawing is used.
     */
    fun denominator(
        widthMm: Double,
        heightMm: Double,
        availableWidthPt: Float,
        availableHeightPt: Float,
        requested: Int? = null
    ): Int {
        val needed = max(widthMm * PT_PER_MM / availableWidthPt, heightMm * PT_PER_MM / availableHeightPt)
        if (requested != null && requested >= needed) return requested
        return STANDARD_DENOMINATORS.firstOrNull { it >= needed } ?: (Math.ceil(needed / 100.0) * 100).toInt()
    }
}
