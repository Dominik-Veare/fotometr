package cz.fotometr.app.ui.apartment

import android.graphics.Paint
import android.widget.Toast
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.filled.Straighten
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import cz.fotometr.app.ui.room.ManualRoomSheet
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApartmentEditorScreen(
    apartment: Apartment,
    displayUnit: DisplayUnit,
    onAddManualRoom: (Room) -> Unit,
    onStartArMeasure: () -> Unit,
    onOpenRoomEditor: (String) -> Unit,
    onUpdateRoomTransform: (roomId: String, offsetXMm: Double, offsetYMm: Double, rotationDeg: Double) -> Unit,
    onLinkSharedDoors: (roomAId: String, elemAId: String, roomBId: String, elemBId: String) -> Unit,
    onUnlinkSharedDoor: (roomId: String, elemId: String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var selectedRoomId by remember { mutableStateOf<String?>(null) }
    var showDimensions by remember { mutableStateOf(true) }
    var showManualSheet by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showSharedDoorsSheet by remember { mutableStateOf(false) }
    var snapStatusBanner by remember { mutableStateOf<String?>(null) }

    // Camera pan/zoom state (mm -> px)
    var userZoom by remember { mutableFloatStateOf(1f) }
    var userPanX by remember { mutableFloatStateOf(0f) }
    var userPanY by remember { mutableFloatStateOf(0f) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val selectedRoom = apartment.rooms.firstOrNull { it.id == selectedRoomId }
    val totalAreaSqM = remember(apartment.rooms) {
        apartment.rooms.sumOf { RoomGeometry.netFloorAreaSqM(it) }
    }

    fun computeBaseTransform(size: IntSize): Triple<Float, Float, Float> {
        if (size.width == 0 || size.height == 0 || apartment.rooms.isEmpty()) {
            return Triple(0.05f * userZoom, size.width / 2f + userPanX, size.height / 2f + userPanY)
        }
        val box = RoomGeometry.apartmentBoundingBox(apartment)
        val pad = 120f
        val availW = max(1f, size.width - pad * 2f)
        val availH = max(1f, size.height - pad * 2f)
        val baseScale = min(availW / max(1000.0, box.width).toFloat(), availH / max(1000.0, box.height).toFloat())
        val scale = (baseScale * userZoom).coerceIn(0.01f, 0.5f)
        val ox = size.width / 2f - box.centerX.toFloat() * scale + userPanX
        val oy = size.height / 2f - box.centerY.toFloat() * scale + userPanY
        return Triple(scale, ox, oy)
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
                        Text(apartment.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${apartment.rooms.size} místn.  •  ${RoomGeometry.formatArea(totalAreaSqM)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showDimensions = !showDimensions },
                        modifier = Modifier.size(48.dp)
                    ) {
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
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.CenterFocusStrong, contentDescription = "Vycentrovat")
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
                    // Contextual row when a room is selected
                    if (selectedRoom != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = selectedRoom.name,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f)
                            )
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
                            onClick = onStartArMeasure,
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
                            onClick = { showManualSheet = true },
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
                            onClick = { showExportSheet = true },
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
                        Text("Byt zatím nemá žádné místnosti", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Použij „AR měření“ dole pro zaměření místnosti kamerou, nebo „Ručně 2D“ pro rychlé zadání ze šablony.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                val primaryColor = MaterialTheme.colorScheme.primary
                val wallColor = MaterialTheme.colorScheme.onBackground
                val surfaceColor = MaterialTheme.colorScheme.surface
                val onSurfaceColor = MaterialTheme.colorScheme.onSurface
                val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
                val outlineColor = MaterialTheme.colorScheme.outline
                val selectedFill = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                val roomFill = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)

                val latestApartment by rememberUpdatedState(apartment)
                val latestSelectedRoomId by rememberUpdatedState(selectedRoomId)
                val latestOnUpdateTransform by rememberUpdatedState(onUpdateRoomTransform)
                val latestOnLinkDoors by rememberUpdatedState(onLinkSharedDoors)
                val latestOnOpenRoom by rememberUpdatedState(onOpenRoomEditor)

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { tapOffset ->
                                    val (scale, ox, oy) = computeBaseTransform(size)
                                    val worldX = (tapOffset.x - ox) / scale
                                    val worldY = (tapOffset.y - oy) / scale
                                    val tapped = latestApartment.rooms.lastOrNull { room ->
                                        pointInPolygon(Point2D(worldX.toDouble(), worldY.toDouble()), RoomGeometry.roomWorldVertices(room))
                                    }
                                    selectedRoomId = tapped?.id
                                },
                                onDoubleTap = { tapOffset ->
                                    val (scale, ox, oy) = computeBaseTransform(size)
                                    val worldX = (tapOffset.x - ox) / scale
                                    val worldY = (tapOffset.y - oy) / scale
                                    val tapped = latestApartment.rooms.lastOrNull { room ->
                                        pointInPolygon(Point2D(worldX.toDouble(), worldY.toDouble()), RoomGeometry.roomWorldVertices(room))
                                    }
                                    if (tapped != null) {
                                        latestOnOpenRoom(tapped.id)
                                    }
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, rotation ->
                                if (latestSelectedRoomId != null && kotlin.math.abs(rotation) > 0.25f) {
                                    val moving = latestApartment.rooms.firstOrNull { it.id == latestSelectedRoomId } ?: return@detectTransformGestures
                                    val newRot = ((moving.rotationDeg + rotation) % 360.0 + 360.0) % 360.0
                                    latestOnUpdateTransform(
                                        moving.id,
                                        moving.offsetXMm,
                                        moving.offsetYMm,
                                        newRot
                                    )
                                } else if (zoom != 1f) {
                                    userZoom = (userZoom * zoom).coerceIn(0.4f, 4f)
                                } else if (latestSelectedRoomId != null) {
                                    val moving = latestApartment.rooms.firstOrNull { it.id == latestSelectedRoomId } ?: return@detectTransformGestures
                                    val (scale, _, _) = computeBaseTransform(size)
                                    val candidate = moving.copy(
                                        offsetXMm = moving.offsetXMm + pan.x / scale,
                                        offsetYMm = moving.offsetYMm + pan.y / scale
                                    )
                                    val others = latestApartment.rooms.filterNot { it.id == moving.id }
                                    val snapped = RoomGeometry.snapRoomToApartment(candidate, others)
                                    latestOnUpdateTransform(
                                        moving.id,
                                        snapped.offsetXMm,
                                        snapped.offsetYMm,
                                        moving.rotationDeg
                                    )
                                    val dm = snapped.doorMatch
                                    if (dm != null) {
                                        val alreadyLinked = moving.wallElements.any {
                                            it.id == dm.movingElementId && it.linkedElementId == dm.targetElementId
                                        }
                                        if (!alreadyLinked) {
                                            latestOnLinkDoors(moving.id, dm.movingElementId, dm.targetRoomId, dm.targetElementId)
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
                    val (scale, ox, oy) = computeBaseTransform(canvasSize)
                    fun toScreen(p: Point2D) = Offset(p.xMm.toFloat() * scale + ox, p.yMm.toFloat() * scale + oy)

                    val roomNamePaint = Paint().apply {
                        isAntiAlias = true
                        color = onSurfaceColor.toArgb()
                        textSize = 14.sp.toPx()
                        textAlign = Paint.Align.CENTER
                        isFakeBoldText = true
                    }
                    val roomMetaPaint = Paint().apply {
                        isAntiAlias = true
                        color = onSurfaceVariantColor.toArgb()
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
                        drawPath(polyPath, color = if (isSelected) selectedFill else roomFill)

                        // Walls & elements
                        for (i in worldVerts.indices) {
                            val a = worldVerts[i]
                            val b = worldVerts[(i + 1) % worldVerts.size]
                            val sa = toScreen(a)
                            val sb = toScreen(b)
                            val wallLen = RoomGeometry.distanceMm(a, b)
                            if (wallLen < 1.0) continue

                            val thicknessPx = max(5f, room.thicknessForWall(i) * scale)
                            drawLine(
                                color = if (isSelected) primaryColor else wallColor,
                                start = sa,
                                end = sb,
                                strokeWidth = thicknessPx,
                                cap = StrokeCap.Square
                            )

                            val ux = (b.xMm - a.xMm) / wallLen
                            val uy = (b.yMm - a.yMm) / wallLen
                            val normal = RoomGeometry.outwardNormal(worldVerts, i)

                            room.wallElements.filter { it.wallIndex == i }.forEach { elem ->
                                if (elem.type == WallElementType.DOOR && elem.linkedElementId != null) {
                                    val pairKey = listOf(elem.id, elem.linkedElementId).sorted().joinToString(":")
                                    if (!drawnLinkedDoors.add(pairKey)) return@forEach
                                }
                                val p1 = Point2D(a.xMm + ux * elem.offsetFromStartMm, a.yMm + uy * elem.offsetFromStartMm)
                                val p2 = Point2D(
                                    a.xMm + ux * (elem.offsetFromStartMm + elem.widthMm),
                                    a.yMm + uy * (elem.offsetFromStartMm + elem.widthMm)
                                )
                                val sp1 = toScreen(p1)
                                val sp2 = toScreen(p2)
                                when (elem.type) {
                                    WallElementType.DOOR -> {
                                        drawLine(color = surfaceColor, start = sp1, end = sp2, strokeWidth = thicknessPx + 2f)
                                        val doorColor = Color(0xFF059669)
                                        val inward = elem.doorSwing == DoorSwing.INWARD_LEFT || elem.doorSwing == DoorSwing.INWARD_RIGHT
                                        val swingDir = if (inward) -1.0 else 1.0
                                        val leafEnd = Point2D(
                                            p1.xMm + normal.xMm * swingDir * elem.widthMm,
                                            p1.yMm + normal.yMm * swingDir * elem.widthMm
                                        )
                                        drawLine(color = doorColor, start = sp1, end = toScreen(leafEnd), strokeWidth = 3f)
                                        val rPx = elem.widthMm * scale
                                        val startDeg = Math.toDegrees(atan2(p2.yMm - p1.yMm, p2.xMm - p1.xMm)).toFloat()
                                        val leafDeg = Math.toDegrees(atan2(leafEnd.yMm - p1.yMm, leafEnd.xMm - p1.xMm)).toFloat()
                                        var sweep = leafDeg - startDeg
                                        while (sweep > 180f) sweep -= 360f
                                        while (sweep < -180f) sweep += 360f
                                        drawArc(
                                            color = doorColor.copy(alpha = 0.7f),
                                            startAngle = startDeg,
                                            sweepAngle = sweep,
                                            useCenter = false,
                                            topLeft = Offset(sp1.x - rPx, sp1.y - rPx),
                                            size = Size(rPx * 2f, rPx * 2f),
                                            style = Stroke(width = 2.5f)
                                        )
                                    }
                                    WallElementType.WINDOW -> {
                                        drawLine(color = surfaceColor, start = sp1, end = sp2, strokeWidth = thicknessPx + 2f)
                                        drawLine(color = Color(0xFF0284C7), start = sp1, end = sp2, strokeWidth = 5f)
                                    }
                                    WallElementType.RADIATOR -> {
                                        drawLine(color = Color(0xFFD97706), start = sp1, end = sp2, strokeWidth = 8f)
                                    }
                                    WallElementType.NICHE, WallElementType.CUSTOM -> {
                                        drawLine(color = Color(0xFF7C3AED), start = sp1, end = sp2, strokeWidth = 6f)
                                    }
                                }
                            }

                            if (showDimensions) {
                                val midX = (sa.x + sb.x) / 2f + normal.xMm.toFloat() * 18.dp.toPx()
                                val midY = (sa.y + sb.y) / 2f + normal.yMm.toFloat() * 18.dp.toPx()
                                val label = RoomGeometry.formatLength(wallLen, displayUnit)
                                val tw = dimPaint.measureText(label)
                                val pillW = tw + 12.dp.toPx()
                                val pillH = 22.dp.toPx()
                                drawRoundRect(
                                    color = surfaceColor.copy(alpha = 0.95f),
                                    topLeft = Offset(midX - pillW / 2f, midY - pillH / 2f),
                                    size = Size(pillW, pillH),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(pillH / 2f, pillH / 2f)
                                )
                                drawRoundRect(
                                    color = outlineColor,
                                    topLeft = Offset(midX - pillW / 2f, midY - pillH / 2f),
                                    size = Size(pillW, pillH),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(pillH / 2f, pillH / 2f),
                                    style = Stroke(width = 1.2.dp.toPx())
                                )
                                dimPaint.color = onSurfaceColor.toArgb()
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
                }

                // Door-to-door snap feedback banner
                snapStatusBanner?.let { banner ->
                    Surface(
                        color = Color(0xFF00796B),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = banner,
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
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
            onDismiss = { showExportSheet = false },
            onExportPdf = { paperSize, scaleOption ->
                showExportSheet = false
                try {
                    ExportShareHelper.exportAndSharePdf(context, apartment, paperSize, scaleOption, displayUnit)
                } catch (e: Exception) {
                    Toast.makeText(context, "Chyba při exportu PDF: ${e.message}", Toast.LENGTH_LONG).show()
                }
            },
            onExportDxf = { dxfUnit ->
                showExportSheet = false
                try {
                    ExportShareHelper.exportAndShareDxf(context, apartment, dxfUnit)
                } catch (e: Exception) {
                    Toast.makeText(context, "Chyba při exportu DXF: ${e.message}", Toast.LENGTH_LONG).show()
                }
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
            Button(
                onClick = { onExportPdf(paperSize, scaleOption) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("Exportovat a sdílet PDF")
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
                Text("Exportovat a sdílet DXF")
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
