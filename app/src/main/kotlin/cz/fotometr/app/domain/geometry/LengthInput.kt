package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.DisplayUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Reads a length typed by hand. "3,45", "345" and "3450" all mean the same wall, so a number
 * without a unit is read in the first unit that gives a length inside the allowed range,
 * starting with the unit the user works in.
 */
object LengthInput {

    private val PATTERN = Regex("""(\d+(?:[.,]\d*)?|[.,]\d+)\s*(mm|cm|m)?""")

    fun parse(text: String, unit: DisplayUnit, allowedMm: IntRange): Int? {
        val match = PATTERN.matchEntire(text.trim().lowercase(Locale.ROOT)) ?: return null
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val typedUnit = DisplayUnit.entries.firstOrNull { it.suffix == match.groupValues[2] }
        val candidates = if (typedUnit != null) listOf(typedUnit) else (listOf(unit) + DisplayUnit.entries).distinct()
        return candidates
            .map { value * millimetersIn(it) }
            .firstOrNull { it >= allowedMm.first - 0.5 && it <= allowedMm.last + 0.5 }
            ?.roundToInt()
    }

    /** The value as the user would type it in [unit], without the unit. Never loses a millimeter. */
    fun format(mm: Int, unit: DisplayUnit): String {
        val value = mm / millimetersIn(unit)
        val decimals = when (unit) {
            DisplayUnit.METERS -> if (mm % 10 == 0) 2 else 3
            DisplayUnit.CENTIMETERS -> if (abs(mm) % 10 == 0) 0 else 1
            DisplayUnit.MILLIMETERS -> 0
        }
        return String.format(Locale.US, "%.${decimals}f", value).replace('.', ',')
    }

    private fun millimetersIn(unit: DisplayUnit): Double = when (unit) {
        DisplayUnit.METERS -> 1000.0
        DisplayUnit.CENTIMETERS -> 10.0
        DisplayUnit.MILLIMETERS -> 1.0
    }
}
