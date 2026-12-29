package cz.fotometr.app.domain.export

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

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

    /**
     * How many data rows of [rowHeightPt] fit into [availableHeightPt] when [reservedRows] rows
     * below them (totals footer) must stay free.
     */
    fun tableRowCapacity(availableHeightPt: Float, rowHeightPt: Float, reservedRows: Int): Int {
        if (rowHeightPt <= 0f || availableHeightPt <= 0f) return 0
        return max(0, floor(availableHeightPt / rowHeightPt).toInt() - max(0, reservedRows))
    }

    /** Number of columns that gives [count] photos of the usual 4:3 shape the most space on a page. */
    fun photoColumns(count: Int, widthPt: Float, heightPt: Float, gapPt: Float, captionPt: Float): Int =
        (1..max(1, count)).maxBy { columns ->
            val rows = (count + columns - 1) / columns
            val width = (widthPt - gapPt * (columns - 1)) / columns
            val height = (heightPt - gapPt * (rows - 1)) / rows - captionPt
            min(width, height * 4f / 3f)
        }

    /**
     * Word-wraps [text] to lines no wider than [maxWidth] according to [measure]. Explicit line
     * breaks are kept (blank lines too, except leading and trailing ones), words wider than a
     * whole line are split, and at most [maxLines] lines are returned: when text is left over,
     * the last line ends with an ellipsis.
     */
    fun wrapText(
        text: String,
        maxWidth: Float,
        maxLines: Int,
        measure: (String) -> Float
    ): List<String> {
        if (maxLines <= 0 || maxWidth <= 0f) return emptyList()
        val paragraphs = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            .map { it.trim() }
            .dropWhile { it.isEmpty() }
            .dropLastWhile { it.isEmpty() }

        // One line more than allowed is collected on purpose: it proves that text was cut off.
        val lines = ArrayList<String>()
        paragraphs@ for (paragraph in paragraphs) {
            if (lines.size > maxLines) break
            if (paragraph.isEmpty()) {
                lines += ""
                continue
            }
            var current = ""
            for (word in paragraph.split(WHITESPACE)) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (measure(candidate) <= maxWidth) {
                    current = candidate
                    continue
                }
                if (current.isNotEmpty()) {
                    lines += current
                    if (lines.size > maxLines) break@paragraphs
                }
                var rest = word
                while (rest.length > 1 && measure(rest) > maxWidth) {
                    var end = rest.length - 1
                    while (end > 1 && measure(rest.substring(0, end)) > maxWidth) end--
                    if (end > 1 && Character.isHighSurrogate(rest[end - 1])) end--
                    lines += rest.substring(0, end)
                    rest = rest.substring(end)
                    if (lines.size > maxLines) break@paragraphs
                }
                current = rest
            }
            if (current.isNotEmpty()) lines += current
        }

        if (lines.size <= maxLines) return lines
        val kept = lines.take(maxLines).toMutableList()
        var last = kept.last()
        while (last.isNotEmpty() && measure("$last$ELLIPSIS") > maxWidth) {
            last = last.dropLast(1).trimEnd()
        }
        kept[kept.lastIndex] = "$last$ELLIPSIS"
        return kept
    }

    data class FitSize(val width: Float, val height: Float)

    /**
     * Largest size with the aspect ratio of the content that fits the box (scales up or down),
     * or `null` when either of them has no area.
     */
    fun aspectFit(contentWidth: Float, contentHeight: Float, boxWidth: Float, boxHeight: Float): FitSize? {
        if (contentWidth <= 0f || contentHeight <= 0f || boxWidth <= 0f || boxHeight <= 0f) return null
        val scale = min(boxWidth / contentWidth, boxHeight / contentHeight)
        return FitSize(contentWidth * scale, contentHeight * scale)
    }

    /** Vertical space given to a room's note and photo; see [layoutNoteAndPhoto]. */
    data class NotePhotoLayout(
        val noteLines: Int,
        val photoHeightPt: Float,
        val totalHeightPt: Float
    )

    /**
     * Splits [availableHeightPt] between a note of [noteLineCount] lines (plus its heading) and a
     * photo box stacked below it. When space is tight the photo box shrinks first (from
     * [photoMaxHeightPt] down to [photoMinHeightPt]), then the note is shortened down to
     * [minNoteLines]; if even that is not enough the photo is left out and the text stays.
     */
    fun layoutNoteAndPhoto(
        availableHeightPt: Float,
        noteLineCount: Int,
        noteLineHeightPt: Float,
        noteHeaderHeightPt: Float,
        hasPhoto: Boolean,
        photoMaxHeightPt: Float,
        photoMinHeightPt: Float,
        gapPt: Float,
        minNoteLines: Int = 3
    ): NotePhotoLayout {
        fun noteHeight(lines: Int) = if (lines > 0) noteHeaderHeightPt + lines * noteLineHeightPt else 0f
        fun fitNoteAlone(start: Int): Int {
            var lines = start
            while (lines > 0 && noteHeight(lines) > availableHeightPt) lines--
            return lines
        }

        var lines = max(0, noteLineCount)
        if (!hasPhoto || photoMaxHeightPt <= 0f) {
            lines = fitNoteAlone(lines)
            return NotePhotoLayout(lines, 0f, noteHeight(lines))
        }

        fun photoSpace(noteLines: Int) =
            availableHeightPt - noteHeight(noteLines) - (if (noteLines > 0) gapPt else 0f)

        val minPhoto = min(photoMinHeightPt, photoMaxHeightPt)
        val fewestLines = min(lines, max(0, minNoteLines))
        while (lines > fewestLines && photoSpace(lines) < minPhoto) lines--

        val photo = min(photoMaxHeightPt, photoSpace(lines))
        if (photo < minPhoto) {
            lines = fitNoteAlone(max(0, noteLineCount))
            return NotePhotoLayout(lines, 0f, noteHeight(lines))
        }
        val gap = if (lines > 0) gapPt else 0f
        return NotePhotoLayout(lines, photo, noteHeight(lines) + gap + photo)
    }

    private const val ELLIPSIS = "…"
    private val WHITESPACE = Regex("\\s+")
}
