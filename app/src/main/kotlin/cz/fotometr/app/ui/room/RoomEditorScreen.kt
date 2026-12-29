package cz.fotometr.app.ui.room

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.ui.common.FitText
import cz.fotometr.app.ui.common.Motion
import cz.fotometr.app.ui.common.PlanView
import cz.fotometr.app.ui.common.labelRes
import cz.fotometr.app.ui.common.rememberReduceMotion
import cz.fotometr.app.ui.icons.FotometrIcons
import cz.fotometr.app.ui.theme.CanvasBackdropTheme
import kotlin.math.abs

/** The one sheet or dialog that is open over the plan. */
private sealed interface RoomEditorSheet {
    data class WallLength(val index: Int) : RoomEditorSheet
    data class Wall(val index: Int) : RoomEditorSheet
    /** [element] is null for a new one. Opened from the wall sheet it also returns there. */
    data class Element(val wallIndex: Int, val element: WallElement?, val fromWall: Boolean) : RoomEditorSheet
    data class Corner(val index: Int) : RoomEditorSheet
    data class Pillar(val pillar: InteriorElement?) : RoomEditorSheet
    data object Ceiling : RoomEditorSheet
    data object Rename : RoomEditorSheet
    data object DeleteRoom : RoomEditorSheet
}

@Composable
fun RoomEditorScreen(
    room: Room,
    displayUnit: DisplayUnit,
    backdrop: CanvasBackdropTheme = CanvasBackdropTheme.ARCHITECT,
    onCycleBackdrop: () -> Unit = {},
    onUpdateRoom: (Room) -> Unit,
    /** Whether [onUndo] would take back an edit of this room. */
    canUndo: Boolean,
    /** Takes back the last edit and returns the room as it is then. */
    onUndo: () -> Room?,
    onDeleteRoom: () -> Unit,
    onBack: () -> Unit
) {
    val reduceMotion = rememberReduceMotion()
    var is3DMode by remember { mutableStateOf(false) }
    var snapEnabled by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<RoomEditorSheet?>(null) }
    var measuring by remember { mutableStateOf<MeasureProgress?>(null) }
    // Saveable: the notes sheet must still be there when the activity is recreated behind the camera app.
    var showNotesSheet by rememberSaveable { mutableStateOf(false) }
    var showDiagonals by rememberSaveable { mutableStateOf(false) }
    // The wall that was being measured before each edit made here, so that undo returns to it.
    val measuringBefore = remember { ArrayDeque<MeasureProgress?>() }
    val plan = remember { RoomPlanState() }

    val latestRoom by rememberUpdatedState(room)
    // The room as currently shown, for small composables that follow a drag through a derived state.
    val liveRoom: () -> Room = remember { { plan.drag?.room ?: latestRoom } }

    fun commitRoomEdit(updated: Room) {
        // Every edit path (corner drag, 90° snap, wall length, split, delete...) goes through here,
        // so doors/windows can never end up past a shortened wall or on top of each other.
        val fitted = RoomGeometry.fitWallElementsToWalls(updated)
        if (fitted != latestRoom) {
            measuringBefore.addLast(measuring)
            onUpdateRoom(fitted)
        }
    }

    val photoCapture = rememberPhotoCapture { added ->
        commitRoomEdit(latestRoom.copy(photos = latestRoom.photos + added))
    }

    fun undo() {
        val restored = onUndo() ?: return
        val progress = measuringBefore.removeLastOrNull()
        if (measuring != null) measuring = progress ?: MeasureProgress.start(restored)
    }

    BackHandler(enabled = measuring != null) { measuring = null }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            RoomTopBar(
                room = room,
                liveRoom = liveRoom,
                displayUnit = displayUnit,
                is3DMode = is3DMode,
                onToggle3D = {
                    is3DMode = !is3DMode
                    measuring = null
                },
                onRename = { sheet = RoomEditorSheet.Rename },
                onDelete = { sheet = RoomEditorSheet.DeleteRoom },
                onBack = onBack
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                val insets = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                val progress = measuring
                if (progress != null) {
                    MeasurePanel(
                        room = room,
                        progress = progress,
                        displayUnit = displayUnit,
                        onProgress = { measuring = it },
                        onUpdateRoom = ::commitRoomEdit,
                        onFinish = { measuring = null },
                        modifier = insets
                    )
                } else {
                    Row(
                        modifier = insets
                            .fillMaxWidth()
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BarButton(FotometrIcons.Ruler, stringResource(R.string.room_action_measure), enabled = !is3DMode) {
                            plan.view = PlanView()
                            measuring = MeasureProgress.start(room)
                        }
                        BarButton(FotometrIcons.Wand, stringResource(R.string.room_action_square), enabled = !is3DMode) {
                            commitRoomEdit(room.copy(vertices = RoomGeometry.autoOrthogonalize(room.vertices)))
                        }
                        BarButton(FotometrIcons.Height, stringResource(R.string.room_action_ceiling)) { sheet = RoomEditorSheet.Ceiling }
                        BarButton(FotometrIcons.Pillar, stringResource(R.string.room_action_pillar)) { sheet = RoomEditorSheet.Pillar(null) }
                        Button(
                            onClick = onBack,
                            contentPadding = BarButtonPadding,
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                        ) {
                            BarButtonContent(FotometrIcons.Check, stringResource(R.string.action_done))
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        AnimatedContent(
            targetState = is3DMode,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            transitionSpec = { Motion.viewModeSwitch(targetState, reduceMotion) },
            label = "room_view_mode"
        ) { in3D ->
            Box(modifier = Modifier.fillMaxSize()) {
                if (in3D) {
                    Room3DPreview(room = room, backdrop = backdrop, modifier = Modifier.fillMaxSize())
                    BackdropButton(
                        backdrop = backdrop,
                        onClick = onCycleBackdrop,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                    )
                    return@Box
                }
                RoomPlanCanvas(
                    room = room,
                    displayUnit = displayUnit,
                    backdrop = backdrop,
                    state = plan,
                    snapEnabled = snapEnabled,
                    showDiagonals = showDiagonals && measuring == null,
                    highlightedWall = measuring?.currentWall ?: when (val open = sheet) {
                        is RoomEditorSheet.Wall -> open.index
                        is RoomEditorSheet.WallLength -> open.index
                        else -> null
                    },
                    measuredWalls = measuring?.measured.orEmpty(),
                    editable = measuring == null,
                    onHit = { hit ->
                        val progress = measuring
                        if (progress != null) {
                            val wall = when (hit) {
                                is RoomHit.Dimension -> hit.wallIndex
                                is RoomHit.Wall -> hit.index
                                is RoomHit.Element -> hit.element.wallIndex
                                is RoomHit.Corner, is RoomHit.Pillar -> null
                            }
                            if (wall != null) measuring = progress.copy(step = MeasureProgress.Step.Wall(wall))
                        } else {
                            sheet = when (hit) {
                                is RoomHit.Dimension -> RoomEditorSheet.WallLength(hit.wallIndex)
                                is RoomHit.Pillar -> RoomEditorSheet.Pillar(hit.pillar)
                                is RoomHit.Corner -> RoomEditorSheet.Corner(hit.index)
                                is RoomHit.Element -> RoomEditorSheet.Element(hit.element.wallIndex, hit.element, fromWall = false)
                                is RoomHit.Wall -> RoomEditorSheet.Wall(hit.index)
                            }
                        }
                    },
                    onRoomChange = ::commitRoomEdit,
                    modifier = Modifier.fillMaxSize()
                )

                if (measuring == null) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = snapEnabled,
                            onClick = { snapEnabled = !snapEnabled },
                            label = { Text(stringResource(if (snapEnabled) R.string.room_snap_on else R.string.room_snap_off)) },
                            modifier = Modifier.height(48.dp)
                        )
                        BackdropButton(backdrop = backdrop, onClick = onCycleBackdrop)
                    }
                }
                ResetViewButton(
                    plan = plan,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                )

                // Thumb zone: notes & photo, undo, control diagonals, and the hint below them
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (measuring == null) {
                            NotesButton(
                                filled = room.note.isNotBlank() || room.photos.isNotEmpty(),
                                onClick = { showNotesSheet = true },
                                modifier = Modifier.align(Alignment.CenterStart)
                            )
                            // Control diagonals exist only for four-corner rooms.
                            if (room.vertices.size == 4) {
                                FilterChip(
                                    selected = showDiagonals,
                                    onClick = { showDiagonals = !showDiagonals },
                                    label = { Text(stringResource(R.string.room_diagonals)) },
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .height(48.dp)
                                )
                            }
                        }
                        if (canUndo) {
                            FilledTonalButton(
                                onClick = ::undo,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(FotometrIcons.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_undo))
                            }
                        }
                    }
                    if (measuring == null) {
                        RoomInfoPill(liveRoom = liveRoom, showDiagonals = showDiagonals, displayUnit = displayUnit)
                    }
                }
            }
        }
    }

    RoomEditorSheets(
        sheet = sheet,
        room = room,
        displayUnit = displayUnit,
        photoCapture = photoCapture,
        onShow = { sheet = it },
        onUpdateRoom = ::commitRoomEdit,
        onDeleteRoom = onDeleteRoom
    )

    if (showNotesSheet) {
        RoomNotesSheet(
            room = room,
            displayUnit = displayUnit,
            capture = photoCapture,
            onDismiss = { showNotesSheet = false },
            onUpdateRoom = ::commitRoomEdit
        )
    }
}

