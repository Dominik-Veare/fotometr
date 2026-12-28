package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElementType
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToLong
import kotlin.math.sin

data class BoundingBox(
    val minX: Double,
    val minY: Double,
    val maxX: Double,
    val maxY: Double
) {
    val width: Double get() = maxX - minX
    val height: Double get() = maxY - minY
    val centerX: Double get() = (minX + maxX) / 2.0
    val centerY: Double get() = (minY + maxY) / 2.0
}

data class DoorSnapMatch(
    val movingElementId: String,
    val targetRoomId: String,
    val targetElementId: String
)

data class SnapResult(
    val offsetXMm: Double,
    val offsetYMm: Double,
    val snapped: Boolean,
    val doorMatch: DoorSnapMatch? = null,
    val rotationDeg: Double? = null
)

data class VertexSnapResult(
    val point: Point2D,
    val snappedRightAngle: Boolean = false,
    val matchedWallLengthMm: Double? = null,
    val guideLines: List<Pair<Point2D, Point2D>> = emptyList()
)

object RoomGeometry {

    private const val EPS = 1e-6

    fun distanceMm(a: Point2D, b: Point2D): Double =
        hypot(b.xMm - a.xMm, b.yMm - a.yMm)

    fun wallLengthMm(room: Room, wallIndex: Int): Double {
        val n = room.vertices.size
        if (n < 2) return 0.0
        val idx = ((wallIndex % n) + n) % n
        return distanceMm(room.vertices[idx], room.vertices[(idx + 1) % n])
    }

    fun allWallLengthsMm(room: Room): List<Double> {
        val n = room.vertices.size
        if (n < 2) return emptyList()
        return List(n) { i -> wallLengthMm(room, i) }
    }

    fun perimeterMm(room: Room): Double = allWallLengthsMm(room).sum()

    fun polygonAreaSqM(vertices: List<Point2D>): Double {
        if (vertices.size < 3) return 0.0
        return abs(signedArea2Mm2(vertices)) * 0.5 / 1_000_000.0
    }

    fun centroid(vertices: List<Point2D>): Point2D {
        val area2 = signedArea2Mm2(vertices)
        if (abs(area2) < EPS) {
            return Point2D(vertices.map { it.xMm }.average(), vertices.map { it.yMm }.average())
        }
        var cx = 0.0
        var cy = 0.0
        for (i in vertices.indices) {
            val a = vertices[i]
            val b = vertices[(i + 1) % vertices.size]
            val cross = a.xMm * b.yMm - b.xMm * a.yMm
            cx += (a.xMm + b.xMm) * cross
            cy += (a.yMm + b.yMm) * cross
        }
        return Point2D(cx / (3.0 * area2), cy / (3.0 * area2))
    }

