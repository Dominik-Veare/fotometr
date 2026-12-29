package cz.fotometr.app.ui.room

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.icons.FotometrIcons
import cz.fotometr.app.ui.theme.CanvasBackdropColors
import cz.fotometr.app.ui.theme.CanvasBackdropTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val OUTLET_DEPTH_MM = 20.0

private data class Vec3(val x: Double, val y: Double, val z: Double)

private data class Face3D(
    val points: List<Vec3>,
    val fillColor: Color,
    val strokeColor: Color,
    val strokeWidth: Float = 1.8f,
    /** Sorting priority layer: 0 = ground lawn, 1 = floor, 2 = walls & elements, 3 = monolithic wall tops */
    val layer: Int = 2,
    val depthBias: Double = 0.0
)

private data class EdgeLine3D(
    val a: Vec3,
    val b: Vec3,
    val color: Color,
    val strokeWidth: Float = 2f
)

private data class Scene3D(
    val faces: List<Face3D>,
    val topEdges: List<EdgeLine3D> = emptyList()
)

/**
 * Interactive, read-only 3D architectural model of an entire [Apartment] / project.
 */
@Composable
fun Apartment3DPreview(
    apartment: Apartment,
    backdrop: CanvasBackdropTheme = CanvasBackdropTheme.ARCHITECT,
    modifier: Modifier = Modifier
) {
    val scene = remember(apartment, backdrop) { buildApartmentScene3D(apartment, backdrop) }
    val modelBounds = remember(apartment) {
        val box = RoomGeometry.apartmentBoundingBox(apartment)
        val maxCeil = apartment.rooms.maxOfOrNull { it.ceilingHeightMm } ?: 2500
        val center = Vec3(box.centerX, maxCeil * 0.42, box.centerY)
        val radius = max(
            1800.0,
            sqrt(box.width * box.width + box.height * box.height + maxCeil.toDouble() * maxCeil) * 0.62
        )
        center to radius
    }
    Interactive3DSceneViewer(
        scene = scene,
        modelCenter = modelBounds.first,
        modelRadius = modelBounds.second,
        backdrop = backdrop,
        modifier = modifier
    )
}

/**
 * Interactive, read-only 3D architectural model of a single [Room].
 */
@Composable
fun Room3DPreview(
    room: Room,
    backdrop: CanvasBackdropTheme = CanvasBackdropTheme.ARCHITECT,
    modifier: Modifier = Modifier
) {
    val scene = remember(room, backdrop) {
        val faces = mutableListOf<Face3D>()
        val topEdges = mutableListOf<EdgeLine3D>()
        val box = RoomGeometry.boundingBox(room.vertices)
        addGroundPlaneFaces(faces, box.minX, box.minY, box.maxX, box.maxY, backdrop)
        val roomScene = buildRoomScene3D(room, useWorldTransform = false, drawnLinkedDoors = null, backdrop = backdrop)
        faces.addAll(roomScene.faces)
        topEdges.addAll(roomScene.topEdges)
        Scene3D(faces, topEdges)
    }
    val modelBounds = remember(room.vertices, room.ceilingHeightMm) {
        val box = RoomGeometry.boundingBox(room.vertices)
        val center = Vec3(box.centerX, room.ceilingHeightMm * 0.42, box.centerY)
        val radius = max(
            1500.0,
            sqrt(box.width * box.width + box.height * box.height + room.ceilingHeightMm.toDouble() * room.ceilingHeightMm) * 0.6
        )
        center to radius
    }
    Interactive3DSceneViewer(
        scene = scene,
        modelCenter = modelBounds.first,
        modelRadius = modelBounds.second,
        backdrop = backdrop,
        modifier = modifier
    )
}

