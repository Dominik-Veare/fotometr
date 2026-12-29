package cz.fotometr.app.domain.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import cz.fotometr.app.domain.geometry.OutletGlyph
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.WallSpan
import cz.fotometr.app.domain.geometry.WallView
import cz.fotometr.app.domain.model.WallElementType
import kotlin.math.max

/** Views of the walls of one room placed on pages in one common scale. */
internal class WallViewSheets(val scaleDenominator: Int, val pages: List<List<Placed>>) {

    /** [view] with the left end of its floor line at [x], [floorY], in points from the corner of the content. */
    class Placed(val view: WallView, val x: Float, val floorY: Float)

    companion object {
        private const val TITLE_PT = 16f
        private const val LEFT_PT = 26f
        private const val RIGHT_PT = 22f
        private const val GAP_PT = 14f

        /** Fills rows from the left. The scale is the largest one that lets two rows of walls on a page. */
        fun layout(views: List<WallView>, widthPt: Float, heightPt: Float): WallViewSheets {
            if (views.isEmpty()) return WallViewSheets(1, emptyList())
            fun dimensionsPt(view: WallView) = PdfWallViews.ROW_PT * (view.dimensionRows.size + 1) + 6f
            val denominator = PdfLayoutMath.resolveScaleDenominator(
                boundsWidthMm = views.maxOf { it.lengthMm },
                boundsHeightMm = views.maxOf { it.heightMm }.toDouble(),
                availWidthPt = widthPt - LEFT_PT - RIGHT_PT,
                availHeightPt = (heightPt - GAP_PT) / 2f - TITLE_PT - views.maxOf(::dimensionsPt),
                fixedDenominator = null
            )
            val ptPerMm = PdfLayoutMath.PT_PER_MM / denominator

            val pages = mutableListOf(mutableListOf<Placed>())
            var x = 0f
            var top = 0f
            var rowHeight = 0f
            for (view in views) {
                val width = LEFT_PT + (view.lengthMm * ptPerMm).toFloat() + RIGHT_PT
                val wallHeight = (view.heightMm * ptPerMm).toFloat()
                val height = TITLE_PT + wallHeight + dimensionsPt(view)
                if (x > 0f && x + width > widthPt) {
                    x = 0f
                    top += rowHeight + GAP_PT
                    rowHeight = 0f
                }
                if (top > 0f && top + height > heightPt) {
                    pages += mutableListOf<Placed>()
                    x = 0f
                    top = 0f
                    rowHeight = 0f
                }
                pages.last() += Placed(view, x + LEFT_PT, top + TITLE_PT + wallHeight)
                x += width
                rowHeight = max(rowHeight, height)
            }
            return WallViewSheets(denominator, pages)
        }
    }
}

/** Draws the symbols of outlets and the wall views of [PdfFloorPlanExporter]. */
internal object PdfWallViews {
    const val ROW_PT = 14f
    private const val TEXT_PT = 7f

