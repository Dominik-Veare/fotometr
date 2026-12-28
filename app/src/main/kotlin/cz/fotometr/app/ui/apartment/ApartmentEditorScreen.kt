package cz.fotometr.app.ui.apartment

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.export.DxfUnit
import cz.fotometr.app.domain.export.ExportFormat
import cz.fotometr.app.domain.export.ExportOptions
import cz.fotometr.app.domain.export.ExportShareHelper
import cz.fotometr.app.domain.export.PdfPaperSize
import cz.fotometr.app.domain.export.PdfScaleOption
import cz.fotometr.app.domain.geometry.ApartmentEditing
import cz.fotometr.app.domain.geometry.DoorSnapMatch
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.PlanView
import cz.fotometr.app.ui.room.ManualRoomSheet
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApartmentEditorScreen(
    apartment: Apartment,
    displayUnit: DisplayUnit,
    startWithManualRoom: Boolean,
    canUndo: Boolean,
    onUndo: () -> Unit,
    onAddManualRoom: (Room) -> Unit,
    onStartArMeasure: () -> Unit,
    onOpenRoomEditor: (String) -> Unit,
    onPlaceRoom: (roomId: String, offsetXMm: Double, offsetYMm: Double, rotationDeg: Double, doorMatch: DoorSnapMatch?) -> Unit,
    onLinkSharedDoors: (elementA: String, elementB: String) -> Unit,
    onUnlinkSharedDoor: (elementId: String) -> Unit,
    onBack: () -> Unit
) {
    var selectedRoomId by rememberSaveable { mutableStateOf<String?>(null) }
    var showDimensions by rememberSaveable { mutableStateOf(true) }
    var showManualSheet by rememberSaveable { mutableStateOf(startWithManualRoom) }
    var showExportSheet by rememberSaveable { mutableStateOf(false) }
    var showSharedDoorsSheet by rememberSaveable { mutableStateOf(false) }
    var view by remember { mutableStateOf(PlanView()) }

    val selectedRoom = apartment.rooms.firstOrNull { it.id == selectedRoomId }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                title = {
                    val area = remember(apartment.rooms) {
                        RoomGeometry.formatArea(apartment.rooms.sumOf { RoomGeometry.netFloorAreaSqM(it) })
                    }
                    val count = apartment.rooms.size
                    Column {
                        Text(
                            text = apartment.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = pluralStringResource(R.plurals.apartment_summary, count, count, area),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showDimensions = !showDimensions }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Default.Straighten,
                            contentDescription = stringResource(R.string.toggle_dimensions),
                            tint = if (showDimensions) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp, shadowElevation = 8.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectedRoom != null) {
                        SelectedRoomRow(
                            room = selectedRoom,
                            onTurn = {
                                val turned = ApartmentEditing.turnInPlace(selectedRoom, selectedRoom.rotationDeg + 90.0)
                                onPlaceRoom(turned.id, turned.offsetXMm, turned.offsetYMm, turned.rotationDeg, null)
                            },
                            onEdit = { onOpenRoomEditor(selectedRoom.id) }
                        )
                        HorizontalDivider()
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MainAction(
                            icon = Icons.Default.CameraAlt,
                            text = stringResource(R.string.measure_with_camera),
                            onClick = onStartArMeasure,
                            colors = ButtonDefaults.buttonColors(),
                            modifier = Modifier.weight(1.2f)
                        )
                        MainAction(
                            icon = Icons.Default.AddBox,
                            text = stringResource(R.string.add_by_hand),
                            onClick = { showManualSheet = true },
                            modifier = Modifier.weight(1f)
                        )
                        MainAction(
                            icon = Icons.Default.FileDownload,
                            text = stringResource(R.string.export),
                            onClick = { showExportSheet = true },
                            enabled = apartment.rooms.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        )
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
            if (apartment.rooms.isEmpty()) {
                EmptyApartment(Modifier.align(Alignment.Center))
            } else {
                ApartmentPlanCanvas(
                    apartment = apartment,
                    displayUnit = displayUnit,
                    view = view,
                    onViewChange = { view = it },
                    selectedRoomId = selectedRoom?.id,
                    onSelectRoom = { selectedRoomId = it },
                    showDimensions = showDimensions,
                    onOpenRoom = onOpenRoomEditor,
                    onPlaceRoom = { room, doorMatch ->
                        onPlaceRoom(room.id, room.offsetXMm, room.offsetYMm, room.rotationDeg, doorMatch)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Thumb zone above the main actions
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val sharedDoorsPossible = apartment.rooms.count { room ->
                    room.wallElements.any { it.type == WallElementType.DOOR }
                } >= 2
                if (canUndo) {
                    FloatingAction(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.action_undo), onUndo)
                }
                if (!view.isDefault && apartment.rooms.isNotEmpty()) {
                    FloatingAction(Icons.Default.CenterFocusStrong, stringResource(R.string.show_all)) { view = PlanView() }
                }
                if (sharedDoorsPossible) {
                    FloatingAction(Icons.Default.DoorFront, stringResource(R.string.shared_doors)) { showSharedDoorsSheet = true }
                }
                if (!canUndo && !sharedDoorsPossible && view.isDefault && apartment.rooms.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
                        shape = MaterialTheme.shapes.large
                    ) {
                        Text(
                            text = stringResource(
                                if (selectedRoom == null) R.string.apartment_hint else R.string.apartment_hint_selected
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }

    if (showManualSheet) {
        ManualRoomSheet(
            defaultName = remember(apartment.rooms) { ApartmentEditing.nextRoomName(apartment) },
            displayUnit = displayUnit,
            onDismiss = { showManualSheet = false },
            onCreateRoom = { room ->
                showManualSheet = false
                onAddManualRoom(room)
            }
        )
    }
    if (showSharedDoorsSheet) {
        SharedDoorsSheet(
            apartment = apartment,
            displayUnit = displayUnit,
            onDismiss = { showSharedDoorsSheet = false },
            onLink = onLinkSharedDoors,
            onUnlink = onUnlinkSharedDoor
        )
    }
    ApartmentExport(
        apartment = apartment,
        displayUnit = displayUnit,
        visible = showExportSheet,
        onClose = { showExportSheet = false }
    )
}

/** Export sheet together with creating the file in the background and handing it over. */
@Composable
private fun ApartmentExport(apartment: Apartment, displayUnit: DisplayUnit, visible: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by rememberSaveable { mutableStateOf(ExportFormat.PDF) }
    var paperSize by rememberSaveable { mutableStateOf(PdfPaperSize.A4_LANDSCAPE) }
    var scaleOption by rememberSaveable { mutableStateOf(PdfScaleOption.AUTO) }
    var dxfUnit by rememberSaveable { mutableStateOf(DxfUnit.MILLIMETERS) }
    var isWorking by remember { mutableStateOf(false) }

    val options = ExportOptions(format, paperSize, scaleOption, dxfUnit)
    val savedText = stringResource(R.string.export_saved)
    val failedText = stringResource(R.string.export_failed)

    fun export(finish: suspend (File) -> Unit) {
        if (isWorking) return
        isWorking = true
        scope.launch {
            try {
                finish(withContext(Dispatchers.IO) { ExportShareHelper.createFile(context, apartment, options, displayUnit) })
                onClose()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, failedText.format(e.message.orEmpty()), Toast.LENGTH_LONG).show()
            } finally {
                isWorking = false
            }
        }
    }

    fun saveTo(target: android.net.Uri?) {
        if (target == null) return
        export { file ->
            withContext(Dispatchers.IO) { ExportShareHelper.copyTo(context, file, target) }
            Toast.makeText(context, savedText, Toast.LENGTH_SHORT).show()
        }
    }
    val savePdf = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.PDF.mimeType)
    ) { saveTo(it) }
    val saveDxf = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.DXF.mimeType)
    ) { saveTo(it) }

    if (visible) {
        ExportSheet(
            apartment = apartment,
            options = options,
            onOptionsChange = {
                format = it.format
                paperSize = it.paperSize
                scaleOption = it.scaleOption
                dxfUnit = it.dxfUnit
            },
            isWorking = isWorking,
            onShare = { export { file -> ExportShareHelper.share(context, file, format, apartment.name) } },
            onSave = {
                val launcher = if (format == ExportFormat.PDF) savePdf else saveDxf
                launcher.launch(ExportShareHelper.fileName(apartment.name, format))
            },
            onDismiss = onClose
        )
    }
}

@Composable
private fun EmptyApartment(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(stringResource(R.string.apartment_empty_title), style = MaterialTheme.typography.titleMedium)
        Text(
            text = stringResource(R.string.apartment_empty_text),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SelectedRoomRow(room: Room, onTurn: () -> Unit, onEdit: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = room.name,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        FloatingAction(Icons.AutoMirrored.Filled.RotateRight, "90°", onTurn)
        FloatingAction(Icons.Default.Edit, stringResource(R.string.action_edit), onEdit)
    }
}

@Composable
private fun FloatingAction(icon: ImageVector, text: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp),
        modifier = Modifier.height(48.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun MainAction(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors()
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = colors,
        contentPadding = PaddingValues(6.dp),
        modifier = modifier.height(58.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(2.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
        }
    }
}
