package cz.fotometr.app.ui.room

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.RoomEditing
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.WallLayout
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.ui.common.PlanView

private const val UNDO_LIMIT = 50

/** The one sheet or dialog that is open over the plan. */
private sealed interface RoomEditorSheet {
    data class Wall(val index: Int) : RoomEditorSheet
    data class Element(val wallIndex: Int, val element: WallElement?) : RoomEditorSheet
    data class Corner(val index: Int) : RoomEditorSheet
    data class Pillar(val pillar: InteriorElement?) : RoomEditorSheet
    data object Ceiling : RoomEditorSheet
    data object Rename : RoomEditorSheet
    data object DeleteRoom : RoomEditorSheet
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomEditorScreen(
    room: Room,
    displayUnit: DisplayUnit,
    onUpdateRoom: (Room) -> Unit,
    onDeleteRoom: () -> Unit,
    onBack: () -> Unit
) {
    var is3DMode by remember { mutableStateOf(false) }
    var snapEnabled by remember { mutableStateOf(true) }
    var view by remember { mutableStateOf(PlanView()) }
    var sheet by remember { mutableStateOf<RoomEditorSheet?>(null) }
    var measuring by remember { mutableStateOf<MeasureProgress?>(null) }
    val undoStack = remember { mutableStateListOf<Room>() }

    val latestRoom by rememberUpdatedState(room)
    fun commit(updated: Room) {
        if (updated == latestRoom) return
        if (undoStack.size == UNDO_LIMIT) undoStack.removeAt(0)
        undoStack.add(latestRoom)
        onUpdateRoom(updated)
    }

    BackHandler(enabled = measuring != null) { measuring = null }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            RoomTopBar(
                room = room,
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
                val progress = measuring
                if (progress != null) {
                    MeasurePanel(
                        room = room,
                        progress = progress,
                        displayUnit = displayUnit,
                        onProgress = { measuring = it },
                        onUpdateRoom = ::commit,
                        onFinish = { measuring = null },
                        modifier = Modifier.safeDrawingPadding()
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .safeDrawingPadding()
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BarButton(Icons.Default.Straighten, stringResource(R.string.measure_start), enabled = !is3DMode) {
                            measuring = MeasureProgress.start(room)
                        }
                        BarButton(Icons.Default.AutoFixHigh, "90°", enabled = !is3DMode) {
                            commit(
                                RoomEditing.clampElementsToWalls(
                                    room.copy(vertices = RoomGeometry.autoOrthogonalize(room.vertices))
                                )
                            )
                        }
                        BarButton(Icons.Default.Height, stringResource(R.string.ceiling_short)) { sheet = RoomEditorSheet.Ceiling }
                        BarButton(Icons.Default.ViewColumn, stringResource(R.string.pillar_short)) { sheet = RoomEditorSheet.Pillar(null) }
                        Button(
                            onClick = onBack,
                            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                        ) {
                            BarButtonContent(Icons.Default.Check, stringResource(R.string.done))
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (is3DMode) {
                Room3DPreview(room = room, modifier = Modifier.fillMaxSize())
                return@Box
            }
            RoomPlanCanvas(
                room = room,
                displayUnit = displayUnit,
                view = view,
                onViewChange = { view = it },
                snapEnabled = snapEnabled,
                highlightedWall = measuring?.currentWall ?: (sheet as? RoomEditorSheet.Wall)?.index,
                measuredWalls = measuring?.measured.orEmpty(),
                editable = measuring == null,
                onHit = { hit ->
                    val progress = measuring
                    if (progress != null) {
                        val wall = (hit as? RoomHit.Wall)?.index ?: (hit as? RoomHit.Element)?.element?.wallIndex
                        if (wall != null) measuring = progress.copy(step = MeasureProgress.Step.Wall(wall))
                    } else {
                        sheet = when (hit) {
                            is RoomHit.Pillar -> RoomEditorSheet.Pillar(hit.pillar)
                            is RoomHit.Corner -> RoomEditorSheet.Corner(hit.index)
                            is RoomHit.Element -> RoomEditorSheet.Element(hit.element.wallIndex, hit.element)
                            is RoomHit.Wall -> RoomEditorSheet.Wall(hit.index)
                        }
                    }
                },
                onRoomChange = ::commit,
                modifier = Modifier.fillMaxSize()
            )

            if (measuring == null) {
                FilterChip(
                    selected = snapEnabled,
                    onClick = { snapEnabled = !snapEnabled },
                    label = { Text(stringResource(if (snapEnabled) R.string.snap_on else R.string.snap_off)) },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .height(48.dp)
                )
            }

            // Thumb zone: undo and back to the whole plan, or a hint before the first change
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (undoStack.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = {
                            onUpdateRoom(undoStack.removeAt(undoStack.lastIndex))
                            // The number of walls can change back, so measured walls are no longer known.
                            if (measuring != null) measuring = MeasureProgress.start(room)
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_undo))
                    }
                } else if (measuring == null && view.isDefault) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
                        shape = MaterialTheme.shapes.large
                    ) {
                        Text(
                            text = stringResource(R.string.room_hint),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
                if (!view.isDefault) {
                    FilledTonalButton(onClick = { view = PlanView() }, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Default.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.show_all))
                    }
                }
            }
        }
    }

    RoomEditorSheets(
        sheet = sheet,
        room = room,
        displayUnit = displayUnit,
        onShow = { sheet = it },
        onUpdateRoom = ::commit,
        onDeleteRoom = onDeleteRoom
    )
}

