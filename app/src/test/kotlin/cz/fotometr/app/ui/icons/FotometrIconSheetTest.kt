package cz.fotometr.app.ui.icons

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.PathParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Renders every [IconSpec] of [FotometrIconData.ALL] with the platform path parser onto a
 * contact sheet (`app/build/icon-sheet/fotometr-icons.png`) for visual review, and checks that
 * each icon parses, is uniquely named, stays inside the 24×24 viewport and is not blank.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FotometrIconSheetTest {

    private val viewport = FotometrIconData.VIEWPORT
    private val strokeWidth = FotometrIconData.STROKE_WIDTH

    private fun parse(d: String): Path {
        val path = PathParser.createPathFromPathData(d)
        assertNotNull("Path does not parse: $d", path)
        return path
    }

    private fun drawIcon(canvas: Canvas, spec: IconSpec, left: Float, top: Float, sizePx: Float, color: Int) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = this@FotometrIconSheetTest.strokeWidth
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
        }
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(sizePx / viewport, sizePx / viewport)
        spec.strokes.forEach { canvas.drawPath(parse(it), stroke) }
        spec.fills.forEach { canvas.drawPath(parse(it), fill) }
        canvas.restore()
    }

    private fun renderAlone(spec: IconSpec, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        drawIcon(canvas, spec, 0f, 0f, sizePx.toFloat(), Color.BLACK)
        return bitmap
    }

    @Test
    fun everyIconHasUniqueNonEmptyName() {
        val names = FotometrIconData.ALL.map { it.name }
        assertTrue("No icons defined", names.isNotEmpty())
        names.forEach { assertTrue("Blank icon name", it.isNotBlank()) }
        assertEquals("Duplicate icon names: $names", names.size, names.toSet().size)
    }

    @Test
    fun everyIconParsesAndStaysInsideViewport() {
        val slack = strokeWidth / 2f + 0.01f
        FotometrIconData.ALL.forEach { spec ->
            assertTrue("${spec.name} has no paths", spec.strokes.isNotEmpty() || spec.fills.isNotEmpty())
            (spec.strokes + spec.fills).forEach { d ->
                val bounds = RectF()
                @Suppress("DEPRECATION")
                parse(d).computeBounds(bounds, true)
                assertTrue(
                    "${spec.name} leaves the viewport: $bounds for $d",
                    bounds.left >= -slack && bounds.top >= -slack &&
                        bounds.right <= viewport + slack && bounds.bottom <= viewport + slack
                )
            }
        }
    }

    @Test
    fun noIconIsBlank() {
        FotometrIconData.ALL.forEach { spec ->
            val bitmap = renderAlone(spec, 48)
            val pixels = IntArray(48 * 48)
            bitmap.getPixels(pixels, 0, 48, 0, 0, 48, 48)
            val inked = pixels.count { Color.red(it) < 128 }
            assertTrue("${spec.name} is blank ($inked dark pixels)", inked > 40)
            // Ink must not touch the outer pixel ring: the 2 px padding of the grid is respected.
            var edgeInk = 0
            for (i in 0 until 48) {
                if (Color.red(bitmap.getPixel(i, 0)) < 128) edgeInk++
                if (Color.red(bitmap.getPixel(i, 47)) < 128) edgeInk++
                if (Color.red(bitmap.getPixel(0, i)) < 128) edgeInk++
                if (Color.red(bitmap.getPixel(47, i)) < 128) edgeInk++
            }
            assertEquals("${spec.name} is clipped at the viewport edge", 0, edgeInk)
        }
    }

    @Test
    fun writesContactSheet() {
        val icons = FotometrIconData.ALL
        val columns = 8
        val cellW = 150
        val cellH = 140
        val rows = (icons.size + columns - 1) / columns
        val header = 44
        val blockH = header + rows * cellH + 12
        val width = columns * cellW
        val sheet = Bitmap.createBitmap(width, blockH * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)

        data class Theme(val background: Int, val ink: Int, val label: Int, val guide: Int, val title: String)

        val themes = listOf(
            Theme(Color.WHITE, Color.rgb(16, 28, 44), Color.rgb(90, 100, 112), Color.rgb(236, 239, 243), "Fotometr icons – light"),
            Theme(Color.rgb(18, 49, 74), Color.WHITE, Color.rgb(176, 196, 212), Color.rgb(28, 62, 90), "Fotometr icons – dark")
        )
        themes.forEachIndexed { themeIndex, theme ->
            val originY = themeIndex * blockH
            canvas.drawRect(
                Rect(0, originY, width, originY + blockH),
                Paint().apply { color = theme.background }
            )
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = theme.ink
                textSize = 20f
                isFakeBoldText = true
            }
            canvas.drawText("${theme.title} (${icons.size}) · 96 px and 24 px", 12f, originY + 29f, titlePaint)
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = theme.label
                textSize = 15f
                textAlign = Paint.Align.CENTER
            }
            val guidePaint = Paint().apply { color = theme.guide }
            icons.forEachIndexed { index, spec ->
                val x = (index % columns) * cellW
                val y = originY + header + (index / columns) * cellH
                // 96 px with the 24×24 viewport shown as a faint tile.
                canvas.drawRect(Rect(x + 8, y + 6, x + 8 + 96, y + 6 + 96), guidePaint)
                drawIcon(canvas, spec, x + 8f, y + 6f, 96f, theme.ink)
                // Real size, 24 px.
                drawIcon(canvas, spec, x + 116f, y + 42f, 24f, theme.ink)
                canvas.drawText(spec.name, x + cellW / 2f, y + 124f, labelPaint)
            }
        }

        val outDir = File("build/icon-sheet").apply { mkdirs() }
        writePng(sheet, File(outDir, "fotometr-icons.png"))
        // Review aids: each theme on its own, and the 24 px renders magnified pixel-exact.
        themes.indices.forEach { i ->
            writePng(Bitmap.createBitmap(sheet, 0, i * blockH, width, blockH), File(outDir, "fotometr-icons-part${i + 1}.png"))
        }
        writePng(zoomSheet(icons), File(outDir, "fotometr-icons-24px-zoom.png"))
        assertTrue(File(outDir, "fotometr-icons.png").length() > 10_000)
    }

    /** Every icon rendered at 24 px and enlarged 5× without smoothing, to judge small-size legibility. */
    private fun zoomSheet(icons: List<IconSpec>): Bitmap {
        val columns = 9
        val zoom = 5
        val tile = 24 * zoom
        val cellW = tile + 16
        val cellH = tile + 34
        val rows = (icons.size + columns - 1) / columns
        val sheet = Bitmap.createBitmap(columns * cellW, rows * cellH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(225, 228, 232))
        val nearest = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(60, 70, 82)
            textSize = 15f
            textAlign = Paint.Align.CENTER
        }
        icons.forEachIndexed { index, spec ->
            val x = (index % columns) * cellW + 8
            val y = (index / columns) * cellH + 8
            val small = renderAlone(spec, 24)
            canvas.drawBitmap(small, Rect(0, 0, 24, 24), Rect(x, y, x + tile, y + tile), nearest)
            canvas.drawText(spec.name, x + tile / 2f, y + tile + 18f, labelPaint)
        }
        return sheet
    }

    private fun writePng(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
