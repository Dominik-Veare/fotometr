package cz.fotometr.app.ui.room

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.LengthLimits
import cz.fotometr.app.domain.geometry.RoomEditing
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.defaultSizeOf
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.ChipRow
import cz.fotometr.app.ui.common.EditSheet
import cz.fotometr.app.ui.common.LengthField
import kotlin.math.roundToInt

private val DoorWidthsMm = listOf(600, 700, 800, 900)
private val DoorHeightsMm = listOf(1970, 2100)
private val PartitionThicknessesMm = listOf(100, 150, 300, 450)

@Composable
fun WallSheet(
    room: Room,
    wallIndex: Int,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onUpdateRoom: (Room) -> Unit,
    onAddElement: () -> Unit,
    onEditElement: (WallElement) -> Unit
) {
    val currentLengthMm = RoomGeometry.wallLengthMm(room, wallIndex).roundToInt()
    var lengthMm by remember(room, wallIndex) { mutableStateOf<Int?>(currentLengthMm) }
    var thicknessMm by remember(room, wallIndex) { mutableStateOf<Int?>(room.thicknessForWall(wallIndex)) }

    fun save() {
        val length = lengthMm ?: return
        val thickness = thicknessMm ?: return
        val resized = if (length == currentLengthMm) room else RoomGeometry.updateWallLength(room, wallIndex, length.toDouble())
        val updated = if (thickness == room.thicknessForWall(wallIndex)) {
            resized
        } else {
            resized.copy(wallThicknessMm = resized.wallThicknessMm + (wallIndex to thickness))
        }
        onUpdateRoom(updated)
        onDismiss()
    }

    EditSheet(
        title = stringResource(R.string.wall_title, wallIndex + 1),
        onDismiss = onDismiss,
        buttons = {
            Button(
                onClick = ::save,
                enabled = lengthMm != null && thicknessMm != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LengthField(
                label = stringResource(R.string.wall_length),
                valueMm = lengthMm,
                onValueChange = { lengthMm = it },
                unit = displayUnit,
                allowedMm = LengthLimits.WALL,
                onDone = ::save,
                modifier = Modifier.weight(1f)
            )
            LengthField(
                label = stringResource(R.string.wall_thickness),
                valueMm = thicknessMm,
                onValueChange = { thicknessMm = it },
                unit = displayUnit,
                allowedMm = LengthLimits.WALL_THICKNESS,
                onDone = ::save,
                modifier = Modifier.weight(1f)
            )
        }
        ChipRow {
            PartitionThicknessesMm.forEach { mm ->
                FilterChip(
                    selected = thicknessMm == mm,
                    onClick = { thicknessMm = mm },
                    label = { Text(stringResource(R.string.wall_thickness_preset, mm / 10)) },
                    modifier = Modifier.height(48.dp)
                )
            }
        }

        Text(stringResource(R.string.wall_elements), style = MaterialTheme.typography.titleMedium)
        room.wallElements.filter { it.wallIndex == wallIndex }.sortedBy { it.offsetFromStartMm }.forEach { elem ->
            Surface(
                tonalElevation = 2.dp,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable { onEditElement(elem) }
            ) {
                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(elem.label.ifBlank { elem.type.labelCs }, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "${RoomGeometry.formatLength(elem.widthMm.toDouble(), displayUnit)} × " +
                                RoomGeometry.formatLength(elem.heightMm.toDouble(), displayUnit),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.element_edit))
                }
            }
        }
        OutlinedButton(
            onClick = onAddElement,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.element_add_action))
        }
        TextButton(
            onClick = {
                onUpdateRoom(RoomEditing.splitWall(room, wallIndex))
                onDismiss()
            },
            enabled = currentLengthMm >= 2 * RoomEditing.MIN_WALL_MM,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text(stringResource(R.string.wall_split))
        }
    }
}

