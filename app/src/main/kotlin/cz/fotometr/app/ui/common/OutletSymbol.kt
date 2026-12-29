package cz.fotometr.app.ui.common

import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import cz.fotometr.app.domain.geometry.OutletGlyph
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.model.WallElementType

private val CountLabels = Array(10) { it.toString() }

/** Symbol of an outlet in a plan; the number of outlets in the frame is shown from two up. */
fun DrawScope.drawOutletSymbol(type: WallElementType, center: Offset, radius: Float, count: Int, paint: Paint) {
    val color = Color(Outlets.argb(type))
    drawCircle(Color.White, radius = radius * 1.14f, center = center)
    drawCircle(color, radius = radius, center = center)
    val glyph = OutletGlyph.of(type)
    val size = radius * 0.92f
    for (line in glyph.lines) {
        for (i in 0 until line.size - 2 step 2) {
            drawLine(
                color = Color.White,
                start = Offset(center.x + line[i] * size, center.y + line[i + 1] * size),
                end = Offset(center.x + line[i + 2] * size, center.y + line[i + 3] * size),
                strokeWidth = radius * 0.17f,
                cap = StrokeCap.Round
            )
        }
    }
    for (dot in glyph.dots) {
        drawCircle(Color.White, radius = dot[2] * size, center = Offset(center.x + dot[0] * size, center.y + dot[1] * size))
    }
    if (count < 2) return
    val badge = Offset(center.x + radius * 0.95f, center.y - radius * 0.95f)
    drawCircle(Color.White, radius = radius * 0.72f, center = badge)
    drawCircle(Color(0xFF0F172A), radius = radius * 0.62f, center = badge)
    paint.textSize = radius
    paint.color = Color.White.toArgb()
    drawContext.canvas.nativeCanvas.drawText(CountLabels[count.coerceIn(0, 9)], badge.x, badge.y + radius * 0.36f, paint)
}
