package cz.fotometr.app.ui.ar

import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.LengthLimits
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.ChipRow
import cz.fotometr.app.ui.common.ElementTypePicker
import cz.fotometr.app.ui.common.FitText
import cz.fotometr.app.ui.common.LengthField
import cz.fotometr.app.ui.common.Motion
import cz.fotometr.app.ui.common.PickerColors
import cz.fotometr.app.ui.common.rememberReduceMotion
import cz.fotometr.app.ui.icons.FotometrIcons
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Everything drawn over the camera. The screen itself holds the state, see ArRoomScannerScreen.

internal enum class ArScannerStep(@StringRes val titleRes: Int) {
    FLOOR_CORNERS(R.string.ar_step_floor_corners),
    CEILING_HEIGHT(R.string.ar_step_ceiling_height),
    OPENINGS(R.string.ar_step_openings),
    SAVE_ROOM(R.string.ar_step_save)
}

/** One short line under the top bar: what to do, or what is wrong. */
internal data class ArHint(val text: String, val warning: Boolean = false, val sweep: Boolean = false)

/** Numbers above the aim: the one being measured, and distances to the corners. */
internal data class AimReadout(val main: String?, val detail: String? = null)

internal val PanelColor = Color(0xD90D1117)
internal val AccentEmerald = Color(0xFF00E5B0)
private val OnAccent = Color(0xFF062019)
private val WarningAmber = Color(0xFFFFB300)
private val Tint = Color.White.copy(alpha = 0.12f)
private val PanelShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

internal val CeilingPresetsMm = listOf(2500, 2600, 2700)
private val DoorWidthsMm = listOf(600, 700, 800, 900)
private val QuickRoomNames = listOf(
    R.string.ar_room_living,
    R.string.ar_room_bedroom,
    R.string.ar_room_kitchen,
    R.string.ar_room_bathroom,
    R.string.ar_room_hallway
)

/** Top bar, hint, aim with its [readout] and the bottom [panel] with controls of the current step. */
@Composable
internal fun ArHud(
    step: ArScannerStep,
    hint: ArHint?,
    aimReady: Boolean,
    /** null when the phone has no flash. */
    torchOn: Boolean?,
    onBack: () -> Unit,
    onToggleTorch: () -> Unit,
    onSwitchToManual: () -> Unit,
    readout: @Composable () -> Unit,
    panel: @Composable ColumnScope.() -> Unit
) {
    val saving = step == ArScannerStep.SAVE_ROOM
    Box(modifier = Modifier.fillMaxSize().background(if (saving) Color.Black.copy(alpha = 0.56f) else Color.Transparent)) {
        if (!saving) {
            AimReticle(isReady = aimReady, modifier = Modifier.align(Alignment.Center))
            // Ends just above the aim, so that neither a hand nor the panel ever covers the number.
            Box(
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.5f)
                    .padding(bottom = 36.dp, start = 16.dp, end = 16.dp)
            ) {
                readout()
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RoundButton(FotometrIcons.Back, stringResource(R.string.action_back), onBack)
                StepPill(step, Modifier.weight(1f))
                if (torchOn != null && !saving) {
                    RoundButton(
                        icon = if (torchOn) FotometrIcons.FlashOn else FotometrIcons.FlashOff,
                        description = stringResource(if (torchOn) R.string.ar_torch_turn_off else R.string.ar_torch_turn_on),
                        onClick = onToggleTorch,
                        highlighted = torchOn
                    )
                }
                RoundButton(FotometrIcons.Edit, stringResource(R.string.ar_manual_entry), onSwitchToManual)
            }
            Crossfade(targetState = hint, animationSpec = Motion.quick(rememberReduceMotion()), label = "ar_hint") { shown ->
                if (shown != null && !saving) HintPill(shown)
            }
        }

        if (saving) {
            Column(modifier = Modifier.align(Alignment.BottomCenter).statusBarsPadding().padding(top = 72.dp), content = panel)
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(PanelColor, PanelShape)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = panel
            )
        }
    }
}

