package cz.fotometr.app.ui.apartment

import android.graphics.Paint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.fotometr.app.R
import cz.fotometr.app.domain.export.DxfUnit
import cz.fotometr.app.domain.export.ExportShareHelper
import cz.fotometr.app.domain.export.PdfPaperSize
import cz.fotometr.app.domain.export.PdfScaleOption
import cz.fotometr.app.domain.geometry.BoundingBox
import cz.fotometr.app.domain.geometry.DoorSnapMatch
import cz.fotometr.app.domain.geometry.OrientedBoundingBox
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.Motion
import cz.fotometr.app.ui.common.labelRes
import cz.fotometr.app.ui.common.labelResOrNull
import cz.fotometr.app.ui.common.rememberReduceMotion
import cz.fotometr.app.ui.icons.FotometrIcons
import cz.fotometr.app.ui.room.Apartment3DPreview
import cz.fotometr.app.ui.room.ManualRoomSheet
import cz.fotometr.app.ui.theme.CanvasBackdropColors
import cz.fotometr.app.ui.theme.CanvasBackdropTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApartmentEditorScreen(
    apartment: Apartment,
    displayUnit: DisplayUnit,
    isPro: Boolean,
    freeExportsRemaining: Int,
    canAddRoom: () -> Boolean,
    onRequireRoomUpgrade: () -> Unit,
    canExport: () -> Boolean,
    onRequireExportUpgrade: () -> Unit,
    onExportCompleted: () -> Unit,
    backdrop: CanvasBackdropTheme = CanvasBackdropTheme.ARCHITECT,
    onCycleBackdrop: () -> Unit = {},
    onAddManualRoom: (Room) -> Unit,
    onStartArMeasure: () -> Unit,
    onOpenRoomEditor: (roomId: String, pivotX: Float, pivotY: Float) -> Unit,
    onUpdateRoomTransform: (roomId: String, offsetXMm: Double, offsetYMm: Double, rotationDeg: Double) -> Unit,
    onLinkSharedDoors: (roomAId: String, elemAId: String, roomBId: String, elemBId: String) -> Unit,
    onUnlinkSharedDoor: (roomId: String, elemId: String) -> Unit,
    onBack: () -> Unit,
    canUndo: Boolean = false,
    onUndo: () -> Unit = {},
    onDuplicateRoom: (roomId: String) -> Unit = {}
) {
    val context = LocalContext.current
    val exportScope = rememberCoroutineScope()
    var is3DMode by remember { mutableStateOf(false) }
    var selectedRoomId by remember { mutableStateOf<String?>(null) }
    var showDimensions by remember { mutableStateOf(true) }
    var showManualSheet by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showSharedDoorsSheet by remember { mutableStateOf(false) }
    var snapStatusBanner by remember { mutableStateOf<String?>(null) }
    var isExporting by remember { mutableStateOf(false) }
    // Saveable: Android may destroy the activity while the system file picker is in front.
    var pendingPdfOptions by rememberSaveable { mutableStateOf<Pair<PdfPaperSize, PdfScaleOption>?>(null) }
    var pendingDxfUnit by rememberSaveable { mutableStateOf<DxfUnit?>(null) }
    var showSummarySheet by remember { mutableStateOf(false) }
    // Last successfully exported document (drives the "Export uložen" sheet). Plain strings so the
    // offer to open/share survives rotation and process recreation.
    var exportedUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var exportedMimeType by rememberSaveable { mutableStateOf<String?>(null) }
    var exportedFileName by rememberSaveable { mutableStateOf<String?>(null) }

    // Live position of the room being dragged / rotated on the 2D canvas. Read ONLY in the canvas
    // draw lambda and in gesture handlers (never in the composable body), so a drag invalidates
    // drawing, not composition; it is written to the repository once, when the gesture ends.
    val roomDragState = remember { mutableStateOf<RoomDragOverride?>(null) }
    val roomGestureActive = remember { BooleanArray(1) }

    // Undo (or deleting a room elsewhere) can remove the selected room: drop the stale selection
    // so it does not silently come back if a room with the same id reappears later.
    LaunchedEffect(apartment.rooms) {
        val id = selectedRoomId
        if (id != null && apartment.rooms.none { it.id == id }) {
            selectedRoomId = null
            snapStatusBanner = null
        }
        // The committed drag has arrived (or the dragged room is gone): the override is done.
        val drag = roomDragState.value
        if (drag != null && (!roomGestureActive[0] || apartment.rooms.none { it.id == drag.roomId })) {
            roomDragState.value = null
        }
    }

    val latestApartment by rememberUpdatedState(apartment)
    val latestDisplayUnit by rememberUpdatedState(displayUnit)
    val latestOnExportCompleted by rememberUpdatedState(onExportCompleted)

    val pdfDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val options = pendingPdfOptions
        pendingPdfOptions = null
        if (uri == null) return@rememberLauncherForActivityResult
        if (options == null) {
            ExportShareHelper.deleteDocumentQuietly(context, uri)
            Toast.makeText(context, context.getString(R.string.export_incomplete), Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        val exportApartment = latestApartment
        val exportUnit = latestDisplayUnit
        val onCompleted = latestOnExportCompleted
        isExporting = true
        exportScope.launch {
            // NonCancellable: leaving the screen mid-export must neither leave a half-written
            // file behind nor skip counting a file that was written successfully.
            val result = withContext(NonCancellable + Dispatchers.IO) {
                runCatching {
                    ExportShareHelper.writePdfToUri(
                        context = context,
                        uri = uri,
                        apartment = exportApartment,
                        paperSize = options.first,
                        scaleOption = options.second,
                        displayUnit = exportUnit
                    )
                }.onSuccess {
                    onCompleted()
                }.onFailure {
                    ExportShareHelper.deleteDocumentQuietly(context, uri)
                }
            }
            isExporting = false
            result.onSuccess {
                exportedFileName = withContext(Dispatchers.IO) { exportedFileDisplayName(context, uri) }
                exportedMimeType = EXPORT_MIME_PDF
                exportedUriString = uri.toString()
            }.onFailure { e ->
                Toast.makeText(context, context.getString(R.string.export_error_pdf, e.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    val pngDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(EXPORT_MIME_PNG)
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val exportApartment = latestApartment
        val exportUnit = latestDisplayUnit
        val onCompleted = latestOnExportCompleted
        isExporting = true
        exportScope.launch {
            val result = withContext(NonCancellable + Dispatchers.IO) {
                runCatching {
                    ExportShareHelper.writePngToUri(
                        context = context,
                        uri = uri,
                        apartment = exportApartment,
                        displayUnit = exportUnit
                    )
                }.onSuccess {
                    onCompleted()
                }.onFailure {
                    ExportShareHelper.deleteDocumentQuietly(context, uri)
                }
            }
            isExporting = false
            result.onSuccess {
                exportedFileName = withContext(Dispatchers.IO) { exportedFileDisplayName(context, uri) }
                exportedMimeType = EXPORT_MIME_PNG
                exportedUriString = uri.toString()
            }.onFailure { e ->
                Toast.makeText(context, context.getString(R.string.export_error_png, e.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    val dxfDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/dxf")
    ) { uri ->
        val unit = pendingDxfUnit
        pendingDxfUnit = null
        if (uri == null) return@rememberLauncherForActivityResult
        if (unit == null) {
            ExportShareHelper.deleteDocumentQuietly(context, uri)
            Toast.makeText(context, context.getString(R.string.export_incomplete), Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        val exportApartment = latestApartment
        val onCompleted = latestOnExportCompleted
        isExporting = true
        exportScope.launch {
            val result = withContext(NonCancellable + Dispatchers.IO) {
                runCatching {
                    ExportShareHelper.writeDxfToUri(
                        context = context,
                        uri = uri,
                        apartment = exportApartment,
                        unit = unit
                    )
                }.onSuccess {
                    onCompleted()
                }.onFailure {
                    ExportShareHelper.deleteDocumentQuietly(context, uri)
                }
            }
            isExporting = false
            result.onSuccess {
                exportedFileName = withContext(Dispatchers.IO) { exportedFileDisplayName(context, uri) }
                exportedMimeType = EXPORT_MIME_DXF
                exportedUriString = uri.toString()
            }.onFailure { e ->
                Toast.makeText(context, context.getString(R.string.export_error_dxf, e.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    // Camera pan/zoom/rotation state (mm -> px)
    var userZoom by remember { mutableFloatStateOf(1f) }
    var userPanX by remember { mutableFloatStateOf(0f) }
    var userPanY by remember { mutableFloatStateOf(0f) }
    var apartmentViewRotationDeg by remember { mutableFloatStateOf(0f) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val reduceMotion = rememberReduceMotion()

    val selectedRoom = apartment.rooms.firstOrNull { it.id == selectedRoomId }
    var lastSelectedRoom by remember { mutableStateOf<Room?>(null) }
    if (selectedRoom != null) lastSelectedRoom = selectedRoom
    val totalAreaSqM = remember(apartment.rooms) {
        apartment.rooms.sumOf { RoomGeometry.netFloorAreaSqM(it) }
    }

    /** [box] = bounding box of the apartment the view is fitted to; `null` for an apartment without rooms. */
    fun computeViewTransform(size: IntSize, box: BoundingBox?): ApartmentViewTransform {
        if (size.width == 0 || size.height == 0 || box == null) {
            return ApartmentViewTransform(
                scale = 0.05f * userZoom,
                centerWorldX = 0f,
                centerWorldY = 0f,
                screenCenterX = size.width / 2f + userPanX,
                screenCenterY = size.height / 2f + userPanY,
                rotationDeg = apartmentViewRotationDeg
            )
        }
        val pad = 160f
        val availW = max(1f, size.width - pad * 2f)
        val availH = max(1f, size.height - pad * 2f)
        val baseScale = min(availW / max(1000.0, box.width).toFloat(), availH / max(1000.0, box.height).toFloat())
        val scale = (baseScale * userZoom).coerceIn(0.01f, 0.5f)
        return ApartmentViewTransform(
            scale = scale,
            centerWorldX = box.centerX.toFloat(),
            centerWorldY = box.centerY.toFloat(),
            screenCenterX = size.width / 2f + userPanX,
            screenCenterY = size.height / 2f + userPanY,
            rotationDeg = apartmentViewRotationDeg
        )
    }

    fun roomScreenPivot(roomId: String): Pair<Float, Float> {
        if (canvasSize.width <= 0 || canvasSize.height <= 0 || apartment.rooms.isEmpty()) {
            return 0.5f to 0.5f
        }
        val room = apartment.rooms.firstOrNull { it.id == roomId } ?: return 0.5f to 0.5f
        val verts = RoomGeometry.roomWorldVertices(room)
        if (verts.isEmpty()) return 0.5f to 0.5f
        val cx = verts.sumOf { it.xMm } / verts.size
        val cy = verts.sumOf { it.yMm } / verts.size
        val transform = computeViewTransform(canvasSize, RoomGeometry.apartmentBoundingBox(apartment))
        val screenPt = transform.worldToScreen(Point2D(cx, cy))
        val px = (screenPt.x / canvasSize.width.toFloat()).coerceIn(0.15f, 0.85f)
        val py = (screenPt.y / canvasSize.height.toFloat()).coerceIn(0.15f, 0.85f)
        return px to py
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(FotometrIcons.Back, contentDescription = stringResource(R.string.action_back))
                    }
                },
                title = {
                    Column {
                        Text(
                            text = apartment.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = pluralStringResource(
                                R.plurals.apartment_subtitle,
                                apartment.rooms.size,
                                apartment.rooms.size,
                                RoomGeometry.formatArea(totalAreaSqM)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (apartment.rooms.isNotEmpty()) {
                        FilterChip(
                            selected = is3DMode,
                            onClick = { is3DMode = !is3DMode },
                            label = { Text(if (is3DMode) "2D" else "3D") },
                            leadingIcon = {
                                Icon(FotometrIcons.View3d, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .height(48.dp)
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
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Contextual row when a room is selected in 2D mode
                    AnimatedVisibility(
                        visible = !is3DMode && selectedRoom != null,
                        enter = if (reduceMotion) EnterTransition.None else expandVertically(Motion.quick(false)) + fadeIn(Motion.quick(false)),
                        exit = if (reduceMotion) ExitTransition.None else shrinkVertically(Motion.quick(false)) + fadeOut(Motion.quick(false))
                    ) {
                        val activeRoom = selectedRoom ?: lastSelectedRoom
                        if (activeRoom != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val isDoorLocked = activeRoom.wallElements.any { it.linkedElementId != null }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = activeRoom.name,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (isDoorLocked) {
                                            Text(
                                                text = stringResource(R.string.apartment_door_locked),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.secondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    // Icon-above-label so three actions plus the room name fit a 360dp phone.
                                    val roomActionPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                    FilledTonalButton(
                                        onClick = {
                                            val newRot = (activeRoom.rotationDeg + 90.0) % 360.0
                                            onUpdateRoomTransform(
                                                activeRoom.id,
                                                activeRoom.offsetXMm,
                                                activeRoom.offsetYMm,
                                                newRot
                                            )
                                        },
                                        enabled = !isDoorLocked,
                                        contentPadding = roomActionPadding,
                                        modifier = Modifier
                                            .width(68.dp)
                                            .height(52.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(FotometrIcons.Rotate90, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Text("90°", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { onDuplicateRoom(activeRoom.id) },
                                        contentPadding = roomActionPadding,
                                        modifier = Modifier
                                            .width(68.dp)
                                            .height(52.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(FotometrIcons.Copy, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Text(stringResource(R.string.apartment_action_copy), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            val (px, py) = roomScreenPivot(activeRoom.id)
                                            onOpenRoomEditor(activeRoom.id, px, py)
                                        },
                                        contentPadding = roomActionPadding,
                                        modifier = Modifier
                                            .width(68.dp)
                                            .height(52.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(FotometrIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Text(stringResource(R.string.action_edit), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }

                    // Primary thumb-zone actions (icon-above-label for crisp readability on all phone widths)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (canAddRoom()) {
                                    onStartArMeasure()
                                } else {
                                    onRequireRoomUpgrade()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(58.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(FotometrIcons.ArScan, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.height(2.dp))
                                Text(stringResource(R.string.apartment_action_ar), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                if (canAddRoom()) {
                                    showManualSheet = true
                                } else {
                                    onRequireRoomUpgrade()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(FotometrIcons.AddElement, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.height(2.dp))
                                Text(stringResource(R.string.apartment_action_manual), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                if (canExport()) {
                                    showExportSheet = true
                                } else {
                                    onRequireExportUpgrade()
                                }
                            },
                            enabled = apartment.rooms.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(FotometrIcons.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.height(2.dp))
                                Text(stringResource(R.string.apartment_action_export), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                            }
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
            if (apartment.rooms.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(stringResource(R.string.apartment_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = stringResource(R.string.apartment_empty_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                AnimatedContent(
                    targetState = is3DMode,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = { Motion.viewModeSwitch(targetState, reduceMotion) },
                    label = "apartment_view_mode"
                ) { in3D ->
                if (in3D) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Apartment3DPreview(apartment = apartment, backdrop = backdrop, modifier = Modifier.fillMaxSize())
                    Surface(
                        tonalElevation = 4.dp,
                        shadowElevation = 4.dp,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                    ) {
                        IconButton(onClick = onCycleBackdrop, modifier = Modifier.size(48.dp)) {
                            Icon(
                                FotometrIcons.Palette,
                                contentDescription = stringResource(R.string.apartment_cd_change_backdrop, stringResource(backdrop.labelRes())),
                                tint = if (backdrop != CanvasBackdropTheme.ARCHITECT) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                val primaryColor = MaterialTheme.colorScheme.primary
                val targetCanvasBgColor = when (backdrop) {
                    CanvasBackdropTheme.GARDEN -> CanvasBackdropColors.GardenGrass2D
                    CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintBg2D
                    CanvasBackdropTheme.ARCHITECT -> MaterialTheme.colorScheme.background
                }
                val canvasBgColor by animateColorAsState(
                    targetValue = targetCanvasBgColor,
                    animationSpec = Motion.quick(reduceMotion),
                    label = "apartment_bg_color"
                )
                val wallColor = when (backdrop) {
                    CanvasBackdropTheme.GARDEN -> Color(0xFF1F2937)
                    CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintWall
                    CanvasBackdropTheme.ARCHITECT -> MaterialTheme.colorScheme.onBackground
                }
                val surfaceColor = MaterialTheme.colorScheme.surface
                val onSurfaceColor = MaterialTheme.colorScheme.onSurface
                val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
                val outlineColor = MaterialTheme.colorScheme.outline
                val selectedFill = when (backdrop) {
                    CanvasBackdropTheme.GARDEN -> CanvasBackdropColors.GardenFloorSelected
                    CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintFloorSelected
                    CanvasBackdropTheme.ARCHITECT -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                }
                val roomFill = when (backdrop) {
                    CanvasBackdropTheme.GARDEN -> CanvasBackdropColors.GardenFloorGray
                    CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintFloor
                    CanvasBackdropTheme.ARCHITECT -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                }

                val latestApartment by rememberUpdatedState(apartment)
                val latestSelectedRoomId by rememberUpdatedState(selectedRoomId)
                val latestOnUpdateTransform by rememberUpdatedState(onUpdateRoomTransform)
                val latestOnLinkDoors by rememberUpdatedState(onLinkSharedDoors)
                val latestOnOpenRoom by rememberUpdatedState(onOpenRoomEditor)
                val snapOverlapText = stringResource(R.string.apartment_snap_overlap)
                val snapDoorLinkedText = stringResource(R.string.apartment_snap_door_linked)

                // Everything the canvas needs per room that only changes when the apartment does:
                // built once per apartment change instead of on every drawn frame.
                val configuration = LocalConfiguration.current
                val renderCache = remember(apartment.rooms, displayUnit, context, configuration) {
                    buildApartmentRenderCache(apartment.rooms, displayUnit) { ceilingLength ->
                        context.getString(R.string.apartment_canvas_ceiling, ceilingLength)
                    }
                }
                val latestRenderCache by rememberUpdatedState(renderCache)
                val dragRenderHolder = remember { DragRenderHolder() }

                val density = LocalDensity.current
                val roomTitleColorInt = when (backdrop) {
                    CanvasBackdropTheme.GARDEN -> android.graphics.Color.rgb(15, 23, 42)
                    CanvasBackdropTheme.BLUEPRINT -> android.graphics.Color.WHITE
                    CanvasBackdropTheme.ARCHITECT -> onSurfaceColor.toArgb()
                }
                val roomSubColorInt = when (backdrop) {
                    CanvasBackdropTheme.GARDEN -> android.graphics.Color.rgb(51, 65, 85)
                    CanvasBackdropTheme.BLUEPRINT -> android.graphics.Color.rgb(186, 230, 253)
                    CanvasBackdropTheme.ARCHITECT -> onSurfaceVariantColor.toArgb()
                }
                val canvasTools = remember(density, roomTitleColorInt, roomSubColorInt) {
                    with(density) {
                        PlanCanvasTools(
                            roomNamePaint = Paint().apply {
                                isAntiAlias = true
                                color = roomTitleColorInt
                                textSize = 14.sp.toPx()
                                textAlign = Paint.Align.CENTER
                                isFakeBoldText = true
                            },
                            roomMetaPaint = Paint().apply {
                                isAntiAlias = true
                                color = roomSubColorInt
                                textSize = 11.sp.toPx()
                                textAlign = Paint.Align.CENTER
                            },
                            // Colour is set right before each use (white on pills, onSurface on totals).
                            dimPaint = Paint().apply {
                                isAntiAlias = true
                                textSize = 12.sp.toPx()
                                textAlign = Paint.Align.CENTER
                                isFakeBoldText = true
                            },
                            doorArcStroke = Stroke(width = 2.5f),
                            pillOutlineStroke = Stroke(1.3.dp.toPx())
                        )
                    }
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { canvasSize = it }
                        .background(canvasBgColor)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { tapOffset ->
                                    val cache = latestRenderCache
                                    val transform = computeViewTransform(size, cache.box)
                                    val worldPt = transform.screenToWorld(tapOffset)
                                    val tapped = cache.rooms.lastOrNull { pointInPolygon(worldPt, it.worldVerts) }
                                    selectedRoomId = tapped?.room?.id
                                },
                                onDoubleTap = { tapOffset ->
                                    val cache = latestRenderCache
                                    val transform = computeViewTransform(size, cache.box)
                                    val worldPt = transform.screenToWorld(tapOffset)
                                    val tapped = cache.rooms.lastOrNull { pointInPolygon(worldPt, it.worldVerts) }
                                    if (tapped != null) {
                                        val verts = tapped.worldVerts
                                        val cx = if (verts.isNotEmpty()) verts.sumOf { it.xMm } / verts.size else worldPt.xMm
                                        val cy = if (verts.isNotEmpty()) verts.sumOf { it.yMm } / verts.size else worldPt.yMm
                                        val screenCenter = transform.worldToScreen(Point2D(cx, cy))
                                        val px = if (size.width > 0) (screenCenter.x / size.width.toFloat()).coerceIn(0.15f, 0.85f) else 0.5f
                                        val py = if (size.height > 0) (screenCenter.y / size.height.toFloat()).coerceIn(0.15f, 0.85f) else 0.5f
                                        latestOnOpenRoom(tapped.room.id, px, py)
                                    }
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            // Moving / rotating the selected room only updates the local drag override
                            // (redraw, no recomposition, no repository write); the sibling pointerInput
                            // below commits it once when the gesture ends.
                            detectTransformGestures { centroid, pan, zoom, rotation ->
                                val apt = latestApartment
                                val committedSelected = apt.rooms.firstOrNull { it.id == latestSelectedRoomId }
                                val activeDrag = roomDragState.value?.takeIf { it.roomId == committedSelected?.id }
                                val selected = if (committedSelected != null && activeDrag != null) {
                                    committedSelected.copy(
                                        offsetXMm = activeDrag.offsetXMm,
                                        offsetYMm = activeDrag.offsetYMm,
                                        rotationDeg = activeDrag.rotationDeg
                                    )
                                } else {
                                    committedSelected
                                }
                                // While a room is being dragged the view stays fitted to the apartment
                                // as it was when the drag started, so the camera does not move under the finger.
                                val viewBox = if (activeDrag != null) activeDrag.frozenBox else latestRenderCache.box
                                val transform = computeViewTransform(size, viewBox)
                                val isMultiTouchTransform = zoom != 1f || kotlin.math.abs(rotation) > 0.1f

                                val centroidWorld = transform.screenToWorld(centroid)
                                val centroidOnSelected = selected != null && run {
                                    val verts = RoomGeometry.roomWorldVertices(selected)
                                    if (pointInPolygon(centroidWorld, verts)) {
                                        true
                                    } else {
                                        val b = RoomGeometry.boundingBox(verts)
                                        val marginMm = 450.0
                                        centroidWorld.xMm in (b.minX - marginMm)..(b.maxX + marginMm) &&
                                            centroidWorld.yMm in (b.minY - marginMm)..(b.maxY + marginMm)
                                    }
                                }

                                if (isMultiTouchTransform) {
                                    // A door snap made earlier in this gesture locks rotation just like a committed link.
                                    val selectedDoorLocked = activeDrag?.doorMatch != null ||
                                        selected?.wallElements?.any { it.linkedElementId != null } == true
                                    if (selected != null && centroidOnSelected) {
                                        // 2 fingers ON selected room: zoom view + rotate selected room (only if not door-locked!)
                                        if (zoom != 1f) {
                                            userZoom = (userZoom * zoom).coerceIn(0.35f, 4f)
                                        }
                                        if (!selectedDoorLocked && kotlin.math.abs(rotation) > 0.1f) {
                                            val newRot = ((selected.rotationDeg + rotation) % 360.0 + 360.0) % 360.0
                                            roomDragState.value = RoomDragOverride(
                                                roomId = selected.id,
                                                offsetXMm = selected.offsetXMm,
                                                offsetYMm = selected.offsetYMm,
                                                rotationDeg = newRot,
                                                doorMatch = null,
                                                frozenBox = viewBox
                                            )
                                        }
                                    } else {
                                        // 2 fingers OUTSIDE selected room (or no selection): zoom, pan & rotate ALL rooms together
                                        if (zoom != 1f) {
                                            userZoom = (userZoom * zoom).coerceIn(0.35f, 4f)
                                        }
                                        if (kotlin.math.abs(rotation) > 0.1f) {
                                            apartmentViewRotationDeg = (apartmentViewRotationDeg + rotation) % 360f
                                        }
                                        userPanX += pan.x
                                        userPanY += pan.y
                                    }
                                } else if (selected != null) {
                                    // 1-finger drag: move selected room with rigid door-to-door / wall-to-wall snap
                                    val worldDelta = transform.screenDeltaToWorld(pan)
                                    val candidate = selected.copy(
                                        offsetXMm = selected.offsetXMm + worldDelta.xMm,
                                        offsetYMm = selected.offsetYMm + worldDelta.yMm
                                    )
                                    val others = apt.rooms.filterNot { it.id == selected.id }
                                    val snapped = RoomGeometry.snapRoomToApartment(candidate, others)
                                    val finalRot = snapped.rotationDeg ?: selected.rotationDeg
                                    val placedCandidate = selected.copy(
                                        offsetXMm = snapped.offsetXMm,
                                        offsetYMm = snapped.offsetYMm,
                                        rotationDeg = finalRot
                                    )
                                    // Prevent dragging one room inside another room! The override keeps the
                                    // last allowed placement, so an overlapping one is never committed.
                                    if (others.any { RoomGeometry.roomsOverlap(placedCandidate, it) }) {
                                        snapStatusBanner = snapOverlapText
                                        return@detectTransformGestures
                                    }
                                    roomDragState.value = RoomDragOverride(
                                        roomId = selected.id,
                                        offsetXMm = snapped.offsetXMm,
                                        offsetYMm = snapped.offsetYMm,
                                        rotationDeg = finalRot,
                                        doorMatch = snapped.doorMatch,
                                        frozenBox = viewBox
                                    )
                                    snapStatusBanner = if (snapped.doorMatch != null) snapDoorLinkedText else null
                                } else {
                                    userPanX += pan.x
                                    userPanY += pan.y
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            // detectTransformGestures has no end callback: watch for "all pointers up"
                            // (or a cancelled gesture) and write the dragged room to the repository once.
                            fun commitRoomDrag() {
                                val drag = roomDragState.value ?: return
                                val room = latestApartment.rooms.firstOrNull { it.id == drag.roomId }
                                if (room == null) {
                                    roomDragState.value = null
                                    return
                                }
                                val moved = !drag.matches(room)
                                if (moved) {
                                    latestOnUpdateTransform(room.id, drag.offsetXMm, drag.offsetYMm, drag.rotationDeg)
                                }
                                val dm = drag.doorMatch
                                if (dm != null) {
                                    val alreadyLinked = room.wallElements.any {
                                        it.id == dm.movingElementId && it.linkedElementId == dm.targetElementId
                                    }
                                    if (!alreadyLinked) {
                                        latestOnLinkDoors(room.id, dm.movingElementId, dm.targetRoomId, dm.targetElementId)
                                    }
                                }
                                // When the room moved, the override stays until the committed apartment
                                // arrives (LaunchedEffect(apartment.rooms) clears it), so no frame shows
                                // the room back at its old place.
                                if (!moved) roomDragState.value = null
                            }
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                roomGestureActive[0] = true
                                try {
                                    do {
                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                    } while (event.changes.any { it.pressed })
                                } finally {
                                    roomGestureActive[0] = false
                                    commitRoomDrag()
                                }
                            }
                        }
                ) {
                    val cache = renderCache
                    val renders = cache.rooms
                    // The dragged room is the only one whose geometry is recomputed while dragging.
                    val drag = roomDragState.value
                    var dragIdx = -1
                    var liveDrag: RoomRender? = null
                    if (drag != null) {
                        val idx = renders.indexOfFirst { it.room.id == drag.roomId }
                        if (idx >= 0 && !drag.matches(renders[idx].room)) {
                            dragIdx = idx
                            liveDrag = dragRenderHolder.resolve(renders[idx], drag)
                        }
                    }
                    val dragRender = liveDrag
                    val transform = computeViewTransform(
                        IntSize(size.width.toInt(), size.height.toInt()),
                        if (drag != null && dragRender != null) drag.frozenBox else cache.box
                    )
                    val scale = transform.scale
                    val roomNamePaint = canvasTools.roomNamePaint
                    val roomMetaPaint = canvasTools.roomMetaPaint
                    val dimPaint = canvasTools.dimPaint
                    val path = canvasTools.path
                    val nativeCanvas = drawContext.canvas.nativeCanvas

                    // Pass 1: Draw solid mitered outer wall polygons for ALL rooms (100% seamless corners & fused shared walls!)
                    for (k in renders.indices) {
                        val r = if (k == dragIdx && dragRender != null) dragRender else renders[k]
                        if (!r.drawable) continue
                        val outerVerts = r.outerVerts
                        path.rewind()
                        val first = transform.worldToScreen(outerVerts[0])
                        path.moveTo(first.x, first.y)
                        for (i in 1 until outerVerts.size) {
                            val pt = transform.worldToScreen(outerVerts[i])
                            path.lineTo(pt.x, pt.y)
                        }
                        path.close()
                        drawPath(path, color = if (r.room.id == selectedRoomId) primaryColor else wallColor)
                    }

                    // Pass 2: Draw clean interior room floor polygons on top of the fused walls
                    for (k in renders.indices) {
                        val r = if (k == dragIdx && dragRender != null) dragRender else renders[k]
                        if (!r.drawable) continue
                        val worldVerts = r.worldVerts
                        path.rewind()
                        val first = transform.worldToScreen(worldVerts[0])
                        path.moveTo(first.x, first.y)
                        for (i in 1 until worldVerts.size) {
                            val pt = transform.worldToScreen(worldVerts[i])
                            path.lineTo(pt.x, pt.y)
                        }
                        path.close()
                        drawPath(path, color = surfaceColor)
                        drawPath(path, color = if (r.room.id == selectedRoomId) selectedFill else roomFill)
                    }

                    // Pass 3: Cut doors/windows cleanly through the fused walls + draw pillars, labels & selected room dimensions
                    for (k in renders.indices) {
                        val r = if (k == dragIdx && dragRender != null) dragRender else renders[k]
                        if (!r.drawable) continue
                        val room = r.room
                        val worldVerts = r.worldVerts
                        val isSelected = room.id == selectedRoomId

                        for (i in worldVerts.indices) {
                            val wallLen = r.wallLengths[i]
                            if (wallLen < 1.0) continue
                            val normal = r.wallNormals[i] ?: continue
                            val a = worldVerts[i]
                            val b = worldVerts[(i + 1) % worldVerts.size]

                            val ux = (b.xMm - a.xMm) / wallLen
                            val uy = (b.yMm - a.yMm) / wallLen
                            val halfThickMm = room.thicknessForWall(i) / 2.0
                            val thicknessPx = max(5f, room.thicknessForWall(i) * scale)

                            for (elem in r.elementsByWall[i]) {
                                val p1x = a.xMm + ux * elem.offsetFromStartMm
                                val p1y = a.yMm + uy * elem.offsetFromStartMm
                                val p2x = a.xMm + ux * (elem.offsetFromStartMm + elem.widthMm)
                                val p2y = a.yMm + uy * (elem.offsetFromStartMm + elem.widthMm)
                                val sp1Mid = transform.worldToScreen(p1x + normal.xMm * halfThickMm, p1y + normal.yMm * halfThickMm)
                                val sp2Mid = transform.worldToScreen(p2x + normal.xMm * halfThickMm, p2y + normal.yMm * halfThickMm)
                                if (elem.id in r.cutOnlyDoorIds) {
                                    // The partner room draws the door leaf; this side still
                                    // needs its doorway cut out of the wall.
                                    drawLine(color = surfaceColor, start = sp1Mid, end = sp2Mid, strokeWidth = thicknessPx + 2.5f)
                                    continue
                                }
                                when (elem.type) {
                                    WallElementType.DOOR -> {
                                        drawLine(color = surfaceColor, start = sp1Mid, end = sp2Mid, strokeWidth = thicknessPx + 2.5f)
                                        val doorColor = Color(0xFF059669)
                                        if (elem.doorSwing == DoorSwing.SLIDING) {
                                            drawLine(color = doorColor, start = sp1Mid, end = sp2Mid, strokeWidth = 4f)
                                        } else {
                                            val isRightHinge = elem.doorSwing == DoorSwing.INWARD_RIGHT || elem.doorSwing == DoorSwing.OUTWARD_RIGHT
                                            val inward = elem.doorSwing == DoorSwing.INWARD_LEFT || elem.doorSwing == DoorSwing.INWARD_RIGHT
                                            val swingDir = if (inward) -1.0 else 1.0
                                            val hingeX = if (isRightHinge) p2x else p1x
                                            val hingeY = if (isRightHinge) p2y else p1y
                                            val sHinge = transform.worldToScreen(hingeX, hingeY)
                                            val sLatch = if (isRightHinge) transform.worldToScreen(p1x, p1y) else transform.worldToScreen(p2x, p2y)
                                            val sLeaf = transform.worldToScreen(
                                                hingeX + normal.xMm * swingDir * elem.widthMm,
                                                hingeY + normal.yMm * swingDir * elem.widthMm
                                            )
                                            drawLine(color = doorColor, start = sHinge, end = sLeaf, strokeWidth = 3f)
                                            val rPx = elem.widthMm * scale
                                            val startDeg = Math.toDegrees(atan2((sLatch.y - sHinge.y).toDouble(), (sLatch.x - sHinge.x).toDouble())).toFloat()
                                            val leafDeg = Math.toDegrees(atan2((sLeaf.y - sHinge.y).toDouble(), (sLeaf.x - sHinge.x).toDouble())).toFloat()
                                            var sweep = leafDeg - startDeg
                                            while (sweep > 180f) sweep -= 360f
                                            while (sweep < -180f) sweep += 360f
                                            drawArc(
                                                color = doorColor.copy(alpha = 0.7f),
                                                startAngle = startDeg,
                                                sweepAngle = sweep,
                                                useCenter = false,
                                                topLeft = Offset(sHinge.x - rPx, sHinge.y - rPx),
                                                size = Size(rPx * 2f, rPx * 2f),
                                                style = canvasTools.doorArcStroke
                                            )
                                        }
                                    }
                                    WallElementType.WINDOW -> {
                                        drawLine(color = surfaceColor, start = sp1Mid, end = sp2Mid, strokeWidth = thicknessPx + 2.5f)
                                        drawLine(color = Color(0xFF0284C7), start = sp1Mid, end = sp2Mid, strokeWidth = 5f)
                                    }
                                    WallElementType.RADIATOR -> {
                                        drawLine(
                                            color = Color(0xFFD97706),
                                            start = transform.worldToScreen(p1x, p1y),
                                            end = transform.worldToScreen(p2x, p2y),
                                            strokeWidth = 8f
                                        )
                                    }
                                    WallElementType.NICHE, WallElementType.CUSTOM -> {
                                        drawLine(color = Color(0xFF7C3AED), start = sp1Mid, end = sp2Mid, strokeWidth = 6f)
                                    }
                                }
                            }

                            // Show individual wall dimensions ONLY for the selected (blue) room to keep apartment view clean
                            if (showDimensions && isSelected) {
                                val sa = transform.worldToScreen(a.xMm + normal.xMm * halfThickMm, a.yMm + normal.yMm * halfThickMm)
                                val sb = transform.worldToScreen(b.xMm + normal.xMm * halfThickMm, b.yMm + normal.yMm * halfThickMm)
                                val sn = transform.worldDirToScreen(normal.xMm, normal.yMm)
                                val midX = (sa.x + sb.x) / 2f + sn.x * 20.dp.toPx()
                                val midY = (sa.y + sb.y) / 2f + sn.y * 20.dp.toPx()
                                val label = r.wallLabels[i]
                                    ?: RoomGeometry.formatLength(wallLen, displayUnit).also { r.wallLabels[i] = it }
                                val tw = dimPaint.measureText(label)
                                val pillW = tw + 12.dp.toPx()
                                val pillH = 22.dp.toPx()
                                drawRoundRect(
                                    color = primaryColor,
                                    topLeft = Offset(midX - pillW / 2f, midY - pillH / 2f),
                                    size = Size(pillW, pillH),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(pillH / 2f, pillH / 2f)
                                )
                                dimPaint.color = android.graphics.Color.WHITE
                                val baseline = midY - (dimPaint.descent() + dimPaint.ascent()) / 2f
                                nativeCanvas.drawText(label, midX, baseline, dimPaint)
                            }
                        }

                        // Pillars (rotated with both pillar.rotationDeg and room.rotationDeg)
                        val pillars = room.interiorElements
                        for (pIdx in pillars.indices) {
                            val pillar = pillars[pIdx]
                            val pts = r.pillarWorldPoints[pIdx]
                            if (pillar.shape == PillarShape.CIRCULAR) {
                                val c = transform.worldToScreen(pts[0], pts[1])
                                val rPx = max(5.dp.toPx(), (pillar.widthMm / 2f) * scale)
                                drawCircle(color = Color(0xFF475569), radius = rPx, center = c)
                            } else {
                                path.rewind()
                                val p0 = transform.worldToScreen(pts[0], pts[1])
                                path.moveTo(p0.x, p0.y)
                                for (c in 1 until 4) {
                                    val pt = transform.worldToScreen(pts[c * 2], pts[c * 2 + 1])
                                    path.lineTo(pt.x, pt.y)
                                }
                                path.close()
                                drawPath(path, color = Color(0xFF475569))
                            }
                        }

                        // Centered room label
                        val center = transform.worldToScreen(r.box.centerX, r.box.centerY)
                        nativeCanvas.drawText(r.nameLabel, center.x, center.y - 6f, roomNamePaint)
                        nativeCanvas.drawText(r.metaLabel, center.x, center.y + 22f, roomMetaPaint)
                    }

                    // Overall apartment bounding dimensions aligned to the dominant wall direction
                    val liveObb = if (dragRender != null) {
                        RoomGeometry.orientedBoundingBox(
                            renders.mapIndexed { idx, rr ->
                                if (idx == dragIdx) dragRender.worldVerts else rr.worldVerts
                            }
                        )
                    } else {
                        cache.obb
                    }
                    if (showDimensions && liveObb != null) {
                        if (liveObb.widthMm > 10.0 && liveObb.heightMm > 10.0) {
                            val sTL = transform.worldToScreen(liveObb.topLeft)
                            val sTR = transform.worldToScreen(liveObb.topRight)
                            val sBL = transform.worldToScreen(liveObb.bottomLeft)

                            val upDir = transform.worldDirToScreen(liveObb.upDirX, liveObb.upDirY)
                            val leftDir = transform.worldDirToScreen(liveObb.leftDirX, liveObb.leftDirY)
                            val dimOffset = 34.dp.toPx()
                            val extStart = 10.dp.toPx()
                            val extOver = 6.dp.toPx()
                            val tick = 4.dp.toPx()
                            val pillStroke = canvasTools.pillOutlineStroke
                            val liveBox = dragRender != null

                            // 1) Top overall width dimension
                            val wA = Offset(sTL.x + upDir.x * dimOffset, sTL.y + upDir.y * dimOffset)
                            val wB = Offset(sTR.x + upDir.x * dimOffset, sTR.y + upDir.y * dimOffset)
                            drawLine(outlineColor.copy(alpha = 0.6f), Offset(sTL.x + upDir.x * extStart, sTL.y + upDir.y * extStart), Offset(wA.x + upDir.x * extOver, wA.y + upDir.y * extOver), strokeWidth = 1.dp.toPx())
                            drawLine(outlineColor.copy(alpha = 0.6f), Offset(sTR.x + upDir.x * extStart, sTR.y + upDir.y * extStart), Offset(wB.x + upDir.x * extOver, wB.y + upDir.y * extOver), strokeWidth = 1.dp.toPx())
                            drawLine(outlineColor, wA, wB, strokeWidth = 1.6.dp.toPx())
                            drawLine(outlineColor, Offset(wA.x - tick, wA.y - tick), Offset(wA.x + tick, wA.y + tick), strokeWidth = 2.dp.toPx())
                            drawLine(outlineColor, Offset(wB.x - tick, wB.y - tick), Offset(wB.x + tick, wB.y + tick), strokeWidth = 2.dp.toPx())

                            val wLabel = if (liveBox) RoomGeometry.formatLength(liveObb.widthMm, displayUnit) else cache.boxWidthLabel
                            val wPillW = dimPaint.measureText(wLabel) + 16.dp.toPx()
                            val wPillH = 24.dp.toPx()
                            val wMidX = (wA.x + wB.x) / 2f
                            val wMidY = (wA.y + wB.y) / 2f
                            drawRoundRect(surfaceColor, Offset(wMidX - wPillW / 2f, wMidY - wPillH / 2f), Size(wPillW, wPillH), androidx.compose.ui.geometry.CornerRadius(wPillH / 2f, wPillH / 2f))
                            drawRoundRect(outlineColor, Offset(wMidX - wPillW / 2f, wMidY - wPillH / 2f), Size(wPillW, wPillH), androidx.compose.ui.geometry.CornerRadius(wPillH / 2f, wPillH / 2f), style = pillStroke)
                            dimPaint.color = onSurfaceColor.toArgb()
                            nativeCanvas.drawText(wLabel, wMidX, wMidY - (dimPaint.descent() + dimPaint.ascent()) / 2f, dimPaint)

                            // 2) Left overall length dimension
                            val hA = Offset(sTL.x + leftDir.x * dimOffset, sTL.y + leftDir.y * dimOffset)
                            val hB = Offset(sBL.x + leftDir.x * dimOffset, sBL.y + leftDir.y * dimOffset)
                            drawLine(outlineColor.copy(alpha = 0.6f), Offset(sTL.x + leftDir.x * extStart, sTL.y + leftDir.y * extStart), Offset(hA.x + leftDir.x * extOver, hA.y + leftDir.y * extOver), strokeWidth = 1.dp.toPx())
                            drawLine(outlineColor.copy(alpha = 0.6f), Offset(sBL.x + leftDir.x * extStart, sBL.y + leftDir.y * extStart), Offset(hB.x + leftDir.x * extOver, hB.y + leftDir.y * extOver), strokeWidth = 1.dp.toPx())
                            drawLine(outlineColor, hA, hB, strokeWidth = 1.6.dp.toPx())
                            drawLine(outlineColor, Offset(hA.x - tick, hA.y - tick), Offset(hA.x + tick, hA.y + tick), strokeWidth = 2.dp.toPx())
                            drawLine(outlineColor, Offset(hB.x - tick, hB.y - tick), Offset(hB.x + tick, hB.y + tick), strokeWidth = 2.dp.toPx())

                            val hLabel = if (liveBox) RoomGeometry.formatLength(liveObb.heightMm, displayUnit) else cache.boxHeightLabel
                            val hPillW = dimPaint.measureText(hLabel) + 16.dp.toPx()
                            val hPillH = 24.dp.toPx()
                            val hMidX = (hA.x + hB.x) / 2f
                            val hMidY = (hA.y + hB.y) / 2f
                            drawRoundRect(surfaceColor, Offset(hMidX - hPillW / 2f, hMidY - hPillH / 2f), Size(hPillW, hPillH), androidx.compose.ui.geometry.CornerRadius(hPillH / 2f, hPillH / 2f))
                            drawRoundRect(outlineColor, Offset(hMidX - hPillW / 2f, hMidY - hPillH / 2f), Size(hPillW, hPillH), androidx.compose.ui.geometry.CornerRadius(hPillH / 2f, hPillH / 2f), style = pillStroke)
                            dimPaint.color = onSurfaceColor.toArgb()
                            nativeCanvas.drawText(hLabel, hMidX, hMidY - (dimPaint.descent() + dimPaint.ascent()) / 2f, dimPaint)
                        }
                    }
                }

                // Door-to-door snap feedback banner at bottom center (never overlaps top-right button!)
                AnimatedVisibility(
                    visible = snapStatusBanner != null,
                    enter = if (reduceMotion) EnterTransition.None else slideInVertically(Motion.quick(false)) { it / 2 } + fadeIn(Motion.quick(false)),
                    exit = if (reduceMotion) ExitTransition.None else slideOutVertically(Motion.quick(false)) { it / 2 } + fadeOut(Motion.quick(false)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        // Side padding keeps the banner clear of the floating undo button.
                        .padding(bottom = 16.dp, start = 68.dp, end = 68.dp)
                ) {
                    snapStatusBanner?.let { banner ->
                        Surface(
                            color = Color(0xFF00796B),
                            shape = MaterialTheme.shapes.large
                        ) {
                            Text(
                                text = banner,
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                // Floating compact canvas toolbar (top-left) so TopAppBar title always has full width!
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onCycleBackdrop, modifier = Modifier.size(48.dp)) {
                            Icon(
                                FotometrIcons.Palette,
                                contentDescription = stringResource(R.string.apartment_cd_change_backdrop, stringResource(backdrop.labelRes())),
                                tint = if (backdrop != CanvasBackdropTheme.ARCHITECT) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { showDimensions = !showDimensions }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                FotometrIcons.Ruler,
                                contentDescription = stringResource(R.string.apartment_cd_toggle_dimensions),
                                tint = if (showDimensions) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                userZoom = 1f
                                userPanX = 0f
                                userPanY = 0f
                                apartmentViewRotationDeg = 0f
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(FotometrIcons.FocusCenter, contentDescription = stringResource(R.string.apartment_cd_center))
                        }
                    }
                }

                // Secondary floating chips (top-right): shared doors (when >= 2 rooms have doors) + totals
                val roomsWithDoors = apartment.rooms.count { r -> r.wallElements.any { it.type == WallElementType.DOOR } }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    if (roomsWithDoors >= 2) {
                        FilledTonalButton(
                            onClick = { showSharedDoorsSheet = true },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(FotometrIcons.Door, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.apartment_shared_doors))
                        }
                    }
                    FilledTonalButton(
                        onClick = { showSummarySheet = true },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(FotometrIcons.Calculate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.apartment_summary))
                    }
                }
                AnimatedVisibility(
                    visible = isExporting,
                    enter = if (reduceMotion) EnterTransition.None else fadeIn(Motion.quick(false)) + scaleIn(Motion.quick(false), initialScale = 0.92f),
                    exit = if (reduceMotion) ExitTransition.None else fadeOut(Motion.quick(false)) + scaleOut(Motion.quick(false), targetScale = 0.92f),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Surface(
                        color = Color(0xCC111827),
                        shape = MaterialTheme.shapes.large
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                                color = Color.White
                            )
                            Text(stringResource(R.string.export_generating), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                }
            }
            }
            }

            // Undo: floating at the bottom-right corner of the canvas, right above the bottom bar
            // (thumb zone) without crowding the primary action row. Also offered on the empty
            // state so a deleted last room can be brought back.
            if (!is3DMode && (apartment.rooms.isNotEmpty() || canUndo)) {
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                ) {
                    IconButton(
                        onClick = {
                            snapStatusBanner = null
                            onUndo()
                        },
                        enabled = canUndo,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(FotometrIcons.Undo, contentDescription = stringResource(R.string.apartment_cd_undo))
                    }
                }
            }
        }
    }

    if (showSummarySheet && apartment.rooms.isNotEmpty()) {
        ApartmentSummarySheet(
            apartment = apartment,
            displayUnit = displayUnit,
            onDismiss = { showSummarySheet = false }
        )
    }

    val exportedUri = exportedUriString
    val exportedMime = exportedMimeType
    if (exportedUri != null && exportedMime != null) {
        val dismissExportResult = {
            exportedUriString = null
            exportedMimeType = null
            exportedFileName = null
        }
        ExportResultSheet(
            fileName = exportedFileName,
            onOpen = {
                if (!openExportedFile(context, android.net.Uri.parse(exportedUri), exportedMime)) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.export_no_viewer),
                        Toast.LENGTH_LONG
                    ).show()
                }
            },
            onShare = {
                val shared = shareExportedFile(
                    context = context,
                    uri = android.net.Uri.parse(exportedUri),
                    mimeType = shareMimeTypeFor(exportedMime),
                    title = exportedFileName ?: apartment.name
                )
                if (!shared) {
                    Toast.makeText(context, context.getString(R.string.export_share_failed), Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = dismissExportResult
        )
    }

    if (showManualSheet) {
        ManualRoomSheet(
            defaultRoomNumber = apartment.rooms.size + 1,
            onDismiss = { showManualSheet = false },
            onCreateRoom = { room ->
                showManualSheet = false
                // Offset new room cleanly to the right of existing apartment bounding box
                val placed = if (apartment.rooms.isEmpty()) {
                    room
                } else {
                    val box = RoomGeometry.apartmentBoundingBox(apartment)
                    room.copy(offsetXMm = box.maxX + Room.DEFAULT_WALL_THICKNESS_MM, offsetYMm = box.minY)
                }
                onAddManualRoom(placed)
            }
        )
    }

    if (showExportSheet) {
        ExportBottomSheet(
            apartment = apartment,
            displayUnit = displayUnit,
            isPro = isPro,
            freeExportsRemaining = freeExportsRemaining,
            onDismiss = { showExportSheet = false },
            onExportPdf = { paperSize, scaleOption ->
                showExportSheet = false
                if (!canExport()) {
                    onRequireExportUpgrade()
                    return@ExportBottomSheet
                }
                pendingPdfOptions = paperSize to scaleOption
                val fileName = "${ExportShareHelper.sanitizeFileName(apartment.name)}.pdf"
                pdfDocumentLauncher.launch(fileName)
            },
            onExportDxf = { dxfUnit ->
                showExportSheet = false
                if (!canExport()) {
                    onRequireExportUpgrade()
                    return@ExportBottomSheet
                }
                pendingDxfUnit = dxfUnit
                val fileName = "${ExportShareHelper.sanitizeFileName(apartment.name)}.dxf"
                dxfDocumentLauncher.launch(fileName)
            },
            onExportPng = {
                showExportSheet = false
                if (!canExport()) {
                    onRequireExportUpgrade()
                    return@ExportBottomSheet
                }
                val fileName = "${ExportShareHelper.sanitizeFileName(apartment.name)}.png"
                pngDocumentLauncher.launch(fileName)
            }
        )
    }

    if (showSharedDoorsSheet) {
        SharedDoorsBottomSheet(
            apartment = apartment,
            onDismiss = { showSharedDoorsSheet = false },
            onLink = { rA, eA, rB, eB -> onLinkSharedDoors(rA, eA, rB, eB) },
            onUnlink = { rId, eId -> onUnlinkSharedDoor(rId, eId) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportBottomSheet(
    apartment: Apartment,
    displayUnit: DisplayUnit,
    isPro: Boolean,
    freeExportsRemaining: Int,
    onDismiss: () -> Unit,
    onExportPdf: (PdfPaperSize, PdfScaleOption) -> Unit,
    onExportDxf: (DxfUnit) -> Unit,
    onExportPng: () -> Unit
) {
    var paperSize by remember { mutableStateOf(PdfPaperSize.A4_LANDSCAPE) }
    var scaleOption by remember { mutableStateOf(PdfScaleOption.AUTO) }
    var dxfUnit by remember { mutableStateOf(DxfUnit.MILLIMETERS) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.export_title, apartment.name), style = MaterialTheme.typography.titleLarge)

            if (!isPro && freeExportsRemaining > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = pluralStringResource(R.plurals.export_free_remaining, freeExportsRemaining, freeExportsRemaining),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Text(stringResource(R.string.export_pdf_heading), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PdfPaperSize.entries.forEach { size ->
                    FilterChip(
                        selected = paperSize == size,
                        onClick = { paperSize = size },
                        label = { Text(stringResource(size.labelRes())) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PdfScaleOption.entries.forEach { sc ->
                    FilterChip(
                        selected = scaleOption == sc,
                        onClick = { scaleOption = sc },
                        label = { Text(sc.labelResOrNull()?.let { stringResource(it) } ?: "1 : ${sc.denominator}") },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
            if (scaleOption != PdfScaleOption.AUTO) {
                Text(
                    text = stringResource(R.string.export_scale_note, "1 : ${scaleOption.denominator}"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = { onExportPdf(paperSize, scaleOption) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(stringResource(R.string.export_save_pdf))
            }

            HorizontalDivider()

            Text(stringResource(R.string.export_png_heading), style = MaterialTheme.typography.titleMedium)
            FilledTonalButton(
                onClick = onExportPng,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(stringResource(R.string.export_save_png))
            }

            HorizontalDivider()

            Text(stringResource(R.string.export_dxf_heading), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DxfUnit.entries.forEach { u ->
                    FilterChip(
                        selected = dxfUnit == u,
                        onClick = { dxfUnit = u },
                        label = { Text(stringResource(u.labelRes())) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    )
                }
            }
            OutlinedButton(
                onClick = { onExportDxf(dxfUnit) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(stringResource(R.string.export_save_dxf))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** Shown after a successful export: lets the user open or share the saved file straight away. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportResultSheet(
    fileName: String?,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.export_saved_title), style = MaterialTheme.typography.titleLarge)
            if (fileName != null) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpen,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                ) {
                    Icon(FotometrIcons.OpenExternal, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.export_open), maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onShare,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                ) {
                    Icon(FotometrIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.export_share), maxLines = 1)
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(stringResource(R.string.action_done))
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedDoorsBottomSheet(
    apartment: Apartment,
    onDismiss: () -> Unit,
    onLink: (String, String, String, String) -> Unit,
    onUnlink: (String, String) -> Unit
) {
    val allDoors: List<Pair<Room, WallElement>> = apartment.rooms.flatMap { r ->
        r.wallElements.filter { it.type == WallElementType.DOOR }.map { r to it }
    }
    var firstSelection by remember { mutableStateOf<Pair<String, String>?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.doors_title), style = MaterialTheme.typography.titleLarge)
            Text(
                text = stringResource(R.string.doors_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            allDoors.forEach { (room, door) ->
                val isSelectedFirst = firstSelection == (room.id to door.id)
                val isLinked = door.linkedElementId != null
                Surface(
                    tonalElevation = if (isSelectedFirst) 6.dp else 2.dp,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.doors_item_title, room.name, door.wallIndex + 1), fontWeight = FontWeight.SemiBold)
                            Text(
                                text = stringResource(if (isLinked) R.string.doors_width_linked else R.string.doors_width, door.widthMm),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isLinked) {
                            OutlinedButton(
                                onClick = { onUnlink(room.id, door.id) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(stringResource(R.string.doors_unlink))
                            }
                        } else {
                            FilledTonalButton(
                                onClick = {
                                    val first = firstSelection
                                    if (first == null) {
                                        firstSelection = room.id to door.id
                                    } else if (first.first == room.id) {
                                        firstSelection = room.id to door.id
                                    } else {
                                        onLink(first.first, first.second, room.id, door.id)
                                        firstSelection = null
                                    }
                                },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(
                                    stringResource(
                                        if (isSelectedFirst) R.string.doors_selected
                                        else if (firstSelection == null) R.string.doors_select
                                        else R.string.doors_pair
                                    )
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Position of the room being dragged on the apartment canvas, not yet written to the repository.
 * [frozenBox] is the apartment bounding box from when the drag started: the view stays fitted to
 * it so the camera does not rescale under the finger.
 */
private data class RoomDragOverride(
    val roomId: String,
    val offsetXMm: Double,
    val offsetYMm: Double,
    val rotationDeg: Double,
    val doorMatch: DoorSnapMatch?,
    val frozenBox: BoundingBox?
) {
    fun matches(room: Room): Boolean =
        room.offsetXMm == offsetXMm && room.offsetYMm == offsetYMm && room.rotationDeg == rotationDeg
}

/** Paints, strokes and a scratch path reused by every canvas frame. */
private class PlanCanvasTools(
    val roomNamePaint: Paint,
    val roomMetaPaint: Paint,
    val dimPaint: Paint,
    val doorArcStroke: Stroke,
    val pillOutlineStroke: Stroke
) {
    val path = Path()
}

/** Per-room drawing data that depends only on the room itself (not on the camera). */
private class RoomRender(
    val room: Room,
    /** Wall elements grouped by wall index, in their original order. */
    val elementsByWall: Array<List<WallElement>>,
    /** Linked doors whose leaf the partner room draws: this room only cuts the doorway. */
    val cutOnlyDoorIds: HashSet<String>,
    val nameLabel: String,
    val metaLabel: String,
    /** Formatted wall lengths, filled on first use (only the selected room shows them). */
    val wallLabels: Array<String?>
) {
    val worldVerts: List<Point2D> = RoomGeometry.roomWorldVertices(room)
    val drawable: Boolean = worldVerts.size >= 3
    val outerVerts: List<Point2D> =
        if (drawable) RoomGeometry.miteredOuterVertices(worldVerts, room) else worldVerts
    val box: BoundingBox = RoomGeometry.boundingBox(worldVerts)
    val wallLengths = DoubleArray(worldVerts.size) { i ->
        RoomGeometry.distanceMm(worldVerts[i], worldVerts[(i + 1) % worldVerts.size])
    }
    val wallNormals: Array<Point2D?> = Array(worldVerts.size) { i ->
        if (drawable && wallLengths[i] >= 1.0) RoomGeometry.outwardNormal(worldVerts, i) else null
    }

    /** World points per pillar: `[cx, cy]` for a round one, four corners `[x0, y0, … x3, y3]` otherwise. */
    val pillarWorldPoints: List<DoubleArray> = room.interiorElements.map { pillar ->
        if (pillar.shape == PillarShape.CIRCULAR) {
            val c = RoomGeometry.roomLocalToWorld(pillar.center, room)
            doubleArrayOf(c.xMm, c.yMm)
        } else {
            val hw = pillar.widthMm / 2.0
            val hd = pillar.depthMm / 2.0
            val rad = Math.toRadians(pillar.rotationDeg)
            val cosA = kotlin.math.cos(rad)
            val sinA = kotlin.math.sin(rad)
            val out = DoubleArray(8)
            for (c in 0 until 4) {
                val lx = if (c == 0 || c == 3) -hw else hw
                val ly = if (c < 2) -hd else hd
                val world = RoomGeometry.roomLocalToWorld(
                    Point2D(
                        lx * cosA - ly * sinA + pillar.center.xMm,
                        lx * sinA + ly * cosA + pillar.center.yMm
                    ),
                    room
                )
                out[c * 2] = world.xMm
                out[c * 2 + 1] = world.yMm
            }
            out
        }
    }

    /** The same room at another place: only the geometry is recomputed, labels and grouping are shared. */
    fun movedTo(drag: RoomDragOverride): RoomRender = RoomRender(
        room = room.copy(offsetXMm = drag.offsetXMm, offsetYMm = drag.offsetYMm, rotationDeg = drag.rotationDeg),
        elementsByWall = elementsByWall,
        cutOnlyDoorIds = cutOnlyDoorIds,
        nameLabel = nameLabel,
        metaLabel = metaLabel,
        wallLabels = wallLabels
    )
}

private class ApartmentRenderCache(
    val rooms: List<RoomRender>,
    /** Axis-aligned bounding box of all rooms for viewport fitting; `null` when empty. */
    val box: BoundingBox?,
    /** Oriented bounding box aligned to the dominant wall direction for overall dimension rulers. */
    val obb: OrientedBoundingBox?,
    val boxWidthLabel: String,
    val boxHeightLabel: String
)

/** Keeps the dragged room's geometry between redraws that did not move it. */
private class DragRenderHolder {
    private var base: RoomRender? = null
    private var drag: RoomDragOverride? = null
    private var render: RoomRender? = null

    fun resolve(base: RoomRender, drag: RoomDragOverride): RoomRender {
        val cached = render
        if (cached != null && this.base === base && this.drag == drag) return cached
        val fresh = base.movedTo(drag)
        this.base = base
        this.drag = drag
        render = fresh
        return fresh
    }
}

private fun buildApartmentRenderCache(
    rooms: List<Room>,
    displayUnit: DisplayUnit,
    ceilingLabel: (String) -> String
): ApartmentRenderCache {
    // A linked door pair is drawn once: by the first room (in drawing order) that reaches it.
    val drawnLinkedDoors = HashSet<String>()
    val renders = rooms.map { room ->
        val wallCount = room.vertices.size
        val drawable = wallCount >= 3
        val elementsByWall: Array<List<WallElement>> = if (drawable && room.wallElements.isNotEmpty()) {
            val grouped = room.wallElements.groupBy { it.wallIndex }
            Array(wallCount) { i -> grouped[i] ?: emptyList() }
        } else {
            Array(wallCount) { emptyList() }
        }
        val render = RoomRender(
            room = room,
            elementsByWall = elementsByWall,
            cutOnlyDoorIds = HashSet(),
            nameLabel = room.name,
            metaLabel = if (drawable) {
                RoomGeometry.formatArea(RoomGeometry.netFloorAreaSqM(room))
            } else {
                ""
            },
            wallLabels = arrayOfNulls(wallCount)
        )
        if (drawable) {
            val cutOnly = render.cutOnlyDoorIds
            for (i in 0 until wallCount) {
                if (render.wallLengths[i] < 1.0) continue
                for (elem in elementsByWall[i]) {
                    val linkedId = elem.linkedElementId
                    if (elem.type == WallElementType.DOOR && linkedId != null) {
                        val pairKey = if (elem.id <= linkedId) "${elem.id}:$linkedId" else "$linkedId:${elem.id}"
                        if (!drawnLinkedDoors.add(pairKey)) cutOnly.add(elem.id)
                    }
                }
            }
        }
        render
    }
    val box = if (rooms.isEmpty()) null else unionRoomBoxes(renders)
    val obb = if (rooms.isEmpty()) null else RoomGeometry.orientedBoundingBox(renders.map { it.worldVerts })
    return ApartmentRenderCache(
        rooms = renders,
        box = box,
        obb = obb,
        boxWidthLabel = if (obb != null) RoomGeometry.formatLength(obb.widthMm, displayUnit) else "",
        boxHeightLabel = if (obb != null) RoomGeometry.formatLength(obb.heightMm, displayUnit) else ""
    )
}

/** Bounding box of all rooms' world vertices, optionally with one room replaced by its dragged version. */
private fun unionRoomBoxes(
    renders: List<RoomRender>,
    replaceIdx: Int = -1,
    replacement: RoomRender? = null
): BoundingBox {
    var minX = Double.POSITIVE_INFINITY
    var minY = Double.POSITIVE_INFINITY
    var maxX = Double.NEGATIVE_INFINITY
    var maxY = Double.NEGATIVE_INFINITY
    var any = false
    for (k in renders.indices) {
        val r = if (k == replaceIdx && replacement != null) replacement else renders[k]
        if (r.worldVerts.isEmpty()) continue
        any = true
        val b = r.box
        if (b.minX < minX) minX = b.minX
        if (b.minY < minY) minY = b.minY
        if (b.maxX > maxX) maxX = b.maxX
        if (b.maxY > maxY) maxY = b.maxY
    }
    return if (any) BoundingBox(minX, minY, maxX, maxY) else BoundingBox(0.0, 0.0, 0.0, 0.0)
}

private data class ApartmentViewTransform(
    val scale: Float,
    val centerWorldX: Float,
    val centerWorldY: Float,
    val screenCenterX: Float,
    val screenCenterY: Float,
    val rotationDeg: Float
) {
    private val rad = Math.toRadians(rotationDeg.toDouble())
    private val cosR = kotlin.math.cos(rad).toFloat()
    private val sinR = kotlin.math.sin(rad).toFloat()

    fun worldToScreen(p: Point2D): Offset = worldToScreen(p.xMm, p.yMm)

    fun worldToScreen(xMm: Double, yMm: Double): Offset {
        val dx = (xMm.toFloat() - centerWorldX) * scale
        val dy = (yMm.toFloat() - centerWorldY) * scale
        val rx = dx * cosR - dy * sinR
        val ry = dx * sinR + dy * cosR
        return Offset(screenCenterX + rx, screenCenterY + ry)
    }

    fun screenToWorld(s: Offset): Point2D {
        val sx = s.x - screenCenterX
        val sy = s.y - screenCenterY
        val wx = (sx * cosR + sy * sinR) / scale + centerWorldX
        val wy = (-sx * sinR + sy * cosR) / scale + centerWorldY
        return Point2D(wx.toDouble(), wy.toDouble())
    }

    fun screenDeltaToWorld(delta: Offset): Point2D {
        val wx = (delta.x * cosR + delta.y * sinR) / scale
        val wy = (-delta.x * sinR + delta.y * cosR) / scale
        return Point2D(wx.toDouble(), wy.toDouble())
    }

    fun worldDirToScreen(ux: Double, uy: Double): Offset {
        val rx = (ux * cosR - uy * sinR).toFloat()
        val ry = (ux * sinR + uy * cosR).toFloat()
        return Offset(rx, ry)
    }
}

private fun pointInPolygon(point: Point2D, polygon: List<Point2D>): Boolean {
    var inside = false
    var j = polygon.lastIndex
    for (i in polygon.indices) {
        val xi = polygon[i].xMm
        val yi = polygon[i].yMm
        val xj = polygon[j].xMm
        val yj = polygon[j].yMm
        val intersect = ((yi > point.yMm) != (yj > point.yMm)) &&
            (point.xMm < (xj - xi) * (point.yMm - yi) / ((yj - yi).takeIf { it != 0.0 } ?: 1e-9) + xi)
        if (intersect) inside = !inside
        j = i
    }
    return inside
}
