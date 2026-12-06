package cz.fotometr.app.ui.room

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElementType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private data class Vec3(val x: Double, val y: Double, val z: Double)

private data class Face3D(
    val points: List<Vec3>,
    val fillColor: Color,
    val strokeColor: Color,
    val strokeWidth: Float = 2f,
    val depthBias: Double = 0.0
)

/**
 * Interactive, read-only 3D architectural dollhouse preview of an entire [Apartment] / project
 * (all rooms positioned and rotated in world space).
 */
@Composable
fun Apartment3DPreview(
    apartment: Apartment,
    modifier: Modifier = Modifier
) {
    val faces = remember(apartment) { buildApartmentFaces3D(apartment) }
    val modelBounds = remember(apartment) {
        val box = RoomGeometry.apartmentBoundingBox(apartment)
        val maxCeil = apartment.rooms.maxOfOrNull { it.ceilingHeightMm } ?: 2500
        val center = Vec3(box.centerX, maxCeil * 0.45, box.centerY)
        val radius = max(
            1800.0,
            sqrt(box.width * box.width + box.height * box.height + maxCeil.toDouble() * maxCeil) * 0.62
        )
        center to radius
    }
    Interactive3DFacesViewer(
        faces = faces,
        modelCenter = modelBounds.first,
        modelRadius = modelBounds.second,
        modifier = modifier
    )
}

/**
 * Interactive, read-only 3D architectural dollhouse preview of a [Room].
 * Supports 1-finger 360° orbit + pitch tilt and 2-finger pinch-to-zoom.
 */
@Composable
fun Room3DPreview(
    room: Room,
    modifier: Modifier = Modifier
) {
    val faces = remember(room) { buildRoomFaces3D(room, useWorldTransform = false, drawnLinkedDoors = null) }
    val modelBounds = remember(room.vertices, room.ceilingHeightMm) {
        val box = RoomGeometry.boundingBox(room.vertices)
        val center = Vec3(box.centerX, room.ceilingHeightMm * 0.45, box.centerY)
        val radius = max(
            1500.0,
            sqrt(box.width * box.width + box.height * box.height + room.ceilingHeightMm.toDouble() * room.ceilingHeightMm) * 0.6
        )
        center to radius
    }
    Interactive3DFacesViewer(
        faces = faces,
        modelCenter = modelBounds.first,
        modelRadius = modelBounds.second,
        modifier = modifier
    )
}

