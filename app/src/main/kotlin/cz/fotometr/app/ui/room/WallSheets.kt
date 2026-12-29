package cz.fotometr.app.ui.room

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.LengthLimits
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.defaultSizeOf
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.ChipFlow
import cz.fotometr.app.ui.common.ChipRow
import cz.fotometr.app.ui.common.EditSheet
import cz.fotometr.app.ui.common.ElementTypePicker
import cz.fotometr.app.ui.common.LengthField
import cz.fotometr.app.ui.common.icon
import cz.fotometr.app.ui.common.labelRes
import cz.fotometr.app.ui.icons.FotometrIcons
import kotlin.math.roundToInt

private const val PARTITION_MM = 150
private const val BEARING_MM = 400
private val DoorWidthsMm = listOf(600, 700, 800, 900)
private const val NEW_ELEMENT_DISTANCE_MM = 500

/**
 * The room with the new length of a wall, or null when that length is impossible without turning
 * the room inside out (e.g. shortening an L-shape arm past its notch). That is explained to the user.
 */
fun resizeWallOrExplain(context: Context, room: Room, wallIndex: Int, lengthMm: Int): Room? {
    if (lengthMm == RoomGeometry.wallLengthMm(room, wallIndex).roundToInt()) return room
    val resized = RoomGeometry.updateWallLength(room, wallIndex, lengthMm.toDouble())
    if (resized !== room) return resized
    Toast.makeText(context, context.getString(R.string.room_wall_length_impossible), Toast.LENGTH_LONG).show()
    return null
}

/** Opened by tapping the length of a wall in the plan. */
@Composable
fun WallLengthDialog(
    room: Room,
    wallIndex: Int,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onUpdateRoom: (Room) -> Unit
) {
    val context = LocalContext.current
    var lengthMm by remember { mutableStateOf<Int?>(RoomGeometry.wallLengthMm(room, wallIndex).roundToInt()) }

    fun save() {
        val resized = lengthMm?.let { resizeWallOrExplain(context, room, wallIndex, it) } ?: return
        onUpdateRoom(resized)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.room_wall_length)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LengthField(
                    label = stringResource(R.string.room_wall_length),
                    valueMm = lengthMm,
                    onValueChange = { lengthMm = it },
                    unit = displayUnit,
                    allowedMm = LengthLimits.WALL,
                    onDone = ::save,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.room_length_ortho_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = ::save, enabled = lengthMm != null, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/** Length, thickness, elements and photos of one wall. */
@Composable
fun WallSheet(
    room: Room,
    wallIndex: Int,
    displayUnit: DisplayUnit,
    photoCapture: PhotoCapture,
    onDismiss: () -> Unit,
    onUpdateRoom: (Room) -> Unit,
    onOpenElement: (WallElement?) -> Unit
) {
    val context = LocalContext.current
    val currentLengthMm = RoomGeometry.wallLengthMm(room, wallIndex).roundToInt()
    val currentThicknessMm = room.thicknessForWall(wallIndex)
    var lengthMm by remember(currentLengthMm) { mutableStateOf<Int?>(currentLengthMm) }
    var thicknessMm by remember(currentThicknessMm) { mutableStateOf<Int?>(currentThicknessMm) }
    var allWalls by remember { mutableStateOf(false) }
    val elements = room.wallElements.filter { it.wallIndex == wallIndex }.sortedBy { it.offsetFromStartMm }
    val startIsLeft = RoomGeometry.isClockwise(room.vertices)

    /** Saves the typed length and thickness in one step. False when the length is impossible. */
    fun save(): Boolean {
        val resized = resizeWallOrExplain(context, room, wallIndex, lengthMm ?: currentLengthMm) ?: return false
        val thickness = thicknessMm ?: currentThicknessMm
        onUpdateRoom(
            when {
                allWalls -> resized.withWallThickness(thickness)
                thickness == currentThicknessMm -> resized
                else -> resized.copy(wallThicknessMm = resized.wallThicknessMm + (wallIndex to thickness))
            }
        )
        return true
    }

    EditSheet(
        title = stringResource(R.string.room_wall_title, RoomGeometry.formatLength(currentLengthMm.toDouble(), displayUnit)),
        onDismiss = onDismiss,
        buttons = {
            Button(
                onClick = { if (save()) onDismiss() },
                enabled = lengthMm != null && thicknessMm != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LengthField(
                label = stringResource(R.string.room_wall_length),
                valueMm = lengthMm,
                onValueChange = { lengthMm = it },
                unit = displayUnit,
                allowedMm = LengthLimits.WALL,
                modifier = Modifier.weight(1f)
            )
            LengthField(
                label = stringResource(R.string.room_wall_thickness),
                valueMm = thicknessMm,
                onValueChange = { thicknessMm = it },
                unit = displayUnit,
                allowedMm = LengthLimits.WALL_THICKNESS,
                modifier = Modifier.weight(1f)
            )
        }
        WallThicknessChips(selectedMm = thicknessMm, displayUnit = displayUnit, onSelect = { thicknessMm = it })
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = allWalls, role = Role.Checkbox, onValueChange = { allWalls = it }),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = allWalls, onCheckedChange = null)
            Text(stringResource(R.string.room_thickness_all_walls))
        }

        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.room_wall_elements_title, elements.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(
                onClick = { if (save()) onOpenElement(null) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(FotometrIcons.AddElement, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.room_add_element))
            }
        }
        (if (startIsLeft) elements else elements.reversed()).forEach { elem ->
            WallElementRow(
                element = elem,
                fromLeftMm = RoomGeometry.leftDistanceMm(room, elem),
                fromRightMm = (currentLengthMm - RoomGeometry.leftDistanceMm(room, elem) - elem.widthMm).coerceAtLeast(0),
                displayUnit = displayUnit,
                onEdit = { if (save()) onOpenElement(elem) },
                onDelete = { onUpdateRoom(room.copy(wallElements = room.wallElements.filterNot { it.id == elem.id })) }
            )
        }

        HorizontalDivider()
        Text(stringResource(R.string.photo_of_wall), style = MaterialTheme.typography.titleMedium)
        PhotoStrip(room = room, wallIndex = wallIndex, displayUnit = displayUnit, capture = photoCapture, onUpdateRoom = onUpdateRoom)

        HorizontalDivider()
        OutlinedButton(
            onClick = {
                onUpdateRoom(RoomGeometry.splitWall(room, wallIndex))
                onDismiss()
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
        ) {
            Icon(FotometrIcons.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.room_split_wall))
        }
    }
}