    private val INK = Color.parseColor("#1A1D24")
    private val MUTED = Color.parseColor("#5A6270")
    private val WALL_FILL = Color.parseColor("#F5F7FA")
    private val DIMENSION = Color.parseColor("#C62828")

    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun text(color: Int, bold: Boolean = false, size: Float = TEXT_PT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        if (bold) typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    fun drawSymbol(canvas: Canvas, type: WallElementType, x: Float, y: Float, radius: Float) {
        val color = Outlets.argb(type)
        canvas.drawCircle(x, y, radius, fill(Color.WHITE))
        canvas.drawCircle(x, y, radius, stroke(color, radius * 0.18f))
        val line = stroke(color, radius * 0.2f)
        val glyph = OutletGlyph.of(type)
        val size = radius * 0.9f
        for (points in glyph.lines) {
            for (i in 0 until points.size - 2 step 2) {
                canvas.drawLine(x + points[i] * size, y + points[i + 1] * size, x + points[i + 2] * size, y + points[i + 3] * size, line)
            }
        }
        for (dot in glyph.dots) canvas.drawCircle(x + dot[0] * size, y + dot[1] * size, dot[2] * size, fill(color))
    }

    /** One wall with everything on it, its left bottom corner at [x0], [floorY]. */
    fun drawView(
        canvas: Canvas,
        view: WallView,
        x0: Float,
        floorY: Float,
        ptPerMm: Float,
        title: String,
        colorOf: (WallElementType) -> Int,
        nameOf: (WallView.Item) -> String,
        formatLength: (Double) -> String
    ) {
        fun x(mm: Double) = x0 + (mm * ptPerMm).toFloat()
        fun y(mm: Double) = floorY - (mm * ptPerMm).toFloat()
        val right = x(view.lengthMm)
        val top = y(view.heightMm.toDouble())

        canvas.drawText(title, x0, top - 6f, text(INK, bold = true, size = 9.5f))
        canvas.drawRect(x0, top, right, floorY, fill(WALL_FILL))

        val (outlets, others) = view.items.partition { it.element.type.isOutlet }
        /** Places already taken by symbols and texts. */
        val taken = mutableListOf<RectF>()

        val boxes = others.map { item ->
            val element = item.element
            RectF(
                x(item.leftMm.coerceIn(0.0, view.lengthMm)),
                y((element.elevationMm + element.heightMm).coerceAtMost(view.heightMm).toDouble()),
                x(item.rightMm.coerceIn(0.0, view.lengthMm)),
                y(element.elevationMm.toDouble())
            )
        }
        others.forEachIndexed { index, item ->
            val element = item.element
            val box = boxes[index]
            val color = colorOf(element.type)
            canvas.drawRect(box, fill(Color.WHITE))
            canvas.drawRect(box, fill(color).apply { alpha = 28 })
            canvas.drawRect(box, stroke(color, 1.1f))

            val size = "${formatLength(element.widthMm.toDouble())} × ${formatLength(element.heightMm.toDouble())}"
            val paint = text(color, bold = true).apply { textAlign = Paint.Align.CENTER }
            // An element without a common look gets also its name.
            val named = element.type == WallElementType.CUSTOM || element.type == WallElementType.NICHE || element.label.isNotBlank()
            val lines = if (named) listOf(nameOf(item), size) else listOf(size)
            val lineHeight = TEXT_PT + 1.5f
            var baseline = box.centerY() - lines.size * lineHeight / 2f + TEXT_PT - 0.5f
            for (line in lines) {
                canvas.drawText(line, box.centerX(), baseline, paint)
                val half = paint.measureText(line) / 2f
                taken += RectF(box.centerX() - half, baseline - TEXT_PT, box.centerX() + half, baseline + 1f)
                baseline += lineHeight
            }
        }
        others.forEachIndexed { index, item ->
            val element = item.element
            val box = boxes[index]
            if (element.elevationMm > 0) {
                val inset = minOf(box.width() * 0.15f, 14f)
                // Next to a radiator under the window, not across it
                val at = listOf(box.left + inset, box.right - inset, box.centerX()).let { places ->
                    places.firstOrNull { place -> boxes.none { it !== box && it.bottom > box.bottom && place > it.left - 2f && place < it.right + 2f } }
                        ?: places.first()
                }
                drawHeight(canvas, at, floorY, box.bottom, formatLength(element.elevationMm.toDouble()), taken)
            }
        }

        val radius = (75f * ptPerMm).coerceIn(4f, 8f)
        for (item in outlets) taken += RectF(-radius, -radius, radius, radius).apply { offset(x(item.centerMm), y(item.element.centerHeightMm.toDouble())) }
        val guide = stroke(MUTED, 0.4f).apply { pathEffect = DashPathEffect(floatArrayOf(2f, 2f), 0f) }
        for (item in outlets) {
            val cx = x(item.centerMm)
            canvas.drawLine(cx, y(item.element.centerHeightMm.toDouble()), cx, floorY, guide)
        }
        for (item in outlets) {
            val element = item.element
            val cx = x(item.centerMm)
            val cy = y(element.centerHeightMm.toDouble())
            drawSymbol(canvas, element.type, cx, cy, radius)
            val height = formatLength(element.centerHeightMm.toDouble())
            val label = if (element.count > 1) "${element.count}× $height" else height
            drawBeside(canvas, label, cx, cy, radius, text(Outlets.argb(element.type), bold = true), taken, RectF(x0, top, right, floorY))
        }

        canvas.drawRect(x0, top, right, floorY, stroke(INK, 0.9f))
        canvas.drawLine(x0 - 4f, floorY, right + 4f, floorY, stroke(INK, 1.8f))

        // Height of the room on the left, rows of dimensions below
        drawLeftHeight(canvas, x0 - 12f, floorY, top, formatLength(view.heightMm.toDouble()))
        val rows = view.dimensionRows + listOf(listOf(WallSpan(0.0, view.lengthMm)))
        rows.forEachIndexed { index, spans ->
            drawRow(canvas, spans.map { Triple(x(it.startMm), x(it.endMm), formatLength(it.lengthMm)) }, floorY + ROW_PT * (index + 1), floorY)
        }
    }

    private fun drawRow(canvas: Canvas, spans: List<Triple<Float, Float, String>>, y: Float, floorY: Float) {
        val line = stroke(DIMENSION, 0.6f)
        val faint = stroke(DIMENSION, 0.3f).apply { alpha = 110 }
        val paint = text(DIMENSION, bold = true).apply { textAlign = Paint.Align.CENTER }
        canvas.drawLine(spans.first().first, y, spans.last().second, y, line)
        for (stop in spans.map { it.first } + spans.last().second) {
            canvas.drawLine(stop, floorY + 2f, stop, y + 2.5f, faint)
            canvas.drawLine(stop - 2f, y + 2f, stop + 2f, y - 2f, line)
        }
        // A label wider than its span goes under the line, away from its neighbours.
        var takenAbove = Float.NEGATIVE_INFINITY
        var takenBelow = Float.NEGATIVE_INFINITY
        for ((from, to, label) in spans) {
            val middle = (from + to) / 2f
            val half = paint.measureText(label) / 2f
            if (middle - half >= takenAbove) {
                canvas.drawText(label, middle, y - 2f, paint)
                takenAbove = middle + half + 2f
            } else {
                val shifted = max(middle, takenBelow + half)
                canvas.drawText(label, shifted, y + TEXT_PT, paint)
                takenBelow = shifted + half + 2f
            }
        }
    }

    private fun drawLeftHeight(canvas: Canvas, x: Float, floorY: Float, top: Float, label: String) {
        val line = stroke(DIMENSION, 0.6f)
        canvas.drawLine(x, floorY, x, top, line)
        for (end in listOf(floorY, top)) {
            canvas.drawLine(x - 2f, end + 2f, x + 2f, end - 2f, line)
        }
        canvas.save()
        canvas.rotate(-90f, x - 3f, (floorY + top) / 2f)
        canvas.drawText(label, x - 3f, (floorY + top) / 2f, text(DIMENSION, bold = true).apply { textAlign = Paint.Align.CENTER })
        canvas.restore()
    }

    /** Height of the bottom edge of an element above the floor. */
    private fun drawHeight(canvas: Canvas, x: Float, floorY: Float, bottom: Float, label: String, taken: MutableList<RectF>) {
        val line = stroke(DIMENSION, 0.6f)
        canvas.drawLine(x, floorY, x, bottom, line)
        for (end in listOf(floorY, bottom)) canvas.drawLine(x - 2f, end + 2f, x + 2f, end - 2f, line)
        val paint = text(DIMENSION, bold = true)
        val middle = (floorY + bottom) / 2f + TEXT_PT * 0.35f
        canvas.drawText(label, x + 3f, middle, paint)
        taken += RectF(x - 2f, middle - TEXT_PT, x + 3f + paint.measureText(label), middle + 1f)
    }

    /** Writes [label] next to a symbol on the first side where it covers nothing. */
    private fun drawBeside(
        canvas: Canvas,
        label: String,
        cx: Float,
        cy: Float,
        radius: Float,
        paint: Paint,
        taken: MutableList<RectF>,
        wall: RectF
    ) {
        val width = paint.measureText(label)
        val gap = radius + 2f
        fun box(left: Float, middle: Float) = RectF(left, middle - TEXT_PT / 2f, left + width, middle + TEXT_PT / 2f)
        val places = listOf(
            box(cx + gap, cy),
            box(cx - gap - width, cy),
            box(cx - width / 2f, cy - gap - TEXT_PT / 2f),
            box(cx - width / 2f, cy + gap + TEXT_PT / 2f),
            box(cx + gap, cy - gap),
            box(cx - gap - width, cy - gap),
            box(cx + gap, cy + gap),
            box(cx - gap - width, cy + gap)
        )
        val place = places.firstOrNull { it.left >= wall.left && it.right <= wall.right && taken.none { other -> RectF.intersects(it, other) } }
            ?: places.first()
        taken += place
        canvas.drawText(label, place.left, place.centerY() + TEXT_PT * 0.35f, paint)
    }

    /** Symbols with names and counts in one line. */
    fun drawLegendLine(canvas: Canvas, left: Float, baseline: Float, outlets: List<Pair<WallElementType, String>>) {
        val paint = text(INK, size = 8f)
        var x = left
        for ((type, label) in outlets) {
            drawSymbol(canvas, type, x + 5f, baseline - 3f, 5f)
            canvas.drawText(label, x + 14f, baseline, paint)
            x += 14f + paint.measureText(label) + 16f
        }
    }
}
