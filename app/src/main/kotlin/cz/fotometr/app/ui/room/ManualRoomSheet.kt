package cz.fotometr.app.ui.room

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.LengthLimits
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.ui.common.LengthField
import cz.fotometr.app.ui.common.RoomNameField

private enum class RoomTemplate(val labelCs: String) {
    RECTANGLE("Obdélník"),
    L_SHAPE("Tvar L"),
    T_SHAPE("Tvar T")
}

/** Shortest part of a wall that an L or T cut leaves on each side. */
private const val MIN_REST_MM = 100

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualRoomSheet(
    defaultName: String,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onCreateRoom: (Room) -> Unit
) {
    var template by rememberSaveable { mutableStateOf(RoomTemplate.RECTANGLE) }
    var name by rememberSaveable { mutableStateOf(defaultName) }
    var widthMm by rememberSaveable { mutableStateOf<Int?>(4000) }
    var depthMm by rememberSaveable { mutableStateOf<Int?>(3500) }
    var cutWidthMm by rememberSaveable { mutableStateOf<Int?>(1800) }
    var cutDepthMm by rememberSaveable { mutableStateOf<Int?>(1500) }
    var ceilingMm by rememberSaveable { mutableStateOf<Int?>(2500) }

    fun cutRange(sideMm: Int?) = MIN_REST_MM..((sideMm ?: LengthLimits.ROOM_SIDE.last) - MIN_REST_MM)

    fun createRoom(): Room? {
        val roomName = name.trim().ifEmpty { defaultName }
        val w = widthMm ?: return null
        val d = depthMm ?: return null
        val ceiling = ceilingMm ?: return null
        if (template == RoomTemplate.RECTANGLE) return RoomGeometry.createRectangleRoom(roomName, w, d, ceiling)
        val cutW = cutWidthMm?.takeIf { it in cutRange(w) } ?: return null
        val cutD = cutDepthMm?.takeIf { it in cutRange(d) } ?: return null
        return if (template == RoomTemplate.L_SHAPE) {
            RoomGeometry.createLShapeRoom(roomName, w, d, cutW, cutD, ceiling)
        } else {
            RoomGeometry.createTShapeRoom(roomName, w, d - cutD, cutW, cutD, ceiling)
        }
    }
    val room = createRoom()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(stringResource(R.string.manual_title), style = MaterialTheme.typography.titleLarge)

                RoomNameField(name = name, onNameChange = { name = it })

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RoomTemplate.entries.forEach { t ->
                        FilterChip(
                            selected = template == t,
                            onClick = { template = t },
                            label = { Text(t.labelCs, maxLines = 1, softWrap = false) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LengthField(
                        label = stringResource(R.string.width),
                        valueMm = widthMm,
                        onValueChange = { widthMm = it },
                        unit = displayUnit,
                        allowedMm = LengthLimits.ROOM_SIDE,
                        modifier = Modifier.weight(1f)
                    )
                    LengthField(
                        label = stringResource(R.string.depth_of_room),
                        valueMm = depthMm,
                        onValueChange = { depthMm = it },
                        unit = displayUnit,
                        allowedMm = LengthLimits.ROOM_SIDE,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (template != RoomTemplate.RECTANGLE) {
                    val isL = template == RoomTemplate.L_SHAPE
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LengthField(
                            label = stringResource(if (isL) R.string.cut_width else R.string.stem_width),
                            valueMm = cutWidthMm?.takeIf { it in cutRange(widthMm) },
                            onValueChange = { cutWidthMm = it },
                            unit = displayUnit,
                            allowedMm = cutRange(widthMm),
                            modifier = Modifier.weight(1f)
                        )
                        LengthField(
                            label = stringResource(if (isL) R.string.cut_depth else R.string.stem_depth),
                            valueMm = cutDepthMm?.takeIf { it in cutRange(depthMm) },
                            onValueChange = { cutDepthMm = it },
                            unit = displayUnit,
                            allowedMm = cutRange(depthMm),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                LengthField(
                    label = stringResource(R.string.ceiling_height),
                    valueMm = ceilingMm,
                    onValueChange = { ceilingMm = it },
                    unit = displayUnit,
                    allowedMm = LengthLimits.CEILING,
                    onDone = { room?.let(onCreateRoom) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Stays visible while the form scrolls or the keyboard is open.
            Button(
                onClick = { room?.let(onCreateRoom) },
                enabled = room != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
                    .height(56.dp)
            ) {
                Text(stringResource(R.string.manual_create))
            }
        }
    }
}
