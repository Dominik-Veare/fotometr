package cz.fotometr.app.ui.ar

import android.content.Context
import android.hardware.display.DisplayManager
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.Surface
import com.google.ar.core.Anchor
import com.google.ar.core.Coordinates2d
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import cz.fotometr.app.domain.geometry.LengthLimits
import cz.fotometr.app.domain.geometry.RoomEditing
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Active scanning phase used to prioritize ARCore hit-test targets and 3D overlays.
 */
enum class ArScanMode {
    FLOOR,
    CEILING,
    OPENING,
    REVIEW
}

/** Cursor on a measured wall. */
data class WallPoint(val wallIndex: Int, val offsetMm: Int, val wallLengthMm: Int, val heightMm: Int)

/** Result of capturing one of the four points that define a corner hidden behind furniture. */
sealed interface HiddenCornerCapture {
    data object PointAdded : HiddenCornerCapture
    data class CornerAdded(val corner: Point2D) : HiddenCornerCapture
    /** Both points of one wall are almost at the same place. */
    data object TooClose : HiddenCornerCapture
    data object WallsDoNotMeet : HiddenCornerCapture
}

/**
 * OpenGL ES 2.0 renderer for the ARCore room scanner.
 *
 * Stability architecture:
 * - FLOOR mode locks onto the detected horizontal floor plane via an ARCore [Anchor] and uses
 *   exact camera-ray / infinite-floor-plane intersection (no noisy DepthPoint/feature-cloud jumping).
 * - Every captured floor corner is stored as an ARCore [Anchor] so placed points remain glued
 *   to physical room corners as ARCore refines its SLAM map.
 * - CEILING and OPENING modes intersect the camera ray directly with the vertical wall planes
 *   established in Step 1, working reliably even on untextured white walls and ceilings.
 */
