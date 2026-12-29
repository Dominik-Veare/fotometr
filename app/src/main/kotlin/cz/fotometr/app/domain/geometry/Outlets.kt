package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import kotlin.math.abs
import kotlin.math.roundToInt

/** Sockets, switches, water, drains and gas: placed by their centre, with usual sizes and heights. */
object Outlets {
    /** Outer size of a single frame. */
    const val FRAME_MM = 80
    private const val PITCH_MM = 70
    private const val SNAP_MM = 40

    val TYPES: List<WallElementType> = WallElementType.entries.filter { it.isOutlet }

    fun widthMm(count: Int): Int = FRAME_MM + PITCH_MM * (count - 1)

    /** Colour of the symbol on screen, in the camera and in PDF: electricity, water, drain, gas. */
    fun argb(type: WallElementType): Int = when (type) {
        WallElementType.SOCKET, WallElementType.SWITCH -> 0xFFBE185D
        WallElementType.WATER -> 0xFF2563EB
        WallElementType.DRAIN -> 0xFF78503C
        else -> 0xFFA16207
    }.toInt()

    /** How many outlets one frame can hold. */
    fun maxCount(type: WallElementType): Int = when (type) {
        WallElementType.SOCKET, WallElementType.SWITCH -> 5
        WallElementType.WATER -> 2
        else -> 1
    }

    /** Usual heights of the centre above the floor, the most common one first. */
    fun usualHeightsMm(type: WallElementType): List<Int> = when (type) {
        WallElementType.SOCKET -> listOf(300, 1100)
        WallElementType.SWITCH -> listOf(1100)
        WallElementType.WATER -> listOf(550, 1100)
        WallElementType.DRAIN -> listOf(450)
        else -> listOf(600)
    }

    /** Heights worth offering: those already used in the room for this [type], then the usual ones. */
    fun heightsMm(type: WallElementType, elements: List<WallElement>): List<Int> =
        (usedHeightsMm(type, elements) + usualHeightsMm(type)).distinct().take(4)

    /**
     * An aimed height, moved to a height already used in the room for the same [type] when it is
     * just a few centimetres away, because outlets are installed in one line.
     */
    fun snapHeightMm(type: WallElementType, measuredMm: Int, elements: List<WallElement>): Int =
        usedHeightsMm(type, elements).filter { abs(it - measuredMm) <= SNAP_MM }.minByOrNull { abs(it - measuredMm) }
            ?: (measuredMm / 10.0).roundToInt() * 10

    /** Last used first. */
    private fun usedHeightsMm(type: WallElementType, elements: List<WallElement>): List<Int> =
        elements.asReversed().filter { it.type == type }.map { it.centerHeightMm }.distinct()

    /** Outlet with its centre at the given place, moved so that the whole frame is on the wall. */
    fun place(
        type: WallElementType,
        wallIndex: Int,
        centerOffsetMm: Int,
        centerHeightMm: Int,
        count: Int,
        wallLengthMm: Int,
        ceilingHeightMm: Int
    ): WallElement {
        val width = widthMm(count)
        return WallElement(
            wallIndex = wallIndex,
            type = type,
            offsetFromStartMm = (centerOffsetMm - width / 2).coerceIn(0, (wallLengthMm - width).coerceAtLeast(0)),
            widthMm = width,
            heightMm = FRAME_MM,
            elevationMm = (centerHeightMm - FRAME_MM / 2).coerceIn(0, (ceilingHeightMm - FRAME_MM).coerceAtLeast(0)),
            count = count
        )
    }

    /**
     * Row of each outlet symbol in a floor plan, counted from the wall into the room. Symbols closer
     * than [spacingMm] would cover each other, so the next one goes behind the previous one.
     */
    fun symbolRows(onWall: List<WallElement>, spacingMm: Double): Map<String, Int> {
        val rowEnds = ArrayList<Double>()
        return onWall.filter { it.type.isOutlet }
            .sortedWith(compareBy({ it.centerOffsetMm }, { it.elevationMm }))
            .associate { outlet ->
                val center = outlet.centerOffsetMm.toDouble()
                val free = rowEnds.indexOfFirst { center - it >= spacingMm }
                val row = if (free >= 0) free else rowEnds.size
                if (row == rowEnds.size) rowEnds += center else rowEnds[row] = center
                outlet.id to row
            }
    }
}

/**
 * Sign of an outlet inside a circle with radius 1, y down. The same drawing is used on screen, in
 * PDF and in DXF. [lines] are polylines x, y, x, y, …, [dots] are x, y, radius.
 */
class OutletGlyph(val lines: List<FloatArray>, val dots: List<FloatArray> = emptyList()) {
    companion object {
        private val Socket = OutletGlyph(
            lines = listOf(floatArrayOf(0f, -0.62f, 0f, -0.3f)),
            dots = listOf(floatArrayOf(-0.36f, 0.14f, 0.15f), floatArrayOf(0.36f, 0.14f, 0.15f))
        )
        private val Switch = OutletGlyph(
            lines = listOf(floatArrayOf(-0.4f, 0.45f, 0.25f, -0.5f, 0.55f, -0.26f)),
            dots = listOf(floatArrayOf(-0.4f, 0.45f, 0.16f))
        )
        private val Water = OutletGlyph(
            lines = listOf(
                floatArrayOf(
                    0f, -0.64f, 0.25f, -0.26f, 0.42f, 0.08f, 0.4f, 0.33f, 0.22f, 0.54f, 0f, 0.6f,
                    -0.22f, 0.54f, -0.4f, 0.33f, -0.42f, 0.08f, -0.25f, -0.26f, 0f, -0.64f
                )
            )
        )
        private val Drain = OutletGlyph(
            lines = listOf(
                floatArrayOf(
                    -0.45f, -0.55f, -0.45f, 0.15f, -0.37f, 0.36f, -0.2f, 0.45f, -0.03f, 0.36f, 0.05f, 0.15f,
                    0.05f, 0f, 0.12f, -0.12f, 0.25f, -0.16f, 0.62f, -0.16f
                )
            )
        )
        private val Gas = OutletGlyph(
            lines = listOf(
                floatArrayOf(
                    0.05f, -0.68f, 0.12f, -0.36f, 0.36f, -0.06f, 0.42f, 0.24f, 0.26f, 0.52f, 0f, 0.62f,
                    -0.26f, 0.52f, -0.42f, 0.26f, -0.36f, -0.04f, -0.2f, -0.2f, -0.12f, 0.02f, 0f, -0.3f, 0.05f, -0.68f
                )
            )
        )

        fun of(type: WallElementType): OutletGlyph = when (type) {
            WallElementType.SOCKET -> Socket
            WallElementType.SWITCH -> Switch
            WallElementType.WATER -> Water
            WallElementType.DRAIN -> Drain
            else -> Gas
        }
    }
}
