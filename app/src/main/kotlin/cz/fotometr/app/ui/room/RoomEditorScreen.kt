package cz.fotometr.app.ui.room

import android.widget.Toast
import android.graphics.Paint
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.VertexSnapResult
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.Motion
import cz.fotometr.app.ui.common.labelRes
import cz.fotometr.app.ui.common.rememberReduceMotion
import cz.fotometr.app.ui.icons.FotometrIcons
import cz.fotometr.app.ui.theme.CanvasBackdropColors
import cz.fotometr.app.ui.theme.CanvasBackdropTheme
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomEditorScreen(
    room: Room,
    displayUnit: DisplayUnit,
    backdrop: CanvasBackdropTheme = CanvasBackdropTheme.ARCHITECT,
    onCycleBackdrop: () -> Unit = {},
    onUpdateRoom: (Room) -> Unit,
    onDeleteRoom: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var is3DMode by remember { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    var predictiveSnapEnabled by remember { mutableStateOf(true) }
    var activeVertexSnap by remember { mutableStateOf<VertexSnapResult?>(null) }
    val undoStack = remember { mutableStateListOf<Room>() }

    var viewRotationDeg by remember { mutableFloatStateOf(0f) }
    var viewZoom by remember { mutableFloatStateOf(1f) }

    var selectedWallIndex by remember { mutableStateOf<Int?>(null) }
    var quickEditLengthWallIndex by remember { mutableStateOf<Int?>(null) }
    var selectedVertexIndex by remember { mutableStateOf<Int?>(null) }
    var draggingVertexIndex by remember { mutableIntStateOf(-1) }
    var draggingPillarId by remember { mutableStateOf<String?>(null) }
    var draggingElementId by remember { mutableStateOf<String?>(null) }
    var dragDraftRoom by remember { mutableStateOf<Room?>(null) }
    var frozenTransform by remember { mutableStateOf<CanvasViewTransform?>(null) }
    var dragRawWorldPos by remember { mutableStateOf<Point2D?>(null) }
    var dragRawElementOffsetMm by remember { mutableStateOf(0.0) }
    var showCeilingSheet by remember { mutableStateOf(false) }
    var showAddPillarSheet by remember { mutableStateOf(false) }
    var editingPillar by remember { mutableStateOf<InteriorElement?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    // Saveable: the notes sheet must still be there when the activity is recreated behind the camera app.
    var showNotesSheet by rememberSaveable { mutableStateOf(false) }
    var showDiagonals by rememberSaveable { mutableStateOf(false) }

    val latestRoom by rememberUpdatedState(room)
    // The room as currently shown: the live drag draft, else the committed room. Deliberately NOT
    // read in this composable's body - only in the Canvas draw lambda, the gesture handlers and the
    // derived states of small child composables - so a drag never recomposes the whole screen.
    val liveRoom: () -> Room = remember { { dragDraftRoom ?: latestRoom } }
    val latestOnUpdateRoom by rememberUpdatedState(onUpdateRoom)
    val latestPredictiveSnap by rememberUpdatedState(predictiveSnapEnabled)

    fun commitRoomEdit(updated: Room) {
        // Every edit path (corner drag, 90° snap, wall length, split, delete...) goes through here,
        // so doors/windows can never end up past a shortened wall or on top of each other.
        val fitted = RoomGeometry.fitWallElementsToWalls(updated)
        if (fitted != latestRoom) {
            if (undoStack.size >= 30) undoStack.removeAt(0)
            undoStack.add(latestRoom)
            latestOnUpdateRoom(fitted)
        }
    }

    val density = LocalDensity.current
    val hitRadiusPx = with(density) { 32.dp.toPx() }

    // Control diagonals exist only for four-corner rooms. A drag never changes the corner count,
    // so the committed room is enough to decide whether the toggle is offered.
    val hasDiagonals = room.vertices.size == 4
    // Only flips when the view crosses the threshold, not on every pinch / rotate event.
    val showResetView by remember {
        derivedStateOf { abs(viewRotationDeg) > 1f || abs(viewZoom - 1f) > 0.05f }
    }

    // Draw-phase objects reused across frames (the draw lambda runs on every drag / pinch event).
    val dimTextPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }
    val elemTextPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }
    val outerWallPath = remember { Path() }
    val floorPath = remember { Path() }
    val scratchPath = remember { Path() }
    val snapGuideDash = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f) }
    val diagonalDash = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()), 0f) }
    }
    val drawCache = remember { RoomDrawCache() }

    // Compute world-to-screen transform for the room canvas (supports 2-finger rotation & zoom)
    fun computeTransform(size: IntSize, targetRoom: Room): CanvasViewTransform {
        if (size.width == 0 || size.height == 0 || targetRoom.vertices.isEmpty()) {
            return CanvasViewTransform(0.05f, 0f, 0f, size.width / 2f, size.height / 2f, 0f)
        }
        val box = RoomGeometry.boundingBox(targetRoom.vertices)
        val padPx = with(density) { 78.dp.toPx() }
        val availW = max(1f, size.width - padPx * 2f)
        val availH = max(1f, size.height - padPx * 2f)
        val worldW = max(500.0, box.width)
        val worldH = max(500.0, box.height)
        val baseScale = min(availW / worldW.toFloat(), availH / worldH.toFloat())
        return CanvasViewTransform(
            scale = (baseScale * viewZoom).coerceIn(0.01f, 1.0f),
            centerWorldX = box.centerX.toFloat(),
            centerWorldY = box.centerY.toFloat(),
            screenCenterX = size.width / 2f,
            screenCenterY = size.height / 2f,
            rotationDeg = viewRotationDeg
        )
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
                            text = room.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        RoomSubtitle(
                            liveRoom = liveRoom,
                            ceilingHeightMm = room.ceilingHeightMm,
                            displayUnit = displayUnit
                        )
                    }
                },
                actions = {
                    if (!is3DMode) {
                        IconButton(
                            onClick = {
                                if (undoStack.isNotEmpty()) {
                                    val prev = undoStack.removeAt(undoStack.lastIndex)
                                    latestOnUpdateRoom(prev)
                                }
                            },
                            enabled = undoStack.isNotEmpty(),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(FotometrIcons.Undo, contentDescription = stringResource(R.string.room_undo_cd))
                        }
                    }
                    FilterChip(
                        selected = is3DMode,
                        onClick = { is3DMode = !is3DMode },
                        label = { Text(if (is3DMode) "2D" else "3D") },
                        leadingIcon = {
                            Icon(
                                FotometrIcons.View3d,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier.height(48.dp)
                    )
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            FotometrIcons.Delete,
                            contentDescription = stringResource(R.string.room_delete_cd),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = {
                            val snapped = RoomGeometry.autoOrthogonalize(room.vertices)
                            commitRoomEdit(room.copy(vertices = snapped))
                        },
                        enabled = !is3DMode,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(FotometrIcons.Wand, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.height(2.dp))
                            Text("90°", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                        }
                    }
                    FilledTonalButton(
                        onClick = { showCeilingSheet = true },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(FotometrIcons.Height, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.height(2.dp))
                            Text(stringResource(R.string.room_action_ceiling), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                        }
                    }
                    FilledTonalButton(
                        onClick = { showAddPillarSheet = true },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(FotometrIcons.Pillar, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.height(2.dp))
                            Text(stringResource(R.string.room_action_pillar), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                        }
                    }
                    Button(
                        onClick = onBack,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(FotometrIcons.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.height(2.dp))
                            Text(stringResource(R.string.action_done), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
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
            AnimatedContent(
                targetState = is3DMode,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { Motion.viewModeSwitch(targetState, reduceMotion) },
                label = "room_view_mode"
            ) { in3D ->
            if (in3D) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Room3DPreview(room = room, backdrop = backdrop, modifier = Modifier.fillMaxSize())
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
                                contentDescription = stringResource(R.string.room_change_backdrop_cd, stringResource(backdrop.labelRes())),
                                tint = if (backdrop != CanvasBackdropTheme.ARCHITECT) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
            Box(modifier = Modifier.fillMaxSize()) {
            val primaryColor = MaterialTheme.colorScheme.primary
            val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
            val targetCanvasBgColor = when (backdrop) {
                CanvasBackdropTheme.GARDEN -> CanvasBackdropColors.GardenGrass2D
                CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintBg2D
                CanvasBackdropTheme.ARCHITECT -> MaterialTheme.colorScheme.background
            }
            val canvasBgColor by animateColorAsState(
                targetValue = targetCanvasBgColor,
                animationSpec = Motion.quick(reduceMotion),
                label = "room_bg_color"
            )
            val wallColor = when (backdrop) {
                CanvasBackdropTheme.GARDEN -> Color(0xFF1F2937)
                CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintWall
                CanvasBackdropTheme.ARCHITECT -> MaterialTheme.colorScheme.onBackground
            }
            val floorFill = when (backdrop) {
                CanvasBackdropTheme.GARDEN -> CanvasBackdropColors.GardenFloorGray
                CanvasBackdropTheme.BLUEPRINT -> CanvasBackdropColors.BlueprintFloor
                CanvasBackdropTheme.ARCHITECT -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            }
            val surfaceColor = MaterialTheme.colorScheme.surface
            val onSurfaceColor = MaterialTheme.colorScheme.onSurface
            val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
            val outlineColor = MaterialTheme.colorScheme.outline

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .background(canvasBgColor)
                    .pointerInput(Unit) {
                        // Two-finger rotate & zoom gesture (never steals 1-finger tap or drag!)
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount >= 2) {
                                    val zoomChange = event.calculateZoom()
                                    val rotChange = event.calculateRotation()
                                    if (zoomChange != 1f || rotChange != 0f) {
                                        viewZoom = (viewZoom * zoomChange).coerceIn(0.5f, 3.0f)
                                        viewRotationDeg = (viewRotationDeg + rotChange) % 360f
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { tapOffset ->
                            val r = latestRoom
                            val transform = computeTransform(size, r)
                            fun toScreen(p: Point2D) = transform.worldToScreen(p)

                            // 0. Check wall CAD dimension pills first for instant inline length editing!
                            val nDim = r.vertices.size
                            val dimOffsetPx = with(density) { 28.dp.toPx() }
                            val dimHitW = with(density) { 46.dp.toPx() }
                            val dimHitH = with(density) { 24.dp.toPx() }
                            val hitDimWall = (0 until nDim).firstOrNull { i ->
                                val a = r.vertices[i]
                                val b = r.vertices[(i + 1) % nDim]
                                if (RoomGeometry.distanceMm(a, b) < 1.0) return@firstOrNull false
                                val sa = toScreen(a)
                                val sb = toScreen(b)
                                val normal = RoomGeometry.outwardNormal(r.vertices, i)
                                val sn = transform.worldDirToScreen(normal.xMm, normal.yMm)
                                val midX = (sa.x + sb.x) / 2f + sn.x * dimOffsetPx
                                val midY = (sa.y + sb.y) / 2f + sn.y * dimOffsetPx
                                kotlin.math.abs(tapOffset.x - midX) <= dimHitW &&
                                    kotlin.math.abs(tapOffset.y - midY) <= dimHitH
                            }
                            if (hitDimWall != null) {
                                quickEditLengthWallIndex = hitDimWall
                                return@detectTapGestures
                            }

                            // 1. Check pillars first
                            val hitPillar = r.interiorElements.firstOrNull { pillar ->
                                val c = toScreen(pillar.center)
                                hypot(tapOffset.x - c.x, tapOffset.y - c.y) <= max(hitRadiusPx, (pillar.widthMm / 2f) * transform.scale)
                            }
                            if (hitPillar != null) {
                                editingPillar = hitPillar
                                return@detectTapGestures
                            }

                            // 2. Check vertices (generous 32dp hit radius)
                            val hitVertex = r.vertices.indices.minByOrNull { idx ->
                                val s = toScreen(r.vertices[idx])
                                hypot(tapOffset.x - s.x, tapOffset.y - s.y)
                            }?.takeIf { idx ->
                                val s = toScreen(r.vertices[idx])
                                hypot(tapOffset.x - s.x, tapOffset.y - s.y) <= hitRadiusPx
                            }
                            if (hitVertex != null) {
                                selectedVertexIndex = hitVertex
                                return@detectTapGestures
                            }

                            // 3. Check walls (generous 32dp distance to segment)
                            val n = r.vertices.size
                            val hitWall = (0 until n).minByOrNull { i ->
                                val a = toScreen(r.vertices[i])
                                val b = toScreen(r.vertices[(i + 1) % n])
                                pointToSegmentDistance(tapOffset, a, b)
                            }?.takeIf { i ->
                                val a = toScreen(r.vertices[i])
                                val b = toScreen(r.vertices[(i + 1) % n])
                                pointToSegmentDistance(tapOffset, a, b) <= hitRadiusPx
                            }
                            if (hitWall != null) {
                                selectedWallIndex = hitWall
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                val r = latestRoom
                                val transform = computeTransform(size, r)
                                fun toScreen(p: Point2D) = transform.worldToScreen(p)

                                val hitPillar = r.interiorElements.firstOrNull { pillar ->
                                    val c = toScreen(pillar.center)
                                    hypot(startOffset.x - c.x, startOffset.y - c.y) <= max(hitRadiusPx, (pillar.widthMm / 2f) * transform.scale)
                                }
                                if (hitPillar != null) {
                                    draggingPillarId = hitPillar.id
                                    draggingVertexIndex = -1
                                    draggingElementId = null
                                    frozenTransform = transform
                                    dragDraftRoom = r
                                    dragRawWorldPos = hitPillar.center
                                    return@detectDragGestures
                                }

                                val hitV = r.vertices.indices.minByOrNull { idx ->
                                    val s = toScreen(r.vertices[idx])
                                    hypot(startOffset.x - s.x, startOffset.y - s.y)
                                }?.takeIf { idx ->
                                    val s = toScreen(r.vertices[idx])
                                    hypot(startOffset.x - s.x, startOffset.y - s.y) <= hitRadiusPx * 1.25f
                                }
                                if (hitV != null) {
                                    draggingVertexIndex = hitV
                                    draggingPillarId = null
                                    draggingElementId = null
                                    frozenTransform = transform
                                    dragDraftRoom = r
                                    dragRawWorldPos = r.vertices[hitV]
                                    return@detectDragGestures
                                }

                                // 3. Check wall elements (doors, windows, radiators, niches) for direct sliding along wall
                                val n = r.vertices.size
                                val hitElem = r.wallElements.firstOrNull { elem ->
                                    if (elem.wallIndex !in 0 until n) return@firstOrNull false
                                    val a = r.vertices[elem.wallIndex]
                                    val b = r.vertices[(elem.wallIndex + 1) % n]
                                    val wallLen = RoomGeometry.distanceMm(a, b)
                                    if (wallLen < 1.0) return@firstOrNull false
                                    val ux = (b.xMm - a.xMm) / wallLen
                                    val uy = (b.yMm - a.yMm) / wallLen
                                    val ep1 = toScreen(Point2D(a.xMm + ux * elem.offsetFromStartMm, a.yMm + uy * elem.offsetFromStartMm))
                                    val ep2 = toScreen(
                                        Point2D(
                                            a.xMm + ux * (elem.offsetFromStartMm + elem.widthMm),
                                            a.yMm + uy * (elem.offsetFromStartMm + elem.widthMm)
                                        )
                                    )
                                    pointToSegmentDistance(startOffset, ep1, ep2) <= hitRadiusPx
                                }
                                if (hitElem != null) {
                                    draggingElementId = hitElem.id
                                    draggingVertexIndex = -1
                                    draggingPillarId = null
                                    frozenTransform = transform
                                    dragDraftRoom = r
                                    dragRawElementOffsetMm = hitElem.offsetFromStartMm.toDouble()
                                } else {
                                    draggingVertexIndex = -1
                                    draggingPillarId = null
                                    draggingElementId = null
                                }
                            },
                            onDragEnd = {
                                dragDraftRoom?.let { committed ->
                                    val snapped = when {
                                        draggingVertexIndex in committed.vertices.indices -> {
                                            val v = committed.vertices.toMutableList()
                                            val cur = v[draggingVertexIndex]
                                            v[draggingVertexIndex] = Point2D(
                                                (cur.xMm / 10.0).roundToInt() * 10.0,
                                                (cur.yMm / 10.0).roundToInt() * 10.0
                                            )
                                            committed.copy(vertices = v)
                                        }
                                        draggingElementId != null -> {
                                            val updatedElems = committed.wallElements.map { e ->
                                                if (e.id == draggingElementId) {
                                                    val maxOff = max(0, RoomGeometry.wallLengthMm(committed, e.wallIndex).roundToInt() - e.widthMm)
                                                    val snappedOff = (((e.offsetFromStartMm / 10.0).roundToInt()) * 10).coerceIn(0, maxOff)
                                                    e.copy(offsetFromStartMm = snappedOff)
                                                } else e
                                            }
                                            committed.copy(wallElements = updatedElems)
                                        }
                                        else -> committed
                                    }
                                    commitRoomEdit(snapped)
                                }
                                draggingVertexIndex = -1
                                draggingPillarId = null
                                draggingElementId = null
                                dragDraftRoom = null
                                frozenTransform = null
                                dragRawWorldPos = null
                                activeVertexSnap = null
                            },
                            onDragCancel = {
                                draggingVertexIndex = -1
                                draggingPillarId = null
                                draggingElementId = null
                                dragDraftRoom = null
                                frozenTransform = null
                                dragRawWorldPos = null
                                activeVertexSnap = null
                            },
                            onDrag = { change, dragAmount ->
                                val transform = frozenTransform ?: return@detectDragGestures
                                val draft = dragDraftRoom ?: return@detectDragGestures
                                if (transform.scale <= 0f) return@detectDragGestures

                                val worldDelta = transform.screenDeltaToWorld(dragAmount)

                                if (draggingElementId != null) {
                                    val elem = draft.wallElements.firstOrNull { it.id == draggingElementId } ?: return@detectDragGestures
                                    val n = draft.vertices.size
                                    if (elem.wallIndex !in 0 until n) return@detectDragGestures
                                    val a = draft.vertices[elem.wallIndex]
                                    val b = draft.vertices[(elem.wallIndex + 1) % n]
                                    val wallLen = RoomGeometry.distanceMm(a, b)
                                    if (wallLen < 1.0) return@detectDragGestures
                                    change.consume()
                                    val ux = (b.xMm - a.xMm) / wallLen
                                    val uy = (b.yMm - a.yMm) / wallLen
                                    val deltaAlongWallMm = worldDelta.xMm * ux + worldDelta.yMm * uy
                                    val maxOff = max(0.0, wallLen - elem.widthMm)
                                    val nextOff = (dragRawElementOffsetMm + deltaAlongWallMm).coerceIn(0.0, maxOff)
                                    // Prevent dragging one element on top of another element on the same wall
                                    val nextInt = nextOff.roundToInt()
                                    if (!RoomGeometry.hasWallElementOverlap(draft.wallElements, elem.wallIndex, nextInt, elem.widthMm, excludeElementId = elem.id)) {
                                        dragRawElementOffsetMm = nextOff
                                        val updatedElems = draft.wallElements.map { e ->
                                            if (e.id == draggingElementId) e.copy(offsetFromStartMm = nextInt) else e
                                        }
                                        dragDraftRoom = draft.copy(wallElements = updatedElems)
                                    }
                                    return@detectDragGestures
                                }

                                val raw = dragRawWorldPos ?: return@detectDragGestures
                                val nextRaw = Point2D(
                                    raw.xMm + worldDelta.xMm,
                                    raw.yMm + worldDelta.yMm
                                )
                                dragRawWorldPos = nextRaw

                                if (draggingVertexIndex in draft.vertices.indices) {
                                    change.consume()
                                    val snapRes = if (latestPredictiveSnap) {
                                        RoomGeometry.snapDraggedVertex(draft.vertices, draggingVertexIndex, nextRaw)
                                    } else {
                                        VertexSnapResult(nextRaw)
                                    }
                                    activeVertexSnap = snapRes
                                    val updated = draft.vertices.toMutableList()
                                    updated[draggingVertexIndex] = snapRes.point
                                    dragDraftRoom = draft.copy(vertices = updated)
                                } else if (draggingPillarId != null) {
                                    change.consume()
                                    val updatedPillars = draft.interiorElements.map { p ->
                                        if (p.id == draggingPillarId) p.copy(center = nextRaw) else p
                                    }
                                    dragDraftRoom = draft.copy(interiorElements = updatedPillars)
                                }
                            }
                        )
                    }
            ) {
                canvasSize = IntSize(size.width.toInt(), size.height.toInt())
                // Draw-phase read of the drag draft: a drag only redraws the canvas, it does not recompose.
                val activeRoom = liveRoom()
                val transform = frozenTransform ?: computeTransform(canvasSize, activeRoom)
                val scale = transform.scale
                fun toScreen(p: Point2D) = transform.worldToScreen(p)
                fun screenDir(worldDirX: Double, worldDirY: Double): Offset = transform.worldDirToScreen(worldDirX, worldDirY)

                val n = activeRoom.vertices.size
                if (n < 3) return@Canvas

                // Geometry / labels derived from the room actually being drawn (rebuilt when the
                // draft changes, reused for pure view changes such as pinch-zoom and rotation).
                drawCache.ensure(activeRoom, displayUnit)

                // 1. Solid mitered outer wall polygon (zero corner notches/teeth!) + floor fill on top
                val outerVerts = drawCache.outerVerts
                outerWallPath.rewind()
                outerWallPath.apply {
                    val first = toScreen(outerVerts[0])
                    moveTo(first.x, first.y)
                    for (i in 1 until n) {
                        val pt = toScreen(outerVerts[i])
                        lineTo(pt.x, pt.y)
                    }
                    close()
                }
                drawPath(outerWallPath, color = wallColor)

                floorPath.rewind()
                floorPath.apply {
                    val first = toScreen(activeRoom.vertices[0])
                    moveTo(first.x, first.y)
                    for (i in 1 until n) {
                        val pt = toScreen(activeRoom.vertices[i])
                        lineTo(pt.x, pt.y)
                    }
                    close()
                }
                drawPath(floorPath, color = surfaceColor)
                drawPath(floorPath, color = floorFill)

                val elemLabelColorInt = when (backdrop) {
                    CanvasBackdropTheme.GARDEN -> android.graphics.Color.rgb(15, 23, 42)
                    CanvasBackdropTheme.BLUEPRINT -> android.graphics.Color.WHITE
                    CanvasBackdropTheme.ARCHITECT -> onSurfaceVariantColor.toArgb()
                }
                // The paints are shared across frames, so every frame starts from the same state.
                dimTextPaint.color = onSurfaceColor.toArgb()
                dimTextPaint.textSize = 14.sp.toPx()
                elemTextPaint.color = elemLabelColorInt
                elemTextPaint.textSize = 12.sp.toPx()

                // 2. Walls + wall elements + external dimension lines
                for (i in 0 until n) {
                    val a = activeRoom.vertices[i]
                    val b = activeRoom.vertices[(i + 1) % n]
                    val sa = toScreen(a)
                    val sb = toScreen(b)
                    val wallLen = RoomGeometry.distanceMm(a, b)
                    if (wallLen < 1.0) continue

                    val ux = (b.xMm - a.xMm) / wallLen
                    val uy = (b.yMm - a.yMm) / wallLen
                    val normal = drawCache.normals[i]
                    val halfThickMm = activeRoom.thicknessForWall(i) / 2.0
                    val thicknessPx = max(6f, activeRoom.thicknessForWall(i) * scale)
                    val isSelected = selectedWallIndex == i

                    // Highlight selected wall segment cleanly on the mitered wall quad
                    if (isSelected) {
                        scratchPath.rewind()
                        val selWallQuad = scratchPath.apply {
                            val oA = toScreen(outerVerts[i])
                            val oB = toScreen(outerVerts[(i + 1) % n])
                            moveTo(sa.x, sa.y)
                            lineTo(sb.x, sb.y)
                            lineTo(oB.x, oB.y)
                            lineTo(oA.x, oA.y)
                            close()
                        }
                        drawPath(selWallQuad, color = primaryColor)
                    }

                    // Draw wall elements on this wall (centered in the outward wall thickness)
                    drawCache.elementsByWall[i].forEach { elem ->
                        val p1 = Point2D(a.xMm + ux * elem.offsetFromStartMm, a.yMm + uy * elem.offsetFromStartMm)
                        val p2 = Point2D(
                            a.xMm + ux * (elem.offsetFromStartMm + elem.widthMm),
                            a.yMm + uy * (elem.offsetFromStartMm + elem.widthMm)
                        )
                        val sp1 = toScreen(p1)
                        val sp2 = toScreen(p2)
                        val sp1Mid = toScreen(Point2D(p1.xMm + normal.xMm * halfThickMm, p1.yMm + normal.yMm * halfThickMm))
                        val sp2Mid = toScreen(Point2D(p2.xMm + normal.xMm * halfThickMm, p2.yMm + normal.yMm * halfThickMm))
                        when (elem.type) {
                            WallElementType.DOOR -> {
                                // Clear opening cleanly through the full wall thickness + green door swing arc
                                drawLine(color = surfaceColor, start = sp1Mid, end = sp2Mid, strokeWidth = thicknessPx + 3f)
                                val doorColor = Color(0xFF059669)
                                if (elem.doorSwing == DoorSwing.SLIDING) {
                                    drawLine(color = doorColor, start = sp1Mid, end = sp2Mid, strokeWidth = 5f)
                                } else {
                                    val isRightHinge = elem.doorSwing == DoorSwing.INWARD_RIGHT || elem.doorSwing == DoorSwing.OUTWARD_RIGHT
                                    val inward = elem.doorSwing == DoorSwing.INWARD_LEFT || elem.doorSwing == DoorSwing.INWARD_RIGHT
                                    val swingDir = if (inward) -1.0 else 1.0
                                    val hinge = if (isRightHinge) p2 else p1
                                    val latch = if (isRightHinge) p1 else p2
                                    val sHinge = toScreen(hinge)
                                    val sLatch = toScreen(latch)
                                    val leafEnd = Point2D(
                                        hinge.xMm + normal.xMm * swingDir * elem.widthMm,
                                        hinge.yMm + normal.yMm * swingDir * elem.widthMm
                                    )
                                    val sLeaf = toScreen(leafEnd)
                                    drawLine(color = doorColor, start = sHinge, end = sLeaf, strokeWidth = 4f)
                                    val radiusPx = elem.widthMm * scale
                                    val startAngle = Math.toDegrees(atan2((sLatch.y - sHinge.y).toDouble(), (sLatch.x - sHinge.x).toDouble())).toFloat()
                                    val leafAngle = Math.toDegrees(atan2((sLeaf.y - sHinge.y).toDouble(), (sLeaf.x - sHinge.x).toDouble())).toFloat()
                                    var sweep = leafAngle - startAngle
                                    while (sweep > 180f) sweep -= 360f
                                    while (sweep < -180f) sweep += 360f
                                    drawArc(
                                        color = doorColor.copy(alpha = 0.7f),
                                        startAngle = startAngle,
                                        sweepAngle = sweep,
                                        useCenter = false,
                                        topLeft = Offset(sHinge.x - radiusPx, sHinge.y - radiusPx),
                                        size = Size(radiusPx * 2f, radiusPx * 2f),
                                        style = Stroke(width = 3f)
                                    )
                                }
                            }
                            WallElementType.WINDOW -> {
                                drawLine(color = surfaceColor, start = sp1Mid, end = sp2Mid, strokeWidth = thicknessPx + 3f)
                                drawLine(color = Color(0xFF0284C7), start = sp1Mid, end = sp2Mid, strokeWidth = 6f)
                            }
                            WallElementType.RADIATOR -> {
                                drawLine(color = Color(0xFFD97706), start = sp1, end = sp2, strokeWidth = 10f)
                            }
                            WallElementType.NICHE -> {
                                val d = max(100, elem.depthMm)
                                val n1 = toScreen(Point2D(p1.xMm + normal.xMm * d, p1.yMm + normal.yMm * d))
                                val n2 = toScreen(Point2D(p2.xMm + normal.xMm * d, p2.yMm + normal.yMm * d))
                                scratchPath.rewind()
                                val path = scratchPath.apply {
                                    moveTo(sp1.x, sp1.y)
                                    lineTo(n1.x, n1.y)
                                    lineTo(n2.x, n2.y)
                                    lineTo(sp2.x, sp2.y)
                                }
                                drawPath(path, color = Color(0xFF7C3AED), style = Stroke(width = 4f))
                            }
                            WallElementType.CUSTOM -> {
                                drawLine(color = Color(0xFF9333EA), start = sp1Mid, end = sp2Mid, strokeWidth = 8f)
                            }
                        }
                    }

                    // CAD-style architectural dimension line with extension lines, 45° ticks & DPI-scaled crisp pill badge
                    val extStart = 6.dp.toPx()
                    val dimDist = 28.dp.toPx()
                    val extOver = 6.dp.toPx()
                    val screenNormal = screenDir(normal.xMm, normal.yMm)
                    val screenWallDir = screenDir(ux, uy)
                    val nx = screenNormal.x
                    val ny = screenNormal.y
                    val uxF = screenWallDir.x
                    val uyF = screenWallDir.y
                    val dimLineColor = if (isSelected) primaryColor else outlineColor

                    val aExtStart = Offset(sa.x + nx * extStart, sa.y + ny * extStart)
                    val aDim = Offset(sa.x + nx * dimDist, sa.y + ny * dimDist)
                    val aExtEnd = Offset(sa.x + nx * (dimDist + extOver), sa.y + ny * (dimDist + extOver))
                    val bExtStart = Offset(sb.x + nx * extStart, sb.y + ny * extStart)
                    val bDim = Offset(sb.x + nx * dimDist, sb.y + ny * dimDist)
                    val bExtEnd = Offset(sb.x + nx * (dimDist + extOver), sb.y + ny * (dimDist + extOver))

                    // Witness / extension lines
                    drawLine(dimLineColor.copy(alpha = 0.55f), aExtStart, aExtEnd, strokeWidth = 1.dp.toPx())
                    drawLine(dimLineColor.copy(alpha = 0.55f), bExtStart, bExtEnd, strokeWidth = 1.dp.toPx())
                    // Main dimension line
                    drawLine(dimLineColor, aDim, bDim, strokeWidth = 1.5.dp.toPx())
                    // 45° architectural tick marks
                    val tick = 4.dp.toPx()
                    val tx = (uxF + nx) * tick * 0.707f
                    val ty = (uyF + ny) * tick * 0.707f
                    drawLine(dimLineColor, Offset(aDim.x - tx, aDim.y - ty), Offset(aDim.x + tx, aDim.y + ty), strokeWidth = 1.8.dp.toPx())
                    drawLine(dimLineColor, Offset(bDim.x - tx, bDim.y - ty), Offset(bDim.x + tx, bDim.y + ty), strokeWidth = 1.8.dp.toPx())

                    // Crisp DPI-scaled pill badge centered on dimension line
                    val midX = (aDim.x + bDim.x) / 2f
                    val midY = (aDim.y + bDim.y) / 2f
                    val label = drawCache.wallLabels[i]
                    val textW = dimTextPaint.measureText(label)
                    val pillW = textW + 16.dp.toPx()
                    val pillH = 26.dp.toPx()
                    val pillRadius = pillH / 2f
                    drawRoundRect(
                        color = if (isSelected) primaryColor else surfaceColor,
                        topLeft = Offset(midX - pillW / 2f, midY - pillH / 2f),
                        size = Size(pillW, pillH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(pillRadius, pillRadius)
                    )
                    drawRoundRect(
                        color = if (isSelected) primaryColor else outlineColor,
                        topLeft = Offset(midX - pillW / 2f, midY - pillH / 2f),
                        size = Size(pillW, pillH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(pillRadius, pillRadius),
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                    dimTextPaint.color = if (isSelected) onPrimaryColor.toArgb() else onSurfaceColor.toArgb()
                    val dimBaseline = midY - (dimTextPaint.descent() + dimTextPaint.ascent()) / 2f
                    drawContext.canvas.nativeCanvas.drawText(label, midX, dimBaseline, dimTextPaint)

                    // If dragging an element on this wall, show live left/right corner distances!
                    val draggedOnThisWall = activeRoom.wallElements.firstOrNull { it.id == draggingElementId && it.wallIndex == i }
                    if (draggedOnThisWall != null) {
                        val leftDist = draggedOnThisWall.offsetFromStartMm.toDouble()
                        val rightDist = max(0.0, wallLen - draggedOnThisWall.offsetFromStartMm - draggedOnThisWall.widthMm)
                        val infoText = "${RoomGeometry.formatLength(leftDist, displayUnit)}  |  ${RoomGeometry.formatLength(draggedOnThisWall.widthMm.toDouble(), displayUnit)}  |  ${RoomGeometry.formatLength(rightDist, displayUnit)}"
                        val infoW = elemTextPaint.measureText(infoText) + 18.dp.toPx()
                        val infoH = 24.dp.toPx()
                        val infoX = (sa.x + sb.x) / 2f - nx * 24.dp.toPx()
                        val infoY = (sa.y + sb.y) / 2f - ny * 24.dp.toPx()
                        drawRoundRect(
                            color = Color(0xFF0F172A),
                            topLeft = Offset(infoX - infoW / 2f, infoY - infoH / 2f),
                            size = Size(infoW, infoH),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(infoH / 2f, infoH / 2f)
                        )
                        elemTextPaint.color = android.graphics.Color.WHITE
                        val infoBaseline = infoY - (elemTextPaint.descent() + elemTextPaint.ascent()) / 2f
                        drawContext.canvas.nativeCanvas.drawText(infoText, infoX, infoBaseline, elemTextPaint)
                        elemTextPaint.color = onSurfaceVariantColor.toArgb()
                    }
                }

                // 3. Freestanding pillars (rectangular pillars rotate with BOTH pillar.rotationDeg AND room view rotation!)
                activeRoom.interiorElements.forEach { pillar ->
                    val c = toScreen(pillar.center)
                    if (pillar.shape == PillarShape.CIRCULAR) {
                        val rPx = max(7.dp.toPx(), (pillar.widthMm / 2f) * scale)
                        drawCircle(color = Color(0xFF475569), radius = rPx, center = c)
                        drawContext.canvas.nativeCanvas.drawText(pillar.label, c.x, c.y - rPx - 4.dp.toPx(), elemTextPaint)
                    } else {
                        val hw = pillar.widthMm / 2.0
                        val hd = pillar.depthMm / 2.0
                        val rad = Math.toRadians(pillar.rotationDeg)
                        val cosA = cos(rad)
                        val sinA = sin(rad)
                        val localCorners = listOf(
                            Point2D(-hw, -hd),
                            Point2D(hw, -hd),
                            Point2D(hw, hd),
                            Point2D(-hw, hd)
                        ).map { lc ->
                            val rx = lc.xMm * cosA - lc.yMm * sinA + pillar.center.xMm
                            val ry = lc.xMm * sinA + lc.yMm * cosA + pillar.center.yMm
                            toScreen(Point2D(rx, ry))
                        }
                        scratchPath.rewind()
                        val pillarPath = scratchPath.apply {
                            moveTo(localCorners[0].x, localCorners[0].y)
                            for (k in 1 until 4) lineTo(localCorners[k].x, localCorners[k].y)
                            close()
                        }
                        drawPath(pillarPath, color = Color(0xFF475569))
                        drawPath(pillarPath, color = Color(0xFF1E293B), style = Stroke(width = 1.5.dp.toPx()))
                        val topY = localCorners.minOf { it.y }
                        drawContext.canvas.nativeCanvas.drawText(pillar.label, c.x, topY - 4.dp.toPx(), elemTextPaint)
                    }
                }

                // 3b. Predictive snap guide lines while dragging a corner
                activeVertexSnap?.let { snap ->
                    snap.guideLines.forEach { (gA, gB) ->
                        drawLine(
                            color = Color(0xFF00C2A8),
                            start = toScreen(gA),
                            end = toScreen(gB),
                            strokeWidth = 2.dp.toPx(),
                            pathEffect = snapGuideDash
                        )
                    }
                    if (snap.snappedRightAngle || snap.matchedWallLengthMm != null) {
                        val sp = toScreen(snap.point)
                        val snapLabel = buildString {
                            if (snap.snappedRightAngle) append("90°")
                            snap.matchedWallLengthMm?.let {
                                if (isNotEmpty()) append(" • ")
                                append("= ${RoomGeometry.formatLength(it, displayUnit)}")
                            }
                        }
                        val sw = elemTextPaint.measureText(snapLabel) + 16.dp.toPx()
                        val sh = 24.dp.toPx()
                        val sy = sp.y - 30.dp.toPx()
                        drawRoundRect(
                            color = Color(0xFF00796B),
                            topLeft = Offset(sp.x - sw / 2f, sy - sh / 2f),
                            size = Size(sw, sh),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(sh / 2f, sh / 2f)
                        )
                        elemTextPaint.color = android.graphics.Color.WHITE
                        val base = sy - (elemTextPaint.descent() + elemTextPaint.ascent()) / 2f
                        drawContext.canvas.nativeCanvas.drawText(snapLabel, sp.x, base, elemTextPaint)
                        elemTextPaint.color = onSurfaceVariantColor.toArgb()
                    }
                }

                // 3c. Control diagonals (tape-measure check of squareness) for four-corner rooms
                if (showDiagonals && n == 4) {
                    // Labels sit off-centre on opposite sides so they never cover each other at the crossing.
                    for (d in 0..1) {
                        val from = d
                        val to = d + 2
                        val labelT = if (d == 0) 0.3f else 0.7f
                        val wa = activeRoom.vertices[from]
                        val wb = activeRoom.vertices[to]
                        val da = toScreen(wa)
                        val db = toScreen(wb)
                        drawLine(
                            color = DiagonalColor,
                            start = da,
                            end = db,
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = diagonalDash
                        )
                        val diagLabel = drawCache.diagonalLabels[d]
                        val lx = da.x + (db.x - da.x) * labelT
                        val ly = da.y + (db.y - da.y) * labelT
                        val lw = elemTextPaint.measureText(diagLabel) + 16.dp.toPx()
                        val lh = 24.dp.toPx()
                        drawRoundRect(
                            color = DiagonalColor,
                            topLeft = Offset(lx - lw / 2f, ly - lh / 2f),
                            size = Size(lw, lh),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(lh / 2f, lh / 2f)
                        )
                        elemTextPaint.color = android.graphics.Color.WHITE
                        val diagBaseline = ly - (elemTextPaint.descent() + elemTextPaint.ascent()) / 2f
                        drawContext.canvas.nativeCanvas.drawText(diagLabel, lx, diagBaseline, elemTextPaint)
                        elemTextPaint.color = elemLabelColorInt
                    }
                }

                // 4. Corner vertex handles (clearly visible)
                activeRoom.vertices.forEachIndexed { idx, pt ->
                    val sp = toScreen(pt)
                    val isDragging = idx == draggingVertexIndex
                    drawCircle(color = surfaceColor, radius = if (isDragging) 22f else 15f, center = sp)
                    drawCircle(
                        color = if (isDragging) Color(0xFFD97706) else primaryColor,
                        radius = if (isDragging) 16f else 11f,
                        center = sp
                    )
                }
            }

            // Predictive Snap & Backdrop controls (top-left, keeping TopAppBar clean)
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = predictiveSnapEnabled,
                    onClick = { predictiveSnapEnabled = !predictiveSnapEnabled },
                    label = { Text(stringResource(if (predictiveSnapEnabled) R.string.room_snap_on else R.string.room_snap_off)) },
                    modifier = Modifier.height(48.dp)
                )
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    shape = MaterialTheme.shapes.large
                ) {
                    IconButton(onClick = onCycleBackdrop, modifier = Modifier.size(48.dp)) {
                        Icon(
                            FotometrIcons.Palette,
                            contentDescription = stringResource(R.string.room_change_backdrop_cd, stringResource(backdrop.labelRes())),
                            tint = if (backdrop != CanvasBackdropTheme.ARCHITECT) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Reset rotation/zoom button when rotated or zoomed
            if (showResetView) {
                FilledTonalButton(
                    onClick = {
                        viewRotationDeg = 0f
                        viewZoom = 1f
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .height(48.dp)
                ) {
                    Icon(FotometrIcons.FocusCenter, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.room_reset_view))
                }
            }

            // Secondary actions in the thumb zone, just above the hint pill:
            // notes & photo (left) and the control-diagonals view toggle (right, four-corner rooms only).
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 68.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val hasNotesOrPhoto = room.note.isNotBlank() || room.photoFileName != null
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    shape = MaterialTheme.shapes.large
                ) {
                    Box {
                        IconButton(onClick = { showNotesSheet = true }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                FotometrIcons.Note,
                                contentDescription = stringResource(if (hasNotesOrPhoto) R.string.notes_cd_filled else R.string.notes_title),
                                tint = if (hasNotesOrPhoto) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (hasNotesOrPhoto) {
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
                if (hasDiagonals) {
                    FilterChip(
                        selected = showDiagonals,
                        onClick = { showDiagonals = !showDiagonals },
                        label = { Text(stringResource(R.string.room_diagonals)) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            // Bottom info pill: usage hint, or the diagonal check result while diagonals are shown
            RoomInfoPill(
                liveRoom = liveRoom,
                showDiagonals = showDiagonals,
                displayUnit = displayUnit,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp, start = 16.dp, end = 16.dp)
            )
            }
            }
            }
        }
    }

    // Instant inline dialog when tapping directly on a wall's dimension pill
    quickEditLengthWallIndex?.let { wallIdx ->
        if (wallIdx in room.vertices.indices) {
            QuickWallLengthDialog(
                wallNumber = wallIdx + 1,
                currentLengthMm = RoomGeometry.wallLengthMm(room, wallIdx).roundToInt(),
                displayUnit = displayUnit,
                onDismiss = { quickEditLengthWallIndex = null },
                onConfirmMm = { newLenMm ->
                    if (applyWallLength(context, room, wallIdx, newLenMm, ::commitRoomEdit)) {
                        quickEditLengthWallIndex = null
                    }
                }
            )
        }
    }

    // Contextual bottom sheet: Edit selected wall + its elements
    selectedWallIndex?.let { wallIdx ->
        if (wallIdx in room.vertices.indices) {
            WallEditBottomSheet(
                room = room,
                wallIndex = wallIdx,
                displayUnit = displayUnit,
                onDismiss = { selectedWallIndex = null },
                onUpdateRoom = { commitRoomEdit(it) }
            )
        }
    }

    // Vertex action dialog (delete corner if > 3 vertices)
    selectedVertexIndex?.let { vIdx ->
        if (vIdx in room.vertices.indices) {
            AlertDialog(
                onDismissRequest = { selectedVertexIndex = null },
                title = { Text(stringResource(R.string.room_corner_title, vIdx + 1)) },
                text = { Text(stringResource(R.string.room_corner_message)) },
                confirmButton = {
                    if (room.vertices.size > 3) {
                        TextButton(
                            onClick = {
                                // Re-indexes elements & wall thicknesses of all later walls
                                commitRoomEdit(RoomGeometry.removeVertex(room, vIdx))
                                selectedVertexIndex = null
                            }
                        ) {
                            Text(stringResource(R.string.room_corner_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { selectedVertexIndex = null }) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            )
        }
    }

    // Notes + photo sheet (one undoable commit on "Uložit")
    if (showNotesSheet) {
        RoomNotesSheet(
            note = room.note,
            photoFileName = room.photoFileName,
            onDismiss = { showNotesSheet = false },
            onSave = { note, photoFileName ->
                commitRoomEdit(room.copy(note = note, photoFileName = photoFileName))
                showNotesSheet = false
            }
        )
    }

    // Ceiling height sheet
    if (showCeilingSheet) {
        CeilingHeightSheet(
            currentHeightMm = room.ceilingHeightMm,
            onDismiss = { showCeilingSheet = false },
            onSave = { newHeightMm ->
                commitRoomEdit(room.copy(ceilingHeightMm = newHeightMm))
                showCeilingSheet = false
            }
        )
    }

    // Add / Edit freestanding pillar sheet
    if (showAddPillarSheet || editingPillar != null) {
        val existing = editingPillar
        PillarEditSheet(
            existing = existing,
            defaultCenter = RoomGeometry.boundingBox(room.vertices).let { Point2D(it.centerX, it.centerY) },
            onDismiss = {
                showAddPillarSheet = false
                editingPillar = null
            },
            onSave = { pillar ->
                val updated = if (existing == null) {
                    room.interiorElements + pillar
                } else {
                    room.interiorElements.map { if (it.id == existing.id) pillar else it }
                }
                commitRoomEdit(room.copy(interiorElements = updated))
                showAddPillarSheet = false
                editingPillar = null
            },
            onDelete = existing?.let { ex ->
                {
                    commitRoomEdit(room.copy(interiorElements = room.interiorElements.filterNot { it.id == ex.id }))
                    editingPillar = null
                }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.room_delete_title)) },
            text = { Text(stringResource(R.string.room_delete_message, room.name)) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteRoom()
                }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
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
    Text(
        text = stringResource(R.string.room_subtitle, areaLabel, RoomGeometry.formatLength(ceilingHeightMm.toDouble(), displayUnit)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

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

/**
 * Per-room values the canvas needs on every frame (mitered outline, wall normals, elements grouped
 * by wall, formatted labels). Keyed on the identity of the room actually being drawn: the live
 * draft is a new instance on every drag event and is rebuilt then, while frames that only change
 * the view (pinch-zoom, rotation, selection) reuse it. Touched from the draw phase only.
 */
private class RoomDrawCache {
    private var room: Room? = null
    private var unit: DisplayUnit? = null

    var outerVerts: List<Point2D> = emptyList()
        private set
    var normals: List<Point2D> = emptyList()
        private set
    var elementsByWall: List<List<WallElement>> = emptyList()
        private set
    var wallLabels: List<String> = emptyList()
        private set
    var diagonalLabels: List<String> = emptyList()
        private set

    fun ensure(target: Room, displayUnit: DisplayUnit) {
        if (room === target && unit == displayUnit) return
        val verts = target.vertices
        val n = verts.size
        outerVerts = RoomGeometry.miteredOuterVertices(verts, target)
        normals = List(n) { RoomGeometry.outwardNormal(verts, it) }
        val grouped = List(n) { ArrayList<WallElement>() }
        target.wallElements.forEach { e -> if (e.wallIndex in 0 until n) grouped[e.wallIndex].add(e) }
        elementsByWall = grouped
        wallLabels = List(n) {
            RoomGeometry.formatLength(RoomGeometry.distanceMm(verts[it], verts[(it + 1) % n]), displayUnit)
        }
        diagonalLabels = if (n == 4) {
            List(2) { RoomGeometry.formatLength(RoomGeometry.distanceMm(verts[it], verts[it + 2]), displayUnit) }
        } else {
            emptyList()
        }
        room = target
        unit = displayUnit
    }
}

/**
 * Applies a new wall length and returns `true` if it took effect. Some lengths are impossible
 * without turning the room inside out (e.g. shortening an L-shape arm past its notch); those are
 * refused with an explanation instead of silently producing a broken outline.
 */
private fun applyWallLength(
    context: android.content.Context,
    room: Room,
    wallIndex: Int,
    newLengthMm: Int,
    commit: (Room) -> Unit
): Boolean {
    val currentMm = RoomGeometry.wallLengthMm(room, wallIndex).roundToInt()
    if (newLengthMm == currentMm) return true
    val updated = RoomGeometry.updateWallLength(room, wallIndex, newLengthMm.toDouble())
    if (updated === room) {
        Toast.makeText(
            context,
            context.getString(R.string.room_wall_length_impossible),
            Toast.LENGTH_LONG
        ).show()
        return false
    }
    commit(updated)
    return true
}

private const val MIN_WALL_LENGTH_MM = 100
private const val DIAGONAL_TOLERANCE_MM = 10.0
private val DiagonalColor = Color(0xFFC2185B)
private const val MAX_WALL_LENGTH_MM = 50_000

@Composable
private fun QuickWallLengthDialog(
    wallNumber: Int,
    currentLengthMm: Int,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onConfirmMm: (Int) -> Unit
) {
    val initialText = remember(currentLengthMm, displayUnit) {
        when (displayUnit) {
            // Full mm precision so confirming the dialog unchanged never alters the wall.
            DisplayUnit.METERS -> String.format(java.util.Locale.US, "%.3f", currentLengthMm / 1000.0)
                .trimEnd('0').let { if (it.endsWith('.')) it + "0" else it }
            DisplayUnit.CENTIMETERS -> String.format(java.util.Locale.US, "%.1f", currentLengthMm / 10.0).removeSuffix(".0")
            DisplayUnit.MILLIMETERS -> currentLengthMm.toString()
        }
    }
    var inputText by remember(initialText) { mutableStateOf(initialText) }

    fun parseToMm(raw: String): Int? {
        val normalized = raw.trim().replace(',', '.')
        val value = normalized.toDoubleOrNull() ?: return null
        val mm = when (displayUnit) {
            DisplayUnit.METERS -> (value * 1000.0).roundToInt()
            DisplayUnit.CENTIMETERS -> (value * 10.0).roundToInt()
            DisplayUnit.MILLIMETERS -> value.roundToInt()
        }
        // Reject out-of-range values instead of silently clamping them to a different length.
        return mm.takeIf { it in MIN_WALL_LENGTH_MM..MAX_WALL_LENGTH_MM }
    }
    val parsedMm = parseToMm(inputText)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.room_wall_length_title, wallNumber)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { s ->
                        inputText = s.filter { it.isDigit() || it == '.' || it == ',' }
                    },
                    label = { Text(stringResource(R.string.room_length_label, displayUnit.suffix)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    isError = parsedMm == null,
                    supportingText = {
                        if (parsedMm == null) {
                            Text(
                                stringResource(
                                    R.string.room_length_range,
                                    RoomGeometry.formatLength(MIN_WALL_LENGTH_MM.toDouble(), displayUnit),
                                    RoomGeometry.formatLength(MAX_WALL_LENGTH_MM.toDouble(), displayUnit)
                                )
                            )
                        }
                    },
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
            Button(
                onClick = { parsedMm?.let(onConfirmMm) },
                enabled = parsedMm != null,
                modifier = Modifier.height(48.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WallEditBottomSheet(
    room: Room,
    wallIndex: Int,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onUpdateRoom: (Room) -> Unit
) {
    val sheetContext = LocalContext.current
    val wallLenMm = remember(room, wallIndex) { RoomGeometry.wallLengthMm(room, wallIndex).roundToInt() }
    var lengthMmInput by remember(wallLenMm) { mutableStateOf(wallLenMm.toString()) }
    var thicknessMmInput by remember(room, wallIndex) {
        mutableStateOf(room.thicknessForWall(wallIndex).toString())
    }
    var showAddElement by remember { mutableStateOf(false) }

    val wallElements = room.wallElements.filter { it.wallIndex == wallIndex }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.room_wall_title, wallIndex + 1, RoomGeometry.formatLength(wallLenMm.toDouble(), displayUnit)),
                style = MaterialTheme.typography.titleLarge
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = lengthMmInput,
                    onValueChange = { lengthMmInput = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.room_length_label, "mm")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = lengthMmInput.toIntOrNull()?.let { it in MIN_WALL_LENGTH_MM..MAX_WALL_LENGTH_MM } != true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val newLen = lengthMmInput.toIntOrNull()
                            ?.takeIf { it in MIN_WALL_LENGTH_MM..MAX_WALL_LENGTH_MM } ?: return@Button
                        applyWallLength(sheetContext, room, wallIndex, newLen, onUpdateRoom)
                    },
                    enabled = lengthMmInput.toIntOrNull()?.let { it in MIN_WALL_LENGTH_MM..MAX_WALL_LENGTH_MM } == true,
                    modifier = Modifier.height(52.dp)
                ) {
                    Text(stringResource(R.string.room_apply))
                }
            }

            // Wall thickness selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = thicknessMmInput,
                    onValueChange = {
                        thicknessMmInput = it.filter(Char::isDigit)
                        val t = thicknessMmInput.toIntOrNull()
                        if (t != null && t in 50..1000) {
                            onUpdateRoom(room.copy(wallThicknessMm = room.wallThicknessMm + (wallIndex to t)))
                        }
                    },
                    label = { Text(stringResource(R.string.room_wall_thickness_mm)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = room.thicknessForWall(wallIndex) == 150,
                    onClick = {
                        thicknessMmInput = "150"
                        onUpdateRoom(room.copy(wallThicknessMm = room.wallThicknessMm + (wallIndex to 150)))
                    },
                    label = { Text(stringResource(R.string.room_thickness_partition)) },
                    modifier = Modifier.height(48.dp)
                )
                FilterChip(
                    selected = room.thicknessForWall(wallIndex) == 400,
                    onClick = {
                        thicknessMmInput = "400"
                        onUpdateRoom(room.copy(wallThicknessMm = room.wallThicknessMm + (wallIndex to 400)))
                    },
                    label = { Text(stringResource(R.string.room_thickness_bearing)) },
                    modifier = Modifier.height(48.dp)
                )
            }

            // Split wall to add a new corner
            OutlinedButton(
                onClick = {
                    onUpdateRoom(RoomGeometry.splitWall(room, wallIndex))
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(FotometrIcons.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.room_split_wall))
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.room_wall_elements_title, wallElements.size), style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(
                    onClick = { showAddElement = !showAddElement },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(FotometrIcons.AddElement, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.room_add_element))
                }
            }

            if (showAddElement) {
                AddWallElementForm(
                    wallIndex = wallIndex,
                    wallLengthMm = wallLenMm,
                    existingWallElements = wallElements,
                    onAdd = { elem ->
                        onUpdateRoom(room.copy(wallElements = room.wallElements + elem))
                        showAddElement = false
                    }
                )
            }

            val wallLenMm = RoomGeometry.wallLengthMm(room, wallIndex).roundToInt()
            var editingElement by remember { mutableStateOf<WallElement?>(null) }

            wallElements.forEach { elem ->
                val leftMm = elem.offsetFromStartMm.coerceAtLeast(0)
                val rightMm = (wallLenMm - elem.offsetFromStartMm - elem.widthMm).coerceAtLeast(0)
                Surface(
                    tonalElevation = 2.dp,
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
                            Text(
                                text = elem.label.ifBlank { stringResource(elem.type.labelRes()) },
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(
                                    R.string.room_element_summary,
                                    RoomGeometry.formatLength(elem.widthMm.toDouble(), displayUnit),
                                    RoomGeometry.formatLength(elem.heightMm.toDouble(), displayUnit),
                                    "← ${RoomGeometry.formatLength(leftMm.toDouble(), displayUnit)} | ${RoomGeometry.formatLength(rightMm.toDouble(), displayUnit)} →"
                                ).let { summary ->
                                    if (elem.elevationMm > 0) {
                                        stringResource(
                                            R.string.room_element_summary_sill,
                                            summary,
                                            RoomGeometry.formatLength(elem.elevationMm.toDouble(), displayUnit)
                                        )
                                    } else {
                                        summary
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { editingElement = elem },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(FotometrIcons.Edit, contentDescription = stringResource(R.string.room_element_move_cd))
                        }
                        IconButton(
                            onClick = {
                                onUpdateRoom(room.copy(wallElements = room.wallElements.filterNot { it.id == elem.id }))
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(FotometrIcons.Delete, contentDescription = stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            editingElement?.let { elem ->
                MoveWallElementDialog(
                    element = elem,
                    wallLengthMm = wallLenMm,
                    otherElementsOnWall = room.wallElements.filter { it.id != elem.id },
                    onDismiss = { editingElement = null },
                    onConfirm = { updatedElem ->
                        onUpdateRoom(
                            room.copy(
                                wallElements = room.wallElements.map { if (it.id == updatedElem.id) updatedElem else it }
                            )
                        )
                        editingElement = null
                    }
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Dialog for moving/resizing an existing wall element with live two-way sync between
 * distance from the left corner and distance from the right corner (in mm).
 */
@Composable
private fun MoveWallElementDialog(
    element: WallElement,
    wallLengthMm: Int,
    otherElementsOnWall: List<WallElement>,
    onDismiss: () -> Unit,
    onConfirm: (WallElement) -> Unit
) {
    var widthText by remember(element.id) { mutableStateOf(element.widthMm.toString()) }
    var leftText by remember(element.id) { mutableStateOf(element.offsetFromStartMm.toString()) }
    val initialRight = (wallLengthMm - element.offsetFromStartMm - element.widthMm).coerceAtLeast(0)
    var rightText by remember(element.id) { mutableStateOf(initialRight.toString()) }
    var overlapError by remember { mutableStateOf<String?>(null) }
    val overlapMessage = stringResource(R.string.room_element_overlap)

    val currentW = (widthText.toIntOrNull() ?: element.widthMm).coerceIn(50, max(50, wallLengthMm))
    val maxOff = max(0, wallLengthMm - currentW)
    val currentLeft = (leftText.toIntOrNull() ?: 0).coerceIn(0, maxOff)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    R.string.room_element_move_title,
                    element.label.ifBlank { stringResource(element.type.labelRes()) }
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = leftText,
                        onValueChange = { raw ->
                            val digits = raw.filter(Char::isDigit)
                            leftText = digits
                            overlapError = null
                            val l = digits.toIntOrNull()
                            if (l != null) {
                                rightText = (wallLengthMm - l - currentW).coerceAtLeast(0).toString()
                            }
                        },
                        label = { Text(stringResource(R.string.room_from_left_corner_mm)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = rightText,
                        onValueChange = { raw ->
                            val digits = raw.filter(Char::isDigit)
                            rightText = digits
                            overlapError = null
                            val r = digits.toIntOrNull()
                            if (r != null) {
                                leftText = (wallLengthMm - r - currentW).coerceAtLeast(0).toString()
                            }
                        },
                        label = { Text(stringResource(R.string.room_from_right_corner_mm)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = widthText,
                    onValueChange = { raw ->
                        val digits = raw.filter(Char::isDigit)
                        widthText = digits
                        overlapError = null
                        val w = digits.toIntOrNull()
                        val l = leftText.toIntOrNull()
                        if (w != null && l != null) {
                            rightText = (wallLengthMm - l - w).coerceAtLeast(0).toString()
                        }
                    },
                    label = { Text(stringResource(R.string.room_width_mm)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (maxOff > 0) {
                    Text(
                        text = stringResource(R.string.room_position_status, currentLeft, max(0, maxOff - currentLeft)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = currentLeft.toFloat(),
                        onValueChange = { v ->
                            val snapped = ((v / 10f).roundToInt() * 10).coerceIn(0, maxOff)
                            leftText = snapped.toString()
                            rightText = max(0, maxOff - snapped).toString()
                            overlapError = null
                        },
                        valueRange = 0f..maxOff.toFloat(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                overlapError?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val w = (widthText.toIntOrNull() ?: element.widthMm).coerceIn(50, max(50, wallLengthMm))
                    val off = (leftText.toIntOrNull() ?: element.offsetFromStartMm).coerceIn(0, max(0, wallLengthMm - w))
                    if (RoomGeometry.hasWallElementOverlap(otherElementsOnWall, element.wallIndex, off, w)) {
                        overlapError = overlapMessage
                        return@TextButton
                    }
                    onConfirm(element.copy(offsetFromStartMm = off, widthMm = w))
                }
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun AddWallElementForm(
    wallIndex: Int,
    wallLengthMm: Int,
    existingWallElements: List<WallElement>,
    onAdd: (WallElement) -> Unit
) {
    var type by remember { mutableStateOf(WallElementType.DOOR) }
    var customLabel by remember { mutableStateOf("") }
    var offsetMm by remember { mutableStateOf("500") }
    var widthMm by remember { mutableStateOf("800") }
    var heightMm by remember { mutableStateOf("1970") }
    var customDoorWidth by remember { mutableStateOf(false) }
    var customDoorHeight by remember { mutableStateOf(false) }
    var elevationMm by remember { mutableStateOf("0") }
    var depthMm by remember { mutableStateOf("0") }
    // Layman-friendly door controls: openMode ("inward" / "outward" / "sliding") + hingeRight (false = Vlevo, true = Vpravo)
    var doorOpenMode by remember { mutableStateOf("inward") }
    var doorHingeRight by remember { mutableStateOf(false) }
    var overlapError by remember { mutableStateOf<String?>(null) }
    val overlapMessage = stringResource(R.string.room_element_overlap)

    fun currentDoorSwing(): DoorSwing = when (doorOpenMode) {
        "sliding" -> DoorSwing.SLIDING
        "outward" -> if (doorHingeRight) DoorSwing.OUTWARD_RIGHT else DoorSwing.OUTWARD_LEFT
        else -> if (doorHingeRight) DoorSwing.INWARD_RIGHT else DoorSwing.INWARD_LEFT
    }

    fun applyTypeDefaults(newType: WallElementType) {
        type = newType
        when (newType) {
            WallElementType.DOOR -> {
                widthMm = "800"; heightMm = "1970"; elevationMm = "0"; depthMm = "0"
                customDoorWidth = false; customDoorHeight = false
            }
            WallElementType.WINDOW -> {
                widthMm = "1200"; heightMm = "1400"; elevationMm = "900"; depthMm = "0"
            }
            WallElementType.RADIATOR -> {
                widthMm = "1000"; heightMm = "600"; elevationMm = "150"; depthMm = "120"
            }
            WallElementType.NICHE -> {
                widthMm = "1000"; heightMm = "2200"; elevationMm = "0"; depthMm = "400"
            }
            WallElementType.CUSTOM -> {
                widthMm = "600"; heightMm = "600"; elevationMm = "1000"; depthMm = "100"
            }
        }
    }

    Surface(
        tonalElevation = 4.dp,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                WallElementType.entries.forEach { t ->
                    FilterChip(
                        selected = type == t,
                        onClick = { applyTypeDefaults(t) },
                        label = { Text(stringResource(t.labelRes())) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            if (type == WallElementType.DOOR) {
                Text(stringResource(R.string.room_door_width_cm), style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(600 to "60", 700 to "70", 800 to "80", 900 to "90").forEach { (mm, label) ->
                        FilterChip(
                            selected = !customDoorWidth && widthMm.toIntOrNull() == mm,
                            onClick = {
                                customDoorWidth = false
                                widthMm = mm.toString()
                            },
                            label = { Text(label) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                    FilterChip(
                        selected = customDoorWidth,
                        onClick = { customDoorWidth = true },
                        label = { Text(stringResource(R.string.room_custom)) },
                        modifier = Modifier.height(48.dp)
                    )
                }

                Text(stringResource(R.string.room_door_height_cm), style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(1970 to stringResource(R.string.room_door_height_197), 2100 to stringResource(R.string.room_door_height_210)).forEach { (mm, label) ->
                        FilterChip(
                            selected = !customDoorHeight && heightMm.toIntOrNull() == mm,
                            onClick = {
                                customDoorHeight = false
                                heightMm = mm.toString()
                            },
                            label = { Text(label) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                    FilterChip(
                        selected = customDoorHeight,
                        onClick = { customDoorHeight = true },
                        label = { Text(stringResource(R.string.room_custom)) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            if (type == WallElementType.CUSTOM) {
                OutlinedTextField(
                    value = customLabel,
                    onValueChange = { customLabel = it },
                    label = { Text(stringResource(R.string.room_element_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = offsetMm,
                    onValueChange = { offsetMm = it.filter(Char::isDigit) },
                    label = { Text(stringResource(if (type == WallElementType.DOOR) R.string.room_wall_point_mm else R.string.room_from_corner_mm)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                if (type != WallElementType.DOOR || customDoorWidth) {
                    OutlinedTextField(
                        value = widthMm,
                        onValueChange = { widthMm = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.room_width_mm)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Visual thumb slider along the existing wall length
            val currentW = (widthMm.toIntOrNull() ?: 800).coerceIn(50, max(50, wallLengthMm))
            val sliderMax = if (type == WallElementType.DOOR) max(0, wallLengthMm) else max(0, wallLengthMm - currentW)
            val currentOff = (offsetMm.toIntOrNull() ?: 0).coerceIn(0, sliderMax)
            if (sliderMax > 0) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (type == WallElementType.DOOR) {
                            stringResource(R.string.room_wall_point_status, currentOff, wallLengthMm)
                        } else {
                            stringResource(R.string.room_position_status, currentOff, max(0, sliderMax - currentOff))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = currentOff.toFloat(),
                        onValueChange = { v ->
                            val snapped = ((v / 10f).roundToInt() * 10).coerceIn(0, sliderMax)
                            offsetMm = snapped.toString()
                        },
                        valueRange = 0f..sliderMax.toFloat(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (type != WallElementType.DOOR || customDoorHeight) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = heightMm,
                        onValueChange = { heightMm = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.room_height_mm)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (type != WallElementType.DOOR) {
                        OutlinedTextField(
                            value = elevationMm,
                            onValueChange = { elevationMm = it.filter(Char::isDigit) },
                            label = { Text(stringResource(R.string.room_from_floor_mm)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (type == WallElementType.NICHE || type == WallElementType.RADIATOR) {
                OutlinedTextField(
                    value = depthMm,
                    onValueChange = { depthMm = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.room_depth_mm)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (type == WallElementType.DOOR) {
                Text(stringResource(R.string.room_door_opening), style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "inward" to stringResource(R.string.room_door_inward),
                        "outward" to stringResource(R.string.room_door_outward),
                        "sliding" to stringResource(R.string.room_door_sliding)
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = doorOpenMode == key,
                            onClick = { doorOpenMode = key },
                            label = { Text(label) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        )
                    }
                }

                if (doorOpenMode != "sliding") {
                    Text(stringResource(R.string.room_hinges_side), style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !doorHingeRight,
                            onClick = { doorHingeRight = false },
                            label = { Text(stringResource(R.string.room_hinges_left)) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        )
                        FilterChip(
                            selected = doorHingeRight,
                            onClick = { doorHingeRight = true },
                            label = { Text(stringResource(R.string.room_hinges_right)) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        )
                    }
                }

                overlapError?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                // 1-tap place door to Left or Right of the chosen wall point!
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val w = (widthMm.toIntOrNull() ?: 800).coerceIn(50, max(50, wallLengthMm))
                            val anchor = (offsetMm.toIntOrNull() ?: 0).coerceIn(0, wallLengthMm)
                            val off = (anchor - w).coerceIn(0, max(0, wallLengthMm - w))
                            if (RoomGeometry.hasWallElementOverlap(existingWallElements, wallIndex, off, w)) {
                                overlapError = overlapMessage
                                return@Button
                            }
                            overlapError = null
                            val h = (heightMm.toIntOrNull() ?: 1970).coerceIn(50, 5000)
                            onAdd(
                                WallElement(
                                    wallIndex = wallIndex,
                                    type = WallElementType.DOOR,
                                    offsetFromStartMm = off,
                                    widthMm = w,
                                    heightMm = h,
                                    elevationMm = 0,
                                    depthMm = 0,
                                    doorSwing = currentDoorSwing()
                                )
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text(stringResource(R.string.room_place_left), maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            val w = (widthMm.toIntOrNull() ?: 800).coerceIn(50, max(50, wallLengthMm))
                            val anchor = (offsetMm.toIntOrNull() ?: 0).coerceIn(0, wallLengthMm)
                            val off = anchor.coerceIn(0, max(0, wallLengthMm - w))
                            if (RoomGeometry.hasWallElementOverlap(existingWallElements, wallIndex, off, w)) {
                                overlapError = overlapMessage
                                return@Button
                            }
                            overlapError = null
                            val h = (heightMm.toIntOrNull() ?: 1970).coerceIn(50, 5000)
                            onAdd(
                                WallElement(
                                    wallIndex = wallIndex,
                                    type = WallElementType.DOOR,
                                    offsetFromStartMm = off,
                                    widthMm = w,
                                    heightMm = h,
                                    elevationMm = 0,
                                    depthMm = 0,
                                    doorSwing = currentDoorSwing()
                                )
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text(stringResource(R.string.room_place_right), maxLines = 1, softWrap = false)
                    }
                }
            } else {
                overlapError?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Button(
                    onClick = {
                        val w = (widthMm.toIntOrNull() ?: 800).coerceIn(50, max(50, wallLengthMm))
                        val off = (offsetMm.toIntOrNull() ?: 0).coerceIn(0, max(0, wallLengthMm - w))
                        if (RoomGeometry.hasWallElementOverlap(existingWallElements, wallIndex, off, w)) {
                            overlapError = overlapMessage
                            return@Button
                        }
                        overlapError = null
                        val h = (heightMm.toIntOrNull() ?: 1400).coerceIn(50, 5000)
                        val elev = (elevationMm.toIntOrNull() ?: 0).coerceIn(0, 4000)
                        val d = (depthMm.toIntOrNull() ?: 0).coerceIn(0, 2000)
                        onAdd(
                            WallElement(
                                wallIndex = wallIndex,
                                type = type,
                                label = customLabel.trim(),
                                offsetFromStartMm = off,
                                widthMm = w,
                                heightMm = h,
                                elevationMm = elev,
                                depthMm = d,
                                doorSwing = currentDoorSwing()
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(stringResource(R.string.room_add_to_wall))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CeilingHeightSheet(
    currentHeightMm: Int,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit
) {
    var heightMmText by remember(currentHeightMm) { mutableStateOf(currentHeightMm.toString()) }
    val presets = listOf(2500 to "2,50 m", 2600 to "2,60 m", 2700 to "2,70 m", 3000 to "3,00 m")

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.room_ceiling_title), style = MaterialTheme.typography.titleLarge)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { (mm, label) ->
                    FilterChip(
                        selected = heightMmText.toIntOrNull() == mm,
                        onClick = { heightMmText = mm.toString() },
                        label = { Text(label) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    )
                }
            }
            OutlinedTextField(
                value = heightMmText,
                onValueChange = { heightMmText = it.filter(Char::isDigit) },
                label = { Text(stringResource(R.string.room_ceiling_exact_mm)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    val mm = (heightMmText.toIntOrNull() ?: currentHeightMm).coerceIn(1200, 10000)
                    onSave(mm)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(stringResource(R.string.room_ceiling_save))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PillarEditSheet(
    existing: InteriorElement?,
    defaultCenter: Point2D,
    onDismiss: () -> Unit,
    onSave: (InteriorElement) -> Unit,
    onDelete: (() -> Unit)?
) {
    val defaultPillarLabel = stringResource(R.string.default_pillar_label)
    var label by remember(existing) { mutableStateOf(existing?.label ?: defaultPillarLabel) }
    var shape by remember(existing) { mutableStateOf(existing?.shape ?: PillarShape.RECTANGULAR) }
    var widthMm by remember(existing) { mutableStateOf((existing?.widthMm ?: 300).toString()) }
    var depthMm by remember(existing) { mutableStateOf((existing?.depthMm ?: 300).toString()) }
    var rotationDeg by remember(existing) { mutableFloatStateOf((existing?.rotationDeg ?: 0.0).toFloat()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(if (existing == null) R.string.room_pillar_add_title else R.string.room_pillar_edit_title),
                style = MaterialTheme.typography.titleLarge
            )
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text(stringResource(R.string.room_pillar_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillarShape.entries.forEach { s ->
                    FilterChip(
                        selected = shape == s,
                        onClick = { shape = s },
                        label = { Text(stringResource(s.labelRes())) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = widthMm,
                    onValueChange = { widthMm = it.filter(Char::isDigit) },
                    label = { Text(stringResource(if (shape == PillarShape.CIRCULAR) R.string.room_diameter_mm else R.string.room_width_mm)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                if (shape == PillarShape.RECTANGULAR) {
                    OutlinedTextField(
                        value = depthMm,
                        onValueChange = { depthMm = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.room_depth_mm)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (shape == PillarShape.RECTANGULAR) {
                Text(stringResource(R.string.room_rotation, rotationDeg.roundToInt()), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0f, 45f, 90f, 135f).forEach { deg ->
                        FilterChip(
                            selected = kotlin.math.abs(rotationDeg - deg) < 2f,
                            onClick = { rotationDeg = deg },
                            label = { Text("${deg.toInt()}°") },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        )
                    }
                }
                Slider(
                    value = rotationDeg,
                    onValueChange = { rotationDeg = ((it / 5f).roundToInt() * 5f).coerceIn(0f, 180f) },
                    valueRange = 0f..180f,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(
                onClick = {
                    val w = (widthMm.toIntOrNull() ?: 300).coerceIn(50, 3000)
                    val d = if (shape == PillarShape.CIRCULAR) w else (depthMm.toIntOrNull() ?: 300).coerceIn(50, 3000)
                    val rot = if (shape == PillarShape.CIRCULAR) 0.0 else rotationDeg.toDouble()
                    onSave(
                        existing?.copy(label = label.ifBlank { defaultPillarLabel }, shape = shape, widthMm = w, depthMm = d, rotationDeg = rot)
                            ?: InteriorElement(
                                label = label.ifBlank { defaultPillarLabel },
                                shape = shape,
                                center = defaultCenter,
                                widthMm = w,
                                depthMm = d,
                                rotationDeg = rot
                            )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(stringResource(if (existing == null) R.string.room_pillar_add else R.string.room_save_changes))
            }
            if (onDelete != null) {
                OutlinedButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(stringResource(R.string.room_pillar_delete), color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private data class CanvasViewTransform(
    val scale: Float,
    val centerWorldX: Float,
    val centerWorldY: Float,
    val screenCenterX: Float,
    val screenCenterY: Float,
    val rotationDeg: Float
) {
    private val rad = Math.toRadians(rotationDeg.toDouble())
    private val cosR = cos(rad).toFloat()
    private val sinR = sin(rad).toFloat()

    fun worldToScreen(p: Point2D): Offset {
        val dx = (p.xMm.toFloat() - centerWorldX) * scale
        val dy = (p.yMm.toFloat() - centerWorldY) * scale
        val rx = dx * cosR - dy * sinR
        val ry = dx * sinR + dy * cosR
        return Offset(screenCenterX + rx, screenCenterY + ry)
    }

    fun worldDirToScreen(ux: Double, uy: Double): Offset {
        val rx = (ux * cosR - uy * sinR).toFloat()
        val ry = (ux * sinR + uy * cosR).toFloat()
        return Offset(rx, ry)
    }

    fun screenDeltaToWorld(delta: Offset): Point2D {
        // Inverse rotate by -rotationDeg and divide by scale
        val wx = (delta.x * cosR + delta.y * sinR) / scale
        val wy = (-delta.x * sinR + delta.y * cosR) / scale
        return Point2D(wx.toDouble(), wy.toDouble())
    }
}

private fun pointToSegmentDistance(p: Offset, a: Offset, b: Offset): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val lenSq = dx * dx + dy * dy
    if (lenSq < 1e-4f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
    val projX = a.x + t * dx
    val projY = a.y + t * dy
    return hypot(p.x - projX, p.y - projY)
}
