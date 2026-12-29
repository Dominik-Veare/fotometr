package cz.fotometr.app.ui.room

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.LengthLimits
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.ui.common.EditSheet
import cz.fotometr.app.ui.common.LengthField
import cz.fotometr.app.ui.common.RoomNameField

private enum class RoomTemplate(@StringRes val labelRes: Int) {
    RECTANGLE(R.string.manual_template_rectangle),
    L_SHAPE(R.string.manual_template_l),
    T_SHAPE(R.string.manual_template_t)
}

/** The shortest side left of a room next to its cut-out. */
private const val MIN_ARM_MM = 300

@Composable
fun ManualRoomSheet(
    defaultRoomNumber: Int,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onCreateRoom: (Room) -> Unit
) {
    // Stored in the room: resolved in the user's language at creation time.
    val defaultRoomName = stringResource(R.string.manual_default_room_name, defaultRoomNumber)
    var template by remember { mutableStateOf(RoomTemplate.RECTANGLE) }
    var name by remember { mutableStateOf(defaultRoomName) }
    var widthMm by remember { mutableStateOf<Int?>(4000) }
    var lengthMm by remember { mutableStateOf<Int?>(3500) }
    var cutWidthMm by remember { mutableStateOf<Int?>(1800) }
    var cutLengthMm by remember { mutableStateOf<Int?>(1500) }
    var ceilingMm by remember { mutableStateOf<Int?>(2500) }

    fun cutRange(sideMm: Int?) = MIN_ARM_MM..((sideMm ?: LengthLimits.ROOM_SIDE.last) - MIN_ARM_MM).coerceAtLeast(MIN_ARM_MM)
    val hasCut = template != RoomTemplate.RECTANGLE

    fun result(): Room? {
        val roomName = name.trim().ifEmpty { defaultRoomName }
        val width = widthMm ?: return null
        val length = lengthMm ?: return null
        val ceiling = ceilingMm ?: return null
        if (!hasCut) return RoomGeometry.createRectangleRoom(roomName, width, length, ceiling)
        val cutWidth = cutWidthMm?.takeIf { it in cutRange(width) } ?: return null
        val cutLength = cutLengthMm?.takeIf { it in cutRange(length) } ?: return null
        return if (template == RoomTemplate.L_SHAPE) {
            RoomGeometry.createLShapeRoom(roomName, width, length, cutWidth, cutLength, ceiling)
        } else {
            RoomGeometry.createTShapeRoom(roomName, width, cutLength, cutWidth, length, ceiling)
        }
    }

    EditSheet(
        title = stringResource(R.string.manual_title),
        onDismiss = onDismiss,
        buttons = {
            Button(
                onClick = { result()?.let(onCreateRoom) },
                enabled = result() != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text(stringResource(R.string.manual_create))
            }
        }
    ) {
        RoomNameField(name = name, onNameChange = { name = it })

        Text(stringResource(R.string.manual_template_heading), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoomTemplate.entries.forEach { t ->
                FilterChip(
                    selected = template == t,
                    onClick = { template = t },
                    label = { Text(stringResource(t.labelRes)) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LengthField(
                label = stringResource(R.string.manual_width),
                valueMm = widthMm,
                onValueChange = { widthMm = it },
                unit = displayUnit,
                allowedMm = LengthLimits.ROOM_SIDE,
                modifier = Modifier.weight(1f)
            )
            LengthField(
                label = stringResource(R.string.manual_length),
                valueMm = lengthMm,
                onValueChange = { lengthMm = it },
                unit = displayUnit,
                allowedMm = LengthLimits.ROOM_SIDE,
                modifier = Modifier.weight(1f)
            )
        }
        if (hasCut) {
            val isL = template == RoomTemplate.L_SHAPE
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LengthField(
                    label = stringResource(if (isL) R.string.manual_cut_width else R.string.manual_wing_width),
                    valueMm = cutWidthMm?.takeIf { it in cutRange(widthMm) },
                    onValueChange = { cutWidthMm = it },
                    unit = displayUnit,
                    allowedMm = cutRange(widthMm),
                    modifier = Modifier.weight(1f)
                )
                LengthField(
                    label = stringResource(if (isL) R.string.manual_cut_length else R.string.manual_wing_length),
                    valueMm = cutLengthMm?.takeIf { it in cutRange(lengthMm) },
                    onValueChange = { cutLengthMm = it },
                    unit = displayUnit,
                    allowedMm = cutRange(lengthMm),
                    modifier = Modifier.weight(1f)
                )
            }
        }
        LengthField(
            label = stringResource(R.string.manual_ceiling),
            valueMm = ceilingMm,
            onValueChange = { ceilingMm = it },
            unit = displayUnit,
            allowedMm = LengthLimits.CEILING,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
