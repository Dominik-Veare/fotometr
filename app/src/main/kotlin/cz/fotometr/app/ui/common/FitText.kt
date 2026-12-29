package cz.fotometr.app.ui.common

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer

private const val MIN_SHRINK = 0.55f
private const val FILL = 0.9f

/** One line of text that gets smaller instead of being cut off, for places that cannot grow with a large system font. */
@Composable
fun FitText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier = modifier) {
        val fullWidth = remember(text, style, density) { measurer.measure(text, style, softWrap = false, maxLines = 1).size.width }
        // A little less than the full width, so that the text does not touch the rounded ends of a button
        val available = constraints.maxWidth * FILL
        val shrink = if (fullWidth > available) (available / fullWidth).coerceAtLeast(MIN_SHRINK) else 1f
        Text(text = text, color = color, style = style.copy(fontSize = style.fontSize * shrink), maxLines = 1, softWrap = false)
    }
}