class ArGlRenderer(
    private val context: Context,
    private val onTrackingUpdate: (
        isTracking: Boolean,
        hasValidHit: Boolean,
        liveDistanceFromLastMm: Double?,
        liveHeightFromFloorMm: Double?
    ) -> Unit
) : GLSurfaceView.Renderer {

    private val stateLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var session: Session? = null
    private var textureBoundSession: Session? = null

    @Volatile
    private var scanMode: ArScanMode = ArScanMode.FLOOR

    @Volatile
    private var lockRightAngles: Boolean = false

    private var viewportWidth: Int = 1
    private var viewportHeight: Int = 1
    @Volatile
    private var viewportChanged: Boolean = false

    // Locked floor plane anchor + fallback floor Y
    private var floorPlaneAnchor: Anchor? = null
    private var lockedFloorY: Float? = null

    // Captured floor corners backed by real ARCore Anchors (plus fallback XYZ if anchor unavailable)
    private class CornerNode(
        var anchor: Anchor?,
        var fallbackWorld: FloatArray
    ) {
        fun worldPos(floorYOverride: Float?): FloatArray {
            val a = anchor
            val raw = if (a != null && a.trackingState == TrackingState.TRACKING) {
                val p = a.pose
                floatArrayOf(p.tx(), p.ty(), p.tz())
            } else {
                fallbackWorld
            }
            return if (floorYOverride != null) {
                floatArrayOf(raw[0], floorYOverride, raw[2])
            } else {
                raw
            }
        }

        fun detach() {
            try {
                anchor?.detach()
            } catch (_: Exception) {
            }
            anchor = null
        }
    }

    private val floorCorners = mutableListOf<CornerNode>()
    private var placedWallElements: List<WallElement> = emptyList()
    private var pendingOpeningFirstCornerWorld: FloatArray? = null
    /** Points at the foot of two walls that meet in a hidden corner, two for each wall. */
    private val hiddenCornerPoints = mutableListOf<FloatArray>()
    @Volatile
    private var hiddenCornerMode = false
    /** Windows and similar elements are measured by two opposite corners, doors just along the floor. */
    @Volatile
    private var measuresOpeningHeight = false
    /** Active wall-locked opening start: (wallIndex, offsetMeters along wall) */
    private var pendingOpeningWallStart: Pair<Int, Float>? = null
    /** Latest projected cursor on a measured wall: (wallIndex, offsetMeters, wallLengthMeters, worldPos) */
    private var latestWallProjection: WallProjection? = null
    private var latestHitWorldPos: FloatArray? = null
    private var smoothedReticlePos: FloatArray? = null

    private data class WallProjection(
        val wallIndex: Int,
        val offsetMeters: Float,
        val wallLengthMeters: Float,
        val worldPos: FloatArray,
        /** Height of the aimed point above the floor. */
        val heightMeters: Float = 0f
    ) {
        fun toWallPoint() = WallPoint(
            wallIndex = wallIndex,
            offsetMm = (offsetMeters * 1000f).roundToInt(),
            wallLengthMm = (wallLengthMeters * 1000f).roundToInt(),
            heightMm = (heightMeters * 1000f).roundToInt()
        )
    }

    // Throttle UI callbacks (~20 Hz)
    private var lastCallbackTimeMs: Long = 0L
    private var lastReportedTracking: Boolean = false
    private var lastReportedHit: Boolean = false

    // OpenGL handles — Camera background
    private var cameraTextureId: Int = -1
    private var bgProgram: Int = 0
    private var bgPositionAttrib: Int = 0
    private var bgTexCoordAttrib: Int = 0
    private var bgTextureUniform: Int = 0

    // OpenGL handles — 3D overlay lines & points
    private var overlayProgram: Int = 0
    private var overlayPositionAttrib: Int = 0
    private var overlayMvpUniform: Int = 0
    private var overlayColorUniform: Int = 0
    private var overlayPointSizeUniform: Int = 0

    // Reusable matrices
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val invVpMatrix = FloatArray(16)

    // Full-screen NDC quad for camera feed
    private val quadCoordsBuffer: FloatBuffer = createFloatBuffer(
        floatArrayOf(
            -1.0f, -1.0f,
            -1.0f, 1.0f,
            1.0f, -1.0f,
            1.0f, 1.0f
        )
    )
    private val quadTexCoordsBuffer: FloatBuffer = createFloatBuffer(
        floatArrayOf(
            0.0f, 1.0f,
            0.0f, 0.0f,
            1.0f, 1.0f,
            1.0f, 0.0f
        )
    )
    private var texCoordsInitialized: Boolean = false

    /** Shared by all overlay draw calls, a new buffer for each of them would mean garbage in every frame. */
    private var overlayBuffer: FloatBuffer = createFloatBuffer(FloatArray(24 * 3))

    fun setSession(newSession: Session?) {
        synchronized(stateLock) {
            session = newSession
            viewportChanged = true
            texCoordsInitialized = false
        }
    }

    fun setScanMode(mode: ArScanMode) {
        synchronized(stateLock) {
            scanMode = mode
            smoothedReticlePos = null
        }
    }

    fun setLockRightAngles(enabled: Boolean) {
        lockRightAngles = enabled
    }

    fun setMeasuresOpeningHeight(enabled: Boolean) {
        measuresOpeningHeight = enabled
    }

    /** While on, the cursor moves freely and [captureHiddenCornerPoint] collects points. */
    fun setHiddenCornerMode(enabled: Boolean) {
        synchronized(stateLock) {
            hiddenCornerMode = enabled
            hiddenCornerPoints.clear()
        }
    }

    fun setPlacedWallElements(elements: List<WallElement>) {
        synchronized(stateLock) {
            placedWallElements = elements.toList()
        }
    }

    fun setPendingOpeningFirstCorner(worldPos: FloatArray?) {
        synchronized(stateLock) {
            pendingOpeningFirstCornerWorld = worldPos?.copyOf()
            if (worldPos == null) {
                pendingOpeningWallStart = null
            }
        }
    }

    /** Current cursor on a wall, without changing the opening being measured. */
    fun peekCurrentWallPoint(): WallPoint? = synchronized(stateLock) { latestWallProjection?.toWallPoint() }

    /**
     * Captures the cursor on a measured wall as the first or second point of an opening.
     * Returns `null` if not aiming at a wall.
     */
    fun captureOpeningPointOnWall(): WallPoint? {
        synchronized(stateLock) {
            // The cursor stays on the wall of the first point, see onDrawFrame.
            val proj = latestWallProjection ?: return null
            val pending = pendingOpeningWallStart
            if (pending == null) {
                pendingOpeningWallStart = proj.wallIndex to proj.offsetMeters
                pendingOpeningFirstCornerWorld = proj.worldPos.copyOf()
            } else {
                if (proj.wallIndex != pending.first) return null
                pendingOpeningWallStart = null
                pendingOpeningFirstCornerWorld = null
            }
            return proj.toWallPoint()
        }
    }

    private fun currentFloorYLocked(): Float? {
        val anchor = floorPlaneAnchor
        if (anchor != null && anchor.trackingState == TrackingState.TRACKING) {
            val y = anchor.pose.ty()
            lockedFloorY = y
            return y
        }
        return lockedFloorY
    }

    /**
     * Captures the current center-screen floor hit as a real ARCore [Anchor] and returns its
     * room-local 2D coordinates in millimeters.
     */
    fun captureFloorCorner(): Point2D? {
        synchronized(stateLock) {
            val hit = latestHitWorldPos ?: return null
            return addCornerLocked(hit)
        }
    }

    /**
     * Captures a point at the foot of a wall next to a hidden corner. After two points on each of the
     * two walls the corner is added where the walls meet.
     */
    fun captureHiddenCornerPoint(): HiddenCornerCapture? {
        synchronized(stateLock) {
            val hit = latestHitWorldPos ?: return null
            val points = (hiddenCornerPoints + hit).map { Point2D(it[0] * 1000.0, it[2] * 1000.0) }
            if (points.size % 2 == 0 && !RoomEditing.isLongEnoughBase(points[points.size - 2], points.last())) {
                return HiddenCornerCapture.TooClose
            }
            if (points.size < 4) {
                hiddenCornerPoints += hit.copyOf()
                return HiddenCornerCapture.PointAdded
            }
            hiddenCornerPoints.clear()
            val corner = RoomEditing.hiddenCorner(points) ?: return HiddenCornerCapture.WallsDoNotMeet
            val world = floatArrayOf((corner.xMm / 1000.0).toFloat(), hit[1], (corner.yMm / 1000.0).toFloat())
            val floorY = currentFloorYLocked()
            val corners = floorCorners.map { it.worldPos(floorY) }
            val placed = if (lockRightAngles && corners.size >= 2) constrainToRightAngle(world, corners) else world
            return HiddenCornerCapture.CornerAdded(addCornerLocked(placed))
        }
    }

    /** Removes the last point captured for a hidden corner. */
    fun undoHiddenCornerPoint() {
        synchronized(stateLock) {
            if (hiddenCornerPoints.isNotEmpty()) hiddenCornerPoints.removeAt(hiddenCornerPoints.lastIndex)
        }
    }

    private fun addCornerLocked(position: FloatArray): Point2D {
        val floorY = currentFloorYLocked() ?: position[1]
        val worldPt = floatArrayOf(position[0], floorY, position[2])

        val cornerAnchor = try {
            session?.createAnchor(Pose.makeTranslation(worldPt[0], worldPt[1], worldPt[2]))
        } catch (e: Exception) {
            Log.w(TAG, "Could not create corner anchor, falling back to raw pose", e)
            null
        }

        if (floorPlaneAnchor == null && cornerAnchor != null) {
            floorPlaneAnchor = cornerAnchor
            lockedFloorY = worldPt[1]
        }

        floorCorners.add(CornerNode(cornerAnchor, worldPt))
        val origin = floorCorners.first().worldPos(floorY)
        return Point2D((worldPt[0] - origin[0]) * 1000.0, (worldPt[2] - origin[2]) * 1000.0)
    }

    /**
     * Returns all captured floor corners recomputed from their live ARCore Anchors
     * (benefits from SLAM refinement over the course of scanning).
     */
    fun getRefinedFloorVerticesMm(): List<Point2D> {
        synchronized(stateLock) {
            if (floorCorners.isEmpty()) return emptyList()
            val floorY = currentFloorYLocked()
            val origin = floorCorners.first().worldPos(floorY)
            return floorCorners.map { node ->
                val p = node.worldPos(floorY)
                Point2D((p[0] - origin[0]) * 1000.0, (p[2] - origin[2]) * 1000.0)
            }
        }
    }

    /**
     * Removes the most recently captured floor corner and detaches its ARCore Anchor.
     */
    fun undoFloorCorner() {
        synchronized(stateLock) {
            if (floorCorners.isNotEmpty()) {
                val removed = floorCorners.removeAt(floorCorners.lastIndex)
                if (removed.anchor !== floorPlaneAnchor) {
                    removed.detach()
                }
            }
        }
    }

    /**
     * Captures the ceiling height as the vertical Y delta from the locked floor plane, in mm.
     */
    fun captureCeilingHeightMm(): Int? {
        synchronized(stateLock) {
            val hit = latestHitWorldPos ?: return null
            val baseFloorY = currentFloorYLocked() ?: return null
            val deltaMm = ((hit[1] - baseFloorY) * 1000.0).roundToInt()
            return deltaMm.takeIf { it in LengthLimits.CEILING }
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.05f, 0.05f, 0.07f, 1.0f)

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        cameraTextureId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_S,
            GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_T,
            GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MIN_FILTER,
            GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MAG_FILTER,
            GLES20.GL_LINEAR
        )

        bgProgram = buildShaderProgram(BG_VERTEX_SHADER, BG_FRAGMENT_SHADER)
        bgPositionAttrib = GLES20.glGetAttribLocation(bgProgram, "a_Position")
        bgTexCoordAttrib = GLES20.glGetAttribLocation(bgProgram, "a_TexCoord")
        bgTextureUniform = GLES20.glGetUniformLocation(bgProgram, "sTexture")

        overlayProgram = buildShaderProgram(OVERLAY_VERTEX_SHADER, OVERLAY_FRAGMENT_SHADER)
        overlayPositionAttrib = GLES20.glGetAttribLocation(overlayProgram, "a_Position")
        overlayMvpUniform = GLES20.glGetUniformLocation(overlayProgram, "u_MvpMatrix")
        overlayColorUniform = GLES20.glGetUniformLocation(overlayProgram, "u_Color")
        overlayPointSizeUniform = GLES20.glGetUniformLocation(overlayProgram, "u_PointSize")

        textureBoundSession = null
        texCoordsInitialized = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        viewportChanged = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val currentSession = session ?: return

        try {
            if (currentSession !== textureBoundSession && cameraTextureId != -1) {
                currentSession.setCameraTextureName(cameraTextureId)
                textureBoundSession = currentSession
                viewportChanged = true
                texCoordsInitialized = false
            }

            if (viewportChanged) {
                val rotation = getDisplayRotation(context)
                currentSession.setDisplayGeometry(rotation, viewportWidth, viewportHeight)
                viewportChanged = false
            }

            val frame = currentSession.update()
            drawCameraBackground(frame)

            val camera = frame.camera
            val isTracking = camera.trackingState == TrackingState.TRACKING
            if (!isTracking) {
                synchronized(stateLock) {
                    latestHitWorldPos = null
                }
                dispatchTrackingUpdate(
                    isTracking = false,
                    hasValidHit = false,
                    liveDistanceFromLastMm = null,
                    liveHeightFromFloorMm = null
                )
                return
            }

            camera.getProjectionMatrix(projMatrix, 0, 0.05f, 100.0f)
            camera.getViewMatrix(viewMatrix, 0)
            Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
            val hasInverse = Matrix.invertM(invVpMatrix, 0, vpMatrix, 0)

            // Try to discover & lock the primary horizontal floor plane automatically
            ensureFloorPlaneLocked(currentSession, frame)

            val mode = scanMode
            val cornersSnapshot: List<FloatArray>
            val placedElementsSnapshot: List<WallElement>
            val openingFirstSnapshot: FloatArray?
            val hiddenPointsSnapshot: List<FloatArray>
            val floorY: Float?

            synchronized(stateLock) {
                floorY = currentFloorYLocked()
                cornersSnapshot = floorCorners.map { it.worldPos(floorY) }
                placedElementsSnapshot = placedWallElements
                openingFirstSnapshot = pendingOpeningFirstCornerWorld?.copyOf()
                hiddenPointsSnapshot = hiddenCornerPoints.toList()
            }

            val rawHitWorldPos = computeStableCenterHit(
                frame = frame,
                mode = mode,
                hasInverse = hasInverse,
                floorY = floorY,
                cornersWorld = cornersSnapshot
            )

            // Apply 90° right-angle lock in FLOOR mode when enabled and >= 2 corners exist
            val constrainedRawHit = if (mode == ArScanMode.FLOOR && lockRightAngles && !hiddenCornerMode &&
                rawHitWorldPos != null && cornersSnapshot.size >= 2
            ) {
                constrainToRightAngle(rawHitWorldPos, cornersSnapshot)
            } else {
                rawHitWorldPos
            }

            // In OPENING mode, project cursor directly onto the nearest (or active) measured wall line on the floor
            val wallProj: WallProjection? = if (mode == ArScanMode.OPENING && constrainedRawHit != null && cornersSnapshot.size >= 3) {
                val activeWallIdx = synchronized(stateLock) { pendingOpeningWallStart?.first }
                val onFloorLine = if (activeWallIdx != null) {
                    projectWorldPointOntoSpecificWall(constrainedRawHit, activeWallIdx, cornersSnapshot)
                } else {
                    projectWorldPointOntoNearestWall(constrainedRawHit, cornersSnapshot)
                }
                if (measuresOpeningHeight && onFloorLine != null) {
                    val base = onFloorLine.worldPos
                    val aimedY = constrainedRawHit[1].coerceAtLeast(base[1])
                    onFloorLine.copy(
                        worldPos = floatArrayOf(base[0], aimedY, base[2]),
                        heightMeters = aimedY - base[1]
                    )
                } else {
                    onFloorLine
                }
            } else {
                null
            }

            val finalTargetPos = wallProj?.worldPos ?: constrainedRawHit

            // Smooth the reticle gently to remove micro hand-shake without adding lag
            val hitWorldPos = smoothHit(finalTargetPos)

            val liveDistanceMm: Double?
            val liveHeightMm: Double?

            synchronized(stateLock) {
                latestHitWorldPos = hitWorldPos
                latestWallProjection = wallProj

                liveDistanceMm = when {
                    mode == ArScanMode.OPENING && wallProj != null -> {
                        val start = pendingOpeningWallStart
                        if (start != null && start.first == wallProj.wallIndex) {
                            abs(wallProj.offsetMeters - start.second).toDouble() * 1000.0
                        } else {
                            wallProj.offsetMeters.toDouble() * 1000.0
                        }
                    }
                    hitWorldPos != null && cornersSnapshot.isNotEmpty() -> {
                        val last = cornersSnapshot.last()
                        val dx = (hitWorldPos[0] - last[0]).toDouble()
                        val dz = (hitWorldPos[2] - last[2]).toDouble()
                        hypot(dx, dz) * 1000.0
                    }
                    else -> null
                }

                liveHeightMm = if (hitWorldPos != null && floorY != null) {
                    ((hitWorldPos[1] - floorY).toDouble() * 1000.0).coerceAtLeast(0.0)
                } else {
                    null
                }
            }

            dispatchTrackingUpdate(
                isTracking = true,
                hasValidHit = hitWorldPos != null,
                liveDistanceFromLastMm = liveDistanceMm,
                liveHeightFromFloorMm = liveHeightMm
            )

            drawOverlays(
                mode = mode,
                corners = cornersSnapshot,
                placedElements = placedElementsSnapshot,
                openingFirstCorner = openingFirstSnapshot,
                hiddenPoints = hiddenPointsSnapshot,
                currentHit = hitWorldPos,
                floorY = floorY
            )
        } catch (e: CameraNotAvailableException) {
            Log.w(TAG, "Camera not available during AR frame update", e)
        } catch (t: Throwable) {
            Log.w(TAG, "AR frame render skipped: ${t.message}")
        }
    }

    /**
     * Automatically detects the lowest, largest tracked HORIZONTAL_UPWARD_FACING plane (the floor)
     * and anchors it so [lockedFloorY] stays rock-solid for ray-plane intersection.
     */
    private fun ensureFloorPlaneLocked(currentSession: Session, frame: Frame) {
        synchronized(stateLock) {
            val existing = floorPlaneAnchor
            if (existing != null && existing.trackingState == TrackingState.TRACKING) {
                lockedFloorY = existing.pose.ty()
                return
            }
        }

        // Prefer a direct center hit on a horizontal upward-facing plane first
        val centerHits = frame.hitTest(viewportWidth / 2f, viewportHeight / 2f)
        val directFloorHit = centerHits.firstOrNull { hit ->
            val t = hit.trackable
            t is Plane &&
                t.trackingState == TrackingState.TRACKING &&
                t.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                t.isPoseInPolygon(hit.hitPose)
        }
        if (directFloorHit != null) {
            val plane = directFloorHit.trackable as Plane
            try {
                val anchor = plane.createAnchor(directFloorHit.hitPose)
                synchronized(stateLock) {
                    floorPlaneAnchor = anchor
                    lockedFloorY = anchor.pose.ty()
                }
                return
            } catch (_: Exception) {
            }
        }

        // Otherwise pick the largest horizontal upward-facing plane below camera height
        val camY = frame.camera.pose.ty()
        val bestFloorPlane = currentSession.getAllTrackables(Plane::class.java)
            .filter {
                it.trackingState == TrackingState.TRACKING &&
                    it.subsumedBy == null &&
                    it.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                    it.centerPose.ty() < camY - 0.4f &&
                    it.extentX * it.extentZ >= 0.15f
            }
            .maxByOrNull { it.extentX * it.extentZ }

        if (bestFloorPlane != null) {
            try {
                val anchor = bestFloorPlane.createAnchor(bestFloorPlane.centerPose)
                synchronized(stateLock) {
                    floorPlaneAnchor = anchor
                    lockedFloorY = anchor.pose.ty()
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Computes a stable 3D hit point for the center of the screen without noisy DepthPoint/Point jumping.
     */
    private fun computeStableCenterHit(
        frame: Frame,
        mode: ArScanMode,
        hasInverse: Boolean,
        floorY: Float?,
        cornersWorld: List<FloatArray>
    ): FloatArray? {
        val ray = if (hasInverse) computeCenterCameraRay() else null

        when (mode) {
            ArScanMode.FLOOR -> {
                // Best & smoothest: exact ray intersection with the locked infinite horizontal floor plane
                if (ray != null && floorY != null) {
                    val intersection = intersectRayWithHorizontalPlane(ray.first, ray.second, floorY)
                    if (intersection != null) return intersection
                }
                // Before floor plane is locked, only accept an actual HORIZONTAL_UPWARD_FACING Plane hit
                val hits = frame.hitTest(viewportWidth / 2f, viewportHeight / 2f)
                val planeHit = hits.firstOrNull { hit ->
                    val t = hit.trackable
                    t is Plane &&
                        t.trackingState == TrackingState.TRACKING &&
                        t.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                        t.isPoseInPolygon(hit.hitPose)
                }
                return planeHit?.hitPose?.let { floatArrayOf(it.tx(), it.ty(), it.tz()) }
            }

            ArScanMode.CEILING -> {
                // Priority 1: Intersect center ray with the measured vertical wall planes (works on plain white ceilings!)
                if (ray != null && cornersWorld.size >= 3 && floorY != null) {
                    val wallHit = intersectRayWithMeasuredWalls(ray.first, ray.second, cornersWorld, floorY)
                    if (wallHit != null && wallHit[1] - floorY >= 1.2f) {
                        return wallHit
                    }
                }
                // Priority 2: ARCore ceiling plane or depth point
                return fallbackArHitTest(frame, Plane.Type.HORIZONTAL_DOWNWARD_FACING)
            }

            ArScanMode.OPENING -> {
                // Priority 1: Intersect center ray directly with the measured vertical walls from Step 1
                if (ray != null && cornersWorld.size >= 3 && floorY != null) {
                    val wallHit = intersectRayWithMeasuredWalls(ray.first, ray.second, cornersWorld, floorY)
                    if (wallHit != null) return wallHit
                }
                // Priority 2: ARCore vertical plane or depth point
                return fallbackArHitTest(frame, Plane.Type.VERTICAL)
            }

            ArScanMode.REVIEW -> return null
        }
    }

    private fun fallbackArHitTest(frame: Frame, preferredPlaneType: Plane.Type): FloatArray? {
        val hits = frame.hitTest(viewportWidth / 2f, viewportHeight / 2f)
        if (hits.isEmpty()) return null

        hits.firstOrNull { hit ->
            val t = hit.trackable
            t is Plane &&
                t.trackingState == TrackingState.TRACKING &&
                t.type == preferredPlaneType &&
                t.isPoseInPolygon(hit.hitPose)
        }?.let { return floatArrayOf(it.hitPose.tx(), it.hitPose.ty(), it.hitPose.tz()) }

        hits.firstOrNull { hit ->
            val t = hit.trackable
            t is DepthPoint && t.trackingState == TrackingState.TRACKING
        }?.let { return floatArrayOf(it.hitPose.tx(), it.hitPose.ty(), it.hitPose.tz()) }

        return null
    }

    /**
     * Unprojects screen center NDC `(0, 0)` into a world-space `(origin, unitDirection)` ray.
     */
    private fun computeCenterCameraRay(): Pair<FloatArray, FloatArray>? {
        val nearNdc = floatArrayOf(0f, 0f, -1f, 1f)
        val farNdc = floatArrayOf(0f, 0f, 1f, 1f)
        val nearWorld = FloatArray(4)
        val farWorld = FloatArray(4)

        Matrix.multiplyMV(nearWorld, 0, invVpMatrix, 0, nearNdc, 0)
        Matrix.multiplyMV(farWorld, 0, invVpMatrix, 0, farNdc, 0)

        if (abs(nearWorld[3]) < 1e-6f || abs(farWorld[3]) < 1e-6f) return null

        val ox = nearWorld[0] / nearWorld[3]
        val oy = nearWorld[1] / nearWorld[3]
        val oz = nearWorld[2] / nearWorld[3]

        val fx = farWorld[0] / farWorld[3]
        val fy = farWorld[1] / farWorld[3]
        val fz = farWorld[2] / farWorld[3]

        val dx = fx - ox
        val dy = fy - oy
        val dz = fz - oz
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-6f) return null

        return floatArrayOf(ox, oy, oz) to floatArrayOf(dx / len, dy / len, dz / len)
    }

    private fun intersectRayWithHorizontalPlane(
        origin: FloatArray,
        dir: FloatArray,
        planeY: Float
    ): FloatArray? {
        // Must be aiming downward toward the floor plane
        if (dir[1] >= -0.05f) return null
        val t = (planeY - origin[1]) / dir[1]
        if (t < 0.2f || t > 15.0f) return null
        return floatArrayOf(
            origin[0] + dir[0] * t,
            planeY,
            origin[2] + dir[2] * t
        )
    }

    /**
     * Intersects the camera ray with the vertical wall segments formed by [cornersWorld].
     * Returns the closest intersection in front of the camera (`t > 0.2m`).
     */
    private fun intersectRayWithMeasuredWalls(
        origin: FloatArray,
        dir: FloatArray,
        cornersWorld: List<FloatArray>,
        floorY: Float
    ): FloatArray? {
        var bestT = Float.MAX_VALUE
        var bestPoint: FloatArray? = null
        val n = cornersWorld.size

        for (i in 0 until n) {
            val a = cornersWorld[i]
            val b = cornersWorld[(i + 1) % n]
            val wx = b[0] - a[0]
            val wz = b[2] - a[2]
            val wallLen = hypot(wx.toDouble(), wz.toDouble()).toFloat()
            if (wallLen < 0.05f) continue

            // Solve 2D ray-segment intersection in XZ plane:
            // originXZ + t * dirXZ = aXZ + u * wallXZ
            val denom = dir[0] * wz - dir[2] * wx
            if (abs(denom) < 1e-5f) continue

            val qx = a[0] - origin[0]
            val qz = a[2] - origin[2]
            val t = (qx * wz - qz * wx) / denom
            val u = (qx * dir[2] - qz * dir[0]) / denom

            if (t in 0.25f..15.0f && u in -0.03f..1.03f && t < bestT) {
                val hitY = origin[1] + dir[1] * t
                if (hitY >= floorY - 0.1f && hitY <= floorY + 8.0f) {
                    bestT = t
                    bestPoint = floatArrayOf(
                        origin[0] + dir[0] * t,
                        hitY,
                        origin[2] + dir[2] * t
                    )
                }
            }
        }
        return bestPoint
    }

    /**
     * Projects [rawHit] onto the exact 90° perpendicular axis relative to the previous wall segment.
     */
    private fun constrainToRightAngle(rawHit: FloatArray, cornersWorld: List<FloatArray>): FloatArray {
        val prev = cornersWorld[cornersWorld.size - 2]
        val curr = cornersWorld[cornersWorld.size - 1]
        val wx = curr[0] - prev[0]
        val wz = curr[2] - prev[2]
        val wLen = hypot(wx.toDouble(), wz.toDouble()).toFloat()
        if (wLen < 0.05f) return rawHit

        // Unit perpendicular vector to previous wall in XZ plane
        val px = -wz / wLen
        val pz = wx / wLen

        val vx = rawHit[0] - curr[0]
        val vz = rawHit[2] - curr[2]
        val proj = vx * px + vz * pz

        return floatArrayOf(
            curr[0] + px * proj,
            rawHit[1],
            curr[2] + pz * proj
        )
    }

    private fun projectWorldPointOntoNearestWall(
        worldPt: FloatArray,
        cornersWorld: List<FloatArray>
    ): WallProjection? {
        var best: WallProjection? = null
        var bestDist = Float.MAX_VALUE
        val n = cornersWorld.size
        for (i in 0 until n) {
            val proj = projectWorldPointOntoSpecificWall(worldPt, i, cornersWorld) ?: continue
            val d = hypot((worldPt[0] - proj.worldPos[0]).toDouble(), (worldPt[2] - proj.worldPos[2]).toDouble()).toFloat()
            if (d < bestDist) {
                bestDist = d
                best = proj
            }
        }
        return best
    }

    private fun projectWorldPointOntoSpecificWall(
        worldPt: FloatArray,
        wallIndex: Int,
        cornersWorld: List<FloatArray>
    ): WallProjection? {
        if (wallIndex !in cornersWorld.indices) return null
        val a = cornersWorld[wallIndex]
        val b = cornersWorld[(wallIndex + 1) % cornersWorld.size]
        val wx = b[0] - a[0]
        val wz = b[2] - a[2]
        val wallLen = hypot(wx.toDouble(), wz.toDouble()).toFloat()
        if (wallLen < 0.05f) return null

        val ux = wx / wallLen
        val uz = wz / wallLen
        val t = ((worldPt[0] - a[0]) * ux + (worldPt[2] - a[2]) * uz).coerceIn(0f, wallLen)
        val snappedWorld = floatArrayOf(
            a[0] + ux * t,
            a[1],
            a[2] + uz * t
        )
        return WallProjection(
            wallIndex = wallIndex,
            offsetMeters = t,
            wallLengthMeters = wallLen,
            worldPos = snappedWorld
        )
    }

    private fun smoothHit(raw: FloatArray?): FloatArray? {
        if (raw == null) {
            smoothedReticlePos = null
            return null
        }
        val prev = smoothedReticlePos
        if (prev == null) {
            smoothedReticlePos = raw.copyOf()
            return raw
        }
        val jumpDist = sqrt(
            (raw[0] - prev[0]) * (raw[0] - prev[0]) +
                (raw[1] - prev[1]) * (raw[1] - prev[1]) +
                (raw[2] - prev[2]) * (raw[2] - prev[2])
        )
        // If user panned quickly (> 12 cm), snap immediately; otherwise smooth gently
        val alpha = if (jumpDist > 0.12f) 1.0f else 0.42f
        val smoothed = floatArrayOf(
            prev[0] + (raw[0] - prev[0]) * alpha,
            prev[1] + (raw[1] - prev[1]) * alpha,
            prev[2] + (raw[2] - prev[2]) * alpha
        )
        smoothedReticlePos = smoothed
        return smoothed
    }

    private fun drawCameraBackground(frame: Frame) {
        if (!texCoordsInitialized || frame.hasDisplayGeometryChanged()) {
            quadCoordsBuffer.position(0)
            quadTexCoordsBuffer.position(0)
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                quadCoordsBuffer,
                Coordinates2d.TEXTURE_NORMALIZED,
                quadTexCoordsBuffer
            )
            texCoordsInitialized = true
        }

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)

        GLES20.glUseProgram(bgProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glUniform1i(bgTextureUniform, 0)

        quadCoordsBuffer.position(0)
        quadTexCoordsBuffer.position(0)
        GLES20.glVertexAttribPointer(bgPositionAttrib, 2, GLES20.GL_FLOAT, false, 0, quadCoordsBuffer)
        GLES20.glVertexAttribPointer(bgTexCoordAttrib, 2, GLES20.GL_FLOAT, false, 0, quadTexCoordsBuffer)
        GLES20.glEnableVertexAttribArray(bgPositionAttrib)
        GLES20.glEnableVertexAttribArray(bgTexCoordAttrib)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(bgPositionAttrib)
        GLES20.glDisableVertexAttribArray(bgTexCoordAttrib)
        GLES20.glDepthMask(true)
    }

    private fun drawOverlays(
        mode: ArScanMode,
        corners: List<FloatArray>,
        placedElements: List<WallElement>,
        openingFirstCorner: FloatArray?,
        hiddenPoints: List<FloatArray>,
        currentHit: FloatArray?,
        floorY: Float?
    ) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        GLES20.glUseProgram(overlayProgram)
        GLES20.glUniformMatrix4fv(overlayMvpUniform, 1, false, vpMatrix, 0)

        // 1. Draw captured floor polygon edges
        if (corners.size >= 2) {
            val closed = mode != ArScanMode.FLOOR && corners.size >= 3
            val lineVertices = FloatArray((corners.size + if (closed) 1 else 0) * 3)
            corners.forEachIndexed { idx, pt ->
                lineVertices[idx * 3] = pt[0]
                lineVertices[idx * 3 + 1] = pt[1]
                lineVertices[idx * 3 + 2] = pt[2]
            }
            if (closed) {
                val lastIdx = corners.size * 3
                lineVertices[lastIdx] = corners[0][0]
                lineVertices[lastIdx + 1] = corners[0][1]
                lineVertices[lastIdx + 2] = corners[0][2]
            }
            GLES20.glLineWidth(8.0f)
            drawPrimitives(
                vertices = lineVertices,
                mode = GLES20.GL_LINE_STRIP,
                r = 0.0f, g = 0.90f, b = 0.72f, a = 0.95f
            )
        }

        // 2. Preview line from last corner to current hit during FLOOR mode
        if (mode == ArScanMode.FLOOR && !hiddenCornerMode && corners.isNotEmpty() && currentHit != null) {
            val last = corners.last()
            val previewLine = floatArrayOf(
                last[0], last[1], last[2],
                currentHit[0], last[1], currentHit[2]
            )
            GLES20.glLineWidth(5.0f)
            drawPrimitives(
                vertices = previewLine,
                mode = GLES20.GL_LINES,
                r = 1.0f, g = 0.84f, b = 0.25f, a = 0.92f
            )
        }

        // 2b. Feet of the walls that meet in a hidden corner
        if (mode == ArScanMode.FLOOR && hiddenPoints.isNotEmpty()) {
            val ends = if (hiddenPoints.size % 2 == 1 && currentHit != null) hiddenPoints + currentHit else hiddenPoints
            GLES20.glLineWidth(8.0f)
            ends.chunked(2).filter { it.size == 2 }.forEach { (from, to) ->
                drawPrimitives(from + to, GLES20.GL_LINES, 1.0f, 0.65f, 0.0f, 0.95f)
            }
            hiddenPoints.forEach { drawHorizontalRing(it, 0.035f, 1.0f, 0.65f, 0.0f, 1.0f) }
        }

        // 3. Floor corner markers (ring + short vertical corner pin + bright center point)
        if (corners.isNotEmpty()) {
            val pointVertices = FloatArray(corners.size * 3)
            corners.forEachIndexed { idx, pt ->
                pointVertices[idx * 3] = pt[0]
                pointVertices[idx * 3 + 1] = pt[1]
                pointVertices[idx * 3 + 2] = pt[2]
                drawHorizontalRing(
                    center = pt,
                    radiusMeters = 0.045f,
                    r = 1.0f, g = 1.0f, b = 1.0f, a = 0.95f
                )
                // Short vertical corner pole (35 cm) so you can verify wall corner alignment
                val pin = floatArrayOf(
                    pt[0], pt[1], pt[2],
                    pt[0], pt[1] + 0.35f, pt[2]
                )
                GLES20.glLineWidth(4.0f)
                drawPrimitives(pin, GLES20.GL_LINES, 0.0f, 0.90f, 0.72f, 0.75f)
            }
            drawPrimitives(
                vertices = pointVertices,
                mode = GLES20.GL_POINTS,
                r = 0.0f, g = 0.90f, b = 0.72f, a = 1.0f,
                pointSize = 20.0f
            )
        }

        // 3b. Draw already-placed doors, windows, radiators, and niches directly in 3D on their walls
        if (corners.size >= 3 && placedElements.isNotEmpty()) {
            val baseFloorY = floorY ?: corners.first()[1]
            placedElements.forEach { elem ->
                if (elem.wallIndex !in corners.indices) return@forEach
                val a = corners[elem.wallIndex]
                val b = corners[(elem.wallIndex + 1) % corners.size]
                val wx = b[0] - a[0]
                val wz = b[2] - a[2]
                val wLen = hypot(wx.toDouble(), wz.toDouble()).toFloat()
                if (wLen < 0.05f) return@forEach

                val ux = wx / wLen
                val uz = wz / wLen
                val off0 = (elem.offsetFromStartMm / 1000f).coerceIn(0f, wLen)
                val off1 = ((elem.offsetFromStartMm + elem.widthMm) / 1000f).coerceIn(off0, wLen)
                val y0 = baseFloorY + elem.elevationMm / 1000f
                val y1 = baseFloorY + (elem.elevationMm + elem.heightMm) / 1000f

                val x0 = a[0] + ux * off0
                val z0 = a[2] + uz * off0
                val x1 = a[0] + ux * off1
                val z1 = a[2] + uz * off1

                val (r, g, bl) = when (elem.type) {
                    WallElementType.DOOR -> Triple(0.06f, 0.85f, 0.50f)
                    WallElementType.WINDOW -> Triple(0.22f, 0.74f, 0.97f)
                    WallElementType.RADIATOR -> Triple(0.96f, 0.62f, 0.04f)
                    WallElementType.NICHE, WallElementType.CUSTOM -> Triple(0.66f, 0.33f, 0.97f)
                }

                // Thick floor highlight bar along the wall + 3D rectangular frame on the wall
                val floorBar = floatArrayOf(
                    x0, baseFloorY + 0.015f, z0,
                    x1, baseFloorY + 0.015f, z1
                )
                GLES20.glLineWidth(12.0f)
                drawPrimitives(floorBar, GLES20.GL_LINES, r, g, bl, 1.0f)

                val frameLoop = floatArrayOf(
                    x0, y0, z0,
                    x1, y0, z1,
                    x1, y1, z1,
                    x0, y1, z0
                )
                GLES20.glLineWidth(6.0f)
                drawPrimitives(frameLoop, GLES20.GL_LINE_LOOP, r, g, bl, 0.95f)
            }
        }

        // 4. Opening segment highlighted directly along the measured wall line during OPENING mode
        if (mode == ArScanMode.OPENING) {
            if (openingFirstCorner != null && currentHit != null && measuresOpeningHeight) {
                // Element spanned between two opposite corners on the wall
                val x0 = openingFirstCorner[0]
                val y0 = openingFirstCorner[1]
                val z0 = openingFirstCorner[2]
                val spanned = floatArrayOf(
                    x0, y0, z0,
                    currentHit[0], y0, currentHit[2],
                    currentHit[0], currentHit[1], currentHit[2],
                    x0, currentHit[1], z0
                )
                GLES20.glLineWidth(8.0f)
                drawPrimitives(spanned, GLES20.GL_LINE_LOOP, 1.0f, 0.65f, 0.0f, 1.0f)
            } else if (openingFirstCorner != null && currentHit != null) {
                val wallOpeningSegment = floatArrayOf(
                    openingFirstCorner[0], openingFirstCorner[1] + 0.015f, openingFirstCorner[2],
                    currentHit[0], currentHit[1] + 0.015f, currentHit[2]
                )
                GLES20.glLineWidth(14.0f)
                drawPrimitives(
                    vertices = wallOpeningSegment,
                    mode = GLES20.GL_LINES,
                    r = 1.0f, g = 0.65f, b = 0.0f, a = 1.0f
                )
                // Vertical end-posts on the wall so the opening span is crystal clear
                val post1 = floatArrayOf(
                    openingFirstCorner[0], openingFirstCorner[1], openingFirstCorner[2],
                    openingFirstCorner[0], openingFirstCorner[1] + 1.2f, openingFirstCorner[2]
                )
                val post2 = floatArrayOf(
                    currentHit[0], currentHit[1], currentHit[2],
                    currentHit[0], currentHit[1] + 1.2f, currentHit[2]
                )
                GLES20.glLineWidth(5.0f)
                drawPrimitives(post1, GLES20.GL_LINES, 1.0f, 0.65f, 0.0f, 0.9f)
                drawPrimitives(post2, GLES20.GL_LINES, 1.0f, 0.65f, 0.0f, 0.9f)
            } else if (currentHit != null) {
                // Single sliding vertical guide on the wall before 1st point is tapped
                val guideFrom = if (measuresOpeningHeight) floorY ?: currentHit[1] else currentHit[1]
                val guideTo = if (measuresOpeningHeight) currentHit[1] else currentHit[1] + 1.2f
                val guide = floatArrayOf(
                    currentHit[0], guideFrom, currentHit[2],
                    currentHit[0], guideTo, currentHit[2]
                )
                GLES20.glLineWidth(5.0f)
                drawPrimitives(guide, GLES20.GL_LINES, 1.0f, 0.78f, 0.2f, 0.85f)
            }
        }

        // 5. Center aiming reticle in 3D world space at current hit
        if (mode != ArScanMode.REVIEW && currentHit != null) {
            if (mode == ArScanMode.FLOOR) {
                drawHorizontalRing(
                    center = currentHit,
                    radiusMeters = 0.065f,
                    r = 0.18f, g = 0.95f, b = 0.55f, a = 0.95f
                )
                // Vertical laser guide rising from floor reticle up the wall corner (2.4 m)
                val laserLine = floatArrayOf(
                    currentHit[0], currentHit[1], currentHit[2],
                    currentHit[0], currentHit[1] + 2.4f, currentHit[2]
                )
                GLES20.glLineWidth(3.0f)
                drawPrimitives(laserLine, GLES20.GL_LINES, 1.0f, 1.0f, 1.0f, 0.55f)
            } else if (mode == ArScanMode.CEILING && floorY != null) {
                // Vertical height measurement line from floor up to ceiling aim point
                val heightLine = floatArrayOf(
                    currentHit[0], floorY, currentHit[2],
                    currentHit[0], currentHit[1], currentHit[2]
                )
                GLES20.glLineWidth(5.0f)
                drawPrimitives(heightLine, GLES20.GL_LINES, 1.0f, 0.84f, 0.25f, 0.92f)
            }
            draw3DCross(
                center = currentHit,
                armMeters = 0.04f,
                r = 1.0f, g = 1.0f, b = 1.0f, a = 0.95f
            )
        }

        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun drawHorizontalRing(
        center: FloatArray,
        radiusMeters: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
        segments: Int = 24
    ) {
        val verts = FloatArray(segments * 3)
        for (i in 0 until segments) {
            val angle = (2.0 * Math.PI * i) / segments
            verts[i * 3] = center[0] + (cos(angle) * radiusMeters).toFloat()
            verts[i * 3 + 1] = center[1]
            verts[i * 3 + 2] = center[2] + (sin(angle) * radiusMeters).toFloat()
        }
        GLES20.glLineWidth(5.0f)
        drawPrimitives(verts, GLES20.GL_LINE_LOOP, r, g, b, a)
    }

    private fun draw3DCross(
        center: FloatArray,
        armMeters: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ) {
        val verts = floatArrayOf(
            center[0] - armMeters, center[1], center[2],
            center[0] + armMeters, center[1], center[2],
            center[0], center[1] - armMeters, center[2],
            center[0], center[1] + armMeters, center[2],
            center[0], center[1], center[2] - armMeters,
            center[0], center[1], center[2] + armMeters
        )
        GLES20.glLineWidth(5.0f)
        drawPrimitives(verts, GLES20.GL_LINES, r, g, b, a)
    }

    private fun drawPrimitives(
        vertices: FloatArray,
        mode: Int,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
        pointSize: Float = 16.0f
    ) {
        if (overlayBuffer.capacity() < vertices.size) overlayBuffer = createFloatBuffer(vertices)
        overlayBuffer.clear()
        overlayBuffer.put(vertices)
        overlayBuffer.position(0)
        GLES20.glUniform4f(overlayColorUniform, r, g, b, a)
        GLES20.glUniform1f(overlayPointSizeUniform, pointSize)
        GLES20.glVertexAttribPointer(overlayPositionAttrib, 3, GLES20.GL_FLOAT, false, 0, overlayBuffer)
        GLES20.glEnableVertexAttribArray(overlayPositionAttrib)
        GLES20.glDrawArrays(mode, 0, vertices.size / 3)
        GLES20.glDisableVertexAttribArray(overlayPositionAttrib)
    }

    private fun dispatchTrackingUpdate(
        isTracking: Boolean,
        hasValidHit: Boolean,
        liveDistanceFromLastMm: Double?,
        liveHeightFromFloorMm: Double?
    ) {
        val now = System.currentTimeMillis()
        val stateChanged = isTracking != lastReportedTracking || hasValidHit != lastReportedHit
        if (!stateChanged && now - lastCallbackTimeMs < CALLBACK_INTERVAL_MS) {
            return
        }
        lastCallbackTimeMs = now
        lastReportedTracking = isTracking
        lastReportedHit = hasValidHit

        mainHandler.post {
            onTrackingUpdate(isTracking, hasValidHit, liveDistanceFromLastMm, liveHeightFromFloorMm)
        }
    }

    private fun getDisplayRotation(context: Context): Int {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        return displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    }

    private fun createFloatBuffer(data: FloatArray): FloatBuffer {
        return ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }
    }

    private fun buildShaderProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertexShader)
        GLES20.glAttachShader(program, fragmentShader)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vertexShader)
        GLES20.glDeleteShader(fragmentShader)
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val TAG = "ArGlRenderer"
        private const val CALLBACK_INTERVAL_MS = 50L

        private const val BG_VERTEX_SHADER = """
            attribute vec4 a_Position;
            attribute vec2 a_TexCoord;
            varying vec2 v_TexCoord;
            void main() {
                gl_Position = a_Position;
                v_TexCoord = a_TexCoord;
            }
        """

        private const val BG_FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 v_TexCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, v_TexCoord);
            }
        """

        private const val OVERLAY_VERTEX_SHADER = """
            uniform mat4 u_MvpMatrix;
            uniform float u_PointSize;
            attribute vec4 a_Position;
            void main() {
                gl_Position = u_MvpMatrix * a_Position;
                gl_PointSize = u_PointSize;
            }
        """

        private const val OVERLAY_FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec4 u_Color;
            void main() {
                gl_FragColor = u_Color;
            }
        """
    }
}