@Composable
private fun Interactive3DFacesViewer(
    faces: List<Face3D>,
    modelCenter: Vec3,
    modelRadius: Double,
    modifier: Modifier = Modifier
) {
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
                            zoom = (zoom * gestureZoom).coerceIn(0.55f, 2.6f)
                        }
                        yawDeg = (yawDeg + pan.x * 0.35f) % 360f
                        pitchDeg = (pitchDeg + pan.y * 0.28f).coerceIn(8f, 82f)
                    }
                }
        ) {
            if (faces.isEmpty()) return@Canvas

            val yawRad = Math.toRadians(yawDeg.toDouble())
            val pitchRad = Math.toRadians(pitchDeg.toDouble())
            val cosY = cos(yawRad)
            val sinY = sin(yawRad)
            val cosP = cos(pitchRad)
            val sinP = sin(pitchRad)

            val camDist = modelRadius * 2.55 / zoom
            val focal = min(size.width, size.height) * 0.92
            val cx = size.width / 2f
            val cy = size.height / 2f

            // Camera-space transformation: +X right, +Y up, +Z toward viewer
            fun toCamera(v: Vec3): Vec3 {
                val dx = v.x - modelCenter.x
                val dy = v.y - modelCenter.y
                val dz = v.z - modelCenter.z

                // Yaw around Y axis
                val x1 = dx * cosY - dz * sinY
                val z1 = dx * sinY + dz * cosY
                // Pitch around X axis
                val y2 = dy * cosP - z1 * sinP
                val z2 = dy * sinP + z1 * cosP
                return Vec3(x1, y2, z2)
            }

            fun project(camPt: Vec3): Offset? {
                val depth = camDist - camPt.z
                if (depth <= 100.0) return null
                val scale = focal / depth
                return Offset(
                    x = cx + (camPt.x * scale).toFloat(),
                    y = cy - (camPt.y * scale).toFloat()
                )
            }

            // Painter's algorithm: sort faces farthest-to-nearest by camera Z
            val projectedFaces = faces.mapNotNull { face ->
                val camPts = face.points.map { toCamera(it) }
                val avgZ = camPts.sumOf { it.z } / camPts.size + face.depthBias
                val screenPts = camPts.mapNotNull { project(it) }
                if (screenPts.size != face.points.size) return@mapNotNull null

                // Simple directional shading based on face normal in camera space
                var shade = 1.0f
                if (camPts.size >= 3) {
                    val u = Vec3(camPts[1].x - camPts[0].x, camPts[1].y - camPts[0].y, camPts[1].z - camPts[0].z)
                    val w = Vec3(camPts[2].x - camPts[0].x, camPts[2].y - camPts[0].y, camPts[2].z - camPts[0].z)
                    val nx = u.y * w.z - u.z * w.y
                    val ny = u.z * w.x - u.x * w.z
                    val nz = u.x * w.y - u.y * w.x
                    val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                    if (nLen > 1e-6) {
                        val ndotl = ((nx / nLen) * 0.25 + (ny / nLen) * 0.65 + (nz / nLen) * 0.7).coerceIn(-1.0, 1.0)
                        shade = (0.78 + 0.22 * kotlin.math.abs(ndotl)).toFloat()
                    }
                }
                Triple(avgZ, face, Pair(screenPts, shade))
            }.sortedBy { it.first }

            projectedFaces.forEach { (_, face, pair) ->
                val (pts, shade) = pair
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                    close()
                }
                val shadedFill = Color(
                    red = (face.fillColor.red * shade).coerceIn(0f, 1f),
                    green = (face.fillColor.green * shade).coerceIn(0f, 1f),
                    blue = (face.fillColor.blue * shade).coerceIn(0f, 1f),
                    alpha = face.fillColor.alpha
                )
                drawPath(path, color = shadedFill)
                drawPath(path, color = face.strokeColor, style = Stroke(width = face.strokeWidth))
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
                .height(48.dp)
        ) {
            Icon(Icons.Default.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Reset 3D")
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
                    text = "3D náhled • Táhni pro otáčení • 2 prsty pro přiblížení",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private fun buildApartmentFaces3D(apartment: Apartment): List<Face3D> {
    val drawnLinkedDoors = mutableSetOf<String>()
    return apartment.rooms.flatMap { room ->
        buildRoomFaces3D(room, useWorldTransform = true, drawnLinkedDoors = drawnLinkedDoors)
    }
}

private fun buildRoomFaces3D(
    room: Room,
    useWorldTransform: Boolean,
    drawnLinkedDoors: MutableSet<String>?
): List<Face3D> {
    val verts = if (useWorldTransform) RoomGeometry.roomWorldVertices(room) else room.vertices
    val n = verts.size
    if (n < 3) return emptyList()

    val ceilH = room.ceilingHeightMm.toDouble()
    val faces = mutableListOf<Face3D>()

    // 1. Floor polygon (slightly recessed depthBias so elements sitting on floor draw cleanly)
    faces.add(
        Face3D(
            points = verts.map { Vec3(it.xMm, 0.0, it.yMm) },
            fillColor = Color(0xFFE2E8F0),
            strokeColor = Color(0xFF64748B),
            strokeWidth = 2.5f,
            depthBias = -250.0
        )
    )

    // 2. Walls + wall-mounted 3D elements
    for (i in 0 until n) {
        val a = verts[i]
        val b = verts[(i + 1) % n]
        val wallLen = RoomGeometry.distanceMm(a, b)
        if (wallLen < 1.0) continue

        val ux = (b.xMm - a.xMm) / wallLen
        val uy = (b.yMm - a.yMm) / wallLen
        val outNormal = RoomGeometry.outwardNormal(verts, i)
        val inNormal = Point2D(-outNormal.xMm, -outNormal.yMm)

        // Semi-translucent architectural wall so interior & elements remain visible from any 360° angle
        faces.add(
            Face3D(
                points = listOf(
                    Vec3(a.xMm, 0.0, a.yMm),
                    Vec3(b.xMm, 0.0, b.yMm),
                    Vec3(b.xMm, ceilH, b.yMm),
                    Vec3(a.xMm, ceilH, a.yMm)
                ),
                fillColor = Color(0xCCCBD5E1),
                strokeColor = Color(0xFF334155),
                strokeWidth = 2.5f,
                depthBias = 0.0
            )
        )

        // Generate simple 3D meshes for each element on this wall
        room.wallElements.filter { it.wallIndex == i }.forEach { elem ->
            if (drawnLinkedDoors != null && elem.type == WallElementType.DOOR && elem.linkedElementId != null) {
                val pairKey = listOf(elem.id, elem.linkedElementId).sorted().joinToString(":")
                if (!drawnLinkedDoors.add(pairKey)) return@forEach
            }
            val off0 = elem.offsetFromStartMm.toDouble().coerceIn(0.0, wallLen)
            val off1 = (elem.offsetFromStartMm + elem.widthMm).toDouble().coerceIn(off0, wallLen)
            val y0 = elem.elevationMm.toDouble().coerceIn(0.0, ceilH)
            val y1 = (elem.elevationMm + elem.heightMm).toDouble().coerceIn(y0, ceilH)

            val p0x = a.xMm + ux * off0
            val p0z = a.yMm + uy * off0
            val p1x = a.xMm + ux * off1
            val p1z = a.yMm + uy * off1

            // Slight inward offset (18 mm) so flat wall elements don't z-fight with the wall plane
            val inset = 18.0
            val ix = inNormal.xMm * inset
            val iz = inNormal.yMm * inset

            when (elem.type) {
                WallElementType.DOOR -> {
                    // Door opening frame on wall
                    faces.add(
                        Face3D(
                            points = listOf(
                                Vec3(p0x + ix, y0, p0z + iz),
                                Vec3(p1x + ix, y0, p1z + iz),
                                Vec3(p1x + ix, y1, p1z + iz),
                                Vec3(p0x + ix, y1, p0z + iz)
                            ),
                            fillColor = Color(0xFF92400E),
                            strokeColor = Color(0xFF451A03),
                            strokeWidth = 2.5f,
                            depthBias = 40.0
                        )
                    )
                    // Slightly open 3D door leaf panel (35° open) respecting left/right hinge
                    if (elem.doorSwing != DoorSwing.SLIDING) {
                        val isRightHinge = elem.doorSwing == DoorSwing.INWARD_RIGHT || elem.doorSwing == DoorSwing.OUTWARD_RIGHT
                        val swingSign = if (elem.doorSwing == DoorSwing.INWARD_LEFT || elem.doorSwing == DoorSwing.INWARD_RIGHT) 1.0 else -1.0
                        val hingeX = if (isRightHinge) p1x else p0x
                        val hingeZ = if (isRightHinge) p1z else p0z
                        val dirAlongX = if (isRightHinge) -ux else ux
                        val dirAlongZ = if (isRightHinge) -uy else uy
                        val leafAngle = Math.toRadians(35.0)
                        val leafDx = dirAlongX * cos(leafAngle) + inNormal.xMm * swingSign * sin(leafAngle)
                        val leafDz = dirAlongZ * cos(leafAngle) + inNormal.yMm * swingSign * sin(leafAngle)
                        val lx = hingeX + leafDx * elem.widthMm
                        val lz = hingeZ + leafDz * elem.widthMm
                        faces.add(
                            Face3D(
                                points = listOf(
                                    Vec3(hingeX + ix, y0, hingeZ + iz),
                                    Vec3(lx, y0, lz),
                                    Vec3(lx, y1, lz),
                                    Vec3(hingeX + ix, y1, hingeZ + iz)
                                ),
                                fillColor = Color(0xFFD97706),
                                strokeColor = Color(0xFF78350F),
                                strokeWidth = 2.5f,
                                depthBias = 60.0
                            )
                        )
                    }
                }

                WallElementType.WINDOW -> {
                    faces.add(
                        Face3D(
                            points = listOf(
                                Vec3(p0x + ix, y0, p0z + iz),
                                Vec3(p1x + ix, y0, p1z + iz),
                                Vec3(p1x + ix, y1, p1z + iz),
                                Vec3(p0x + ix, y1, p0z + iz)
                            ),
                            fillColor = Color(0xCC38BDF8),
                            strokeColor = Color(0xFF0369A1),
                            strokeWidth = 3f,
                            depthBias = 45.0
                        )
                    )
                }

                WallElementType.RADIATOR -> {
                    val depth = max(100, elem.depthMm).toDouble()
                    addBoxFaces(
                        faces = faces,
                        p0x = p0x, p0z = p0z,
                        p1x = p1x, p1z = p1z,
                        normalX = inNormal.xMm, normalZ = inNormal.yMm,
                        depth = depth,
                        y0 = y0, y1 = y1,
                        fillColor = Color(0xFFF59E0B),
                        strokeColor = Color(0xFF92400E)
                    )
                }

                WallElementType.NICHE -> {
                    val depth = max(150, elem.depthMm).toDouble()
                    addBoxFaces(
                        faces = faces,
                        p0x = p0x, p0z = p0z,
                        p1x = p1x, p1z = p1z,
                        normalX = outNormal.xMm, normalZ = outNormal.yMm,
                        depth = depth,
                        y0 = y0, y1 = y1,
                        fillColor = Color(0xBB8B5CF6),
                        strokeColor = Color(0xFF4C1D95)
                    )
                }

                WallElementType.CUSTOM -> {
                    val depth = max(80, elem.depthMm).toDouble()
                    addBoxFaces(
                        faces = faces,
                        p0x = p0x, p0z = p0z,
                        p1x = p1x, p1z = p1z,
                        normalX = inNormal.xMm, normalZ = inNormal.yMm,
                        depth = depth,
                        y0 = y0, y1 = y1,
                        fillColor = Color(0xFFA855F7),
                        strokeColor = Color(0xFF581C87)
                    )
                }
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
                    depthBias = 50.0
                )
            )
        }
        // Top cap of pillar
        faces.add(
            Face3D(
                points = footprint.map { Vec3(it.xMm, ceilH, it.yMm) },
                fillColor = Color(0xFF94A3B8),
                strokeColor = Color(0xFF1E293B),
                strokeWidth = 2f,
                depthBias = 55.0
            )
        )
    }

    return faces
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

    // Front, sides, top
    faces.add(Face3D(listOf(b3, b2, t2, t3), fillColor, strokeColor, 2f, 55.0))
    faces.add(Face3D(listOf(b0, b3, t3, t0), fillColor, strokeColor, 2f, 50.0))
    faces.add(Face3D(listOf(b1, b2, t2, t1), fillColor, strokeColor, 2f, 50.0))
    faces.add(Face3D(listOf(t0, t1, t2, t3), fillColor, strokeColor, 2f, 60.0))
}
