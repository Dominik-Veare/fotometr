package cz.fotometr.app.ui.apartment

import android.graphics.Paint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.ViewInAr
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.fotometr.app.domain.export.DxfUnit
import cz.fotometr.app.domain.export.ExportShareHelper
import cz.fotometr.app.domain.export.PdfPaperSize
import cz.fotometr.app.domain.export.PdfScaleOption
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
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
    onOpenRoomEditor: (String) -> Unit,
    onUpdateRoomTransform: (roomId: String, offsetXMm: Double, offsetYMm: Double, rotationDeg: Double) -> Unit,
    onLinkSharedDoors: (roomAId: String, elemAId: String, roomBId: String, elemBId: String) -> Unit,
    onUnlinkSharedDoor: (roomId: String, elemId: String) -> Unit,
    onBack: () -> Unit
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
            Toast.makeText(context, "Export se nepodařilo dokončit, zkus to prosím znovu.", Toast.LENGTH_LONG).show()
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
                Toast.makeText(context, "PDF výkres byl uložen.", Toast.LENGTH_SHORT).show()
            }.onFailure { e ->
                Toast.makeText(context, "Chyba při exportu PDF: ${e.message}", Toast.LENGTH_LONG).show()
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
            Toast.makeText(context, "Export se nepodařilo dokončit, zkus to prosím znovu.", Toast.LENGTH_LONG).show()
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
                Toast.makeText(context, "DXF výkres byl uložen.", Toast.LENGTH_SHORT).show()
            }.onFailure { e ->
                Toast.makeText(context, "Chyba při exportu DXF: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    // Camera pan/zoom/rotation state (mm -> px)
    var userZoom by remember { mutableFloatStateOf(1f) }
    var userPanX by remember { mutableFloatStateOf(0f) }
    var userPanY by remember { mutableFloatStateOf(0f) }
    var apartmentViewRotationDeg by remember { mutableFloatStateOf(0f) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val selectedRoom = apartment.rooms.firstOrNull { it.id == selectedRoomId }
    val totalAreaSqM = remember(apartment.rooms) {
        apartment.rooms.sumOf { RoomGeometry.netFloorAreaSqM(it) }
    }

    fun computeViewTransform(size: IntSize, apt: Apartment): ApartmentViewTransform {
        if (size.width == 0 || size.height == 0 || apt.rooms.isEmpty()) {
            return ApartmentViewTransform(
                scale = 0.05f * userZoom,
                centerWorldX = 0f,
                centerWorldY = 0f,
                screenCenterX = size.width / 2f + userPanX,
                screenCenterY = size.height / 2f + userPanY,
                rotationDeg = apartmentViewRotationDeg
            )
        }
        val box = RoomGeometry.apartmentBoundingBox(apt)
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

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět")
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
                            text = "${apartment.rooms.size} místn. • ${RoomGeometry.formatArea(totalAreaSqM)}",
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
                                Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp))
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
                    if (!is3DMode && selectedRoom != null) {
                        val isDoorLocked = selectedRoom.wallElements.any { it.linkedElementId != null }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedRoom.name,
                                    style = MaterialTheme.typography.labelLarge
                                )
                                if (isDoorLocked) {
                                    Text(
                                        text = "Napojeno na dveře",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = {
                                    val newRot = (selectedRoom.rotationDeg + 90.0) % 360.0
                                    onUpdateRoomTransform(
                                        selectedRoom.id,
                                        selectedRoom.offsetXMm,
                                        selectedRoom.offsetYMm,
                                        newRot
                                    )
                                },
                                enabled = !isDoorLocked,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("90°")
                            }
                            FilledTonalButton(
                                onClick = { onOpenRoomEditor(selectedRoom.id) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Upravit")
                            }
                        }
                        HorizontalDivider()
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
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.height(2.dp))
                                Text("AR měření", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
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
                                Icon(Icons.Default.AddBox, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.height(2.dp))
                                Text("Ručně 2D", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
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
                                Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.height(2.dp))
                                Text("Export", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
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
                        Text("Projekt zatím nemá žádné místnosti", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Použij „AR měření“ dole pro zaměření místnosti kamerou, nebo „Ručně 2D“ pro rychlé zadání ze šablony.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (is3DMode) {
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
                                Icons.Default.Palette,
                                contentDescription = "Změnit pozadí (${backdrop.labelCs})",
                                tint = if (backdrop != CanvasBackdropTheme.ARCHITECT) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                val primaryColor = MaterialTheme.colorScheme.primary
                val canvasBgColor = when (backdrop) {
                    CanvasBackdropTheme.GARDEN -> CanvasBackdropColors.GardenGrass2D
                    CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintBg2D
                    CanvasBackdropTheme.ARCHITECT -> MaterialTheme.colorScheme.background
                }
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

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(canvasBgColor)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { tapOffset ->
                                    val transform = computeViewTransform(size, latestApartment)
                                    val worldPt = transform.screenToWorld(tapOffset)
                                    val tapped = latestApartment.rooms.lastOrNull { room ->
                                        pointInPolygon(worldPt, RoomGeometry.roomWorldVertices(room))
                                    }
                                    selectedRoomId = tapped?.id
                                },
                                onDoubleTap = { tapOffset ->
                                    val transform = computeViewTransform(size, latestApartment)
                                    val worldPt = transform.screenToWorld(tapOffset)
                                    val tapped = latestApartment.rooms.lastOrNull { room ->
                                        pointInPolygon(worldPt, RoomGeometry.roomWorldVertices(room))
                                    }
                                    if (tapped != null) {
                                        latestOnOpenRoom(tapped.id)
                                    }
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { centroid, pan, zoom, rotation ->
                                val apt = latestApartment
                                val transform = computeViewTransform(size, apt)
                                val selected = apt.rooms.firstOrNull { it.id == latestSelectedRoomId }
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
                                    val selectedDoorLocked = selected?.wallElements?.any { it.linkedElementId != null } == true
                                    if (selected != null && centroidOnSelected) {
                                        // 2 fingers ON selected room: zoom view + rotate selected room (only if not door-locked!)
                                        if (zoom != 1f) {
                                            userZoom = (userZoom * zoom).coerceIn(0.35f, 4f)
                                        }
                                        if (!selectedDoorLocked && kotlin.math.abs(rotation) > 0.1f) {
                                            val newRot = ((selected.rotationDeg + rotation) % 360.0 + 360.0) % 360.0
                                            latestOnUpdateTransform(
                                                selected.id,
                                                selected.offsetXMm,
                                                selected.offsetYMm,
                                                newRot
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
                                    // Prevent dragging one room inside another room!
                                    if (others.any { RoomGeometry.roomsOverlap(placedCandidate, it) }) {
                                        snapStatusBanner = "Místnosti se nemohou překrývat"
                                        return@detectTransformGestures
                                    }
                                    latestOnUpdateTransform(
                                        selected.id,
                                        snapped.offsetXMm,
                                        snapped.offsetYMm,
                                        finalRot
                                    )
                                    val dm = snapped.doorMatch
                                    if (dm != null) {
                                        val alreadyLinked = selected.wallElements.any {
                                            it.id == dm.movingElementId && it.linkedElementId == dm.targetElementId
                                        }
                                        if (!alreadyLinked) {
                                            latestOnLinkDoors(selected.id, dm.movingElementId, dm.targetRoomId, dm.targetElementId)
                                        }
                                        snapStatusBanner = "Dveře napojeny • Společná zeď"
                                    } else {
                                        snapStatusBanner = null
                                    }
                                } else {
                                    userPanX += pan.x
                                    userPanY += pan.y
                                }
                            }
                        }
                ) {
                    canvasSize = IntSize(size.width.toInt(), size.height.toInt())
                    val transform = computeViewTransform(canvasSize, apartment)
                    val scale = transform.scale
                    fun toScreen(p: Point2D) = transform.worldToScreen(p)
                    fun screenDir(dx: Double, dy: Double) = transform.worldDirToScreen(dx, dy)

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
                    val roomNamePaint = Paint().apply {
                        isAntiAlias = true
                        color = roomTitleColorInt
                        textSize = 14.sp.toPx()
                        textAlign = Paint.Align.CENTER
                        isFakeBoldText = true
                    }
                    val roomMetaPaint = Paint().apply {
                        isAntiAlias = true
                        color = roomSubColorInt
                        textSize = 11.sp.toPx()
                        textAlign = Paint.Align.CENTER
                    }
                    val dimPaint = Paint().apply {
                        isAntiAlias = true
                        color = onSurfaceColor.toArgb()
                        textSize = 12.sp.toPx()
                        textAlign = Paint.Align.CENTER
                        isFakeBoldText = true
                    }

                    val drawnLinkedDoors = mutableSetOf<String>()

                    // Pass 1: Draw solid mitered outer wall polygons for ALL rooms (100% seamless corners & fused shared walls!)
                    apartment.rooms.forEach { room ->
                        val worldVerts = RoomGeometry.roomWorldVertices(room)
                        if (worldVerts.size < 3) return@forEach
                        val isSelected = room.id == selectedRoomId
                        val outerVerts = RoomGeometry.miteredOuterVertices(worldVerts, room)
                        val outerPath = Path().apply {
                            val first = toScreen(outerVerts[0])
                            moveTo(first.x, first.y)
                            for (i in 1 until outerVerts.size) {
                                val pt = toScreen(outerVerts[i])
                                lineTo(pt.x, pt.y)
                            }
                            close()
                        }
                        drawPath(outerPath, color = if (isSelected) primaryColor else wallColor)
                    }

                    // Pass 2: Draw clean interior room floor polygons on top of the fused walls
                    apartment.rooms.forEach { room ->
                        val worldVerts = RoomGeometry.roomWorldVertices(room)
                        if (worldVerts.size < 3) return@forEach
                        val isSelected = room.id == selectedRoomId
                        val polyPath = Path().apply {
                            val first = toScreen(worldVerts[0])
                            moveTo(first.x, first.y)
                            for (i in 1 until worldVerts.size) {
                                val pt = toScreen(worldVerts[i])
                                lineTo(pt.x, pt.y)
                            }
                            close()
                        }
                        drawPath(polyPath, color = surfaceColor)
                        drawPath(polyPath, color = if (isSelected) selectedFill else roomFill)
                    }

                    // Pass 3: Cut doors/windows cleanly through the fused walls + draw pillars, labels & selected room dimensions
                    apartment.rooms.forEach { room ->
                        val worldVerts = RoomGeometry.roomWorldVertices(room)
                        if (worldVerts.size < 3) return@forEach
                        val isSelected = room.id == selectedRoomId

                        for (i in worldVerts.indices) {
                            val a = worldVerts[i]
                            val b = worldVerts[(i + 1) % worldVerts.size]
                            val wallLen = RoomGeometry.distanceMm(a, b)
                            if (wallLen < 1.0) continue

                            val ux = (b.xMm - a.xMm) / wallLen
                            val uy = (b.yMm - a.yMm) / wallLen
                            val normal = RoomGeometry.outwardNormal(worldVerts, i)
                            val halfThickMm = room.thicknessForWall(i) / 2.0
                            val aMid = Point2D(a.xMm + normal.xMm * halfThickMm, a.yMm + normal.yMm * halfThickMm)
                            val bMid = Point2D(b.xMm + normal.xMm * halfThickMm, b.yMm + normal.yMm * halfThickMm)
                            val sa = toScreen(aMid)
                            val sb = toScreen(bMid)
                            val thicknessPx = max(5f, room.thicknessForWall(i) * scale)

                            room.wallElements.filter { it.wallIndex == i }.forEach { elem ->
                                if (elem.type == WallElementType.DOOR && elem.linkedElementId != null) {
                                    val pairKey = listOf(elem.id, elem.linkedElementId).sorted().joinToString(":")
                                    if (!drawnLinkedDoors.add(pairKey)) return@forEach
                                }
                                val p1Inner = Point2D(a.xMm + ux * elem.offsetFromStartMm, a.yMm + uy * elem.offsetFromStartMm)
                                val p2Inner = Point2D(
                                    a.xMm + ux * (elem.offsetFromStartMm + elem.widthMm),
                                    a.yMm + uy * (elem.offsetFromStartMm + elem.widthMm)
                                )
                                val sp1Mid = toScreen(Point2D(p1Inner.xMm + normal.xMm * halfThickMm, p1Inner.yMm + normal.yMm * halfThickMm))
                                val sp2Mid = toScreen(Point2D(p2Inner.xMm + normal.xMm * halfThickMm, p2Inner.yMm + normal.yMm * halfThickMm))
                                val sp1 = toScreen(p1Inner)
                                val sp2 = toScreen(p2Inner)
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
                                            val hingeInner = if (isRightHinge) p2Inner else p1Inner
                                            val latchInner = if (isRightHinge) p1Inner else p2Inner
                                            val sHinge = toScreen(hingeInner)
                                            val sLatch = toScreen(latchInner)
                                            val leafEnd = Point2D(
                                                hingeInner.xMm + normal.xMm * swingDir * elem.widthMm,
                                                hingeInner.yMm + normal.yMm * swingDir * elem.widthMm
                                            )
                                            val sLeaf = toScreen(leafEnd)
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
                                                style = Stroke(width = 2.5f)
                                            )
                                        }
                                    }
                                    WallElementType.WINDOW -> {
                                        drawLine(color = surfaceColor, start = sp1Mid, end = sp2Mid, strokeWidth = thicknessPx + 2.5f)
                                        drawLine(color = Color(0xFF0284C7), start = sp1Mid, end = sp2Mid, strokeWidth = 5f)
                                    }
                                    WallElementType.RADIATOR -> {
                                        drawLine(color = Color(0xFFD97706), start = sp1, end = sp2, strokeWidth = 8f)
                                    }
                                    WallElementType.NICHE, WallElementType.CUSTOM -> {
                                        drawLine(color = Color(0xFF7C3AED), start = sp1Mid, end = sp2Mid, strokeWidth = 6f)
                                    }
                                }
                            }

                            // Show individual wall dimensions ONLY for the selected (blue) room to keep apartment view clean
                            if (showDimensions && isSelected) {
                                val sn = screenDir(normal.xMm, normal.yMm)
                                val midX = (sa.x + sb.x) / 2f + sn.x * 20.dp.toPx()
                                val midY = (sa.y + sb.y) / 2f + sn.y * 20.dp.toPx()
                                val label = RoomGeometry.formatLength(wallLen, displayUnit)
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
                                drawContext.canvas.nativeCanvas.drawText(label, midX, baseline, dimPaint)
                            }
                        }

                        // Pillars (rotated with both pillar.rotationDeg and room.rotationDeg)
                        room.interiorElements.forEach { pillar ->
                            if (pillar.shape == PillarShape.CIRCULAR) {
                                val cWorld = RoomGeometry.roomLocalToWorld(pillar.center, room)
                                val c = toScreen(cWorld)
                                val rPx = max(5.dp.toPx(), (pillar.widthMm / 2f) * scale)
                                drawCircle(color = Color(0xFF475569), radius = rPx, center = c)
                            } else {
                                val hw = pillar.widthMm / 2.0
                                val hd = pillar.depthMm / 2.0
                                val rad = Math.toRadians(pillar.rotationDeg)
                                val cosA = kotlin.math.cos(rad)
                                val sinA = kotlin.math.sin(rad)
                                val pts = listOf(
                                    Point2D(-hw, -hd),
                                    Point2D(hw, -hd),
                                    Point2D(hw, hd),
                                    Point2D(-hw, hd)
                                ).map { lc ->
                                    val localPt = Point2D(
                                        lc.xMm * cosA - lc.yMm * sinA + pillar.center.xMm,
                                        lc.xMm * sinA + lc.yMm * cosA + pillar.center.yMm
                                    )
                                    toScreen(RoomGeometry.roomLocalToWorld(localPt, room))
                                }
                                val path = Path().apply {
                                    moveTo(pts[0].x, pts[0].y)
                                    for (k in 1 until 4) lineTo(pts[k].x, pts[k].y)
                                    close()
                                }
                                drawPath(path, color = Color(0xFF475569))
                            }
                        }

                        // Centered room label
                        val box = RoomGeometry.boundingBox(worldVerts)
                        val center = toScreen(Point2D(box.centerX, box.centerY))
                        val areaStr = RoomGeometry.formatArea(RoomGeometry.netFloorAreaSqM(room))
                        val ceilStr = "v = ${RoomGeometry.formatLength(room.ceilingHeightMm.toDouble(), displayUnit)}"
                        drawContext.canvas.nativeCanvas.drawText(room.name, center.x, center.y - 6f, roomNamePaint)
                        drawContext.canvas.nativeCanvas.drawText("$areaStr • $ceilStr", center.x, center.y + 22f, roomMetaPaint)
                    }

                    // Overall apartment bounding dimensions (total width & total length)
                    if (showDimensions && apartment.rooms.isNotEmpty()) {
                        val aptBox = RoomGeometry.apartmentBoundingBox(apartment)
                        if (aptBox.width > 10.0 && aptBox.height > 10.0) {
                            val topLeftW = Point2D(aptBox.minX, aptBox.minY)
                            val topRightW = Point2D(aptBox.maxX, aptBox.minY)
                            val bottomLeftW = Point2D(aptBox.minX, aptBox.maxY)

                            val sTL = toScreen(topLeftW)
                            val sTR = toScreen(topRightW)
                            val sBL = toScreen(bottomLeftW)

                            val upDir = screenDir(0.0, -1.0)
                            val leftDir = screenDir(-1.0, 0.0)
                            val dimOffset = 34.dp.toPx()
                            val extStart = 10.dp.toPx()
                            val extOver = 6.dp.toPx()
                            val tick = 4.dp.toPx()

                            // 1) Top overall width dimension
                            val wA = Offset(sTL.x + upDir.x * dimOffset, sTL.y + upDir.y * dimOffset)
                            val wB = Offset(sTR.x + upDir.x * dimOffset, sTR.y + upDir.y * dimOffset)
                            drawLine(outlineColor.copy(alpha = 0.6f), Offset(sTL.x + upDir.x * extStart, sTL.y + upDir.y * extStart), Offset(wA.x + upDir.x * extOver, wA.y + upDir.y * extOver), strokeWidth = 1.dp.toPx())
                            drawLine(outlineColor.copy(alpha = 0.6f), Offset(sTR.x + upDir.x * extStart, sTR.y + upDir.y * extStart), Offset(wB.x + upDir.x * extOver, wB.y + upDir.y * extOver), strokeWidth = 1.dp.toPx())
                            drawLine(outlineColor, wA, wB, strokeWidth = 1.6.dp.toPx())
                            drawLine(outlineColor, Offset(wA.x - tick, wA.y - tick), Offset(wA.x + tick, wA.y + tick), strokeWidth = 2.dp.toPx())
                            drawLine(outlineColor, Offset(wB.x - tick, wB.y - tick), Offset(wB.x + tick, wB.y + tick), strokeWidth = 2.dp.toPx())

                            val wLabel = RoomGeometry.formatLength(aptBox.width, displayUnit)
                            val wPillW = dimPaint.measureText(wLabel) + 16.dp.toPx()
                            val wPillH = 24.dp.toPx()
                            val wMidX = (wA.x + wB.x) / 2f
                            val wMidY = (wA.y + wB.y) / 2f
                            drawRoundRect(surfaceColor, Offset(wMidX - wPillW / 2f, wMidY - wPillH / 2f), Size(wPillW, wPillH), androidx.compose.ui.geometry.CornerRadius(wPillH / 2f, wPillH / 2f))
                            drawRoundRect(outlineColor, Offset(wMidX - wPillW / 2f, wMidY - wPillH / 2f), Size(wPillW, wPillH), androidx.compose.ui.geometry.CornerRadius(wPillH / 2f, wPillH / 2f), style = Stroke(1.3.dp.toPx()))
                            dimPaint.color = onSurfaceColor.toArgb()
                            drawContext.canvas.nativeCanvas.drawText(wLabel, wMidX, wMidY - (dimPaint.descent() + dimPaint.ascent()) / 2f, dimPaint)

                            // 2) Left overall length dimension
                            val hA = Offset(sTL.x + leftDir.x * dimOffset, sTL.y + leftDir.y * dimOffset)
                            val hB = Offset(sBL.x + leftDir.x * dimOffset, sBL.y + leftDir.y * dimOffset)
                            drawLine(outlineColor.copy(alpha = 0.6f), Offset(sTL.x + leftDir.x * extStart, sTL.y + leftDir.y * extStart), Offset(hA.x + leftDir.x * extOver, hA.y + leftDir.y * extOver), strokeWidth = 1.dp.toPx())
                            drawLine(outlineColor.copy(alpha = 0.6f), Offset(sBL.x + leftDir.x * extStart, sBL.y + leftDir.y * extStart), Offset(hB.x + leftDir.x * extOver, hB.y + leftDir.y * extOver), strokeWidth = 1.dp.toPx())
                            drawLine(outlineColor, hA, hB, strokeWidth = 1.6.dp.toPx())
                            drawLine(outlineColor, Offset(hA.x - tick, hA.y - tick), Offset(hA.x + tick, hA.y + tick), strokeWidth = 2.dp.toPx())
                            drawLine(outlineColor, Offset(hB.x - tick, hB.y - tick), Offset(hB.x + tick, hB.y + tick), strokeWidth = 2.dp.toPx())

                            val hLabel = RoomGeometry.formatLength(aptBox.height, displayUnit)
                            val hPillW = dimPaint.measureText(hLabel) + 16.dp.toPx()
                            val hPillH = 24.dp.toPx()
                            val hMidX = (hA.x + hB.x) / 2f
                            val hMidY = (hA.y + hB.y) / 2f
                            drawRoundRect(surfaceColor, Offset(hMidX - hPillW / 2f, hMidY - hPillH / 2f), Size(hPillW, hPillH), androidx.compose.ui.geometry.CornerRadius(hPillH / 2f, hPillH / 2f))
                            drawRoundRect(outlineColor, Offset(hMidX - hPillW / 2f, hMidY - hPillH / 2f), Size(hPillW, hPillH), androidx.compose.ui.geometry.CornerRadius(hPillH / 2f, hPillH / 2f), style = Stroke(1.3.dp.toPx()))
                            dimPaint.color = onSurfaceColor.toArgb()
                            drawContext.canvas.nativeCanvas.drawText(hLabel, hMidX, hMidY - (dimPaint.descent() + dimPaint.ascent()) / 2f, dimPaint)
                        }
                    }
                }

                // Door-to-door snap feedback banner at bottom center (never overlaps top-right button!)
                snapStatusBanner?.let { banner ->
                    Surface(
                        color = Color(0xFF00796B),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp, start = 16.dp, end = 16.dp)
                    ) {
                        Text(
                            text = banner,
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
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
                                Icons.Default.Palette,
                                contentDescription = "Změnit pozadí (${backdrop.labelCs})",
                                tint = if (backdrop != CanvasBackdropTheme.ARCHITECT) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { showDimensions = !showDimensions }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Default.Straighten,
                                contentDescription = "Zobrazit/skrýt kóty",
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
                            Icon(Icons.Default.CenterFocusStrong, contentDescription = "Vycentrovat")
                        }
                    }
                }

                // Shared doors floating chip (when >= 2 rooms have doors)
                val roomsWithDoors = apartment.rooms.count { r -> r.wallElements.any { it.type == WallElementType.DOOR } }
                if (roomsWithDoors >= 2) {
                    FilledTonalButton(
                        onClick = { showSharedDoorsSheet = true },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.DoorFront, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sdílené dveře")
                    }
                }
                if (isExporting) {
                    Surface(
                        color = Color(0xCC111827),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.align(Alignment.Center)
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
                            Text("Generuji výkres…", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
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
    onExportDxf: (DxfUnit) -> Unit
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
            Text("Export půdorysu – ${apartment.name}", style = MaterialTheme.typography.titleLarge)

            if (!isPro && freeExportsRemaining > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "V bezplatné verzi máš k dispozici $freeExportsRemaining export zdarma (PDF nebo DXF).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Text("PDF výkres (str. 1 celý byt + detail každé místnosti)", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PdfPaperSize.entries.forEach { size ->
                    FilterChip(
                        selected = paperSize == size,
                        onClick = { paperSize = size },
                        label = { Text(size.labelCs) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PdfScaleOption.entries.forEach { sc ->
                    FilterChip(
                        selected = scaleOption == sc,
                        onClick = { scaleOption = sc },
                        label = { Text(sc.labelCs) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
            if (scaleOption != PdfScaleOption.AUTO) {
                Text(
                    text = "Pokud se půdorys v měřítku ${scaleOption.labelCs} na papír nevejde, použije se " +
                        "nejbližší menší měřítko. Skutečné měřítko je vždy uvedeno v záhlaví výkresu.",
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
                Text("Uložit PDF výkres")
            }

            HorizontalDivider()

            Text("DXF vektorový výkres (CAD)", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DxfUnit.entries.forEach { u ->
                    FilterChip(
                        selected = dxfUnit == u,
                        onClick = { dxfUnit = u },
                        label = { Text(u.labelCs) },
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
                Text("Uložit DXF výkres")
            }
            Spacer(Modifier.height(12.dp))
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
            Text("Párování sdílených dveří", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "Vyber dvoje dveře ze dvou sousedních místností, aby se v PDF a DXF nepočítaly dvakrát.",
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
                            Text("${room.name} – stěna #${door.wallIndex + 1}", fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Šířka ${door.widthMm} mm" + if (isLinked) " • Spárováno" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isLinked) {
                            OutlinedButton(
                                onClick = { onUnlink(room.id, door.id) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Zrušit")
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
                                Text(if (isSelectedFirst) "Vybráno" else if (firstSelection == null) "Vybrat" else "Spárovat")
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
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

    fun worldToScreen(p: Point2D): Offset {
        val dx = (p.xMm.toFloat() - centerWorldX) * scale
        val dy = (p.yMm.toFloat() - centerWorldY) * scale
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