/** Adds a new element to a wall or edits an existing one. */
@Composable
fun WallElementSheet(
    room: Room,
    wallIndex: Int,
    existing: WallElement?,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onSave: (WallElement) -> Unit,
    onDelete: () -> Unit,
    onOpenWall: () -> Unit
) {
    val wallMm = RoomGeometry.wallLengthMm(room, wallIndex).roundToInt()
    // Seen from inside the room, walls of a clockwise outline run from left to right.
    val startIsLeft = remember(room.vertices) { RoomGeometry.isClockwise(room.vertices) }
    val initial = remember(existing?.id) {
        existing ?: newElement(WallElementType.DOOR, wallIndex, wallMm, room.ceilingHeightMm)
    }

    var type by remember(initial.id) { mutableStateOf(initial.type) }
    var label by remember(initial.id) { mutableStateOf(initial.label) }
    var widthMm by remember(initial.id) { mutableStateOf<Int?>(initial.widthMm.coerceAtMost(wallMm)) }
    var heightMm by remember(initial.id) { mutableStateOf<Int?>(initial.heightMm) }
    var elevationMm by remember(initial.id) { mutableStateOf<Int?>(initial.elevationMm) }
    var depthMm by remember(initial.id) { mutableStateOf<Int?>(initial.depthMm) }
    var offsetMm by remember(initial.id) { mutableStateOf<Int?>(initial.offsetFromStartMm) }
    var swing by remember(initial.id) { mutableStateOf(initial.doorSwing) }

    val widthRange = LengthLimits.ELEMENT_WIDTH.first..wallMm.coerceIn(LengthLimits.ELEMENT_WIDTH)
    val maxOffset = (wallMm - (widthMm ?: 0)).coerceAtLeast(0)
    val offsetRange = 0..maxOffset
    val hasSill = type != WallElementType.DOOR
    val hasDepth = type == WallElementType.RADIATOR || type == WallElementType.NICHE || type == WallElementType.CUSTOM

    fun changeWidth(mm: Int?) {
        widthMm = mm
        if (mm != null) offsetMm = offsetMm?.coerceAtMost((wallMm - mm).coerceAtLeast(0))
    }

    fun result(): WallElement? {
        return initial.copy(
            type = type,
            label = if (type == WallElementType.CUSTOM) label.trim() else "",
            offsetFromStartMm = offsetMm?.takeIf { it in offsetRange } ?: return null,
            widthMm = widthMm ?: return null,
            heightMm = heightMm ?: return null,
            elevationMm = if (hasSill) elevationMm ?: return null else 0,
            depthMm = if (hasDepth) depthMm ?: return null else 0,
            doorSwing = swing
        )
    }

    EditSheet(
        title = stringResource(if (existing == null) R.string.element_add else R.string.element_edit),
        onDismiss = onDismiss,
        buttons = {
            Button(
                onClick = { result()?.let(onSave) },
                enabled = result() != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text(stringResource(if (existing == null) R.string.element_add_action else R.string.action_save))
            }
            if (existing != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(
                        onClick = onOpenWall,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(stringResource(R.string.wall_open, wallIndex + 1))
                    }
                }
            }
        }
    ) {
        ChipRow {
            WallElementType.entries.forEach { t ->
                FilterChip(
                    selected = type == t,
                    onClick = {
                        if (t != type) {
                            val size = defaultSizeOf(t, room.ceilingHeightMm)
                            type = t
                            heightMm = size.heightMm
                            elevationMm = size.elevationMm
                            depthMm = size.depthMm
                            // A measured width and position stay, only the kind was wrong.
                            if (existing == null) changeWidth(size.widthMm.coerceIn(widthRange))
                        }
                    },
                    label = { Text(t.labelCs) },
                    modifier = Modifier.height(48.dp)
                )
            }
        }
        if (type == WallElementType.CUSTOM) {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text(stringResource(R.string.element_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (type == WallElementType.DOOR) {
            ChipRow {
                DoorWidthsMm.filter { it <= wallMm }.forEach { mm ->
                    FilterChip(
                        selected = widthMm == mm,
                        onClick = { changeWidth(mm) },
                        label = { Text(stringResource(R.string.width_preset, mm / 10)) },
                        modifier = Modifier.height(48.dp)
                    )
                }
                DoorHeightsMm.forEach { mm ->
                    FilterChip(
                        selected = heightMm == mm,
                        onClick = { heightMm = mm },
                        label = { Text(stringResource(R.string.height_preset, mm / 10)) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LengthField(
                label = stringResource(R.string.width),
                valueMm = widthMm,
                onValueChange = ::changeWidth,
                unit = displayUnit,
                allowedMm = widthRange,
                modifier = Modifier.weight(1f)
            )
            LengthField(
                label = stringResource(R.string.height),
                valueMm = heightMm,
                onValueChange = { heightMm = it },
                unit = displayUnit,
                allowedMm = LengthLimits.ELEMENT_HEIGHT,
                modifier = Modifier.weight(1f)
            )
        }
        if (hasSill || hasDepth) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (hasSill) {
                    LengthField(
                        label = stringResource(if (type == WallElementType.WINDOW) R.string.sill_height else R.string.above_floor),
                        valueMm = elevationMm,
                        onValueChange = { elevationMm = it },
                        unit = displayUnit,
                        allowedMm = LengthLimits.ELEVATION,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (hasDepth) {
                    LengthField(
                        label = stringResource(R.string.depth),
                        valueMm = depthMm,
                        onValueChange = { depthMm = it },
                        unit = displayUnit,
                        allowedMm = LengthLimits.DEPTH,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Measure from whichever corner is reachable, the other distance follows.
        val leftField: @Composable (Modifier) -> Unit = { fieldModifier ->
            LengthField(
                label = stringResource(if (startIsLeft) R.string.from_left_corner else R.string.from_right_corner),
                valueMm = offsetMm?.takeIf { it in offsetRange },
                onValueChange = { offsetMm = it },
                unit = displayUnit,
                allowedMm = offsetRange,
                modifier = fieldModifier
            )
        }
        val rightField: @Composable (Modifier) -> Unit = { fieldModifier ->
            LengthField(
                label = stringResource(if (startIsLeft) R.string.from_right_corner else R.string.from_left_corner),
                valueMm = offsetMm?.takeIf { it in offsetRange }?.let { maxOffset - it },
                onValueChange = { offsetMm = it?.let { mm -> maxOffset - mm } },
                unit = displayUnit,
                allowedMm = offsetRange,
                modifier = fieldModifier
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val fields = if (startIsLeft) listOf(leftField, rightField) else listOf(rightField, leftField)
            fields.forEach { it(Modifier.weight(1f)) }
        }
        if (maxOffset > 0) {
            fun mirrored(mm: Int) = if (startIsLeft) mm else maxOffset - mm
            Slider(
                value = mirrored((offsetMm ?: 0).coerceIn(offsetRange)).toFloat(),
                onValueChange = { offsetMm = mirrored(((it / 10f).roundToInt() * 10).coerceIn(offsetRange)) },
                valueRange = 0f..maxOffset.toFloat(),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (type == WallElementType.DOOR) {
            DoorSwingChips(swing = swing, startIsLeft = startIsLeft, onChange = { swing = it })
        }
        Text(
            text = stringResource(R.string.seen_from_inside),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DoorSwingChips(swing: DoorSwing, startIsLeft: Boolean, onChange: (DoorSwing) -> Unit) {
    val sliding = swing == DoorSwing.SLIDING
    val inward = swing == DoorSwing.INWARD_LEFT || swing == DoorSwing.INWARD_RIGHT
    val hingeAtStart = swing != DoorSwing.INWARD_RIGHT && swing != DoorSwing.OUTWARD_RIGHT

    fun swingOf(inward: Boolean, hingeAtStart: Boolean) = when {
        inward && hingeAtStart -> DoorSwing.INWARD_LEFT
        inward -> DoorSwing.INWARD_RIGHT
        hingeAtStart -> DoorSwing.OUTWARD_LEFT
        else -> DoorSwing.OUTWARD_RIGHT
    }

    ChipRow {
        FilterChip(
            selected = !sliding && inward,
            onClick = { onChange(swingOf(true, hingeAtStart)) },
            label = { Text(stringResource(R.string.door_inward)) },
            modifier = Modifier.height(48.dp)
        )
        FilterChip(
            selected = !sliding && !inward,
            onClick = { onChange(swingOf(false, hingeAtStart)) },
            label = { Text(stringResource(R.string.door_outward)) },
            modifier = Modifier.height(48.dp)
        )
        FilterChip(
            selected = sliding,
            onClick = { onChange(DoorSwing.SLIDING) },
            label = { Text(DoorSwing.SLIDING.labelCs) },
            modifier = Modifier.height(48.dp)
        )
    }
    if (!sliding) {
        ChipRow {
            listOf(true to R.string.hinges_left, false to R.string.hinges_right).forEach { (left, text) ->
                val atStart = left == startIsLeft
                FilterChip(
                    selected = hingeAtStart == atStart,
                    onClick = { onChange(swingOf(inward, atStart)) },
                    label = { Text(stringResource(text)) },
                    modifier = Modifier.height(48.dp)
                )
            }
        }
    }
}

/** New elements start in the middle of the wall. */
private fun newElement(type: WallElementType, wallIndex: Int, wallMm: Int, ceilingHeightMm: Int): WallElement {
    val size = defaultSizeOf(type, ceilingHeightMm)
    val width = size.widthMm.coerceAtMost(wallMm)
    return WallElement(
        wallIndex = wallIndex,
        type = type,
        offsetFromStartMm = (wallMm - width) / 2,
        widthMm = width,
        heightMm = size.heightMm,
        elevationMm = size.elevationMm,
        depthMm = size.depthMm
    )
}