    fun contains(polygon: List<Point2D>, point: Point2D): Boolean {
        var inside = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val a = polygon[i]
            val b = polygon[j]
            if ((a.yMm > point.yMm) != (b.yMm > point.yMm) &&
                point.xMm < (b.xMm - a.xMm) * (point.yMm - a.yMm) / (b.yMm - a.yMm) + a.xMm
            ) {
                inside = !inside
            }
            j = i
        }
        return inside
    }

    fun netFloorAreaSqM(room: Room): Double {
        val baseArea = polygonAreaSqM(room.vertices)
        val nichesArea = room.wallElements
            .filter { it.type == WallElementType.NICHE && it.elevationMm == 0 }
            .sumOf { it.widthMm.toDouble() * it.depthMm.toDouble() / 1_000_000.0 }
        val pillarsArea = room.interiorElements.sumOf { elem ->
            when (elem.shape) {
                PillarShape.RECTANGULAR ->
                    elem.widthMm.toDouble() * elem.depthMm.toDouble() / 1_000_000.0
                PillarShape.CIRCULAR -> {
                    val radius = elem.widthMm / 2.0
                    PI * radius * radius / 1_000_000.0
                }
            }
        }
        return max(0.0, baseArea + nichesArea - pillarsArea)
    }

    /**
     * In screen/plan coordinates (+X right, +Y down), a positive shoelace sum corresponds
     * to a clockwise polygon winding.
     */
    fun isClockwise(vertices: List<Point2D>): Boolean = signedArea2Mm2(vertices) > 0.0

    fun outwardNormal(vertices: List<Point2D>, wallIndex: Int): Point2D {
        val n = vertices.size
        if (n < 2) return Point2D(0.0, 0.0)
        val idx = ((wallIndex % n) + n) % n
        val a = vertices[idx]
        val b = vertices[(idx + 1) % n]
        val dx = b.xMm - a.xMm
        val dy = b.yMm - a.yMm
        val len = hypot(dx, dy)
        if (len < EPS) return Point2D(0.0, 0.0)
        val ux = dx / len
        val uy = dy / len
        return if (isClockwise(vertices)) {
            Point2D(uy, -ux)
        } else {
            Point2D(-uy, ux)
        }
    }

    /**
     * Aligns near-horizontal/near-vertical or near-90° sequential edges to exact 90°
     * while keeping edge lengths close to original and closing the polygon cleanly.
     */
    fun autoOrthogonalize(vertices: List<Point2D>, toleranceDeg: Double = 5.0): List<Point2D> {
        val n = vertices.size
        if (n < 3) return vertices

        val tolRad = Math.toRadians(toleranceDeg)
        val halfPi = PI / 2.0

        val rawLengths = DoubleArray(n)
        val rawAngles = DoubleArray(n)
        var longestIdx = 0
        for (i in 0 until n) {
            val a = vertices[i]
            val b = vertices[(i + 1) % n]
            val dx = b.xMm - a.xMm
            val dy = b.yMm - a.yMm
            rawLengths[i] = hypot(dx, dy)
            rawAngles[i] = atan2(dy, dx)
            if (rawLengths[i] > rawLengths[longestIdx]) {
                longestIdx = i
            }
        }

        // Prefer axis-aligned reference (0 rad) if any edge is within tolerance of a cardinal axis.
        val hasAxisAlignedEdge = (0 until n).any { i ->
            rawLengths[i] > EPS && abs(angleDiffToNearestQuarterTurn(rawAngles[i], 0.0)) <= tolRad
        }
        val baseAngle = if (hasAxisAlignedEdge) {
            0.0
        } else {
            val a = rawAngles[longestIdx]
            a - round(a / halfPi) * halfPi
        }

        // Compute edge displacements in the baseAngle-aligned local frame so snapped edges
        // are strictly horizontal or vertical.
        val localDx = DoubleArray(n)
        val localDy = DoubleArray(n)
        var anySnapped = false
        for (i in 0 until n) {
            val len = rawLengths[i]
            if (len < EPS) continue
            val relAngle = rawAngles[i] - baseAngle
            val nearestCardinal = round(relAngle / halfPi) * halfPi
            val diff = normalizeAngle(relAngle - nearestCardinal)
            val finalRelAngle = if (abs(diff) <= tolRad) {
                anySnapped = true
                nearestCardinal
            } else {
                relAngle
            }
            val c = cos(finalRelAngle)
            val s = sin(finalRelAngle)
            localDx[i] = if (abs(c) < 1e-12) 0.0 else len * c
            localDy[i] = if (abs(s) < 1e-12) 0.0 else len * s
        }

        if (!anySnapped) return vertices

        // Distribute closure residuals proportionally along edges that actually contribute
        // to each axis, preserving exact 0°/90° orientations on snapped edges.
        val errX = localDx.sum()
        val weightX = localDx.sumOf { abs(it) }
        if (weightX > EPS && abs(errX) > EPS) {
            for (i in 0 until n) {
                val w = abs(localDx[i])
                if (w > EPS) {
                    localDx[i] -= errX * (w / weightX)
                }
            }
        }

        val errY = localDy.sum()
        val weightY = localDy.sumOf { abs(it) }
        if (weightY > EPS && abs(errY) > EPS) {
            for (i in 0 until n) {
                val w = abs(localDy[i])
                if (w > EPS) {
                    localDy[i] -= errY * (w / weightY)
                }
            }
        }

        val cosB = cos(baseAngle)
        val sinB = sin(baseAngle)
        val result = ArrayList<Point2D>(n)
        var curX = vertices[0].xMm
        var curY = vertices[0].yMm
        result.add(Point2D(curX, curY))
        for (i in 0 until n - 1) {
            val wx = localDx[i] * cosB - localDy[i] * sinB
            val wy = localDx[i] * sinB + localDy[i] * cosB
            curX += wx
            curY += wy
            result.add(Point2D(curX, curY))
        }
        return result
    }

    /**
     * Updates the length of [wallIndex] to [newLengthMm].
     * When adjacent edges are orthogonal (within ±5° of 90°), propagates the displacement
     * across connected perpendicular edges until a parallel edge absorbs the delta, keeping
     * rectangles, L-shapes, and T-shapes orthogonal.
     */
    fun updateWallLength(room: Room, wallIndex: Int, newLengthMm: Double): Room {
        val n = room.vertices.size
        if (n < 3 || newLengthMm <= 1.0) return room
        val idx = ((wallIndex % n) + n) % n
        val nextIdx = (idx + 1) % n

        val start = room.vertices[idx]
        val end = room.vertices[nextIdx]
        val currentLen = distanceMm(start, end)
        if (currentLen < EPS) return room

        val ux = (end.xMm - start.xMm) / currentLen
        val uy = (end.yMm - start.yMm) / currentLen
        val delta = newLengthMm - currentLen
        val shiftX = ux * delta
        val shiftY = uy * delta

        val orthoSinTol = sin(Math.toRadians(5.0))
        val updatedVertices = room.vertices.toMutableList()

        // Always shift the end vertex of the edited wall.
        updatedVertices[nextIdx] = Point2D(end.xMm + shiftX, end.yMm + shiftY)

        // Check if the wall immediately following nextIdx is perpendicular to wallIndex.
        // If so, propagate the shift along connected perpendicular edges until we reach an
        // edge that is parallel (or non-perpendicular) to wallIndex, which absorbs the delta.
        var cur = nextIdx
        while (true) {
            val following = (cur + 1) % n
            if (following == idx) break
            val pA = room.vertices[cur]
            val pB = room.vertices[following]
            val edgeLen = distanceMm(pA, pB)
            if (edgeLen < EPS) break
            val ex = (pB.xMm - pA.xMm) / edgeLen
            val ey = (pB.yMm - pA.yMm) / edgeLen
            val dotWithWall = abs(ex * ux + ey * uy)
            if (dotWithWall <= orthoSinTol) {
                updatedVertices[following] = Point2D(pB.xMm + shiftX, pB.yMm + shiftY)
                cur = following
            } else {
                break
            }
        }

        return RoomEditing.clampElementsToWalls(room.copy(vertices = updatedVertices))
    }

    fun roomLocalToWorld(point: Point2D, room: Room): Point2D {
        val rad = Math.toRadians(room.rotationDeg)
        val c = cos(rad)
        val s = sin(rad)
        return Point2D(
            xMm = point.xMm * c - point.yMm * s + room.offsetXMm,
            yMm = point.xMm * s + point.yMm * c + room.offsetYMm
        )
    }

    fun roomWorldVertices(room: Room): List<Point2D> =
        room.vertices.map { roomLocalToWorld(it, room) }

    /** The same room described directly in apartment coordinates, without offset and rotation. */
    fun roomInWorld(room: Room): Room = room.copy(
        vertices = roomWorldVertices(room),
        interiorElements = room.interiorElements.map {
            it.copy(center = roomLocalToWorld(it.center, room), rotationDeg = it.rotationDeg + room.rotationDeg)
        },
        offsetXMm = 0.0,
        offsetYMm = 0.0,
        rotationDeg = 0.0
    )

    fun boundingBox(points: List<Point2D>): BoundingBox {
        if (points.isEmpty()) return BoundingBox(0.0, 0.0, 0.0, 0.0)
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (p in points) {
            if (p.xMm < minX) minX = p.xMm
            if (p.yMm < minY) minY = p.yMm
            if (p.xMm > maxX) maxX = p.xMm
            if (p.yMm > maxY) maxY = p.yMm
        }
        return BoundingBox(minX, minY, maxX, maxY)
    }

    fun apartmentBoundingBox(apartment: Apartment): BoundingBox {
        val allPoints = apartment.rooms.flatMap { roomWorldVertices(it) }
        return boundingBox(allPoints)
    }

    /**
     * Checks opposite-facing parallel walls between [movingRoom] and [otherRooms] in world space.
     * Priority 1: Door-to-door snapping — aligns opposite doors dead-on across a shared partition wall
     * and returns [SnapResult.doorMatch] so they can be auto-linked as shared doors.
     * Priority 2: Wall-to-wall snapping at partition thickness gap + optional endpoint alignment.
     */
    fun snapRoomToApartment(
        movingRoom: Room,
        otherRooms: List<Room>,
        snapThresholdMm: Double = 220.0
    ): SnapResult {
        val movingVerts = roomWorldVertices(movingRoom)
        if (movingVerts.size < 2 || otherRooms.isEmpty()) {
            return SnapResult(movingRoom.offsetXMm, movingRoom.offsetYMm, snapped = false)
        }

        // Priority 1: Door-to-door magnetic snap with rigid angle alignment (±25°)
        // Never bends any wall — rigidly rotates the moving room so the two door walls become 100% parallel.
        val doorGapTol = snapThresholdMm * 1.7
        val doorTanTol = 500.0
        val doorAngleTolDeg = 25.0
        var bestDoorScore = Double.POSITIVE_INFINITY
        var bestDoorShiftX = 0.0
        var bestDoorShiftY = 0.0
        var bestDoorRotDeg = movingRoom.rotationDeg
        var bestDoorMatch: DoorSnapMatch? = null

        val movingDoors = movingRoom.wallElements.filter {
            it.type == WallElementType.DOOR && it.wallIndex in movingVerts.indices
        }
        if (movingDoors.isNotEmpty()) {
            for (mDoor in movingDoors) {
                val i = mDoor.wallIndex
                val a1Raw = movingVerts[i]
                val a2Raw = movingVerts[(i + 1) % movingVerts.size]
                if (distanceMm(a1Raw, a2Raw) < EPS) continue

                val n1Raw = outwardNormal(movingVerts, i)
                val ang1Deg = Math.toDegrees(atan2(n1Raw.yMm, n1Raw.xMm))
                val thick1 = movingRoom.thicknessForWall(i)

                for (other in otherRooms) {
                    val otherVerts = roomWorldVertices(other)
                    if (otherVerts.size < 2) continue
                    val otherDoors = other.wallElements.filter {
                        it.type == WallElementType.DOOR && it.wallIndex in otherVerts.indices
                    }
                    for (oDoor in otherDoors) {
                        val j = oDoor.wallIndex
                        val b1 = otherVerts[j]
                        val b2 = otherVerts[(j + 1) % otherVerts.size]
                        val len2 = distanceMm(b1, b2)
                        if (len2 < EPS) continue

                        val n2 = outwardNormal(otherVerts, j)
                        val ang2Deg = Math.toDegrees(atan2(n2.yMm, n2.xMm))
                        // Moving wall's outward normal must oppose other wall's outward normal (ang2 + 180°)
                        val rotDelta = normalizeSignedDegrees((ang2Deg + 180.0) - ang1Deg)
                        if (abs(rotDelta) > doorAngleTolDeg) continue

                        val candidateRotDeg = ((movingRoom.rotationDeg + rotDelta) % 360.0 + 360.0) % 360.0
                        val rotatedRoom = movingRoom.copy(rotationDeg = candidateRotDeg)
                        val rotVerts = roomWorldVertices(rotatedRoom)
                        val a1 = rotVerts[i]
                        val a2 = rotVerts[(i + 1) % rotVerts.size]
                        val len1 = distanceMm(a1, a2)
                        if (len1 < EPS) continue

                        val n1 = outwardNormal(rotVerts, i)
                        val t1x = (a2.xMm - a1.xMm) / len1
                        val t1y = (a2.yMm - a1.yMm) / len1
                        val mCenterDist = mDoor.offsetFromStartMm + mDoor.widthMm / 2.0
                        val mCenter = Point2D(a1.xMm + t1x * mCenterDist, a1.yMm + t1y * mCenterDist)

                        val t2x = (b2.xMm - b1.xMm) / len2
                        val t2y = (b2.yMm - b1.yMm) / len2
                        val oCenterDist = oDoor.offsetFromStartMm + oDoor.widthMm / 2.0
                        val oCenter = Point2D(b1.xMm + t2x * oCenterDist, b1.yMm + t2y * oCenterDist)

                        val currentGap = (b1.xMm - a1.xMm) * n1.xMm + (b1.yMm - a1.yMm) * n1.yMm
                        val targetGap = max(thick1, other.thicknessForWall(j)).toDouble()
                        val gapDelta = currentGap - targetGap
                        val tanDelta = (oCenter.xMm - mCenter.xMm) * t1x + (oCenter.yMm - mCenter.yMm) * t1y

                        if (abs(gapDelta) <= doorGapTol && abs(tanDelta) <= doorTanTol) {
                            val score = hypot(gapDelta, tanDelta) + abs(rotDelta) * 2.0
                            if (score < bestDoorScore) {
                                bestDoorScore = score
                                bestDoorShiftX = n1.xMm * gapDelta + t1x * tanDelta
                                bestDoorShiftY = n1.yMm * gapDelta + t1y * tanDelta
                                bestDoorRotDeg = candidateRotDeg
                                bestDoorMatch = DoorSnapMatch(
                                    movingElementId = mDoor.id,
                                    targetRoomId = other.id,
                                    targetElementId = oDoor.id
                                )
                            }
                        }
                    }
                }
            }
        }

        if (bestDoorMatch != null) {
            return SnapResult(
                offsetXMm = movingRoom.offsetXMm + bestDoorShiftX,
                offsetYMm = movingRoom.offsetYMm + bestDoorShiftY,
                snapped = true,
                doorMatch = bestDoorMatch,
                rotationDeg = bestDoorRotDeg
            )
        }

        // Priority 2: Standard wall-to-wall snap
        var bestGapError = Double.POSITIVE_INFINITY
        var bestShiftX = 0.0
        var bestShiftY = 0.0
        var found = false

        for (i in movingVerts.indices) {
            val a1 = movingVerts[i]
            val a2 = movingVerts[(i + 1) % movingVerts.size]
            val len1 = distanceMm(a1, a2)
            if (len1 < EPS) continue

            val n1 = outwardNormal(movingVerts, i)
            val t1x = (a2.xMm - a1.xMm) / len1
            val t1y = (a2.yMm - a1.yMm) / len1
            val thick1 = movingRoom.thicknessForWall(i)

            val projA1 = a1.xMm * t1x + a1.yMm * t1y
            val projA2 = a2.xMm * t1x + a2.yMm * t1y
            val aMin = min(projA1, projA2)
            val aMax = max(projA1, projA2)

            for (other in otherRooms) {
                val otherVerts = roomWorldVertices(other)
                if (otherVerts.size < 2) continue
                for (j in otherVerts.indices) {
                    val b1 = otherVerts[j]
                    val b2 = otherVerts[(j + 1) % otherVerts.size]
                    val len2 = distanceMm(b1, b2)
                    if (len2 < EPS) continue

                    val n2 = outwardNormal(otherVerts, j)
                    val normalDot = n1.xMm * n2.xMm + n1.yMm * n2.yMm
                    if (normalDot > -0.985) continue // must be opposite-facing & parallel

                    val projB1 = b1.xMm * t1x + b1.yMm * t1y
                    val projB2 = b2.xMm * t1x + b2.yMm * t1y
                    val bMin = min(projB1, projB2)
                    val bMax = max(projB1, projB2)

                    // Require lateral overlap (or proximity within snapThresholdMm).
                    if (max(aMin, bMin) > min(aMax, bMax) + snapThresholdMm) continue

                    val currentGap = (b1.xMm - a1.xMm) * n1.xMm + (b1.yMm - a1.yMm) * n1.yMm
                    val targetGap = max(thick1, other.thicknessForWall(j)).toDouble()
                    val gapDelta = currentGap - targetGap
                    val absErr = abs(gapDelta)

                    if (absErr <= snapThresholdMm && absErr < bestGapError) {
                        bestGapError = absErr
                        var sx = n1.xMm * gapDelta
                        var sy = n1.yMm * gapDelta

                        // Optional endpoint alignment along wall tangent.
                        val alignCandidates = doubleArrayOf(
                            bMin - aMin,
                            bMax - aMax,
                            bMin - aMax,
                            bMax - aMin
                        )
                        var bestTangential = 0.0
                        var bestTangentialAbs = Double.POSITIVE_INFINITY
                        for (cand in alignCandidates) {
                            val ac = abs(cand)
                            if (ac <= snapThresholdMm && ac < bestTangentialAbs) {
                                bestTangentialAbs = ac
                                bestTangential = cand
                            }
                        }
                        if (bestTangentialAbs <= snapThresholdMm) {
                            sx += t1x * bestTangential
                            sy += t1y * bestTangential
                        }

                        bestShiftX = sx
                        bestShiftY = sy
                        found = true
                    }
                }
            }
        }

        return if (found) {
            SnapResult(
                offsetXMm = movingRoom.offsetXMm + bestShiftX,
                offsetYMm = movingRoom.offsetYMm + bestShiftY,
                snapped = true,
                rotationDeg = movingRoom.rotationDeg
            )
        } else {
            SnapResult(
                movingRoom.offsetXMm,
                movingRoom.offsetYMm,
                snapped = false,
                rotationDeg = movingRoom.rotationDeg
            )
        }
    }

    private fun normalizeSignedDegrees(deg: Double): Double {
        var a = deg % 360.0
        if (a > 180.0) a -= 360.0
        if (a <= -180.0) a += 360.0
        return a
    }

    /**
     * Gentle predictive snapping while dragging a room corner in 2D:
     * 1) Snaps X/Y to align at 90° with adjacent vertices within [axisSnapThresholdMm].
     * 2) Snaps wall length to match another wall (e.g. opposite wall) within [lengthSnapThresholdMm].
     */
    fun snapDraggedVertex(
        vertices: List<Point2D>,
        draggingIndex: Int,
        rawPoint: Point2D,
        axisSnapThresholdMm: Double = 80.0,
        lengthSnapThresholdMm: Double = 60.0
    ): VertexSnapResult {
        val n = vertices.size
        if (n < 3 || draggingIndex !in 0 until n) return VertexSnapResult(rawPoint)

        val prev = vertices[(draggingIndex - 1 + n) % n]
        val next = vertices[(draggingIndex + 1) % n]

        var x = rawPoint.xMm
        var y = rawPoint.yMm
        var snappedAxisX = false
        var snappedAxisY = false
        val guides = mutableListOf<Pair<Point2D, Point2D>>()

        // 1. Axis / right-angle alignment to adjacent vertices
        val dxPrev = abs(x - prev.xMm)
        val dxNext = abs(x - next.xMm)
        if (dxPrev <= axisSnapThresholdMm && dxPrev <= dxNext) {
            x = prev.xMm
            snappedAxisX = true
            guides.add(prev to Point2D(x, y))
        } else if (dxNext <= axisSnapThresholdMm) {
            x = next.xMm
            snappedAxisX = true
            guides.add(next to Point2D(x, y))
        }

        val dyPrev = abs(y - prev.yMm)
        val dyNext = abs(y - next.yMm)
        if (dyPrev <= axisSnapThresholdMm && dyPrev <= dyNext) {
            y = prev.yMm
            snappedAxisY = true
            guides.add(prev to Point2D(x, y))
        } else if (dyNext <= axisSnapThresholdMm) {
            y = next.yMm
            snappedAxisY = true
            guides.add(next to Point2D(x, y))
        }

        // 2. Equal-length snap against non-adjacent walls (e.g. opposite wall)
        val otherWallLengths = (0 until n)
            .filter { wIdx ->
                val wEnd = (wIdx + 1) % n
                wIdx != draggingIndex && wEnd != draggingIndex
            }
            .map { wIdx -> distanceMm(vertices[wIdx], vertices[(wIdx + 1) % n]) }
            .filter { it >= 100.0 }

        var matchedLen: Double? = null
        if (otherWallLengths.isNotEmpty()) {
            // If aligned vertically with prev (x == prev.x), try matching prev->dragged length
            if (snappedAxisX && !snappedAxisY) {
                val curLen = abs(y - prev.yMm)
                val target = otherWallLengths.minByOrNull { abs(it - curLen) }
                if (target != null && abs(target - curLen) <= lengthSnapThresholdMm) {
                    val sign = if (y >= prev.yMm) 1.0 else -1.0
                    y = prev.yMm + sign * target
                    matchedLen = target
                }
            } else if (snappedAxisY && !snappedAxisX) {
                val curLen = abs(x - prev.xMm)
                val target = otherWallLengths.minByOrNull { abs(it - curLen) }
                if (target != null && abs(target - curLen) <= lengthSnapThresholdMm) {
                    val sign = if (x >= prev.xMm) 1.0 else -1.0
                    x = prev.xMm + sign * target
                    matchedLen = target
                }
            } else if (!snappedAxisX && !snappedAxisY) {
                // Free-drag radial equal-length snap along prev->raw direction
                val curLen = hypot(x - prev.xMm, y - prev.yMm)
                val target = otherWallLengths.minByOrNull { abs(it - curLen) }
                if (target != null && curLen > 10.0 && abs(target - curLen) <= lengthSnapThresholdMm) {
                    val scale = target / curLen
                    x = prev.xMm + (x - prev.xMm) * scale
                    y = prev.yMm + (y - prev.yMm) * scale
                    matchedLen = target
                }
            }
        }

        val finalPt = Point2D(x, y)
        val finalGuides = guides.map { (anchor, _) -> anchor to finalPt }
        return VertexSnapResult(
            point = finalPt,
            snappedRightAngle = snappedAxisX || snappedAxisY,
            matchedWallLengthMm = matchedLen,
            guideLines = finalGuides
        )
    }

    fun createRectangleRoom(
        name: String,
        widthMm: Int,
        heightMm: Int,
        ceilingHeightMm: Int = 2500
    ): Room {
        val w = widthMm.coerceAtLeast(100).toDouble()
        val h = heightMm.coerceAtLeast(100).toDouble()
        return Room(
            name = name,
            vertices = listOf(
                Point2D(0.0, 0.0),
                Point2D(w, 0.0),
                Point2D(w, h),
                Point2D(0.0, h)
            ),
            ceilingHeightMm = ceilingHeightMm
        )
    }

    fun createLShapeRoom(
        name: String,
        totalWidthMm: Int,
        totalHeightMm: Int,
        cutWidthMm: Int,
        cutHeightMm: Int,
        ceilingHeightMm: Int = 2500
    ): Room {
        val totalW = totalWidthMm.coerceAtLeast(200).toDouble()
        val totalH = totalHeightMm.coerceAtLeast(200).toDouble()
        val cutW = cutWidthMm.toDouble().coerceIn(100.0, totalW - 100.0)
        val cutH = cutHeightMm.toDouble().coerceIn(100.0, totalH - 100.0)
        return Room(
            name = name,
            vertices = listOf(
                Point2D(0.0, 0.0),
                Point2D(totalW - cutW, 0.0),
                Point2D(totalW - cutW, cutH),
                Point2D(totalW, cutH),
                Point2D(totalW, totalH),
                Point2D(0.0, totalH)
            ),
            ceilingHeightMm = ceilingHeightMm
        )
    }

    fun createTShapeRoom(
        name: String,
        topWidthMm: Int,
        topDepthMm: Int,
        stemWidthMm: Int,
        stemDepthMm: Int,
        ceilingHeightMm: Int = 2500
    ): Room {
        val topW = topWidthMm.coerceAtLeast(300).toDouble()
        val topD = topDepthMm.coerceAtLeast(100).toDouble()
        val stemW = stemWidthMm.toDouble().coerceIn(100.0, topW - 100.0)
        val stemD = stemDepthMm.coerceAtLeast(100).toDouble()
        val side = (topW - stemW) / 2.0
        return Room(
            name = name,
            vertices = listOf(
                Point2D(0.0, 0.0),
                Point2D(topW, 0.0),
                Point2D(topW, topD),
                Point2D(side + stemW, topD),
                Point2D(side + stemW, topD + stemD),
                Point2D(side, topD + stemD),
                Point2D(side, topD),
                Point2D(0.0, topD)
            ),
            ceilingHeightMm = ceilingHeightMm
        )
    }

    fun formatLength(mm: Double, unit: DisplayUnit): String = when (unit) {
        DisplayUnit.METERS -> {
            val formatted = String.format(Locale.US, "%.2f", mm / 1000.0).replace('.', ',')
            "$formatted m"
        }
        DisplayUnit.CENTIMETERS -> {
            val cm = mm / 10.0
            val rounded = cm.roundToLong()
            if (abs(cm - rounded) < 0.05) {
                "$rounded cm"
            } else {
                val formatted = String.format(Locale.US, "%.1f", cm).replace('.', ',')
                "$formatted cm"
            }
        }
        DisplayUnit.MILLIMETERS -> "${mm.roundToLong()} mm"
    }

    fun formatArea(sqM: Double): String {
        val formatted = String.format(Locale.US, "%.2f", sqM).replace('.', ',')
        return "$formatted m²"
    }

    private fun signedArea2Mm2(vertices: List<Point2D>): Double {
        if (vertices.size < 3) return 0.0
        var sum = 0.0
        for (i in vertices.indices) {
            val a = vertices[i]
            val b = vertices[(i + 1) % vertices.size]
            sum += a.xMm * b.yMm - b.xMm * a.yMm
        }
        return sum
    }

    private fun angleDiffToNearestQuarterTurn(angle: Double, baseAngle: Double): Double {
        val halfPi = PI / 2.0
        val rel = angle - baseAngle
        val nearest = round(rel / halfPi) * halfPi
        return normalizeAngle(rel - nearest)
    }

    private fun normalizeAngle(angle: Double): Double {
        var a = angle
        while (a > PI) a -= 2.0 * PI
        while (a < -PI) a += 2.0 * PI
        return a
    }
}
