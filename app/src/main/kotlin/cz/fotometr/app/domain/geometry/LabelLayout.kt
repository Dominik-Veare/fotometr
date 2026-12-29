package cz.fotometr.app.domain.geometry

import kotlin.math.abs

/** Label with its preferred center. When that place is taken, it moves along ([outX], [outY]). */
data class LabelBox(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    val outX: Float = 0f,
    val outY: Float = -1f
) {
    fun overlaps(other: LabelBox, gap: Float = 0f): Boolean =
        abs(centerX - other.centerX) < (width + other.width) / 2f + gap &&
            abs(centerY - other.centerY) < (height + other.height) / 2f + gap
}

/** Places labels so that none covers another one. */
object LabelLayout {

    private const val MAX_STEPS = 12

    /** Returns the labels in the given order. Earlier ones have priority and stay closer to their place. */
    fun arrange(labels: List<LabelBox>, occupied: List<LabelBox> = emptyList(), gap: Float = 0f): List<LabelBox> {
        val placed = mutableListOf<LabelBox>()
        for (label in labels) {
            val step = label.height * 0.5f
            val free = candidates(label, step).firstOrNull { candidate ->
                placed.none { it.overlaps(candidate, gap) } && occupied.none { it.overlaps(candidate, gap) }
            }
            placed += free ?: label
        }
        return placed
    }

    private fun candidates(label: LabelBox, step: Float): Sequence<LabelBox> = sequence {
        yield(label)
        for (i in 1..MAX_STEPS) {
            for ((dx, dy) in listOf(
                label.outX to label.outY,
                -label.outY to label.outX,
                label.outY to -label.outX,
                -label.outX to -label.outY
            )) {
                yield(label.copy(centerX = label.centerX + dx * step * i, centerY = label.centerY + dy * step * i))
            }
        }
    }
}
