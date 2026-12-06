package cz.fotometr.app.ui.room

import android.graphics.Paint
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material.icons.filled.ViewInAr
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    onUpdateRoom: (Room) -> Unit,
    onDeleteRoom: () -> Unit,
    onBack: () -> Unit
) {
    var is3DMode by remember { mutableStateOf(false) }
    var predictiveSnapEnabled by remember { mutableStateOf(true) }
    var activeVertexSnap by remember { mutableStateOf<VertexSnapResult?>(null) }
    val undoStack = remember { mutableStateListOf<Room>() }

    var viewRotationDeg by remember { mutableFloatStateOf(0f) }
    var viewZoom by remember { mutableFloatStateOf(1f) }

    var selectedWallIndex by remember { mutableStateOf<Int?>(null) }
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

    val displayedRoom = dragDraftRoom ?: room
    val latestRoom by rememberUpdatedState(room)
    val latestOnUpdateRoom by rememberUpdatedState(onUpdateRoom)
    val latestPredictiveSnap by rememberUpdatedState(predictiveSnapEnabled)

    fun commitRoomEdit(updated: Room) {
        if (updated != latestRoom) {
            if (undoStack.size >= 30) undoStack.removeAt(0)
            undoStack.add(latestRoom)
            latestOnUpdateRoom(updated)
        }
    }

    val density = LocalDensity.current
    val hitRadiusPx = with(density) { 32.dp.toPx() }

    val areaSqM = remember(displayedRoom) { RoomGeometry.netFloorAreaSqM(displayedRoom) }
    val perimeterMm = remember(displayedRoom) { RoomGeometry.perimeterMm(displayedRoom) }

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
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět")
                    }
                },
                title = {
                    Column {
                        Text(room.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${RoomGeometry.formatArea(areaSqM)}  •  Strop ${RoomGeometry.formatLength(room.ceilingHeightMm.toDouble(), displayUnit)}  •  Obvod ${RoomGeometry.formatLength(perimeterMm, displayUnit)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Zpět (Undo)")
                        }
                    }
                    FilterChip(
                        selected = is3DMode,
                        onClick = { is3DMode = !is3DMode },
                        label = { Text(if (is3DMode) "2D" else "3D") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.ViewInAr,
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
                            Icons.Default.Delete,
                            contentDescription = "Smazat místnost",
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
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(20.dp))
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
                            Icon(Icons.Default.Height, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.height(2.dp))
                            Text("Strop", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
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
                            Icon(Icons.Default.ViewColumn, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.height(2.dp))
                            Text("Sloup", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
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
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.height(2.dp))
                            Text("Hotovo", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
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
            } else {
            val primaryColor = MaterialTheme.colorScheme.primary
            val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
            val wallColor = MaterialTheme.colorScheme.onBackground
            val floorFill = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            val surfaceColor = MaterialTheme.colorScheme.surface
            val onSurfaceColor = MaterialTheme.colorScheme.onSurface
            val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
            val outlineColor = MaterialTheme.colorScheme.outline

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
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
                                    dragRawElementOffsetMm = nextOff
                                    val updatedElems = draft.wallElements.map { e ->
                                        if (e.id == draggingElementId) e.copy(offsetFromStartMm = nextOff.roundToInt()) else e
                                    }
                                    dragDraftRoom = draft.copy(wallElements = updatedElems)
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
                val activeRoom = displayedRoom
                val transform = frozenTransform ?: computeTransform(canvasSize, activeRoom)
                val scale = transform.scale
                fun toScreen(p: Point2D) = transform.worldToScreen(p)
                fun screenDir(worldDirX: Double, worldDirY: Double): Offset = transform.worldDirToScreen(worldDirX, worldDirY)

                val n = activeRoom.vertices.size
                if (n < 3) return@Canvas

                // 1. Floor polygon fill
                val floorPath = Path().apply {
                    val first = toScreen(activeRoom.vertices[0])
                    moveTo(first.x, first.y)
                    for (i in 1 until n) {
                        val pt = toScreen(activeRoom.vertices[i])
                        lineTo(pt.x, pt.y)
                    }
                    close()
                }
                drawPath(floorPath, color = floorFill)

                val dimTextSizePx = 14.sp.toPx()
                val elemTextSizePx = 12.sp.toPx()
                val dimTextPaint = Paint().apply {
                    isAntiAlias = true
                    color = onSurfaceColor.toArgb()
                    textSize = dimTextSizePx
                    textAlign = Paint.Align.CENTER
                    isFakeBoldText = true
                }
                val elemTextPaint = Paint().apply {
                    isAntiAlias = true
                    color = onSurfaceVariantColor.toArgb()
                    textSize = elemTextSizePx
                    textAlign = Paint.Align.CENTER
                    isFakeBoldText = true
                }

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
                    val normal = RoomGeometry.outwardNormal(activeRoom.vertices, i)
                    val thicknessPx = max(6f, activeRoom.thicknessForWall(i) * scale)
                    val isSelected = selectedWallIndex == i

                    drawLine(
                        color = if (isSelected) primaryColor else wallColor,
                        start = sa,
                        end = sb,
                        strokeWidth = thicknessPx,
                        cap = StrokeCap.Square
                    )

                    // Draw wall elements on this wall
                    activeRoom.wallElements.filter { it.wallIndex == i }.forEach { elem ->
                        val p1 = Point2D(a.xMm + ux * elem.offsetFromStartMm, a.yMm + uy * elem.offsetFromStartMm)
                        val p2 = Point2D(
                            a.xMm + ux * (elem.offsetFromStartMm + elem.widthMm),
                            a.yMm + uy * (elem.offsetFromStartMm + elem.widthMm)
                        )
                        val sp1 = toScreen(p1)
                        val sp2 = toScreen(p2)
                        when (elem.type) {
                            WallElementType.DOOR -> {
                                // Clear opening + green door swing arc
                                drawLine(color = surfaceColor, start = sp1, end = sp2, strokeWidth = thicknessPx + 2f)
                                val doorColor = Color(0xFF059669)
                                val inward = elem.doorSwing == DoorSwing.INWARD_LEFT || elem.doorSwing == DoorSwing.INWARD_RIGHT
                                val swingDir = if (inward) -1.0 else 1.0
                                val leafEnd = Point2D(
                                    p1.xMm + normal.xMm * swingDir * elem.widthMm,
                                    p1.yMm + normal.yMm * swingDir * elem.widthMm
                                )
                                drawLine(color = doorColor, start = sp1, end = toScreen(leafEnd), strokeWidth = 4f)
                                val radiusPx = elem.widthMm * scale
                                val sLeaf = toScreen(leafEnd)
                                val startAngle = Math.toDegrees(atan2((sp2.y - sp1.y).toDouble(), (sp2.x - sp1.x).toDouble())).toFloat()
                                val leafAngle = Math.toDegrees(atan2((sLeaf.y - sp1.y).toDouble(), (sLeaf.x - sp1.x).toDouble())).toFloat()
                                var sweep = leafAngle - startAngle
                                while (sweep > 180f) sweep -= 360f
                                while (sweep < -180f) sweep += 360f
                                drawArc(
                                    color = doorColor.copy(alpha = 0.7f),
                                    startAngle = startAngle,
                                    sweepAngle = sweep,
                                    useCenter = false,
                                    topLeft = Offset(sp1.x - radiusPx, sp1.y - radiusPx),
                                    size = Size(radiusPx * 2f, radiusPx * 2f),
                                    style = Stroke(width = 3f)
                                )
                            }
                            WallElementType.WINDOW -> {
                                drawLine(color = surfaceColor, start = sp1, end = sp2, strokeWidth = thicknessPx + 2f)
                                drawLine(color = Color(0xFF0284C7), start = sp1, end = sp2, strokeWidth = 6f)
                            }
                            WallElementType.RADIATOR -> {
                                drawLine(color = Color(0xFFD97706), start = sp1, end = sp2, strokeWidth = 10f)
                            }
                            WallElementType.NICHE -> {
                                val d = max(100, elem.depthMm)
                                val n1 = toScreen(Point2D(p1.xMm + normal.xMm * d, p1.yMm + normal.yMm * d))
                                val n2 = toScreen(Point2D(p2.xMm + normal.xMm * d, p2.yMm + normal.yMm * d))
                                val path = Path().apply {
                                    moveTo(sp1.x, sp1.y)
                                    lineTo(n1.x, n1.y)
                                    lineTo(n2.x, n2.y)
                                    lineTo(sp2.x, sp2.y)
                                }
                                drawPath(path, color = Color(0xFF7C3AED), style = Stroke(width = 4f))
                            }
                            WallElementType.CUSTOM -> {
                                drawLine(color = Color(0xFF9333EA), start = sp1, end = sp2, strokeWidth = 8f)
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
                    val label = RoomGeometry.formatLength(wallLen, displayUnit)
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
                        val pillarPath = Path().apply {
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
                    val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                    snap.guideLines.forEach { (gA, gB) ->
                        drawLine(
                            color = Color(0xFF00C2A8),
                            start = toScreen(gA),
                            end = toScreen(gB),
                            strokeWidth = 2.dp.toPx(),
                            pathEffect = dash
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

            // Predictive Snap toggle chip (top-left, 48dp touch height)
            FilterChip(
                selected = predictiveSnapEnabled,
                onClick = { predictiveSnapEnabled = !predictiveSnapEnabled },
                label = { Text(if (predictiveSnapEnabled) "Snap 90°: ZAP" else "Snap 90°: VYP") },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .height(48.dp)
            )

            // Reset rotation/zoom button when rotated or zoomed
            if (kotlin.math.abs(viewRotationDeg) > 1f || kotlin.math.abs(viewZoom - 1f) > 0.05f) {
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
                    Icon(Icons.Default.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reset")
                }
            }

            // Helpful bottom hint pill
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp, start = 16.dp, end = 16.dp)
            ) {
                Text(
                    text = "Klepni na stěnu • Táhni rohy/prvky • 2 prsty otočení",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
            }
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
                title = { Text("Roh #${vIdx + 1}") },
                text = { Text("Roh můžeš na plátně přímo přetáhnout prstem, nebo ho smazat.") },
                confirmButton = {
                    if (room.vertices.size > 3) {
                        TextButton(
                            onClick = {
                                val newVerts = room.vertices.toMutableList().apply { removeAt(vIdx) }
                                // Drop elements on removed/shifted wall indices safely
                                val newElems = room.wallElements.filter { it.wallIndex < newVerts.size }
                                commitRoomEdit(room.copy(vertices = newVerts, wallElements = newElems))
                                selectedVertexIndex = null
                            }
                        ) {
                            Text("Smazat roh", color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { selectedVertexIndex = null }) {
                        Text("Zavřít")
                    }
                }
            )
        }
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
            title = { Text("Smazat místnost?") },
            text = { Text("Opravdu chceš smazat místnost „${room.name}“?") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteRoom()
                }) {
                    Text("Smazat", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Zrušit") }
            }
        )
    }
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
                text = "Stěna #${wallIndex + 1} (${RoomGeometry.formatLength(wallLenMm.toDouble(), displayUnit)})",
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
                    label = { Text("Délka (mm)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val newLen = lengthMmInput.toIntOrNull()?.coerceIn(100, 50000) ?: return@Button
                        onUpdateRoom(RoomGeometry.updateWallLength(room, wallIndex, newLen.toDouble()))
                    },
                    modifier = Modifier.height(52.dp)
                ) {
                    Text("Použít")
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
                    label = { Text("Tloušťka zdiva (mm)") },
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
                    label = { Text("Příčka 150") },
                    modifier = Modifier.height(48.dp)
                )
                FilterChip(
                    selected = room.thicknessForWall(wallIndex) == 300,
                    onClick = {
                        thicknessMmInput = "300"
                        onUpdateRoom(room.copy(wallThicknessMm = room.wallThicknessMm + (wallIndex to 300)))
                    },
                    label = { Text("Nosná 300") },
                    modifier = Modifier.height(48.dp)
                )
            }

            // Split wall to add a new corner
            OutlinedButton(
                onClick = {
                    val a = room.vertices[wallIndex]
                    val b = room.vertices[(wallIndex + 1) % room.vertices.size]
                    val mid = Point2D((a.xMm + b.xMm) / 2.0, (a.yMm + b.yMm) / 2.0)
                    val newVerts = room.vertices.toMutableList().apply { add(wallIndex + 1, mid) }
                    val shiftedElems = room.wallElements.map { e ->
                        if (e.wallIndex > wallIndex) e.copy(wallIndex = e.wallIndex + 1) else e
                    }
                    onUpdateRoom(room.copy(vertices = newVerts, wallElements = shiftedElems))
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Rozdělit stěnu (přidat roh uprostřed)")
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Prvky na stěně (${wallElements.size})", style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(
                    onClick = { showAddElement = !showAddElement },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Přidat prvek")
                }
            }

            if (showAddElement) {
                AddWallElementForm(
                    wallIndex = wallIndex,
                    wallLengthMm = wallLenMm,
                    onAdd = { elem ->
                        onUpdateRoom(room.copy(wallElements = room.wallElements + elem))
                        showAddElement = false
                    }
                )
            }

            wallElements.forEach { elem ->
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
                                text = elem.label.ifBlank { elem.type.labelCs },
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Šířka ${RoomGeometry.formatLength(elem.widthMm.toDouble(), displayUnit)} × Výška ${RoomGeometry.formatLength(elem.heightMm.toDouble(), displayUnit)} • Od rohu ${RoomGeometry.formatLength(elem.offsetFromStartMm.toDouble(), displayUnit)}" +
                                    if (elem.elevationMm > 0) " • Parapet ${RoomGeometry.formatLength(elem.elevationMm.toDouble(), displayUnit)}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                onUpdateRoom(room.copy(wallElements = room.wallElements.filterNot { it.id == elem.id }))
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Smazat", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun AddWallElementForm(
    wallIndex: Int,
    wallLengthMm: Int,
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
    var doorSwing by remember { mutableStateOf(DoorSwing.INWARD_LEFT) }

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
                        label = { Text(t.labelCs) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            if (type == WallElementType.DOOR) {
                Text("Šířka dveří (cm)", style = MaterialTheme.typography.labelMedium)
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
                        label = { Text("Vlastní") },
                        modifier = Modifier.height(48.dp)
                    )
                }

                Text("Výška dveří (cm)", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(1970 to "197 (starší)", 2100 to "210 (novější)").forEach { (mm, label) ->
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
                        label = { Text("Vlastní") },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            if (type == WallElementType.CUSTOM) {
                OutlinedTextField(
                    value = customLabel,
                    onValueChange = { customLabel = it },
                    label = { Text("Název prvku (např. Rozvaděč)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = offsetMm,
                    onValueChange = { offsetMm = it.filter(Char::isDigit) },
                    label = { Text(if (type == WallElementType.DOOR) "Bod na stěně (mm)" else "Od rohu (mm)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                if (type != WallElementType.DOOR || customDoorWidth) {
                    OutlinedTextField(
                        value = widthMm,
                        onValueChange = { widthMm = it.filter(Char::isDigit) },
                        label = { Text("Šířka (mm)") },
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
                            "Bod na stěně: $currentOff mm od začátku (stěna $wallLengthMm mm)"
                        } else {
                            "Poloha po stěně: vlevo $currentOff mm  •  vpravo ${max(0, sliderMax - currentOff)} mm"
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
                        label = { Text("Výška (mm)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (type != WallElementType.DOOR) {
                        OutlinedTextField(
                            value = elevationMm,
                            onValueChange = { elevationMm = it.filter(Char::isDigit) },
                            label = { Text("Od podlahy (mm)") },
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
                    label = { Text("Hloubka (mm)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (type == WallElementType.DOOR) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(DoorSwing.INWARD_LEFT, DoorSwing.OUTWARD_LEFT, DoorSwing.SLIDING).forEach { s ->
                        FilterChip(
                            selected = doorSwing == s,
                            onClick = { doorSwing = s },
                            label = { Text(s.labelCs) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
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
                                    doorSwing = doorSwing
                                )
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text("← Vlevo od bodu", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            val w = (widthMm.toIntOrNull() ?: 800).coerceIn(50, max(50, wallLengthMm))
                            val anchor = (offsetMm.toIntOrNull() ?: 0).coerceIn(0, wallLengthMm)
                            val off = anchor.coerceIn(0, max(0, wallLengthMm - w))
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
                                    doorSwing = doorSwing
                                )
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text("Vpravo od bodu →", maxLines = 1, softWrap = false)
                    }
                }
            } else {
                Button(
                    onClick = {
                        val w = (widthMm.toIntOrNull() ?: 800).coerceIn(50, max(50, wallLengthMm))
                        val off = (offsetMm.toIntOrNull() ?: 0).coerceIn(0, max(0, wallLengthMm - w))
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
                                doorSwing = doorSwing
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Přidat na stěnu")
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
            Text("Výška stropu", style = MaterialTheme.typography.titleLarge)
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
                label = { Text("Přesná výška (mm)") },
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
                Text("Uložit výšku stropu")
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
    var label by remember(existing) { mutableStateOf(existing?.label ?: "Sloup") }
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
                text = if (existing == null) "Přidat sloup / prvek v prostoru" else "Upravit sloup",
                style = MaterialTheme.typography.titleLarge
            )
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Název") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillarShape.entries.forEach { s ->
                    FilterChip(
                        selected = shape == s,
                        onClick = { shape = s },
                        label = { Text(s.labelCs) },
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
                    label = { Text(if (shape == PillarShape.CIRCULAR) "Průměr (mm)" else "Šířka (mm)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                if (shape == PillarShape.RECTANGULAR) {
                    OutlinedTextField(
                        value = depthMm,
                        onValueChange = { depthMm = it.filter(Char::isDigit) },
                        label = { Text("Hloubka (mm)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (shape == PillarShape.RECTANGULAR) {
                Text("Otočení: ${rotationDeg.roundToInt()}°", style = MaterialTheme.typography.labelLarge)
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
                        existing?.copy(label = label.ifBlank { "Sloup" }, shape = shape, widthMm = w, depthMm = d, rotationDeg = rot)
                            ?: InteriorElement(
                                label = label.ifBlank { "Sloup" },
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
                Text(if (existing == null) "Přidat sloup" else "Uložit změny")
            }
            if (onDelete != null) {
                OutlinedButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Smazat sloup", color = MaterialTheme.colorScheme.error)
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