@Composable
private fun Interactive3DSceneViewer(
    scene: Scene3D,
    modelCenter: Vec3,
    modelRadius: Double,
    backdrop: CanvasBackdropTheme,
    modifier: Modifier = Modifier
) {
    val faces = scene.faces
    val scratch = remember(scene) { SceneScratch(scene) }
    var yawDeg by remember { mutableFloatStateOf(38f) }
    var pitchDeg by remember { mutableFloatStateOf(32f) }
    var zoom by remember { mutableFloatStateOf(1f) }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        if (gestureZoom != 1f) {
                            zoom = (zoom * gestureZoom).coerceIn(0.55f, 2.8f)
                        }
                        yawDeg = (yawDeg + pan.x * 0.35f) % 360f
                        pitchDeg = (pitchDeg + pan.y * 0.28f).coerceIn(10f, 82f)
                    }
                }
        ) {
            // Sky / backdrop fill
            when (backdrop) {
                CanvasBackdropTheme.GARDEN -> {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                CanvasBackdropColors.GardenSkyTop,
                                CanvasBackdropColors.GardenSkyHorizon,
                                Color(0xFFDCEFD8)
                            )
                        ),
                        topLeft = Offset.Zero,
                        size = Size(size.width, size.height)
                    )
                }
                CanvasBackdropTheme.BLUEPRINT -> {
                    drawRect(color = CanvasBackdropColors.BlueprintBg2D)
                }
                CanvasBackdropTheme.ARCHITECT -> Unit
            }

            if (faces.isEmpty()) return@Canvas

            val yawRad = Math.toRadians(yawDeg.toDouble())
            val pitchRad = Math.toRadians(pitchDeg.toDouble())
            val cosY = cos(yawRad)
            val sinY = sin(yawRad)
            val cosP = cos(pitchRad)
            val sinP = sin(pitchRad)

            val camDist = modelRadius * 2.65 / zoom
            val focal = min(size.width, size.height) * 0.92
            val cx = size.width / 2f
            val cy = size.height / 2f
            val mcx = modelCenter.x
            val mcy = modelCenter.y
            val mcz = modelCenter.z

            // Camera-space + projected points go into buffers remembered per scene (no per-frame lists).
            val world = scratch.world
            val cam = scratch.cam
            val screen = scratch.screen
            val starts = scratch.faceStart
            var visibleCount = 0
            for (f in 0 until scratch.faceCount) {
                val start = starts[f]
                val count = starts[f + 1] - start
                if (count == 0) continue
                var sumZ = 0.0
                var allProjected = true
                for (p in start until start + count) {
                    val wi = p * 3
                    val dx = world[wi] - mcx
                    val dy = world[wi + 1] - mcy
                    val dz = world[wi + 2] - mcz
                    val x1 = dx * cosY - dz * sinY
                    val z1 = dx * sinY + dz * cosY
                    val y2 = dy * cosP - z1 * sinP
                    val z2 = dy * sinP + z1 * cosP
                    cam[wi] = x1
                    cam[wi + 1] = y2
                    cam[wi + 2] = z2
                    sumZ += z2
                    val depth = camDist - z2
                    if (depth <= 100.0) {
                        allProjected = false
                    } else {
                        val scale = focal / depth
                        screen[p * 2] = cx + (x1 * scale).toFloat()
                        screen[p * 2 + 1] = cy - (y2 * scale).toFloat()
                    }
                }
                if (!allProjected) continue
                scratch.depth[f] = sumZ / count + scratch.depthBias[f]

                var shade = 1.0f
                // Keep Layer 3 monolithic wall tops completely uniform in shade so all corners & T-junctions fuse seamlessly!
                if (scratch.layer[f] == 2 && count >= 3) {
                    val c0 = start * 3
                    val ux = cam[c0 + 3] - cam[c0]
                    val uy = cam[c0 + 4] - cam[c0 + 1]
                    val uz = cam[c0 + 5] - cam[c0 + 2]
                    val wx = cam[c0 + 6] - cam[c0]
                    val wy = cam[c0 + 7] - cam[c0 + 1]
                    val wz = cam[c0 + 8] - cam[c0 + 2]
                    val nx = uy * wz - uz * wy
                    val ny = uz * wx - ux * wz
                    val nz = ux * wy - uy * wx
                    val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                    if (nLen > 1e-6) {
                        val ndotl = ((nx / nLen) * 0.25 + (ny / nLen) * 0.65 + (nz / nLen) * 0.7).coerceIn(-1.0, 1.0)
                        shade = (0.80 + 0.20 * abs(ndotl)).toFloat()
                    }
                }
                scratch.shade[f] = shade
                scratch.order[visibleCount++] = f
            }

            // Sort by layer first (0 ground -> 1 floors -> 2 walls & elements), then back-to-front by camera Z
            val sorted = scratch.sortVisible(visibleCount)
            val path = scratch.path
            for (n in 0 until visibleCount) {
                val f = sorted[n]
                val face = faces[f]
                val start = starts[f]
                val end = starts[f + 1]
                path.rewind()
                path.moveTo(screen[start * 2], screen[start * 2 + 1])
                for (p in start + 1 until end) path.lineTo(screen[p * 2], screen[p * 2 + 1])
                path.close()
                val shade = scratch.shade[f]
                val shadedFill = if (shade == 1.0f) {
                    face.fillColor
                } else {
                    Color(
                        red = (face.fillColor.red * shade).coerceIn(0f, 1f),
                        green = (face.fillColor.green * shade).coerceIn(0f, 1f),
                        blue = (face.fillColor.blue * shade).coerceIn(0f, 1f),
                        alpha = face.fillColor.alpha
                    )
                }
                drawPath(path, color = shadedFill)
                val stroke = scratch.strokes[f]
                if (stroke != null) {
                    drawPath(path, color = face.strokeColor, style = stroke)
                }
            }

            // Draw crisp clean top perimeter edge lines ONLY (never diagonal corner miter lines!)
            val edges = scene.topEdges
            val edgeWorld = scratch.edgeWorld
            for (e in edges.indices) {
                val ei = e * 6
                val adx = edgeWorld[ei] - mcx
                val ady = edgeWorld[ei + 1] - mcy
                val adz = edgeWorld[ei + 2] - mcz
                val ax1 = adx * cosY - adz * sinY
                val az1 = adx * sinY + adz * cosY
                val aDepth = camDist - (ady * sinP + az1 * cosP)
                if (aDepth <= 100.0) continue
                val bdx = edgeWorld[ei + 3] - mcx
                val bdy = edgeWorld[ei + 4] - mcy
                val bdz = edgeWorld[ei + 5] - mcz
                val bx1 = bdx * cosY - bdz * sinY
                val bz1 = bdx * sinY + bdz * cosY
                val bDepth = camDist - (bdy * sinP + bz1 * cosP)
                if (bDepth <= 100.0) continue
                val aScale = focal / aDepth
                val bScale = focal / bDepth
                val edge = edges[e]
                drawLine(
                    color = edge.color,
                    start = Offset(cx + (ax1 * aScale).toFloat(), cy - ((ady * cosP - az1 * sinP) * aScale).toFloat()),
                    end = Offset(cx + (bx1 * bScale).toFloat(), cy - ((bdy * cosP - bz1 * sinP) * bScale).toFloat()),
                    strokeWidth = edge.strokeWidth
                )
            }
        }

        // Top-right Reset camera button (48dp touch target)
        FilledTonalButton(
            onClick = {
                yawDeg = 38f
                pitchDeg = 32f
                zoom = 1f
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .heightIn(min = 48.dp)
        ) {
            Icon(FotometrIcons.FocusCenter, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.preview3d_reset))
        }

        // Bottom hint pill
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp, start = 16.dp, end = 16.dp)
        ) {
            Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(
                    text = stringResource(R.string.preview3d_hint),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

/**
 * Per-scene buffers for [Interactive3DSceneViewer]: the scene's points flattened into arrays plus
 * the scratch space one frame needs, so orbiting / zooming allocates nothing per face.
 */
private class SceneScratch(scene: Scene3D) {
    val faceCount: Int = scene.faces.size
    /** Index of each face's first point; `faceStart[faceCount]` is the total point count. */
    val faceStart = IntArray(faceCount + 1)
    val layer = IntArray(faceCount)
    val depthBias = DoubleArray(faceCount)
    /** One shared [Stroke] per distinct outline width; `null` for faces without an outline. */
    val strokes = arrayOfNulls<Stroke>(faceCount)
    val world: DoubleArray
    val cam: DoubleArray
    val screen: FloatArray
    val depth = DoubleArray(faceCount)
    val shade = FloatArray(faceCount)
    val order = IntArray(faceCount)
    private val orderTmp = IntArray(faceCount)
    val path = Path()
    val edgeWorld = DoubleArray(scene.topEdges.size * 6)

    init {
        var total = 0
        val strokeByWidth = HashMap<Float, Stroke>()
        scene.faces.forEachIndexed { f, face ->
            faceStart[f] = total
            total += face.points.size
            layer[f] = face.layer
            depthBias[f] = face.depthBias
            if (face.strokeWidth > 0f) {
                strokes[f] = strokeByWidth.getOrPut(face.strokeWidth) { Stroke(width = face.strokeWidth) }
            }
        }
        faceStart[faceCount] = total
        world = DoubleArray(total * 3)
        cam = DoubleArray(total * 3)
        screen = FloatArray(total * 2)
        var p = 0
        for (face in scene.faces) {
            for (v in face.points) {
                world[p * 3] = v.x
                world[p * 3 + 1] = v.y
                world[p * 3 + 2] = v.z
                p++
            }
        }
        scene.topEdges.forEachIndexed { e, edge ->
            edgeWorld[e * 6] = edge.a.x
            edgeWorld[e * 6 + 1] = edge.a.y
            edgeWorld[e * 6 + 2] = edge.a.z
            edgeWorld[e * 6 + 3] = edge.b.x
            edgeWorld[e * 6 + 4] = edge.b.y
            edgeWorld[e * 6 + 5] = edge.b.z
        }
    }

    private fun compareFaces(a: Int, b: Int): Int {
        val byLayer = layer[a].compareTo(layer[b])
        return if (byLayer != 0) byLayer else depth[a].compareTo(depth[b])
    }

    /**
     * Stable merge sort of the first [n] entries of [order] by (layer, depth): the same order a
     * stable `sortedWith(compareBy { layer }.thenBy { depth })` gives. Returns the sorted array.
     */
    fun sortVisible(n: Int): IntArray {
        var src = order
        var dst = orderTmp
        var width = 1
        while (width < n) {
            var lo = 0
            while (lo < n) {
                val mid = min(lo + width, n)
                val hi = min(lo + 2 * width, n)
                var i = lo
                var j = mid
                var k = lo
                while (i < mid && j < hi) {
                    if (compareFaces(src[j], src[i]) < 0) dst[k++] = src[j++] else dst[k++] = src[i++]
                }
                while (i < mid) dst[k++] = src[i++]
                while (j < hi) dst[k++] = src[j++]
                lo += 2 * width
            }
            val swap = src
            src = dst
            dst = swap
            width *= 2
        }
        return src
    }
}

private fun addGroundPlaneFaces(
    faces: MutableList<Face3D>,
    minX: Double,
    minY: Double,
    maxX: Double,
    maxY: Double,
    backdrop: CanvasBackdropTheme
) {
    val margin = 2400.0
    val gx0 = minX - margin
    val gx1 = maxX + margin
    val gz0 = minY - margin
    val gz1 = maxY + margin

    val (groundFill, groundStroke, baseShadow) = when (backdrop) {
        CanvasBackdropTheme.GARDEN -> Triple(
            Color(0xFF4F8E54),
            Color(0xFF396E3D),
            Color(0xFF3A6B3E)
        )
        CanvasBackdropTheme.BLUEPRINT -> Triple(
            Color(0xFF103250),
            Color(0xFF1E4E79),
            Color(0xFF0A2238)
        )
        CanvasBackdropTheme.ARCHITECT -> Triple(
            Color(0xFFEDF2F7),
            Color(0xFFCBD5E1),
            Color(0xFFCBD5E1)
        )
    }

    // Real 3D ground slab directly under the building (y = -25 mm)
    faces.add(
        Face3D(
            points = listOf(
                Vec3(gx0, -25.0, gz0),
                Vec3(gx1, -25.0, gz0),
                Vec3(gx1, -25.0, gz1),
                Vec3(gx0, -25.0, gz1)
            ),
            fillColor = groundFill,
            strokeColor = groundStroke,
            strokeWidth = 2f,
            layer = 0,
            depthBias = -1000.0
        )
    )
    // Subtle foundation pad right under the building footprint so it feels grounded
    val pad = 450.0
    faces.add(
        Face3D(
            points = listOf(
                Vec3(minX - pad, -12.0, minY - pad),
                Vec3(maxX + pad, -12.0, minY - pad),
                Vec3(maxX + pad, -12.0, maxY + pad),
                Vec3(minX - pad, -12.0, maxY + pad)
            ),
            fillColor = baseShadow,
            strokeColor = Color.Transparent,
            strokeWidth = 0f,
            layer = 0,
            depthBias = -500.0
        )
    )
}

private fun buildApartmentScene3D(apartment: Apartment, backdrop: CanvasBackdropTheme): Scene3D {
    if (apartment.rooms.isEmpty()) return Scene3D(emptyList())
    val faces = mutableListOf<Face3D>()
    val topEdges = mutableListOf<EdgeLine3D>()
    val box = RoomGeometry.apartmentBoundingBox(apartment)
    addGroundPlaneFaces(faces, box.minX, box.minY, box.maxX, box.maxY, backdrop)

    // Detect shared wall intervals between rooms:
    // Only suppress the EXACT overlapping portion of each wall's outer face so exposed exterior stubs
    // (where a wider room meets a narrower room) remain 100% solid and closed!
    val worldVertsByRoom = apartment.rooms.map { RoomGeometry.roomWorldVertices(it) }
    val sharedOuterIntervals = mutableMapOf<Pair<Int, Int>, MutableList<Pair<Double, Double>>>()

    for (rA in apartment.rooms.indices) {
        val vertsA = worldVertsByRoom[rA]
        if (vertsA.size < 3) continue
        val roomA = apartment.rooms[rA]
        for (i in vertsA.indices) {
            val a1 = vertsA[i]
            val a2 = vertsA[(i + 1) % vertsA.size]
            val lenA = RoomGeometry.distanceMm(a1, a2)
            if (lenA < 10.0) continue
            val nA = RoomGeometry.outwardNormal(vertsA, i)
            val tAx = (a2.xMm - a1.xMm) / lenA
            val tAy = (a2.yMm - a1.yMm) / lenA

            for (rB in (rA + 1) until apartment.rooms.size) {
                val vertsB = worldVertsByRoom[rB]
                if (vertsB.size < 3) continue
                val roomB = apartment.rooms[rB]
                for (j in vertsB.indices) {
                    val b1 = vertsB[j]
                    val b2 = vertsB[(j + 1) % vertsB.size]
                    val lenB = RoomGeometry.distanceMm(b1, b2)
                    if (lenB < 10.0) continue
                    val nB = RoomGeometry.outwardNormal(vertsB, j)
                    val dot = nA.xMm * nB.xMm + nA.yMm * nB.yMm
                    if (dot > -0.95) continue

                    val gap = (b1.xMm - a1.xMm) * nA.xMm + (b1.yMm - a1.yMm) * nA.yMm
                    val expectedGap = max(roomA.thicknessForWall(i), roomB.thicknessForWall(j)).toDouble()
                    if (abs(gap - expectedGap) > 80.0) continue

                    // Compute exact overlapping interval along wall A [0..lenA]
                    val b1AlongA = (b1.xMm - a1.xMm) * tAx + (b1.yMm - a1.yMm) * tAy
                    val b2AlongA = (b2.xMm - a1.xMm) * tAx + (b2.yMm - a1.yMm) * tAy
                    val ovAStart = max(0.0, min(b1AlongA, b2AlongA))
                    val ovAEnd = min(lenA, max(b1AlongA, b2AlongA))
                    if (ovAEnd - ovAStart < 200.0) continue

                    sharedOuterIntervals.getOrPut(rA to i) { mutableListOf() }.add(ovAStart to ovAEnd)

                    // Compute exact overlapping interval along wall B [0..lenB]
                    val tBx = (b2.xMm - b1.xMm) / lenB
                    val tBy = (b2.yMm - b1.yMm) / lenB
                    val a1AlongB = (a1.xMm - b1.xMm) * tBx + (a1.yMm - b1.yMm) * tBy
                    val a2AlongB = (a2.xMm - b1.xMm) * tBx + (a2.yMm - b1.yMm) * tBy
                    val ovBStart = max(0.0, min(a1AlongB, a2AlongB))
                    val ovBEnd = min(lenB, max(a1AlongB, a2AlongB))
                    if (ovBEnd - ovBStart >= 200.0) {
                        sharedOuterIntervals.getOrPut(rB to j) { mutableListOf() }.add(ovBStart to ovBEnd)
                    }
                }
            }
        }
    }

    // Precompute mitered outer polygons for all rooms so we can clip outer top-edge lines cleanly
    val allOuterPolys = apartment.rooms.mapIndexed { idx, room ->
        RoomGeometry.miteredOuterVertices(worldVertsByRoom[idx], room)
    }

    val drawnLinkedDoors = mutableSetOf<String>()
    apartment.rooms.forEachIndexed { rIdx, room ->
        val otherOuterPolys = allOuterPolys.filterIndexed { idx, _ -> idx != rIdx }
        val wallSharedMap = sharedOuterIntervals
            .filterKeys { it.first == rIdx }
            .mapKeys { it.key.second }
        val rs = buildRoomScene3D(
            room = room,
            useWorldTransform = true,
            drawnLinkedDoors = drawnLinkedDoors,
            backdrop = backdrop,
            sharedOuterIntervalsByWall = wallSharedMap,
            otherRoomOuterPolys = otherOuterPolys
        )
        faces.addAll(rs.faces)
        topEdges.addAll(rs.topEdges)
    }
    return Scene3D(faces, topEdges)
}

/**
 * Computes watertight mitered outer corners for a room polygon so walls connect seamlessly at every corner.
 */
private fun computeMiteredOuterVertices(verts: List<Point2D>, room: Room): List<Point2D> {
    val n = verts.size
    if (n < 3) return verts
    return List(n) { i ->
        val prevIdx = (i - 1 + n) % n
        val nPrev = RoomGeometry.outwardNormal(verts, prevIdx)
        val nCurr = RoomGeometry.outwardNormal(verts, i)
        val tPrev = room.thicknessForWall(prevIdx).toDouble().coerceAtLeast(50.0)
        val tCurr = room.thicknessForWall(i).toDouble().coerceAtLeast(50.0)

        // Offset line 1 (wall prevIdx): passes through p1 with direction d1
        val aPrev = verts[prevIdx]
        val bPrev = verts[i]
        val d1x = bPrev.xMm - aPrev.xMm
        val d1y = bPrev.yMm - aPrev.yMm
        val p1x = bPrev.xMm + nPrev.xMm * tPrev
        val p1y = bPrev.yMm + nPrev.yMm * tPrev

        // Offset line 2 (wall i): passes through p2 with direction d2
        val aCurr = verts[i]
        val bCurr = verts[(i + 1) % n]
        val d2x = bCurr.xMm - aCurr.xMm
        val d2y = bCurr.yMm - aCurr.yMm
        val p2x = aCurr.xMm + nCurr.xMm * tCurr
        val p2y = aCurr.yMm + nCurr.yMm * tCurr

        val denom = d1x * d2y - d1y * d2x
        if (abs(denom) > 1e-3) {
            val s = ((p2x - p1x) * d2y - (p2y - p1y) * d2x) / denom
            val ix = p1x + d1x * s
            val iy = p1y + d1y * s
            // Clamp miter extension for very acute corners
            val dist = sqrt((ix - aCurr.xMm) * (ix - aCurr.xMm) + (iy - aCurr.yMm) * (iy - aCurr.yMm))
            if (dist <= max(tPrev, tCurr) * 2.2) {
                Point2D(ix, iy)
            } else {
                Point2D(aCurr.xMm + (nPrev.xMm * tPrev + nCurr.xMm * tCurr) * 0.5, aCurr.yMm + (nPrev.yMm * tPrev + nCurr.yMm * tCurr) * 0.5)
            }
        } else {
            Point2D(aCurr.xMm + nCurr.xMm * tCurr, aCurr.yMm + nCurr.yMm * tCurr)
        }
    }
}

private fun buildRoomScene3D(
    room: Room,
    useWorldTransform: Boolean,
    drawnLinkedDoors: MutableSet<String>?,
    backdrop: CanvasBackdropTheme,
    sharedOuterIntervalsByWall: Map<Int, List<Pair<Double, Double>>> = emptyMap(),
    otherRoomOuterPolys: List<List<Point2D>> = emptyList()
): Scene3D {
    val verts = if (useWorldTransform) RoomGeometry.roomWorldVertices(room) else room.vertices
    val n = verts.size
    if (n < 3) return Scene3D(emptyList())

    val outerVerts = RoomGeometry.miteredOuterVertices(verts, room)
    val ceilH = room.ceilingHeightMm.toDouble()
    val faces = mutableListOf<Face3D>()
    val topEdges = mutableListOf<EdgeLine3D>()

    val floorColor = when (backdrop) {
        CanvasBackdropTheme.GARDEN -> CanvasBackdropColors.GardenFloorGray
        CanvasBackdropTheme.BLUEPRINT -> Color(0xFF1E3A5F)
        CanvasBackdropTheme.ARCHITECT -> Color(0xFFE2E8F0)
    }

    // 1. Interior room floor slab (layer 1)
    faces.add(
        Face3D(
            points = verts.map { Vec3(it.xMm, 0.0, it.yMm) },
            fillColor = floorColor,
            strokeColor = Color(0xFF64748B),
            strokeWidth = 2f,
            layer = 1
        )
    )

    val wallFill = Color(0xB8CBD5E1)
    val wallTopFill = Color(0xE094A3B8)
    val wallStroke = Color(0xFF334155)

    // 2. Extruded 3D walls with mitered corners & TRUE segmented openings for doors and windows!
    for (i in 0 until n) {
        val a = verts[i]
        val b = verts[(i + 1) % n]
        val aOut = outerVerts[i]
        val bOut = outerVerts[(i + 1) % n]
        val wallLen = RoomGeometry.distanceMm(a, b)
        if (wallLen < 1.0) continue

        val ux = (b.xMm - a.xMm) / wallLen
        val uy = (b.yMm - a.yMm) / wallLen
        val outNormal = RoomGeometry.outwardNormal(verts, i)
        val inNormal = Point2D(-outNormal.xMm, -outNormal.yMm)
        val thicknessMm = room.thicknessForWall(i).toDouble().coerceAtLeast(50.0)

        // Helper to interpolate along inner wall [0..wallLen] and outer mitered wall [0..wallLen]
        fun innerAt(distMm: Double): Point2D {
            val t = (distMm / wallLen).coerceIn(0.0, 1.0)
            return Point2D(a.xMm + (b.xMm - a.xMm) * t, a.yMm + (b.yMm - a.yMm) * t)
        }
        fun outerAt(distMm: Double): Point2D {
            // Keep opening jambs perpendicular to wall, while endpoints use mitered outerVerts
            if (distMm <= 1.0) return aOut
            if (distMm >= wallLen - 1.0) return bOut
            val p = innerAt(distMm)
            return Point2D(p.xMm + outNormal.xMm * thicknessMm, p.yMm + outNormal.yMm * thicknessMm)
        }

        val wallSharedIntervals = sharedOuterIntervalsByWall[i].orEmpty()
        fun isOuterCovered(segStart: Double, segEnd: Double): Boolean {
            val mid = (segStart + segEnd) * 0.5
            return wallSharedIntervals.any { (s, e) -> mid >= s - 10.0 && mid <= e + 10.0 }
        }
        fun addSegmentedWall(segStart: Double, segEnd: Double, y0: Double, y1: Double, includeTopCap: Boolean = false) {
            if (segEnd - segStart <= 10.0) return
            // Split segment at shared-wall boundaries so exposed exterior stubs ARE drawn solidly!
            val splits = mutableListOf(segStart, segEnd)
            wallSharedIntervals.forEach { (s, e) ->
                if (s > segStart + 10.0 && s < segEnd - 10.0) splits.add(s)
                if (e > segStart + 10.0 && e < segEnd - 10.0) splits.add(e)
            }
            val ordered = splits.sorted()
            for (k in 0 until ordered.lastIndex) {
                val pStart = ordered[k]
                val pEnd = ordered[k + 1]
                if (pEnd - pStart <= 10.0) continue
                addWallPrismSegment(
                    faces,
                    innerAt(pStart), innerAt(pEnd),
                    outerAt(pStart), outerAt(pEnd),
                    y0 = y0, y1 = y1,
                    fillColor = wallFill, strokeColor = wallStroke,
                    includeOuterFace = !isOuterCovered(pStart, pEnd),
                    includeTopCap = includeTopCap
                )
            }
        }

        // Monolithic architectural wall top cap on layer 3 — draw for EVERY room with strokeWidth = 0f
        // and uniform opaque color so unequal-width steps, alcoves, L-bends & T-junctions fuse into ONE seamless roof!
        faces.add(
            Face3D(
                points = listOf(
                    Vec3(a.xMm, ceilH, a.yMm),
                    Vec3(b.xMm, ceilH, b.yMm),
                    Vec3(bOut.xMm, ceilH, bOut.yMm),
                    Vec3(aOut.xMm, ceilH, aOut.yMm)
                ),
                fillColor = Color(0xFF94A3B8),
                strokeColor = Color.Transparent,
                strokeWidth = 0f,
                layer = 3,
                depthBias = 0.0
            )
        )
        // Always draw clean inner room top edge
        topEdges.add(EdgeLine3D(Vec3(a.xMm, ceilH, a.yMm), Vec3(b.xMm, ceilH, b.yMm), Color(0xFF334155), 1.8f))
        // Draw outer top edge ONLY along sub-segments outside any neighboring room's outer footprint (handles unequal-width steps!)
        // Visibility is still tested per 1/12 of the wall, but each run of consecutive visible
        // sub-segments becomes ONE edge (same picture, far fewer lines to project and draw).
        val steps = 12
        var runStart = -1
        for (k in 0..steps) {
            val visible = k < steps && run {
                val tm = (k.toDouble() / steps + (k + 1).toDouble() / steps) * 0.5
                val midAlong = tm * wallLen
                val midPt = Point2D(aOut.xMm + (bOut.xMm - aOut.xMm) * tm, aOut.yMm + (bOut.yMm - aOut.yMm) * tm)
                !(isOuterCovered(midAlong, midAlong) || otherRoomOuterPolys.any { poly -> pointInsidePoly2D(midPt, poly) })
            }
            if (visible) {
                if (runStart < 0) runStart = k
            } else if (runStart >= 0) {
                val t0 = runStart.toDouble() / steps
                val t1 = k.toDouble() / steps
                val p0 = Point2D(aOut.xMm + (bOut.xMm - aOut.xMm) * t0, aOut.yMm + (bOut.yMm - aOut.yMm) * t0)
                val p1 = Point2D(aOut.xMm + (bOut.xMm - aOut.xMm) * t1, aOut.yMm + (bOut.yMm - aOut.yMm) * t1)
                topEdges.add(EdgeLine3D(Vec3(p0.xMm, ceilH, p0.yMm), Vec3(p1.xMm, ceilH, p1.yMm), Color(0xFF1E293B), 2.0f))
                runStart = -1
            }
        }

        val wallElements = room.wallElements.filter { it.wallIndex == i }
        val cutouts: List<WallElement> = wallElements
            .filter { it.type == WallElementType.DOOR || it.type == WallElementType.WINDOW }
            .sortedBy { it.offsetFromStartMm }

        var cursor = 0.0
        for (opening in cutouts) {
            val start = opening.offsetFromStartMm.toDouble().coerceIn(cursor, wallLen)
            val end = (opening.offsetFromStartMm + opening.widthMm).toDouble().coerceIn(start, wallLen)

            // Solid full-height wall segment before this opening
            addSegmentedWall(cursor, start, y0 = 0.0, y1 = ceilH)

            val y0 = opening.elevationMm.toDouble().coerceIn(0.0, ceilH)
            val y1 = (opening.elevationMm + opening.heightMm).toDouble().coerceIn(y0, ceilH)
            val p0In = innerAt(start)
            val p1In = innerAt(end)
            val p0Out = outerAt(start)
            val p1Out = outerAt(end)

            // Sill wall (parapet) below opening (e.g., under windows)
            if (y0 > 20.0) {
                addSegmentedWall(start, end, y0 = 0.0, y1 = y0, includeTopCap = true)
            }
            // Lintel wall (nadpraží) above opening
            if (ceilH - y1 > 20.0) {
                addSegmentedWall(start, end, y0 = y1, y1 = ceilH)
            }

            // Left & right opening reveal jambs (so the cutout thickness is visible from any angle!)
            val jambFill = if (opening.type == WallElementType.DOOR) Color(0xFF92400E) else Color(0xFFE2E8F0)
            val jambStroke = if (opening.type == WallElementType.DOOR) Color(0xFF451A03) else Color(0xFF0369A1)
            faces.add(
                Face3D(
                    points = listOf(
                        Vec3(p0In.xMm, y0, p0In.yMm),
                        Vec3(p0Out.xMm, y0, p0Out.yMm),
                        Vec3(p0Out.xMm, y1, p0Out.yMm),
                        Vec3(p0In.xMm, y1, p0In.yMm)
                    ),
                    fillColor = jambFill,
                    strokeColor = jambStroke,
                    strokeWidth = 2f,
                    depthBias = 10.0
                )
            )
            faces.add(
                Face3D(
                    points = listOf(
                        Vec3(p1In.xMm, y0, p1In.yMm),
                        Vec3(p1Out.xMm, y0, p1Out.yMm),
                        Vec3(p1Out.xMm, y1, p1Out.yMm),
                        Vec3(p1In.xMm, y1, p1In.yMm)
                    ),
                    fillColor = jambFill,
                    strokeColor = jambStroke,
                    strokeWidth = 2f,
                    depthBias = 10.0
                )
            )

            // Draw the door leaf OR clean window glass pane inside the true cutout!
            if (opening.type == WallElementType.DOOR) {
                val shouldDrawLeaf = if (drawnLinkedDoors != null && opening.linkedElementId != null) {
                    val pairKey = listOf(opening.id, opening.linkedElementId).sorted().joinToString(":")
                    drawnLinkedDoors.add(pairKey)
                } else true

                if (shouldDrawLeaf && opening.doorSwing != DoorSwing.SLIDING) {
                    val isRightHinge = opening.doorSwing == DoorSwing.INWARD_RIGHT || opening.doorSwing == DoorSwing.OUTWARD_RIGHT
                    val inward = opening.doorSwing == DoorSwing.INWARD_LEFT || opening.doorSwing == DoorSwing.INWARD_RIGHT
                    val swingSign = if (inward) 1.0 else -1.0
                    val hingePt = if (inward) {
                        if (isRightHinge) p1In else p0In
                    } else {
                        if (isRightHinge) p1Out else p0Out
                    }
                    val dirAlongX = if (isRightHinge) -ux else ux
                    val dirAlongZ = if (isRightHinge) -uy else uy
                    val leafAngle = Math.toRadians(38.0)
                    val leafDx = dirAlongX * cos(leafAngle) + inNormal.xMm * swingSign * sin(leafAngle)
                    val leafDz = dirAlongZ * cos(leafAngle) + inNormal.yMm * swingSign * sin(leafAngle)
                    val lx = hingePt.xMm + leafDx * opening.widthMm
                    val lz = hingePt.yMm + leafDz * opening.widthMm
                    faces.add(
                        Face3D(
                            points = listOf(
                                Vec3(hingePt.xMm, y0, hingePt.yMm),
                                Vec3(lx, y0, lz),
                                Vec3(lx, y1, lz),
                                Vec3(hingePt.xMm, y1, hingePt.yMm)
                            ),
                            fillColor = Color(0xFFD97706),
                            strokeColor = Color(0xFF78350F),
                            strokeWidth = 2.2f,
                            depthBias = 35.0
                        )
                    )
                }
            } else if (opening.type == WallElementType.WINDOW) {
                // Single crisp translucent glass pane centered inside the wall cutout
                val mid0 = Point2D((p0In.xMm + p0Out.xMm) * 0.5, (p0In.yMm + p0Out.yMm) * 0.5)
                val mid1 = Point2D((p1In.xMm + p1Out.xMm) * 0.5, (p1In.yMm + p1Out.yMm) * 0.5)
                faces.add(
                    Face3D(
                        points = listOf(
                            Vec3(mid0.xMm, y0, mid0.yMm),
                            Vec3(mid1.xMm, y0, mid1.yMm),
                            Vec3(mid1.xMm, y1, mid1.yMm),
                            Vec3(mid0.xMm, y1, mid0.yMm)
                        ),
                        fillColor = Color(0x9938BDF8),
                        strokeColor = Color(0xFF0284C7),
                        strokeWidth = 2.5f,
                        depthBias = 15.0
                    )
                )
            }

            cursor = end
        }

        // Remaining solid wall segment after the last opening
        addSegmentedWall(cursor, wallLen, y0 = 0.0, y1 = ceilH)

        // Non-cutout wall elements (radiators, niches, custom)
        wallElements.filter { it.type != WallElementType.DOOR && it.type != WallElementType.WINDOW }.forEach { elem ->
            val off0 = elem.offsetFromStartMm.toDouble().coerceIn(0.0, wallLen)
            val off1 = (elem.offsetFromStartMm + elem.widthMm).toDouble().coerceIn(off0, wallLen)
            val y0 = elem.elevationMm.toDouble().coerceIn(0.0, ceilH)
            val y1 = (elem.elevationMm + elem.heightMm).toDouble().coerceIn(y0, ceilH)
            val p0 = innerAt(off0)
            val p1 = innerAt(off1)
            when (elem.type) {
                WallElementType.RADIATOR -> addBoxFaces(
                    faces, p0.xMm, p0.yMm, p1.xMm, p1.yMm,
                    inNormal.xMm, inNormal.yMm, max(100, elem.depthMm).toDouble(),
                    y0, y1, Color(0xFFF59E0B), Color(0xFF92400E)
                )
                WallElementType.NICHE -> addBoxFaces(
                    faces, p0.xMm, p0.yMm, p1.xMm, p1.yMm,
                    outNormal.xMm, outNormal.yMm, max(150, elem.depthMm).toDouble(),
                    y0, y1, Color(0xBB8B5CF6), Color(0xFF4C1D95)
                )
                WallElementType.SOCKET, WallElementType.SWITCH, WallElementType.WATER, WallElementType.DRAIN, WallElementType.GAS ->
                    addBoxFaces(
                        faces, p0.xMm, p0.yMm, p1.xMm, p1.yMm,
                        inNormal.xMm, inNormal.yMm, OUTLET_DEPTH_MM,
                        y0, y1, Color(Outlets.argb(elem.type)), Color(0xFF0F172A)
                    )
                else -> addBoxFaces(
                    faces, p0.xMm, p0.yMm, p1.xMm, p1.yMm,
                    inNormal.xMm, inNormal.yMm, max(80, elem.depthMm).toDouble(),
                    y0, y1, Color(0xFFA855F7), Color(0xFF581C87)
                )
            }
        }
    }

    // 3. Freestanding floor-to-ceiling pillars
    room.interiorElements.forEach { pillar ->
        val localFootprint: List<Point2D> = if (pillar.shape == PillarShape.CIRCULAR) {
            val r = pillar.widthMm / 2.0
            (0 until 10).map { k ->
                val ang = 2.0 * PI * k / 10.0
                Point2D(pillar.center.xMm + cos(ang) * r, pillar.center.yMm + sin(ang) * r)
            }
        } else {
            val hw = pillar.widthMm / 2.0
            val hd = pillar.depthMm / 2.0
            val rad = Math.toRadians(pillar.rotationDeg)
            val cosA = cos(rad)
            val sinA = sin(rad)
            listOf(
                Point2D(-hw, -hd),
                Point2D(hw, -hd),
                Point2D(hw, hd),
                Point2D(-hw, hd)
            ).map { lc ->
                Point2D(
                    pillar.center.xMm + lc.xMm * cosA - lc.yMm * sinA,
                    pillar.center.yMm + lc.xMm * sinA + lc.yMm * cosA
                )
            }
        }
        val footprint = if (useWorldTransform) {
            localFootprint.map { RoomGeometry.roomLocalToWorld(it, room) }
        } else {
            localFootprint
        }
        val m = footprint.size
        for (k in 0 until m) {
            val pA = footprint[k]
            val pB = footprint[(k + 1) % m]
            faces.add(
                Face3D(
                    points = listOf(
                        Vec3(pA.xMm, 0.0, pA.yMm),
                        Vec3(pB.xMm, 0.0, pB.yMm),
                        Vec3(pB.xMm, ceilH, pB.yMm),
                        Vec3(pA.xMm, ceilH, pA.yMm)
                    ),
                    fillColor = Color(0xFF64748B),
                    strokeColor = Color(0xFF1E293B),
                    strokeWidth = 2f,
                    depthBias = 25.0
                )
            )
        }
        faces.add(
            Face3D(
                points = footprint.map { Vec3(it.xMm, ceilH, it.yMm) },
                fillColor = Color(0xFF94A3B8),
                strokeColor = Color(0xFF1E293B),
                strokeWidth = 2f,
                depthBias = 30.0
            )
        )
    }

    return Scene3D(faces, topEdges)
}

private fun pointInsidePoly2D(pt: Point2D, poly: List<Point2D>): Boolean {
    if (poly.size < 3) return false
    var inside = false
    var j = poly.lastIndex
    for (i in poly.indices) {
        val xi = poly[i].xMm
        val yi = poly[i].yMm
        val xj = poly[j].xMm
        val yj = poly[j].yMm
        val intersect = ((yi > pt.yMm) != (yj > pt.yMm)) &&
            (pt.xMm < (xj - xi) * (pt.yMm - yi) / ((yj - yi).takeIf { abs(it) > 1e-9 } ?: 1e-9) + xi)
        if (intersect) inside = !inside
        j = i
    }
    return inside
}

private fun addWallPrismSegment(
    faces: MutableList<Face3D>,
    p0In: Point2D,
    p1In: Point2D,
    p0Out: Point2D,
    p1Out: Point2D,
    y0: Double,
    y1: Double,
    fillColor: Color,
    strokeColor: Color,
    includeOuterFace: Boolean = true,
    includeTopCap: Boolean = false
) {
    // Inner face
    faces.add(
        Face3D(
            points = listOf(
                Vec3(p0In.xMm, y0, p0In.yMm),
                Vec3(p1In.xMm, y0, p1In.yMm),
                Vec3(p1In.xMm, y1, p1In.yMm),
                Vec3(p0In.xMm, y1, p0In.yMm)
            ),
            fillColor = fillColor,
            strokeColor = strokeColor,
            strokeWidth = 1.6f
        )
    )
    // Outer face (skipped on shared partition walls where neighbor's inner face already forms that side!)
    if (includeOuterFace) {
        faces.add(
            Face3D(
                points = listOf(
                    Vec3(p0Out.xMm, y0, p0Out.yMm),
                    Vec3(p1Out.xMm, y0, p1Out.yMm),
                    Vec3(p1Out.xMm, y1, p1Out.yMm),
                    Vec3(p0Out.xMm, y1, p0Out.yMm)
                ),
                fillColor = fillColor,
                strokeColor = strokeColor,
                strokeWidth = 1.6f
            )
        )
    }
    if (includeTopCap) {
        faces.add(
            Face3D(
                points = listOf(
                    Vec3(p0In.xMm, y1, p0In.yMm),
                    Vec3(p1In.xMm, y1, p1In.yMm),
                    Vec3(p1Out.xMm, y1, p1Out.yMm),
                    Vec3(p0Out.xMm, y1, p0Out.yMm)
                ),
                fillColor = Color(0xFFDCE3EC),
                strokeColor = strokeColor,
                strokeWidth = 1.6f,
                depthBias = 10.0
            )
        )
    }
}

private fun addBoxFaces(
    faces: MutableList<Face3D>,
    p0x: Double, p0z: Double,
    p1x: Double, p1z: Double,
    normalX: Double, normalZ: Double,
    depth: Double,
    y0: Double, y1: Double,
    fillColor: Color,
    strokeColor: Color
) {
    val q0x = p0x + normalX * depth
    val q0z = p0z + normalZ * depth
    val q1x = p1x + normalX * depth
    val q1z = p1z + normalZ * depth

    val b0 = Vec3(p0x, y0, p0z)
    val b1 = Vec3(p1x, y0, p1z)
    val b2 = Vec3(q1x, y0, q1z)
    val b3 = Vec3(q0x, y0, q0z)

    val t0 = Vec3(p0x, y1, p0z)
    val t1 = Vec3(p1x, y1, p1z)
    val t2 = Vec3(q1x, y1, q1z)
    val t3 = Vec3(q0x, y1, q0z)

    faces.add(Face3D(listOf(b3, b2, t2, t3), fillColor, strokeColor, 1.8f, depthBias = 30.0))
    faces.add(Face3D(listOf(b0, b3, t3, t0), fillColor, strokeColor, 1.8f, depthBias = 25.0))
    faces.add(Face3D(listOf(b1, b2, t2, t1), fillColor, strokeColor, 1.8f, depthBias = 25.0))
    faces.add(Face3D(listOf(t0, t1, t2, t3), fillColor, strokeColor, 1.8f, depthBias = 35.0))
}