@Composable
private fun RoomEditorSheets(
    sheet: RoomEditorSheet?,
    room: Room,
    displayUnit: DisplayUnit,
    photoCapture: PhotoCapture,
    onShow: (RoomEditorSheet?) -> Unit,
    onUpdateRoom: (Room) -> Unit,
    onDeleteRoom: () -> Unit
) {
    val close = { onShow(null) }
    when (sheet) {
        null -> Unit

        is RoomEditorSheet.WallLength -> if (sheet.index in room.vertices.indices) {
            WallLengthDialog(
                room = room,
                wallIndex = sheet.index,
                displayUnit = displayUnit,
                onDismiss = close,
                onUpdateRoom = onUpdateRoom
            )
        }

        is RoomEditorSheet.Wall -> if (sheet.index in room.vertices.indices) {
            WallSheet(
                room = room,
                wallIndex = sheet.index,
                displayUnit = displayUnit,
                photoCapture = photoCapture,
                onDismiss = close,
                onUpdateRoom = onUpdateRoom,
                onOpenElement = { onShow(RoomEditorSheet.Element(sheet.index, it, fromWall = true)) }
            )
        }

        is RoomEditorSheet.Element -> if (sheet.wallIndex in room.vertices.indices) {
            val leave = { onShow(if (sheet.fromWall) RoomEditorSheet.Wall(sheet.wallIndex) else null) }
            WallElementSheet(
                room = room,
                wallIndex = sheet.wallIndex,
                existing = sheet.element,
                displayUnit = displayUnit,
                onDismiss = leave,
                onSave = { element ->
                    onUpdateRoom(
                        room.copy(
                            wallElements = if (sheet.element == null) {
                                room.wallElements + element
                            } else {
                                room.wallElements.map { if (it.id == element.id) element else it }
                            }
                        )
                    )
                    leave()
                },
                onDelete = {
                    onUpdateRoom(room.copy(wallElements = room.wallElements.filterNot { it.id == sheet.element?.id }))
                    leave()
                },
                onOpenWall = if (sheet.fromWall) null else ({ onShow(RoomEditorSheet.Wall(sheet.wallIndex)) })
            )
        }

        is RoomEditorSheet.Corner -> if (sheet.index in room.vertices.indices) {
            AlertDialog(
                onDismissRequest = close,
                title = { Text(stringResource(R.string.room_corner_title)) },
                text = { Text(stringResource(R.string.room_corner_message)) },
                confirmButton = {
                    if (room.vertices.size > 3) {
                        TextButton(
                            onClick = {
                                // Re-indexes elements & wall thicknesses of all later walls
                                onUpdateRoom(RoomGeometry.removeVertex(room, sheet.index))
                                close()
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.room_corner_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = close, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_close)) }
                }
            )
        }

        is RoomEditorSheet.Pillar -> PillarSheet(
            existing = sheet.pillar,
            defaultCenter = RoomGeometry.boundingBox(room.vertices).let { Point2D(it.centerX, it.centerY) },
            displayUnit = displayUnit,
            onDismiss = close,
            onSave = { pillar ->
                onUpdateRoom(
                    room.copy(
                        interiorElements = if (sheet.pillar == null) {
                            room.interiorElements + pillar
                        } else {
                            room.interiorElements.map { if (it.id == pillar.id) pillar else it }
                        }
                    )
                )
                close()
            },
            onDelete = {
                onUpdateRoom(room.copy(interiorElements = room.interiorElements.filterNot { it.id == sheet.pillar?.id }))
                close()
            }
        )

        RoomEditorSheet.Ceiling -> CeilingHeightSheet(
            currentHeightMm = room.ceilingHeightMm,
            displayUnit = displayUnit,
            onDismiss = close,
            onSave = {
                onUpdateRoom(room.copy(ceilingHeightMm = it))
                close()
            }
        )

        RoomEditorSheet.Rename -> RenameRoomDialog(
            currentName = room.name,
            onDismiss = close,
            onRename = {
                onUpdateRoom(room.copy(name = it))
                close()
            }
        )

        RoomEditorSheet.DeleteRoom -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.room_delete_title)) },
            text = { Text(stringResource(R.string.room_delete_message, room.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        close()
                        onDeleteRoom()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = close, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoomTopBar(
    room: Room,
    liveRoom: () -> Room,
    displayUnit: DisplayUnit,
    is3DMode: Boolean,
    onToggle3D: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit
) {
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(FotometrIcons.Back, contentDescription = stringResource(R.string.action_back))
            }
        },
        title = {
            Column(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(onClickLabel = stringResource(R.string.room_rename), onClick = onRename),
                verticalArrangement = Arrangement.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = room.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        FotometrIcons.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                RoomSubtitle(liveRoom = liveRoom, ceilingHeightMm = room.ceilingHeightMm, displayUnit = displayUnit)
            }
        },
        actions = {
            FilterChip(
                selected = is3DMode,
                onClick = onToggle3D,
                label = { Text(if (is3DMode) "2D" else "3D") },
                leadingIcon = {
                    Icon(FotometrIcons.View3d, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                modifier = Modifier.height(48.dp)
            )
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    FotometrIcons.Delete,
                    contentDescription = stringResource(R.string.room_delete_cd),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    )
}

private val BarButtonPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)

@Composable
private fun RowScope.BarButton(icon: ImageVector, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = BarButtonPadding,
        modifier = Modifier
            .weight(1f)
            .height(58.dp)
    ) {
        BarButtonContent(icon, text)
    }
}

@Composable
private fun BarButtonContent(icon: ImageVector, text: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        FitText(text, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun BackdropButton(backdrop: CanvasBackdropTheme, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(tonalElevation = 4.dp, shadowElevation = 4.dp, shape = MaterialTheme.shapes.large, modifier = modifier) {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(
                FotometrIcons.Palette,
                contentDescription = stringResource(R.string.room_change_backdrop_cd, stringResource(backdrop.labelRes())),
                tint = if (backdrop != CanvasBackdropTheme.ARCHITECT) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NotesButton(filled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(tonalElevation = 4.dp, shadowElevation = 4.dp, shape = MaterialTheme.shapes.large, modifier = modifier) {
        Box {
            IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
                Icon(
                    FotometrIcons.Note,
                    contentDescription = stringResource(if (filled) R.string.notes_cd_filled else R.string.notes_title),
                    tint = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (filled) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(10.dp)
                        .background(MaterialTheme.colorScheme.error, CircleShape)
                )
            }
        }
    }
}

/** Back to the whole plan, offered once it is moved, zoomed or turned. */
@Composable
private fun ResetViewButton(plan: RoomPlanState, modifier: Modifier = Modifier) {
    // Flips only when the view crosses the threshold, not on every pinch event.
    val visible by remember { derivedStateOf { !plan.view.isDefault } }
    if (!visible) return
    FilledTonalButton(onClick = { plan.view = PlanView() }, modifier = modifier.heightIn(min = 48.dp)) {
        Icon(FotometrIcons.FocusCenter, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.room_reset_view))
    }
}

/**
 * Top-bar subtitle (net floor area + ceiling height). The area follows the live drag draft through
 * a derived state, so dragging a corner recomposes only this text - and only when the formatted
 * value actually changes.
 */
@Composable
private fun RoomSubtitle(
    liveRoom: () -> Room,
    ceilingHeightMm: Int,
    displayUnit: DisplayUnit
) {
    val areaLabel by remember(liveRoom) {
        derivedStateOf { RoomGeometry.formatArea(RoomGeometry.netFloorAreaSqM(liveRoom())) }
    }
    FitText(
        text = stringResource(R.string.room_subtitle, areaLabel, RoomGeometry.formatLength(ceilingHeightMm.toDouble(), displayUnit)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private const val DIAGONAL_TOLERANCE_MM = 10.0

/** Result of the control-diagonal check; [differenceLabel] is set only when the diagonals differ. */
private data class DiagonalCheck(val square: Boolean, val differenceLabel: String?)

/**
 * Bottom info pill: the usage hint, or the diagonal check result while diagonals are shown.
 * The check follows the live drag draft through a derived state, so only this pill recomposes
 * during a drag (and only when the shown result changes).
 */
@Composable
private fun RoomInfoPill(
    liveRoom: () -> Room,
    showDiagonals: Boolean,
    displayUnit: DisplayUnit,
    modifier: Modifier = Modifier
) {
    val check by remember(liveRoom, showDiagonals, displayUnit) {
        derivedStateOf<DiagonalCheck?> {
            if (!showDiagonals) return@derivedStateOf null
            val current = liveRoom()
            val (d1, d2) = RoomGeometry.diagonalsMm(current) ?: return@derivedStateOf null
            val diffMm = abs(d1 - d2)
            if (diffMm <= DIAGONAL_TOLERANCE_MM) {
                val walls = RoomGeometry.allWallLengthsMm(current)
                val oppositeWallsEqual = walls.size == 4 &&
                    abs(walls[0] - walls[2]) <= DIAGONAL_TOLERANCE_MM &&
                    abs(walls[1] - walls[3]) <= DIAGONAL_TOLERANCE_MM
                DiagonalCheck(square = oppositeWallsEqual, differenceLabel = null)
            } else {
                DiagonalCheck(square = false, differenceLabel = RoomGeometry.formatLength(diffMm, displayUnit))
            }
        }
    }
    val current = check
    // null = plain hint, true = diagonals match, false = diagonals differ
    val matches: Boolean? = current?.let { it.differenceLabel == null }
    val text = when {
        current == null -> stringResource(R.string.room_hint)
        current.differenceLabel != null -> stringResource(R.string.room_diagonals_differ, current.differenceLabel)
        current.square -> stringResource(R.string.room_diagonals_square)
        else -> stringResource(R.string.room_diagonals_equal)
    }
    Surface(
        color = when (matches) {
            null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f)
            true -> MaterialTheme.colorScheme.primaryContainer
            false -> MaterialTheme.colorScheme.errorContainer
        },
        contentColor = when (matches) {
            null -> MaterialTheme.colorScheme.onSurfaceVariant
            true -> MaterialTheme.colorScheme.onPrimaryContainer
            false -> MaterialTheme.colorScheme.onErrorContainer
        },
        shape = MaterialTheme.shapes.large,
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}
