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
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.fotometr.app.R
import cz.fotometr.app.domain.export.DxfUnit
import cz.fotometr.app.domain.export.ExportShareHelper
import cz.fotometr.app.domain.export.PdfFloorPlanExporter
import cz.fotometr.app.domain.export.PdfPaperSize
import cz.fotometr.app.domain.export.PdfScaleOption
import cz.fotometr.app.domain.geometry.ApartmentPlacement
import cz.fotometr.app.domain.geometry.BoundingBox
import cz.fotometr.app.domain.geometry.DoorSnapMatch
import cz.fotometr.app.domain.geometry.LabelBox
import cz.fotometr.app.domain.geometry.LabelLayout
import cz.fotometr.app.domain.geometry.OrientedBoundingBox
import cz.fotometr.app.domain.geometry.RoomDrag
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.RoomTurn
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.JobInfo
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.ChipFlow
import cz.fotometr.app.ui.common.FitText
import cz.fotometr.app.ui.common.Motion
import cz.fotometr.app.ui.common.PlanFit
import cz.fotometr.app.ui.common.PlanTransform
import cz.fotometr.app.ui.common.PlanView
import cz.fotometr.app.ui.common.detectPlanGestures
import cz.fotometr.app.ui.common.labelRes
import cz.fotometr.app.ui.common.labelResOrNull
import cz.fotometr.app.ui.common.pointToSegmentDistance
import cz.fotometr.app.ui.common.rememberReduceMotion
import cz.fotometr.app.ui.icons.FotometrIcons
import cz.fotometr.app.ui.projects.ProjectDetailsSheet
import cz.fotometr.app.ui.room.Apartment3DPreview
import cz.fotometr.app.ui.room.ManualRoomSheet
import cz.fotometr.app.ui.theme.CanvasBackdropColors
import cz.fotometr.app.ui.theme.CanvasBackdropTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** How long the result of a drag stays readable after the finger is lifted. */
private const val BANNER_AFTER_DRAG_MS = 1500L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApartmentEditorScreen(
    apartment: Apartment,
    displayUnit: DisplayUnit,
    backdrop: CanvasBackdropTheme = CanvasBackdropTheme.ARCHITECT,
    onCycleBackdrop: () -> Unit = {},
    onAddManualRoom: (Room) -> Unit,
    onStartArMeasure: () -> Unit,
    onOpenRoomEditor: (roomId: String, pivotX: Float, pivotY: Float) -> Unit,
    onUpdateRoomTransform: (roomId: String, offsetXMm: Double, offsetYMm: Double, rotationDeg: Double) -> Unit,
    onLinkSharedDoors: (roomAId: String, elemAId: String, roomBId: String, elemBId: String) -> Unit,
    onUnlinkSharedDoor: (roomId: String, elemId: String) -> Unit,
    onUpdateDetails: (name: String, job: JobInfo) -> Unit,
    onBack: () -> Unit,
    /** Opens the form for a manual room right away. */
    startWithManualRoom: Boolean = false,
    /** Name offered for the next room. */
    nextRoomName: String,
    canUndo: Boolean = false,
    onUndo: () -> Unit = {},
    onDuplicateRoom: (roomId: String) -> Unit = {}
) {
    val context = LocalContext.current
    val exportScope = rememberCoroutineScope()
    var is3DMode by remember { mutableStateOf(false) }
    var selectedRoomId by remember { mutableStateOf<String?>(null) }
    var showDimensions by remember { mutableStateOf(true) }
    var showManualSheet by rememberSaveable { mutableStateOf(startWithManualRoom) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showDetailsSheet by rememberSaveable { mutableStateOf(false) }
    var showSharedDoorsSheet by remember { mutableStateOf(false) }
    var snapStatusBanner by remember { mutableStateOf<String?>(null) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(snapStatusBanner, dragging) {
        if (snapStatusBanner != null && !dragging) {
            delay(BANNER_AFTER_DRAG_MS)
            snapStatusBanner = null
        }
    }
    var isExporting by remember { mutableStateOf(false) }
    // Saveable: Android may destroy the activity while the system file picker is in front.
    var pendingPdfOptions by rememberSaveable { mutableStateOf<PdfOptions?>(null) }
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
    val roomGesture = remember { RoomGesture() }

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
        if (drag != null && (!roomGesture.active || apartment.rooms.none { it.id == drag.roomId })) {
            roomDragState.value = null
        }
    }

    val latestApartment by rememberUpdatedState(apartment)
    val latestDisplayUnit by rememberUpdatedState(displayUnit)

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
        isExporting = true
        exportScope.launch {
            // NonCancellable: leaving the screen mid-export must not leave a half-written file behind.
            val result = withContext(NonCancellable + Dispatchers.IO) {
                runCatching {
                    ExportShareHelper.writePdfToUri(
                        context = context,
                        uri = uri,
                        apartment = exportApartment,
                        paperSize = options.paperSize,
                        scaleOption = options.scaleOption,
                        wallViews = options.wallViews,
                        photoPages = options.photoPages,
                        displayUnit = exportUnit
                    )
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

    // Read in draw code and gesture handlers only, so a pinch does not recompose the screen.
    val planView = remember { mutableStateOf(PlanView()) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val reduceMotion = rememberReduceMotion()

    val selectedRoom = apartment.rooms.firstOrNull { it.id == selectedRoomId }
    var lastSelectedRoom by remember { mutableStateOf<Room?>(null) }
    if (selectedRoom != null) lastSelectedRoom = selectedRoom
    val totalAreaSqM = remember(apartment.rooms) {
        apartment.rooms.sumOf { RoomGeometry.netFloorAreaSqM(it) }
    }

    val planPaddingPx = with(LocalDensity.current) { 56.dp.toPx() }

    /** [box] = bounding box of the apartment the view is fitted to; `null` for an apartment without rooms. */
    fun fitOf(size: IntSize, box: BoundingBox?) = PlanFit(
        box = box ?: BoundingBox(0.0, 0.0, 0.0, 0.0),
        size = size,
        paddingPx = planPaddingPx,
        minWorldMm = 1000.0
    )

    fun computeViewTransform(size: IntSize, box: BoundingBox?): PlanTransform = planView.value.transformFor(fitOf(size, box))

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
                    Column(
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(
                                onClickLabel = stringResource(R.string.project_details_edit),
                                role = Role.Button,
                                onClick = { showDetailsSheet = true }
                            )
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = apartment.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                FotometrIcons.Edit,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .size(16.dp)
                            )
                        }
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
                                            .heightIn(min = 52.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(FotometrIcons.Rotate90, contentDescription = null, modifier = Modifier.size(18.dp))
                                            FitText("90°", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { onDuplicateRoom(activeRoom.id) },
                                        contentPadding = roomActionPadding,
                                        modifier = Modifier
                                            .width(68.dp)
                                            .heightIn(min = 52.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(FotometrIcons.Copy, contentDescription = null, modifier = Modifier.size(18.dp))
                                            FitText(stringResource(R.string.apartment_action_copy), style = MaterialTheme.typography.labelMedium)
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
                                            .heightIn(min = 52.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(FotometrIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                            FitText(stringResource(R.string.action_edit), style = MaterialTheme.typography.labelMedium)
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
                            onClick = onStartArMeasure,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(58.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(FotometrIcons.ArScan, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.height(2.dp))
                                FitText(stringResource(R.string.apartment_action_ar), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        FilledTonalButton(
                            onClick = { showManualSheet = true },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(FotometrIcons.AddElement, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.height(2.dp))
                                FitText(stringResource(R.string.apartment_action_manual), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        FilledTonalButton(
                            onClick = { showExportSheet = true },
                            enabled = apartment.rooms.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(FotometrIcons.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.height(2.dp))
                                FitText(stringResource(R.string.apartment_action_export), style = MaterialTheme.typography.labelMedium)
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
                // Moving a room changes the box the plan is fitted to: a zoomed or moved plan must not jump then.
                val fittedCache = remember { arrayOf(renderCache) }
                val previousCache = fittedCache[0]
                if (previousCache !== renderCache) {
                    fittedCache[0] = renderCache
                    val sameRooms = previousCache.rooms.map { it.room.id } == renderCache.rooms.map { it.room.id }
                    if (sameRooms && previousCache.box != renderCache.box && canvasSize != IntSize.Zero) {
                        val view = Snapshot.withoutReadObservation { planView.value }
                        if (!view.isDefault) {
                            planView.value = view.keptFor(fitOf(canvasSize, previousCache.box), fitOf(canvasSize, renderCache.box))
                        }
                    }
                }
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
                            smallNamePaint = Paint().apply {
                                isAntiAlias = true
                                color = roomTitleColorInt
                                textSize = 10.5.sp.toPx()
                                textAlign = Paint.Align.CENTER
                                isFakeBoldText = true
                            },
                            smallMetaPaint = Paint().apply {
                                isAntiAlias = true
                                color = roomSubColorInt
                                textSize = 9.5.sp.toPx()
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
                            // Moving or turning the selected room only updates the local override (redraw,
                            // no recomposition, no repository write). It is written once the fingers are lifted.
                            fun transform(): PlanTransform {
                                val drag = roomDragState.value
                                return computeViewTransform(size, if (drag != null) drag.frozenBox else latestRenderCache.box)
                            }

                            fun roomAt(position: Offset): RoomRender? {
                                val world = transform().screenToWorld(position)
                                return latestRenderCache.rooms.lastOrNull { pointInPolygon(world, it.worldVerts) }
                            }

                            /** The selected room where it is shown now, if [position] is on it or close to it. */
                            fun selectedRoomAt(position: Offset): Room? {
                                val saved = latestApartment.rooms.firstOrNull { it.id == latestSelectedRoomId } ?: return null
                                val room = roomDragState.value?.takeIf { it.roomId == saved.id }?.applyTo(saved) ?: saved
                                val outline = RoomGeometry.roomWorldVertices(room)
                                if (pointInPolygon(transform().screenToWorld(position), outline)) return room
                                val screen = outline.map(transform()::worldToScreen)
                                val nearWall = screen.indices.any {
                                    pointToSegmentDistance(position, screen[it], screen[(it + 1) % screen.size]) <= 28.dp.toPx()
                                }
                                return room.takeIf { nearWall }
                            }

                            fun show(room: Room, doorMatch: DoorSnapMatch?) {
                                val frozenBox = roomDragState.value?.frozenBox ?: latestRenderCache.box
                                roomDragState.value =
                                    RoomDragOverride(room.id, room.offsetXMm, room.offsetYMm, room.rotationDeg, doorMatch, frozenBox)
                            }

                            fun commitRoomDrag() {
                                dragging = false
                                roomGesture.move = null
                                roomGesture.turn = null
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

                            detectPlanGestures(
                                onTap = { selectedRoomId = roomAt(it)?.room?.id },
                                onDoubleTap = { position ->
                                    val tapped = roomAt(position)
                                    if (tapped != null) {
                                        val verts = tapped.worldVerts
                                        val center = transform().worldToScreen(
                                            verts.sumOf { it.xMm } / verts.size,
                                            verts.sumOf { it.yMm } / verts.size
                                        )
                                        latestOnOpenRoom(
                                            tapped.room.id,
                                            (center.x / size.width).coerceIn(0.15f, 0.85f),
                                            (center.y / size.height).coerceIn(0.15f, 0.85f)
                                        )
                                    }
                                },
                                onDragStart = { position ->
                                    roomGesture.move = selectedRoomAt(position)?.let { room ->
                                        RoomDrag(room, latestApartment.rooms.filterNot { it.id == room.id })
                                    }
                                    dragging = roomGesture.move != null
                                },
                                onDrag = { delta ->
                                    val move = roomGesture.move
                                    val room = latestApartment.rooms.firstOrNull { it.id == latestSelectedRoomId }
                                    if (move == null || room == null) {
                                        planView.value = planView.value.copy(pan = planView.value.pan + delta)
                                    } else {
                                        val by = transform().screenDeltaToWorld(delta)
                                        val snapped = move.moveBy(by.xMm, by.yMm)
                                        val placed = room.copy(
                                            offsetXMm = snapped.offsetXMm,
                                            offsetYMm = snapped.offsetYMm,
                                            rotationDeg = snapped.rotationDeg ?: move.room.rotationDeg
                                        )
                                        // One room must not end up inside another: the last allowed place stays.
                                        val overlaps = move.isBlocked(placed)
                                        if (!overlaps) show(placed, snapped.doorMatch)
                                        snapStatusBanner = when {
                                            overlaps -> snapOverlapText
                                            snapped.doorMatch != null -> snapDoorLinkedText
                                            else -> null
                                        }
                                    }
                                },
                                onDragEnd = ::commitRoomDrag,
                                onDragCancel = ::commitRoomDrag,
                                onTransform = { centroid, pan, zoom, rotation ->
                                    if (!roomGesture.transforming) {
                                        roomGesture.transforming = true
                                        val room = selectedRoomAt(centroid)
                                        roomGesture.onRoom = room != null
                                        // A shared door holds the room in its direction.
                                        val doorLocked = roomDragState.value?.doorMatch != null ||
                                            room?.wallElements?.any { it.linkedElementId != null } == true
                                        roomGesture.turn = room?.takeUnless { doorLocked }?.let(::RoomTurn)
                                    }
                                    // Fingers on the selected room turn the room, anywhere else the whole plan.
                                    roomGesture.turn?.let { show(it.turnBy(rotation.toDouble()), null) }
                                    planView.value = planView.value.transformBy(centroid, pan, zoom, if (roomGesture.onRoom) 0f else rotation, size)
                                },
                                onTransformEnd = {
                                    roomGesture.transforming = false
                                    commitRoomDrag()
                                }
                            )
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
                                    // Just a dot on the wall here, symbols and dimensions are in the room
                                    else -> drawCircle(
                                        color = Color(Outlets.argb(elem.type)),
                                        radius = 3.dp.toPx(),
                                        center = transform.worldToScreen((p1x + p2x) / 2.0, (p1y + p2y) / 2.0)
                                    )
                                }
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

                    }

                    // Room names on top of all rooms, so that no wall or door covers them
                    val occupied = canvasTools.occupied
                    occupied.clear()
                    canvasTools.tightRooms.clear()
                    canvasTools.tightLabels.clear()
                    for (k in renders.indices) {
                        val r = if (k == dragIdx && dragRender != null) dragRender else renders[k]
                        if (r.drawable) drawRoomLabel(r, transform, canvasTools)
                    }
                    drawTightRoomLabels(canvasTools, surfaceColor, roomFill)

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
                    if (showDimensions && liveObb != null && liveObb.widthMm > 10.0 && liveObb.heightMm > 10.0) {
                        val topLeft = transform.worldToScreen(liveObb.topLeft)
                        // Clear of the drawn walls, but still inside the space kept around the plan
                        val distance = (cache.maxWallMm * scale + 20.dp.toPx()).coerceIn(34.dp.toPx(), 42.dp.toPx())
                        val moved = dragRender != null
                        drawOverallDimension(
                            from = topLeft,
                            to = transform.worldToScreen(liveObb.topRight),
                            outward = transform.worldDirToScreen(liveObb.upDirX, liveObb.upDirY),
                            distance = distance,
                            label = if (moved) RoomGeometry.formatLength(liveObb.widthMm, displayUnit) else cache.boxWidthLabel,
                            lineColor = outlineColor,
                            fill = surfaceColor,
                            textColor = onSurfaceColor,
                            tools = canvasTools
                        )
                        drawOverallDimension(
                            from = topLeft,
                            to = transform.worldToScreen(liveObb.bottomLeft),
                            outward = transform.worldDirToScreen(liveObb.leftDirX, liveObb.leftDirY),
                            distance = distance,
                            label = if (moved) RoomGeometry.formatLength(liveObb.heightMm, displayUnit) else cache.boxHeightLabel,
                            lineColor = outlineColor,
                            fill = surfaceColor,
                            textColor = onSurfaceColor,
                            tools = canvasTools
                        )
                    }

                    // Wall lengths of the selected room only, to keep the plan clean. On top of everything else.
                    if (showDimensions) {
                        val selectedIdx = renders.indexOfFirst { it.room.id == selectedRoomId }
                        val selectedRender = if (selectedIdx == dragIdx && dragRender != null) dragRender else renders.getOrNull(selectedIdx)
                        if (selectedRender != null && selectedRender.drawable) {
                            drawWallLengths(selectedRender, transform, displayUnit, dimPaint, primaryColor, occupied)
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

                // Floating controls over the plan. The chips on the right take only what the toolbar leaves them.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    shape = MaterialTheme.shapes.large,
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
                                planView.value = PlanView()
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
                    modifier = Modifier.weight(1f)
                ) {
                    if (roomsWithDoors >= 2) {
                        FilledTonalButton(
                            onClick = { showSharedDoorsSheet = true },
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(FotometrIcons.Door, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.apartment_shared_doors))
                        }
                    }
                    FilledTonalButton(
                        onClick = { showSummarySheet = true },
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(FotometrIcons.Calculate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.apartment_summary))
                    }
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
            defaultRoomName = nextRoomName,
            displayUnit = displayUnit,
            onDismiss = { showManualSheet = false },
            onCreateRoom = { room ->
                showManualSheet = false
                onAddManualRoom(ApartmentPlacement.besideOthers(apartment, room))
            }
        )
    }

    if (showDetailsSheet) {
        ProjectDetailsSheet(apartment = apartment, onDismiss = { showDetailsSheet = false }, onSave = onUpdateDetails)
    }

    if (showExportSheet) {
        ExportBottomSheet(
            apartment = apartment,
            displayUnit = displayUnit,
            onDismiss = { showExportSheet = false },
            onExportPdf = { options ->
                showExportSheet = false
                pendingPdfOptions = options
                val fileName = "${ExportShareHelper.sanitizeFileName(apartment.name)}.pdf"
                pdfDocumentLauncher.launch(fileName)
            },
            onExportDxf = { dxfUnit ->
                showExportSheet = false
                pendingDxfUnit = dxfUnit
                val fileName = "${ExportShareHelper.sanitizeFileName(apartment.name)}.dxf"
                dxfDocumentLauncher.launch(fileName)
            },
            onExportPng = {
                showExportSheet = false
                val fileName = "${ExportShareHelper.sanitizeFileName(apartment.name)}.png"
                pngDocumentLauncher.launch(fileName)
            }
        )
    }

    if (showSharedDoorsSheet) {
        SharedDoorsBottomSheet(
            apartment = apartment,
            displayUnit = displayUnit,
            onDismiss = { showSharedDoorsSheet = false },
            onLink = { rA, eA, rB, eB -> onLinkSharedDoors(rA, eA, rB, eB) },
            onUnlink = { rId, eId -> onUnlinkSharedDoor(rId, eId) }
        )
    }
}

private data class PdfOptions(
    val paperSize: PdfPaperSize,
    val scaleOption: PdfScaleOption,
    val wallViews: Boolean,
    val photoPages: Boolean
) : java.io.Serializable

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportBottomSheet(
    apartment: Apartment,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onExportPdf: (PdfOptions) -> Unit,
    onExportDxf: (DxfUnit) -> Unit,
    onExportPng: () -> Unit
) {
    var paperSize by remember { mutableStateOf(PdfPaperSize.A4_LANDSCAPE) }
    var scaleOption by remember { mutableStateOf(PdfScaleOption.AUTO) }
    var wallViews by rememberSaveable { mutableStateOf(true) }
    var photoPages by rememberSaveable { mutableStateOf(true) }
    val hasPhotoPages = remember(apartment) { PdfFloorPlanExporter.hasPhotoPages(apartment) }
    val hasWallElements = remember(apartment) { apartment.rooms.any { it.wallElements.isNotEmpty() } }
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

            Text(stringResource(R.string.export_pdf_heading), style = MaterialTheme.typography.titleMedium)
            ChipFlow {
                PdfPaperSize.entries.forEach { size ->
                    FilterChip(
                        selected = paperSize == size,
                        onClick = { paperSize = size },
                        label = { Text(stringResource(size.labelRes())) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
            ChipFlow {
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
            if (hasWallElements) {
                SwitchRow(stringResource(R.string.export_wall_views), wallViews) { wallViews = it }
            }
            if (hasPhotoPages) {
                SwitchRow(stringResource(R.string.export_photos), photoPages) { photoPages = it }
            }
            Button(
                onClick = { onExportPdf(PdfOptions(paperSize, scaleOption, wallViews, photoPages)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
            ) {
                Text(stringResource(R.string.export_save_pdf))
            }

            HorizontalDivider()

            Text(stringResource(R.string.export_png_heading), style = MaterialTheme.typography.titleMedium)
            FilledTonalButton(
                onClick = onExportPng,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
            ) {
                Text(stringResource(R.string.export_save_png))
            }

            HorizontalDivider()

            Text(stringResource(R.string.export_dxf_heading), style = MaterialTheme.typography.titleMedium)
            ChipFlow {
                DxfUnit.entries.forEach { u ->
                    FilterChip(
                        selected = dxfUnit == u,
                        onClick = { dxfUnit = u },
                        label = { Text(stringResource(u.labelRes())) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
            OutlinedButton(
                onClick = { onExportDxf(dxfUnit) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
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
                        .heightIn(min = 52.dp)
                ) {
                    Icon(FotometrIcons.OpenExternal, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.export_open), maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onShare,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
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
                    .heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.action_done))
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** Doors that stand opposite each other, one row per pair, so that nothing has to be matched by hand. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedDoorsBottomSheet(
    apartment: Apartment,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onLink: (String, String, String, String) -> Unit,
    onUnlink: (String, String) -> Unit
) {
    val pairs = remember(apartment.rooms) { ApartmentPlacement.doorPairs(apartment) }
    val lone = remember(apartment.rooms) {
        val paired = pairs.flatMap { listOf(it.first.door.id, it.second.door.id) }.toSet()
        apartment.rooms.flatMap { room ->
            room.wallElements.filter { it.type == WallElementType.DOOR && it.id !in paired }.map { room.name to it.widthMm }
        }
    }
    fun length(mm: Int) = RoomGeometry.formatLength(mm.toDouble(), displayUnit)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.apartment_shared_doors), style = MaterialTheme.typography.titleLarge)
            Text(
                text = stringResource(if (pairs.isEmpty()) R.string.doors_none else R.string.doors_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            pairs.forEach { (first, second, linked) ->
                Surface(
                    tonalElevation = 2.dp,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.doors_pair_title, first.room.name, second.room.name), fontWeight = FontWeight.SemiBold)
                            val width = listOf(first, second).map { it.door.widthMm }.distinct().joinToString(" / ", transform = ::length)
                            Text(
                                text = stringResource(if (linked) R.string.doors_width_linked else R.string.doors_width, width),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (linked) {
                            OutlinedButton(
                                onClick = { onUnlink(first.room.id, first.door.id) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.doors_unlink))
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { onLink(first.room.id, first.door.id, second.room.id, second.door.id) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.doors_link))
                            }
                        }
                    }
                }
            }
            if (lone.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.doors_lone, lone.joinToString { (name, widthMm) -> "$name ${length(widthMm)}" }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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

    fun applyTo(room: Room): Room = room.copy(offsetXMm = offsetXMm, offsetYMm = offsetYMm, rotationDeg = rotationDeg)
}

/** What the fingers are doing with the selected room. Used by gesture code only, never drawn. */
private class RoomGesture {
    var move: RoomDrag? = null
    var turn: RoomTurn? = null
    var transforming = false
    var onRoom = false

    val active: Boolean get() = move != null || turn != null
}

/** Paints, strokes and a scratch path reused by every canvas frame. */
private class PlanCanvasTools(
    val roomNamePaint: Paint,
    val roomMetaPaint: Paint,
    val smallNamePaint: Paint,
    val smallMetaPaint: Paint,
    val dimPaint: Paint,
    val doorArcStroke: Stroke,
    val pillOutlineStroke: Stroke
) {
    val path = Path()

    /** Places of the texts drawn so far in this frame. */
    val occupied = ArrayList<LabelBox>()

    /** Rooms too small for their name, and where it would be. Drawn once all other names have their place. */
    val tightRooms = ArrayList<RoomRender>()
    val tightLabels = ArrayList<LabelBox>()

    var xs = FloatArray(16)
        private set
    var ys = FloatArray(16)
        private set

    fun setOutline(points: List<Point2D>, transform: PlanTransform) {
        if (points.size > xs.size) {
            xs = FloatArray(points.size)
            ys = FloatArray(points.size)
        }
        for (i in points.indices) {
            val p = transform.worldToScreen(points[i])
            xs[i] = p.x
            ys[i] = p.y
        }
    }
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
    val labelPointInRoom: Point2D,
    /** Formatted wall lengths, filled on first use (only the selected room shows them). */
    val wallLabels: Array<String?>
) {
    /** The name on two lines, broken at the space closest to its middle. Null for a single word. */
    val nameHalves: Pair<String, String>? = nameLabel.indices.filter { nameLabel[it] == ' ' }
        .minByOrNull { abs(it - nameLabel.length / 2) }
        ?.let { nameLabel.substring(0, it) to nameLabel.substring(it + 1) }
    val worldVerts: List<Point2D> = RoomGeometry.roomWorldVertices(room)
    val labelPoint: Point2D = RoomGeometry.roomLocalToWorld(labelPointInRoom, room)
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
        room = drag.applyTo(room),
        elementsByWall = elementsByWall,
        cutOnlyDoorIds = cutOnlyDoorIds,
        nameLabel = nameLabel,
        metaLabel = metaLabel,
        labelPointInRoom = labelPointInRoom,
        wallLabels = wallLabels
    )
}

/**
 * Name and area of a room inside its walls. When they do not fit, the name breaks into two lines,
 * gets smaller and finally loses the area. A name that still does not fit is left for [drawTightRoomLabels].
 */
private fun DrawScope.drawRoomLabel(render: RoomRender, transform: PlanTransform, tools: PlanCanvasTools) {
    val center = transform.worldToScreen(render.labelPoint)
    tools.setOutline(render.worldVerts, transform)
    val margin = 3.dp.toPx()
    val halves = render.nameHalves
    for (variant in 0 until 6) {
        val twoLines = variant % 2 == 1
        if (twoLines && halves == null) continue
        val namePaint = if (variant < 2) tools.roomNamePaint else tools.smallNamePaint
        val metaPaint = if (variant < 2) tools.roomMetaPaint else tools.smallMetaPaint
        val withArea = variant < 4
        val lineHeight = namePaint.textSize * 1.2f
        val nameHeight = if (twoLines) lineHeight * 2 else lineHeight
        val height = nameHeight + if (withArea) metaPaint.textSize * 1.25f else 0f
        val nameWidth = if (twoLines && halves != null) {
            max(namePaint.measureText(halves.first), namePaint.measureText(halves.second))
        } else {
            namePaint.measureText(render.nameLabel)
        }
        val width = if (withArea) max(nameWidth, metaPaint.measureText(render.metaLabel)) else nameWidth
        val top = center.y - height / 2f
        val free = LabelLayout.freeHalfWidth(tools.xs, tools.ys, render.worldVerts.size, center.x, top - margin, top + height + margin)
        if (free < width / 2f + margin) continue

        if (twoLines && halves != null) {
            drawCentered(halves.first, center.x, top + lineHeight / 2f, namePaint)
            drawCentered(halves.second, center.x, top + lineHeight * 1.5f, namePaint)
        } else {
            drawCentered(render.nameLabel, center.x, top + lineHeight / 2f, namePaint)
        }
        if (withArea) drawCentered(render.metaLabel, center.x, top + nameHeight + metaPaint.textSize * 0.6f, metaPaint)
        tools.occupied += LabelBox(center.x, center.y, width, height)
        return
    }
    val paint = tools.smallNamePaint
    tools.tightRooms += render
    tools.tightLabels += LabelBox(center.x, center.y, paint.measureText(render.nameLabel) + 8.dp.toPx(), paint.textSize * 1.35f)
}

/** Names of the rooms that are smaller than their name: on a plate over the walls, next to each other. */
private fun DrawScope.drawTightRoomLabels(tools: PlanCanvasTools, surface: Color, fill: Color) {
    if (tools.tightRooms.isEmpty()) return
    val placed = LabelLayout.arrange(tools.tightLabels, tools.occupied, gap = 1.dp.toPx())
    placed.forEachIndexed { i, box ->
        val topLeft = Offset(box.centerX - box.width / 2f, box.centerY - box.height / 2f)
        val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        drawRoundRect(surface, topLeft, Size(box.width, box.height), corner)
        drawRoundRect(fill, topLeft, Size(box.width, box.height), corner)
        drawCentered(tools.tightRooms[i].nameLabel, box.centerX, box.centerY, tools.smallNamePaint)
    }
    tools.occupied += placed
}

private fun DrawScope.drawCentered(text: String, x: Float, centerY: Float, paint: Paint) =
    drawContext.canvas.nativeCanvas.drawText(text, x, centerY - (paint.descent() + paint.ascent()) / 2f, paint)

/** Dimension line of the whole plan next to the side [from]–[to]. Its text runs along the line, so it needs little space. */
private fun DrawScope.drawOverallDimension(
    from: Offset,
    to: Offset,
    outward: Offset,
    distance: Float,
    label: String,
    lineColor: Color,
    fill: Color,
    textColor: Color,
    tools: PlanCanvasTools
) {
    val a = from + outward * distance
    val b = to + outward * distance
    val over = outward * 6.dp.toPx()
    val start = outward * 10.dp.toPx()
    val tick = Offset(4.dp.toPx(), 4.dp.toPx())
    drawLine(lineColor.copy(alpha = 0.6f), from + start, a + over, strokeWidth = 1.dp.toPx())
    drawLine(lineColor.copy(alpha = 0.6f), to + start, b + over, strokeWidth = 1.dp.toPx())
    drawLine(lineColor, a, b, strokeWidth = 1.6.dp.toPx())
    drawLine(lineColor, a - tick, a + tick, strokeWidth = 2.dp.toPx())
    drawLine(lineColor, b - tick, b + tick, strokeWidth = 2.dp.toPx())

    val paint = tools.dimPaint
    val pill = Size(paint.measureText(label) + 16.dp.toPx(), max(24.dp.toPx(), paint.textSize * 1.5f))
    val middle = (a + b) / 2f
    // Readable from below or from the right, as usual in drawings
    var angle = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
    if (angle >= 89f) angle -= 180f else if (angle < -91f) angle += 180f
    rotate(angle, pivot = middle) {
        val topLeft = Offset(middle.x - pill.width / 2f, middle.y - pill.height / 2f)
        val corner = CornerRadius(pill.height / 2f, pill.height / 2f)
        drawRoundRect(fill, topLeft, pill, corner)
        drawRoundRect(lineColor, topLeft, pill, corner, style = tools.pillOutlineStroke)
        paint.color = textColor.toArgb()
        drawCentered(label, middle.x, middle.y, paint)
    }
    val rad = Math.toRadians(angle.toDouble())
    val c = abs(cos(rad)).toFloat()
    val s = abs(sin(rad)).toFloat()
    tools.occupied += LabelBox(middle.x, middle.y, pill.width * c + pill.height * s, pill.width * s + pill.height * c)
}

/** Lengths of all walls of a room as pills that cover neither each other nor the [occupied] places. */
private fun DrawScope.drawWallLengths(
    render: RoomRender,
    transform: PlanTransform,
    displayUnit: DisplayUnit,
    paint: Paint,
    color: Color,
    occupied: List<LabelBox>
) {
    val verts = render.worldVerts
    // Long walls keep their place, labels of short ones give way.
    val walls = verts.indices.filter { render.wallNormals[it] != null }.sortedByDescending { render.wallLengths[it] }
    val labels = walls.map { i ->
        render.wallLabels[i] ?: RoomGeometry.formatLength(render.wallLengths[i], displayUnit).also { render.wallLabels[i] = it }
    }
    val boxes = walls.mapIndexed { order, i ->
        val normal = render.wallNormals[i] ?: Point2D(0.0, 0.0)
        val halfThickMm = render.room.thicknessForWall(i) / 2.0
        val a = verts[i]
        val b = verts[(i + 1) % verts.size]
        val outward = transform.worldDirToScreen(normal.xMm, normal.yMm)
        val center = outward * 20.dp.toPx() + transform.worldToScreen(
            (a.xMm + b.xMm) / 2.0 + normal.xMm * halfThickMm,
            (a.yMm + b.yMm) / 2.0 + normal.yMm * halfThickMm
        )
        LabelBox(center.x, center.y, paint.measureText(labels[order]) + 12.dp.toPx(), 22.dp.toPx(), outward.x, outward.y)
    }
    paint.color = android.graphics.Color.WHITE
    LabelLayout.arrange(boxes, occupied, gap = 2.dp.toPx()).forEachIndexed { order, box ->
        drawRoundRect(
            color = color,
            topLeft = Offset(box.centerX - box.width / 2f, box.centerY - box.height / 2f),
            size = Size(box.width, box.height),
            cornerRadius = CornerRadius(box.height / 2f, box.height / 2f)
        )
        drawContext.canvas.nativeCanvas.drawText(labels[order], box.centerX, box.centerY - (paint.descent() + paint.ascent()) / 2f, paint)
    }
}

private class ApartmentRenderCache(
    val rooms: List<RoomRender>,
    /** Axis-aligned bounding box of all rooms for viewport fitting; `null` when empty. */
    val box: BoundingBox?,
    /** Oriented bounding box aligned to the dominant wall direction for overall dimension rulers. */
    val obb: OrientedBoundingBox?,
    val boxWidthLabel: String,
    val boxHeightLabel: String,
    val maxWallMm: Int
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
            labelPointInRoom = RoomGeometry.labelPoint(room.vertices),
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
        boxHeightLabel = if (obb != null) RoomGeometry.formatLength(obb.heightMm, displayUnit) else "",
        maxWallMm = rooms.maxOfOrNull { room -> room.vertices.indices.maxOfOrNull(room::thicknessForWall) ?: 0 } ?: 0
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
