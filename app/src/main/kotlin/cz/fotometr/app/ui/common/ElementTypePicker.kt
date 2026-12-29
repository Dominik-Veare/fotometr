package cz.fotometr.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.icons.FotometrIcons

/** Colours of [ElementTypePicker]; the camera needs its own ones. */
data class PickerColors(val content: Color, val selectedContainer: Color, val selectedContent: Color)

private val TileShape = RoundedCornerShape(16.dp)

/**
 * Kinds of wall elements as tiles. Building elements and outlets are two pages, so that every tile
 * is visible without scrolling; the last, outlined tile turns the page.
 */
@Composable
fun ElementTypePicker(
    selected: WallElementType,
    onSelect: (WallElementType) -> Unit,
    modifier: Modifier = Modifier,
    colors: PickerColors = PickerColors(
        content = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainer = MaterialTheme.colorScheme.secondaryContainer,
        selectedContent = MaterialTheme.colorScheme.onSecondaryContainer
    )
) {
    // Returning to a page returns to the kind used there last.
    var lastElement by remember { mutableStateOf(WallElementType.DOOR) }
    var lastOutlet by remember { mutableStateOf(WallElementType.SOCKET) }
    LaunchedEffect(selected) {
        if (selected.isOutlet) lastOutlet = selected else lastElement = selected
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        WallElementType.entries.filter { it.isOutlet == selected.isOutlet }.forEach { type ->
            val current = type == selected
            Tile(
                icon = type.icon(),
                label = stringResource(type.labelRes()),
                content = if (current) colors.selectedContent else colors.content,
                modifier = Modifier
                    .weight(1f)
                    .clip(TileShape)
                    .background(if (current) colors.selectedContainer else Color.Transparent)
                    .selectable(selected = current, role = Role.RadioButton) { onSelect(type) }
            )
        }
        val other = if (selected.isOutlet) lastElement else lastOutlet
        Tile(
            icon = if (selected.isOutlet) FotometrIcons.Door else FotometrIcons.Socket,
            label = stringResource(if (selected.isOutlet) R.string.elements_page_building else R.string.elements_page_outlets),
            content = colors.content,
            modifier = Modifier
                .weight(1f)
                .clip(TileShape)
                .border(1.dp, colors.content.copy(alpha = 0.35f), TileShape)
                .clickable(role = Role.Button) { onSelect(other) }
        )
    }
}

@Composable
private fun Tile(icon: ImageVector, label: String, content: Color, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        modifier = modifier
            .heightIn(min = 60.dp)
            .padding(vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(24.dp))
        FitText(text = label, style = MaterialTheme.typography.labelMedium, color = content)
    }
}