/** The two usual wall thicknesses. */
@Composable
fun WallThicknessChips(selectedMm: Int?, displayUnit: DisplayUnit, onSelect: (Int) -> Unit) {
    ChipFlow {
        listOf(PARTITION_MM to R.string.room_thickness_partition, BEARING_MM to R.string.room_thickness_bearing).forEach { (mm, text) ->
            FilterChip(
                selected = selectedMm == mm,
                onClick = { onSelect(mm) },
                label = { Text(stringResource(text, RoomGeometry.formatLength(mm.toDouble(), displayUnit))) },
                modifier = Modifier.height(48.dp)
            )
        }
    }
}

@Composable
private fun WallElementRow(
    element: WallElement,
    fromLeftMm: Int,
    fromRightMm: Int,
    displayUnit: DisplayUnit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    fun length(mm: Int) = RoomGeometry.formatLength(mm.toDouble(), displayUnit)
    val summary = if (element.type.isOutlet) {
        val half = element.widthMm / 2
        stringResource(R.string.room_outlet_summary, length(element.centerHeightMm), length(fromLeftMm + half), length(fromRightMm + half))
    } else {
        stringResource(
            R.string.room_element_summary,
            length(element.widthMm),
            length(element.heightMm),
            "← ${length(fromLeftMm)} | ${length(fromRightMm)} →"
        )
    }
    val name = element.label.ifBlank { stringResource(element.type.labelRes()) }
    Surface(
        onClick = onEdit,
        tonalElevation = 2.dp,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                element.type.icon(),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (element.count > 1) "$name ${element.count}×" else name,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (element.elevationMm > 0 && !element.type.isOutlet) {
                        stringResource(R.string.room_element_summary_sill, summary, length(element.elevationMm))
                    } else {
                        summary
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(FotometrIcons.Edit, contentDescription = stringResource(R.string.action_edit), modifier = Modifier.size(24.dp))
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    FotometrIcons.Delete,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/**
 * Adds an element to a wall ([existing] is null) or edits all values of an existing one.
 * A new door is placed to the left or right of a point measured on the wall, everything else by
 * the distance of its nearer edge from either corner, an outlet by its centre.
 */
@Composable
fun WallElementSheet(
    room: Room,
    wallIndex: Int,
    existing: WallElement?,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onSave: (WallElement) -> Unit,
    onDelete: () -> Unit,
    onOpenWall: (() -> Unit)?
) {
    val wallMm = RoomGeometry.wallLengthMm(room, wallIndex).roundToInt()
    // Seen from inside the room, walls of a clockwise outline run from left to right.
    val startIsLeft = RoomGeometry.isClockwise(room.vertices)
    val initial = remember(existing?.id) { existing ?: newElement(nextType(room), wallIndex, room) }

    var type by remember(initial.id) { mutableStateOf(initial.type) }
    var label by remember(initial.id) { mutableStateOf(initial.label) }
    var widthMm by remember(initial.id) { mutableStateOf<Int?>(initial.widthMm.coerceAtMost(wallMm)) }
    var heightMm by remember(initial.id) { mutableStateOf<Int?>(initial.heightMm) }
    var elevationMm by remember(initial.id) { mutableStateOf<Int?>(initial.elevationMm) }
    var depthMm by remember(initial.id) { mutableStateOf<Int?>(initial.depthMm) }
    var leftMm by remember(initial.id) {
        mutableStateOf<Int?>(if (existing == null) NEW_ELEMENT_DISTANCE_MM.coerceAtMost(wallMm) else leftValueOf(room, existing))
    }
    var swing by remember(initial.id) { mutableStateOf(initial.doorSwing) }
    var count by remember(initial.id) { mutableIntStateOf(initial.count) }

    val outlet = type.isOutlet
    val placedByPoint = existing == null && type == WallElementType.DOOR
    val maxLeftMm = if (placedByPoint || outlet) wallMm else (wallMm - (widthMm ?: 0)).coerceAtLeast(0)
    val leftRange = 0..maxLeftMm
    val widthRange = LengthLimits.ELEMENT_WIDTH.first..wallMm.coerceIn(LengthLimits.ELEMENT_WIDTH)
    val hasLabel = type == WallElementType.CUSTOM || initial.label.isNotBlank()
    val hasElevation = type != WallElementType.DOOR && !outlet
    val hasDepth = type == WallElementType.RADIATOR || type == WallElementType.NICHE || type == WallElementType.CUSTOM
    var overlaps by remember(type, widthMm, leftMm, elevationMm) { mutableStateOf(false) }

    /** The element with its left edge [left] mm from the left corner, or null while a value is unusable. */
    fun elementAt(left: Int): WallElement? {
        val width = widthMm ?: return null
        val fitted = (if (outlet) left - width / 2 else left).coerceIn(0, (wallMm - width).coerceAtLeast(0))
        return initial.copy(
            type = type,
            label = if (hasLabel) label.trim() else "",
            offsetFromStartMm = if (startIsLeft) fitted else (wallMm - fitted - width).coerceAtLeast(0),
            widthMm = width,
            heightMm = heightMm ?: return null,
            elevationMm = if (hasElevation || outlet) elevationMm ?: return null else 0,
            depthMm = if (hasDepth) depthMm ?: return null else 0,
            doorSwing = swing,
            count = if (outlet) count else 1
        )
    }

    val left = leftMm?.takeIf { it in leftRange }
    val canSave = left != null && elementAt(left) != null

    fun save(element: WallElement?) {
        if (element == null) return
        overlaps = RoomGeometry.hasWallElementOverlap(room.wallElements, element)
        if (!overlaps) onSave(element)
    }

    fun changeWidth(mm: Int?) {
        widthMm = mm
        if (mm != null && !placedByPoint && !outlet) leftMm = leftMm?.coerceIn(0, (wallMm - mm).coerceAtLeast(0))
    }

    fun changeType(newType: WallElementType) {
        if (newType == type) return
        val size = newElement(newType, wallIndex, room)
        val sameSizing = newType.isOutlet == type.isOutlet
        type = newType
        heightMm = size.heightMm
        elevationMm = size.elevationMm
        depthMm = size.depthMm
        if (newType.isOutlet) {
            count = count.coerceAtMost(Outlets.maxCount(newType))
            widthMm = Outlets.widthMm(count)
        } else if (existing == null || !sameSizing) {
            // Otherwise a measured width stays, only the kind was wrong.
            val width = size.widthMm.coerceIn(widthRange)
            widthMm = width
            if (newType != WallElementType.DOOR) leftMm = leftMm?.coerceIn(0, (wallMm - width).coerceAtLeast(0))
        }
    }

    EditSheet(
        title = stringResource(if (existing == null) R.string.room_element_new_title else R.string.room_element_edit_title),
        onDismiss = onDismiss,
        buttons = {
            if (overlaps) {
                Text(
                    text = stringResource(R.string.room_element_overlap),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (placedByPoint) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.room_place_left to true, R.string.room_place_right to false).forEach { (text, leftOfPoint) ->
                        Button(
                            onClick = {
                                if (left != null) save(elementAt(if (leftOfPoint) left - (widthMm ?: 0) else left))
                            },
                            enabled = canSave,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 56.dp)
                        ) {
                            Text(stringResource(text), maxLines = 1, softWrap = false)
                        }
                    }
                }
            } else {
                Button(
                    onClick = { if (left != null) save(elementAt(left)) },
                    enabled = canSave,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Text(stringResource(if (existing == null) R.string.room_add_to_wall else R.string.action_save))
                }
            }
            if (existing != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                    }
                    if (onOpenWall != null) {
                        TextButton(
                            onClick = onOpenWall,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.room_open_wall))
                        }
                    }
                }
            }
        }
    ) {
        ElementTypePicker(selected = type, onSelect = ::changeType)
        if (hasLabel) {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text(stringResource(R.string.room_element_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (type == WallElementType.DOOR) {
            Text(stringResource(R.string.room_door_width_cm), style = MaterialTheme.typography.labelMedium)
            ChipRow {
                DoorWidthsMm.filter { it <= wallMm }.forEach { mm ->
                    FilterChip(
                        selected = widthMm == mm,
                        onClick = { changeWidth(mm) },
                        label = { Text("${mm / 10}") },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
            Text(stringResource(R.string.room_door_height_cm), style = MaterialTheme.typography.labelMedium)
            ChipRow {
                listOf(1970 to R.string.room_door_height_197, 2100 to R.string.room_door_height_210).forEach { (mm, text) ->
                    FilterChip(
                        selected = heightMm == mm,
                        onClick = { heightMm = mm },
                        label = { Text(stringResource(text)) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }
        if (outlet) {
            OutletFields(
                type = type,
                count = count,
                centerHeightMm = elevationMm?.let { it + Outlets.FRAME_MM / 2 },
                heightsMm = remember(type) { Outlets.heightsMm(type, room.wallElements) },
                displayUnit = displayUnit,
                onCount = {
                    count = it
                    widthMm = Outlets.widthMm(it)
                },
                onCenterHeight = { elevationMm = it?.minus(Outlets.FRAME_MM / 2) }
            )
        }
        if (!outlet) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LengthField(
                label = stringResource(R.string.room_width),
                valueMm = widthMm,
                onValueChange = ::changeWidth,
                unit = displayUnit,
                allowedMm = widthRange,
                modifier = Modifier.weight(1f)
            )
            LengthField(
                label = stringResource(R.string.room_height),
                valueMm = heightMm,
                onValueChange = { heightMm = it },
                unit = displayUnit,
                allowedMm = LengthLimits.ELEMENT_HEIGHT,
                modifier = Modifier.weight(1f)
            )
        }
        if (hasElevation) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LengthField(
                    label = stringResource(if (type == WallElementType.WINDOW) R.string.room_sill_height else R.string.room_from_floor),
                    valueMm = elevationMm,
                    onValueChange = { elevationMm = it },
                    unit = displayUnit,
                    allowedMm = LengthLimits.ELEVATION,
                    modifier = Modifier.weight(1f)
                )
                if (hasDepth) {
                    LengthField(
                        label = stringResource(R.string.room_depth),
                        valueMm = depthMm,
                        onValueChange = { depthMm = it },
                        unit = displayUnit,
                        allowedMm = LengthLimits.DEPTH,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (placedByPoint) {
            Text(stringResource(R.string.room_wall_point), style = MaterialTheme.typography.labelMedium)
        }
        // Measure from whichever corner is reachable, the other distance follows.
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LengthField(
                label = stringResource(R.string.room_from_left_corner),
                valueMm = left,
                onValueChange = { leftMm = it },
                unit = displayUnit,
                allowedMm = leftRange,
                modifier = Modifier.weight(1f)
            )
            LengthField(
                label = stringResource(R.string.room_from_right_corner),
                valueMm = left?.let { maxLeftMm - it },
                onValueChange = { leftMm = it?.let { mm -> maxLeftMm - mm } },
                unit = displayUnit,
                allowedMm = leftRange,
                modifier = Modifier.weight(1f)
            )
        }
        if (maxLeftMm > 0) {
            Slider(
                value = (left ?: 0).toFloat(),
                onValueChange = { leftMm = ((it / 10f).roundToInt() * 10).coerceIn(leftRange) },
                valueRange = 0f..maxLeftMm.toFloat(),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (type == WallElementType.DOOR) {
            DoorSwingChips(swing = swing, startIsLeft = startIsLeft, onChange = { swing = it })
        }
        Text(
            text = stringResource(R.string.room_seen_from_inside),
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

    Text(stringResource(R.string.room_door_opening), style = MaterialTheme.typography.labelMedium)
    ChipRow {
        FilterChip(
            selected = !sliding && inward,
            onClick = { onChange(swingOf(true, hingeAtStart)) },
            label = { Text(stringResource(R.string.room_door_inward)) },
            modifier = Modifier.height(48.dp)
        )
        FilterChip(
            selected = !sliding && !inward,
            onClick = { onChange(swingOf(false, hingeAtStart)) },
            label = { Text(stringResource(R.string.room_door_outward)) },
            modifier = Modifier.height(48.dp)
        )
        FilterChip(
            selected = sliding,
            onClick = { onChange(DoorSwing.SLIDING) },
            label = { Text(stringResource(R.string.room_door_sliding)) },
            modifier = Modifier.height(48.dp)
        )
    }
    if (!sliding) {
        ChipRow {
            listOf(true to R.string.room_hinges_left, false to R.string.room_hinges_right).forEach { (left, text) ->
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

/** Number of outlets in the frame and the height of its centre. */
@Composable
private fun OutletFields(
    type: WallElementType,
    count: Int,
    centerHeightMm: Int?,
    heightsMm: List<Int>,
    displayUnit: DisplayUnit,
    onCount: (Int) -> Unit,
    onCenterHeight: (Int?) -> Unit
) {
    if (Outlets.maxCount(type) > 1) {
        ChipFlow {
            (1..Outlets.maxCount(type)).forEach { number ->
                FilterChip(
                    selected = count == number,
                    onClick = { onCount(number) },
                    label = { Text("$number×") },
                    modifier = Modifier.height(48.dp)
                )
            }
        }
    }
    LengthField(
        label = stringResource(R.string.room_outlet_height),
        valueMm = centerHeightMm,
        onValueChange = onCenterHeight,
        unit = displayUnit,
        allowedMm = LengthLimits.OUTLET_HEIGHT,
        modifier = Modifier.fillMaxWidth()
    )
    if (heightsMm.size > 1) {
        ChipFlow {
            heightsMm.forEach { mm ->
                FilterChip(
                    selected = centerHeightMm == mm,
                    onClick = { onCenterHeight(mm) },
                    label = { Text(RoomGeometry.formatLength(mm.toDouble(), displayUnit)) },
                    modifier = Modifier.height(48.dp)
                )
            }
        }
    }
}

/** Outlets are entered one after another, so the next element starts as the same kind. */
private fun nextType(room: Room): WallElementType =
    room.wallElements.lastOrNull()?.type?.takeIf { it.isOutlet } ?: WallElementType.DOOR

/** Distance from the left corner the way it is entered: to the edge, for outlets to the centre. */
private fun leftValueOf(room: Room, element: WallElement): Int =
    RoomGeometry.leftDistanceMm(room, element) + if (element.type.isOutlet) element.widthMm / 2 else 0

private fun newElement(type: WallElementType, wallIndex: Int, room: Room): WallElement {
    val size = defaultSizeOf(type, room.ceilingHeightMm)
    val outletHeight = if (type.isOutlet) Outlets.heightsMm(type, room.wallElements).first() else 0
    return WallElement(
        wallIndex = wallIndex,
        type = type,
        offsetFromStartMm = 0,
        widthMm = size.widthMm,
        heightMm = size.heightMm,
        elevationMm = if (type.isOutlet) outletHeight - size.heightMm / 2 else size.elevationMm,
        depthMm = size.depthMm
    )
}