@Composable
private fun RoomEditorSheets(
    sheet: RoomEditorSheet?,
    room: Room,
    displayUnit: DisplayUnit,
    onShow: (RoomEditorSheet?) -> Unit,
    onUpdateRoom: (Room) -> Unit,
    onDeleteRoom: () -> Unit
) {
    val close = { onShow(null) }
    when (sheet) {
        null -> Unit

        is RoomEditorSheet.Wall -> if (sheet.index in room.vertices.indices) {
            WallSheet(
                room = room,
                wallIndex = sheet.index,
                displayUnit = displayUnit,
                onDismiss = close,
                onUpdateRoom = onUpdateRoom,
                onAddElement = { onShow(RoomEditorSheet.Element(sheet.index, null)) },
                onEditElement = { onShow(RoomEditorSheet.Element(sheet.index, it)) }
            )
        }

        is RoomEditorSheet.Element -> if (sheet.wallIndex in room.vertices.indices) {
            WallElementSheet(
                room = room,
                wallIndex = sheet.wallIndex,
                existing = sheet.element,
                displayUnit = displayUnit,
                onDismiss = close,
                onSave = { element ->
                    onUpdateRoom(
                        if (sheet.element == null) {
                            room.copy(wallElements = room.wallElements + element)
                        } else {
                            RoomEditing.replaceElement(room, element)
                        }
                    )
                    close()
                },
                onDelete = {
                    onUpdateRoom(room.copy(wallElements = room.wallElements.filterNot { it.id == sheet.element?.id }))
                    close()
                },
                onOpenWall = { onShow(RoomEditorSheet.Wall(sheet.wallIndex)) }
            )
        }

        is RoomEditorSheet.Corner -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.corner_title)) },
            text = {
                Text(stringResource(if (room.vertices.size > 3) R.string.corner_text else R.string.corner_text_last))
            },
            confirmButton = {
                TextButton(onClick = close) { Text(stringResource(R.string.action_close)) }
            },
            dismissButton = if (room.vertices.size > 3) {
                {
                    TextButton(
                        onClick = {
                            onUpdateRoom(RoomEditing.removeVertex(room, sheet.index))
                            close()
                        }
                    ) {
                        Text(stringResource(R.string.corner_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            } else {
                null
            }
        )

        is RoomEditorSheet.Pillar -> PillarSheet(
            existing = sheet.pillar,
            defaultCenter = remember(room.vertices) { WallLayout.labelPoint(room.vertices) },
            displayUnit = displayUnit,
            onDismiss = close,
            onSave = { pillar ->
                val exists = room.interiorElements.any { it.id == pillar.id }
                val pillars = if (exists) {
                    room.interiorElements.map { if (it.id == pillar.id) pillar else it }
                } else {
                    room.interiorElements + pillar
                }
                onUpdateRoom(room.copy(interiorElements = pillars))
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
            text = { Text(stringResource(R.string.room_delete_text, room.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        close()
                        onDeleteRoom()
                    }
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoomTopBar(
    room: Room,
    displayUnit: DisplayUnit,
    is3DMode: Boolean,
    onToggle3D: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val area = remember(room) { RoomGeometry.formatArea(RoomGeometry.netFloorAreaSqM(room)) }
    val perimeter = RoomGeometry.formatLength(RoomGeometry.perimeterMm(room), displayUnit)
    val ceiling = RoomGeometry.formatLength(room.ceilingHeightMm.toDouble(), displayUnit)

    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět")
            }
        },
        title = {
            Column(
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(onClickLabel = stringResource(R.string.room_rename), onClick = onRename)
            ) {
                Text(room.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = stringResource(R.string.room_summary, area, ceiling, perimeter),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        actions = {
            FilterChip(
                selected = is3DMode,
                onClick = onToggle3D,
                label = { Text(if (is3DMode) "2D" else "3D") },
                leadingIcon = {
                    Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                modifier = Modifier.height(48.dp)
            )
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more_options))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.room_rename)) },
                        onClick = {
                            menuOpen = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(stringResource(R.string.room_delete), color = MaterialTheme.colorScheme.error)
                        },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
            }
        }
    )
}

@Composable
private fun RowScope.BarButton(icon: ImageVector, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp),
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
        Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
    }
}