/** Name of the step above four short bars that fill up. */
@Composable
private fun StepPill(step: ArScannerStep, modifier: Modifier) {
    val position = stringResource(R.string.ar_step_position, step.ordinal + 1, ArScannerStep.entries.size)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        modifier = modifier
            .heightIn(min = 48.dp)
            .background(PanelColor, RoundedCornerShape(24.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = position }
    ) {
        FitText(
            text = stringResource(step.titleRes),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ArScannerStep.entries.forEach {
                Spacer(
                    Modifier
                        .size(width = 18.dp, height = 3.dp)
                        .background(if (it <= step) AccentEmerald else Color.White.copy(alpha = 0.25f), CircleShape)
                )
            }
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, description: String, onClick: () -> Unit, highlighted: Boolean = false) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .background(if (highlighted) WarningAmber else PanelColor, CircleShape)
    ) {
        Icon(icon, contentDescription = description, tint = if (highlighted) Color(0xFF1F1600) else Color.White)
    }
}

@Composable
private fun HintPill(hint: ArHint) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .background(PanelColor, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        if (hint.sweep) FloorSweepIndicator()
        if (hint.warning) Icon(FotometrIcons.Warning, contentDescription = null, tint = WarningAmber, modifier = Modifier.size(20.dp))
        Text(hint.text, color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun AimReadoutPill(readout: AimReadout) {
    if (readout.main == null && readout.detail == null) return
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .background(PanelColor, RoundedCornerShape(20.dp))
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        readout.main?.let {
            Text(it, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        readout.detail?.let {
            Text(
                text = it,
                color = Color.White.copy(alpha = if (readout.main == null) 1f else 0.85f),
                style = if (readout.main == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
internal fun FloorPanel(
    cornerCount: Int,
    canCapture: Boolean,
    lockRightAngles: Boolean,
    onToggleLockRightAngles: () -> Unit,
    /** Captured points of a hidden corner, null when corners are captured directly. */
    hiddenCornerPoints: Int?,
    onToggleHiddenCorner: () -> Unit,
    onUndo: () -> Unit,
    onCapture: () -> Unit,
    onContinue: () -> Unit
) {
    Options {
        OptionChip(stringResource(R.string.ar_right_angles), lockRightAngles, onToggleLockRightAngles, toggle = true)
        OptionChip(stringResource(R.string.ar_hidden_corner), hiddenCornerPoints != null, onToggleHiddenCorner, toggle = true)
    }
    ShutterRow(
        shutterDescription = if (hiddenCornerPoints == null) {
            stringResource(R.string.ar_add_corner)
        } else {
            stringResource(R.string.ar_hidden_corner_capture, hiddenCornerPoints + 1)
        },
        canCapture = canCapture,
        halfway = hiddenCornerPoints != null,
        onCapture = onCapture,
        onUndo = onUndo,
        canUndo = cornerCount > 0 || hiddenCornerPoints != null,
        onContinue = onContinue,
        canContinue = cornerCount >= 3 && hiddenCornerPoints == null
    )
}

@Composable
internal fun CeilingPanel(
    selectedHeightMm: Int,
    displayUnit: DisplayUnit,
    canCapture: Boolean,
    onSelectHeight: (Int) -> Unit,
    onEnterHeight: () -> Unit,
    onCapture: () -> Unit,
    onContinue: () -> Unit
) {
    Options {
        CeilingPresetsMm.forEach { mm ->
            OptionChip(RoomGeometry.formatLength(mm.toDouble(), displayUnit), selectedHeightMm == mm, { onSelectHeight(mm) })
        }
        val other = selectedHeightMm !in CeilingPresetsMm
        OptionChip(
            text = if (other) RoomGeometry.formatLength(selectedHeightMm.toDouble(), displayUnit) else null,
            selected = other,
            onClick = onEnterHeight,
            icon = FotometrIcons.Edit,
            description = stringResource(R.string.ar_height_enter_manually)
        )
    }
    ShutterRow(
        shutterDescription = stringResource(R.string.ar_measure_ceiling),
        canCapture = canCapture,
        onCapture = onCapture,
        onContinue = onContinue
    )
}

@Composable
internal fun ElementsPanel(
    type: WallElementType,
    /** null when the width of the door is measured by two points. */
    doorWidthMm: Int?,
    doorHeightMm: Int,
    outletCount: Int,
    halfway: Boolean,
    canUndo: Boolean,
    canCapture: Boolean,
    onSelectType: (WallElementType) -> Unit,
    onSelectDoorWidth: (Int?) -> Unit,
    onSelectDoorHeight: (Int) -> Unit,
    onSelectCount: (Int) -> Unit,
    onUndo: () -> Unit,
    onCapture: () -> Unit,
    onContinue: () -> Unit
) {
    ElementTypePicker(
        selected = type,
        onSelect = onSelectType,
        colors = PickerColors(content = Color.White, selectedContainer = AccentEmerald, selectedContent = OnAccent)
    )
    if (type == WallElementType.DOOR) {
        // One row even on a small phone, a second one would reach up to the aim.
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            DoorWidthsMm.forEach { mm -> OptionChip("${mm / 10}", doorWidthMm == mm, { onSelectDoorWidth(mm) }) }
            OptionChip(
                text = null,
                selected = doorWidthMm == null,
                onClick = { onSelectDoorWidth(null) },
                icon = FotometrIcons.Ruler,
                description = stringResource(R.string.ar_door_width_custom)
            )
            // Tapping switches between the two standard heights.
            OptionChip(
                text = "${doorHeightMm / 10}",
                selected = false,
                onClick = { onSelectDoorHeight(if (doorHeightMm == 1970) 2100 else 1970) },
                icon = FotometrIcons.Height,
                description = stringResource(R.string.ar_door_height, doorHeightMm / 10)
            )
        }
    } else if (Outlets.maxCount(type) > 1) {
        Options {
            (1..Outlets.maxCount(type)).forEach { count -> OptionChip("$count×", outletCount == count, { onSelectCount(count) }) }
        }
    }
    ShutterRow(
        shutterDescription = stringResource(if (halfway) R.string.ar_element_second_point else R.string.ar_element_add),
        canCapture = canCapture,
        halfway = halfway,
        onCapture = onCapture,
        onUndo = onUndo,
        canUndo = canUndo,
        onContinue = onContinue
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        content()
    }
}

@Composable
private fun OptionChip(
    text: String?,
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    description: String? = null,
    /** On and off on its own instead of one choice out of several. */
    toggle: Boolean = false
) {
    val content = if (selected) OnAccent else Color.White
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(CircleShape)
            .background(if (selected) AccentEmerald else Tint)
            .then(
                if (toggle) {
                    Modifier.toggleable(value = selected, role = Role.Switch, onValueChange = { onClick() })
                } else {
                    Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                }
            )
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(horizontal = 11.dp)
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        if (text != null) Text(text, color = content, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

/** Undo on the left, shutter in the middle, next step on the right: the same in every step. */
@Composable
private fun ShutterRow(
    shutterDescription: String,
    canCapture: Boolean,
    onCapture: () -> Unit,
    onContinue: () -> Unit,
    canContinue: Boolean = true,
    /** The first of several points is already captured. */
    halfway: Boolean = false,
    /** null where there is nothing to take back. */
    onUndo: (() -> Unit)? = null,
    canUndo: Boolean = false
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (onUndo != null) {
                IconButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    modifier = Modifier
                        .size(56.dp)
                        .background(Tint, CircleShape)
                ) {
                    Icon(
                        FotometrIcons.Undo,
                        contentDescription = stringResource(R.string.ar_undo),
                        tint = Color.White.copy(alpha = if (canUndo) 1f else 0.35f)
                    )
                }
            }
        }
        Shutter(enabled = canCapture, halfway = halfway, description = shutterDescription, onClick = onCapture)
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .heightIn(min = 56.dp)
                    .widthIn(min = 88.dp)
                    .clip(CircleShape)
                    .background(if (canContinue) AccentEmerald else Tint)
                    .clickable(enabled = canContinue, role = Role.Button, onClick = onContinue)
                    .padding(horizontal = 16.dp)
            ) {
                FitText(
                    text = stringResource(R.string.ar_next),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (canContinue) OnAccent else Color.White.copy(alpha = 0.35f)
                )
            }
        }
    }
}

@Composable
private fun Shutter(enabled: Boolean, halfway: Boolean, description: String, onClick: () -> Unit) {
    val ring = if (enabled) Color.White else Color.White.copy(alpha = 0.3f)
    val fill = when {
        !enabled -> Color.White.copy(alpha = 0.15f)
        halfway -> WarningAmber
        else -> Color.White
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .border(3.dp, ring, CircleShape)
            .semantics { contentDescription = description }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    ) {
        Spacer(
            Modifier
                .size(58.dp)
                .background(fill, CircleShape)
        )
    }
}

@Composable
private fun AimReticle(isReady: Boolean, modifier: Modifier = Modifier) {
    val color = if (isReady) AccentEmerald else Color.White.copy(alpha = 0.6f)
    Canvas(modifier = modifier.size(40.dp)) {
        // The dark edge keeps the aim visible on a white wall.
        drawCircle(Color.Black.copy(alpha = 0.35f), radius = 17.dp.toPx(), style = Stroke(4.dp.toPx()))
        drawCircle(color, radius = 17.dp.toPx(), style = Stroke(2.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.35f), radius = 4.dp.toPx())
        drawCircle(color, radius = 3.dp.toPx())
    }
}

/**
 * Last step: name of the room, its shape and size. The length of the longest wall can be corrected
 * by a tape measure, which makes the whole room more accurate. [onSave] always gets a finished room.
 */
@Composable
internal fun SaveRoomCard(
    /** The room with walls straightened or not. */
    roomOf: (straightened: Boolean) -> Room,
    name: String,
    onNameChange: (String) -> Unit,
    displayUnit: DisplayUnit,
    onSave: (Room) -> Unit,
    modifier: Modifier = Modifier
) {
    var straighten by remember { mutableStateOf(true) }
    val room = remember(straighten) { roomOf(straighten) }
    val longestWall = remember(room) {
        val lengths = RoomGeometry.allWallLengthsMm(room)
        lengths.indices.maxByOrNull { lengths[it] } ?: 0
    }
    val scannedMm = remember(room) { RoomGeometry.wallLengthMm(room, longestWall).roundToInt() }
    var lengthMm by remember(scannedMm) { mutableStateOf<Int?>(scannedMm) }
    var implausible by remember { mutableStateOf(false) }
    /** Follows the corrected length, null while it cannot be right. */
    val corrected = remember(room, lengthMm) {
        when (val typed = lengthMm) {
            null -> null
            scannedMm -> room
            else -> RoomGeometry.calibrateRoomToWall(room, longestWall, typed.toDouble())
        }
    }
    val shown = corrected ?: room

    Surface(shape = PanelShape, color = MaterialTheme.colorScheme.surface, modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    RoomShape(shown.vertices, highlightedWall = longestWall, modifier = Modifier.size(96.dp))
                    Column {
                        Text(
                            text = RoomGeometry.formatArea(RoomGeometry.netFloorAreaSqM(shown)),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(
                                R.string.ar_save_ceiling,
                                RoomGeometry.formatLength(room.ceilingHeightMm.toDouble(), displayUnit)
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text(stringResource(R.string.ar_room_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                ChipRow {
                    QuickRoomNames.forEach { nameRes ->
                        val quickName = stringResource(nameRes)
                        FilterChip(
                            selected = name.equals(quickName, ignoreCase = true),
                            onClick = { onNameChange(quickName) },
                            label = { Text(quickName) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                Column {
                    LengthField(
                        label = stringResource(R.string.ar_longest_wall),
                        valueMm = lengthMm,
                        onValueChange = {
                            lengthMm = it
                            implausible = false
                        },
                        unit = displayUnit,
                        allowedMm = LengthLimits.WALL,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = stringResource(if (implausible) R.string.ar_longest_wall_error else R.string.ar_longest_wall_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (implausible) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(value = straighten, role = Role.Switch, onValueChange = { straighten = it })
                ) {
                    Text(
                        text = stringResource(R.string.ar_straighten),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = straighten, onCheckedChange = null)
                }
            }
            Button(
                onClick = {
                    if (corrected == null) implausible = true else onSave(corrected)
                },
                enabled = lengthMm != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Text(stringResource(R.string.ar_save_room), fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Small outline of the room; [highlightedWall] is the one the length belongs to. */
@Composable
private fun RoomShape(vertices: List<Point2D>, highlightedWall: Int, modifier: Modifier) {
    val fill = MaterialTheme.colorScheme.primaryContainer
    val outline = MaterialTheme.colorScheme.outline
    val highlight = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        if (vertices.size < 3) return@Canvas
        val box = RoomGeometry.boundingBox(vertices)
        val margin = 6.dp.toPx()
        val scale = min(
            (size.width - 2 * margin) / max(1.0, box.width),
            (size.height - 2 * margin) / max(1.0, box.height)
        ).toFloat()
        fun at(p: Point2D) = Offset(
            size.width / 2f + ((p.xMm - box.centerX) * scale).toFloat(),
            size.height / 2f + ((p.yMm - box.centerY) * scale).toFloat()
        )
        val path = Path()
        vertices.forEachIndexed { i, p -> at(p).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
        path.close()
        drawPath(path, fill)
        drawPath(path, outline, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
        drawLine(
            color = highlight,
            start = at(vertices[highlightedWall]),
            end = at(vertices[(highlightedWall + 1) % vertices.size]),
            strokeWidth = 5.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

/** Shown instead of the camera when AR cannot run. */
@Composable
internal fun ArFallbackScreen(
    title: String,
    message: String,
    onSwitchToManual: () -> Unit,
    onBack: () -> Unit,
    /** Shown only when a missing camera permission is the reason. */
    permissionButton: String? = null,
    onPermissionButton: () -> Unit = {}
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(FotometrIcons.Back, contentDescription = stringResource(R.string.action_back))
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(80.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                ) {
                    Icon(
                        imageVector = if (permissionButton != null) FotometrIcons.Camera else FotometrIcons.ArScan,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(40.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val wide = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                if (permissionButton != null) {
                    Button(onClick = onPermissionButton, modifier = wide) { Text(permissionButton) }
                    TextButton(onClick = onSwitchToManual, modifier = wide) { Text(stringResource(R.string.ar_switch_to_manual)) }
                } else {
                    Button(onClick = onSwitchToManual, modifier = wide) { Text(stringResource(R.string.ar_switch_to_manual)) }
                }
            }
        }
    }
}

/** Another app holds the camera. */
@Composable
internal fun CameraBusyCard(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = PanelColor,
        contentColor = Color.White,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, Tint),
        modifier = modifier.padding(horizontal = 32.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.ar_camera_busy_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(stringResource(R.string.ar_camera_busy_message), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Button(onClick = onRetry, modifier = Modifier.heightIn(min = 52.dp)) { Text(stringResource(R.string.action_retry)) }
        }
    }
}

/** Sweeping phone shown while ARCore looks for the floor. It stands still when animations are turned off. */
@Composable
private fun FloorSweepIndicator(modifier: Modifier = Modifier) {
    val phase = if (rememberReduceMotion()) {
        0f
    } else {
        rememberInfiniteTransition(label = "ar_floor_sweep").animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "sweep_phase"
        ).value
    }
    Canvas(modifier = modifier.size(width = 28.dp, height = 20.dp)) {
        val stroke = 1.6.dp.toPx()
        drawLine(
            color = AccentEmerald,
            start = Offset(size.width * 0.12f, size.height * 0.86f),
            end = Offset(size.width * 0.88f, size.height * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        val phone = Size(size.width * 0.34f, size.height * 0.62f)
        val center = Offset(size.width * (0.5f + phase * 0.22f), size.height * 0.42f)
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(center.x - phone.width / 2f, center.y - phone.height / 2f),
            size = phone,
            cornerRadius = CornerRadius(2.dp.toPx()),
            style = Stroke(width = stroke)
        )
    }
}
