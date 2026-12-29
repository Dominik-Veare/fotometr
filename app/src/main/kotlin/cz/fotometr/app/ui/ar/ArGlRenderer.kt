package cz.fotometr.app.ui.ar

import android.content.Context
import android.hardware.display.DisplayManager
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Surface
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.RoomMeasuring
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

/** Outline that follows the aim on a wall: what one press of the shutter would place there. */
data class AimPreview(val widthMm: Int, val heightMm: Int, val standsOnFloor: Boolean)

/** Result of capturing one of the four points that define a corner hidden behind furniture. */
sealed interface HiddenCornerCapture {
    data object PointAdded : HiddenCornerCapture
    data class CornerAdded(val corner: Point2D) : HiddenCornerCapture
    /** Both points of one wall are almost at the same place. */
    data object TooClose : HiddenCornerCapture
    data object WallsDoNotMeet : HiddenCornerCapture
    /** The walls meet in a corner that has already been captured. */
    data object AlreadyCaptured : HiddenCornerCapture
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
    ) -> Unit,
    /**
     * Called on the main thread only when the camera tracking problem changes:
     * `null` while ARCore is tracking, otherwise the reason it is not
     * ([TrackingFailureReason.NONE] = still initialising / no specific reason).
     */
    private val onTrackingFailureChanged: (reason: TrackingFailureReason?) -> Unit = {},
    private val onOpeningWallUpdate: (
        offsetMm: Double?,
        wallLengthMm: Double?,
        pendingStartMm: Double?
    ) -> Unit = { _, _, _ -> },
    /**
     * Called on the main thread when switching the camera torch failed;
     * `requestedOn` is the state that could not be applied.
     */
    private val onTorchFailed: (requestedOn: Boolean) -> Unit = {}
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

    /** Torch state waiting to be applied on the GL thread (guarded by [stateLock]); `null` = nothing to do. */
    private var pendingTorchRequest: Boolean? = null

    /** `true` once the session config was switched to torch mode and not switched back yet. */
    @Volatile
    var isTorchApplied: Boolean = false
        private set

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

        /** Same as [worldPos] but writes into [out] (3 floats) instead of allocating arrays. */
        fun writeWorldPos(floorYOverride: Float?, out: FloatArray) {
            val a = anchor
            if (a != null && a.trackingState == TrackingState.TRACKING) {
                val p = a.pose
                out[0] = p.tx()
                out[1] = p.ty()
                out[2] = p.tz()
            } else {
                out[0] = fallbackWorld[0]
                out[1] = fallbackWorld[1]
                out[2] = fallbackWorld[2]
            }
            if (floorYOverride != null) out[1] = floorYOverride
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
    /** Points at the foot of two walls that meet in a hidden corner, two for each wall. */
    private val hiddenCornerPoints = mutableListOf<FloatArray>()
    @Volatile
    private var hiddenCornerMode = false
    /** Whether the cursor on a wall follows the aimed height instead of staying at the floor. */
    @Volatile
    private var measuresOpeningHeight = false
    @Volatile
    private var aimPreview: AimPreview? = null
    private var placedWallElements: List<WallElement> = emptyList()
    private var pendingOpeningFirstCornerWorld: FloatArray? = null
    /** Active wall-locked opening start: (wallIndex, offsetMeters along wall) */
    private var pendingOpeningWallStart: Pair<Int, Float>? = null
    /** Latest projected cursor on a measured wall: (wallIndex, offsetMeters, wallLengthMeters, worldPos) */
    private var latestWallProjection: WallProjection? = null
    private var latestHitWorldPos: FloatArray? = null
    private var smoothedReticlePos: FloatArray? = null

    data class WallProjection(
        val wallIndex: Int,
        val offsetMeters: Float,
        val wallLengthMeters: Float,
        val worldPos: FloatArray,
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

    // GL thread only: last tracking problem handed to the UI (reported on change, not per frame).
    private var trackingFailureReported: Boolean = false
    private var lastReportedFailure: TrackingFailureReason? = null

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

    // ---- GL thread only: reusable per-frame scratch data (never handed to another thread) ----

    /** Growable direct buffer shared by every overlay draw call; consumed by glDrawArrays before it returns. */
    private var overlayVertexBuffer: FloatBuffer = allocateFloatBuffer(INITIAL_OVERLAY_BUFFER_FLOATS)
    /** Fixed scratch for small primitives (single lines, frames, the 24-segment ring, the 3D cross). */
    private val smallVerts = FloatArray(RING_SEGMENTS * 3)
    /** Growable scratch for the floor polyline / corner point vertices. */
    private var polyVerts = FloatArray(16 * 3)
    /** World positions of the captured floor corners for the current frame (arrays are reused). */
    private val cornersScratch = ArrayList<FloatArray>()
    /** Centre-of-screen camera ray of the current frame, valid after [computeCenterCameraRay] returned true. */
    private val rayOrigin = FloatArray(3)
    private val rayDir = FloatArray(3)
    private val nearNdc = floatArrayOf(0f, 0f, -1f, 1f)
    private val farNdc = floatArrayOf(0f, 0f, 1f, 1f)
    private val nearWorld = FloatArray(4)
    private val farWorld = FloatArray(4)
    /** Centre-screen ARCore hit test of the current frame, computed lazily at most once per frame. */
    private var frameCenterHits: List<HitResult>? = null
    /** `SystemClock.elapsedRealtime()` of the last full floor-plane search (throttled once a floor is locked). */
    private var lastFloorSearchMs: Long = 0L

    fun setSession(newSession: Session?) {
        synchronized(stateLock) {
            session = newSession
            viewportChanged = true
            texCoordsInitialized = false
        }
    }

    /**
     * Asks for the camera torch to be switched on/off. `Session.configure` must not run while
     * `Session.update()` is in progress, so the change is applied on the GL thread right before
     * the next frame update. Failures are reported through [onTorchFailed].
     */
    fun requestTorch(on: Boolean) {
        synchronized(stateLock) { pendingTorchRequest = on }
    }

    /** Drops a torch request that has not been applied yet (session is about to pause/close). */
    fun cancelTorchRequest() {
        synchronized(stateLock) { pendingTorchRequest = null }
    }

    /**
     * Records that the caller reset the session config to torch-off itself. Only call while the
     * GL thread is paused (after `GLSurfaceView.onPause()`).
     */
    fun markTorchOff() {
        synchronized(stateLock) { pendingTorchRequest = null }
        isTorchApplied = false
    }

    /** GL thread only. */
    private fun applyPendingTorchRequest(currentSession: Session) {
        val wanted = synchronized(stateLock) {
            val request = pendingTorchRequest
            pendingTorchRequest = null
            request
        } ?: return
        try {
            val config = currentSession.config
            config.flashMode = if (wanted) Config.FlashMode.TORCH else Config.FlashMode.OFF
            currentSession.configure(config)
            isTorchApplied = wanted
        } catch (t: Throwable) {
            Log.w(TAG, "Could not switch torch ${if (wanted) "on" else "off"}", t)
            mainHandler.post { onTorchFailed(wanted) }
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

    fun setAimPreview(preview: AimPreview?) {
        aimPreview = preview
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
            return addCornerLocked(latestHitWorldPos ?: return null)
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
            if (points.size % 2 == 0 && !RoomMeasuring.isLongEnoughBase(points[points.size - 2], points.last())) {
                return HiddenCornerCapture.TooClose
            }
            if (points.size < 4) {
                hiddenCornerPoints += hit.copyOf()
                return HiddenCornerCapture.PointAdded
            }
            hiddenCornerPoints.clear()
            val corner = RoomMeasuring.hiddenCorner(points) ?: return HiddenCornerCapture.WallsDoNotMeet
            val world = floatArrayOf((corner.xMm / 1000.0).toFloat(), hit[1], (corner.yMm / 1000.0).toFloat())
            val floorY = currentFloorYLocked()
            val corners = floorCorners.map { it.worldPos(floorY) }
            val placed = if (lockRightAngles && corners.size >= 2) constrainToRightAngle(world, corners) else world
            return addCornerLocked(placed)?.let(HiddenCornerCapture::CornerAdded) ?: HiddenCornerCapture.AlreadyCaptured
        }
    }

    /** Removes the last point captured for a hidden corner. */
    fun undoHiddenCornerPoint() {
        synchronized(stateLock) {
            if (hiddenCornerPoints.isNotEmpty()) hiddenCornerPoints.removeAt(hiddenCornerPoints.lastIndex)
        }
    }

    /** Adds a corner, or returns `null` when there already is one at that place. */
    private fun addCornerLocked(position: FloatArray): Point2D? {
        val floorY = currentFloorYLocked() ?: position[1]
        val worldPt = floatArrayOf(position[0], floorY, position[2])

        // Ignore accidental double taps: a corner closer than 10 cm to an existing one would
        // create a zero-length wall.
        val tooClose = floorCorners.any { node ->
            val p = node.worldPos(floorY)
            hypot((p[0] - worldPt[0]).toDouble(), (p[2] - worldPt[2]).toDouble()) < MIN_CORNER_SPACING_M
        }
        if (tooClose) return null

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
            return if (deltaMm in 1200..10000) deltaMm else null
        }
    }

    /**
     * Clears all captured floor corners, anchors, opening markers, and hit state.
     */
    fun clearAll() {
        synchronized(stateLock) {
            floorCorners.forEach { it.detach() }
            floorCorners.clear()
            try {
                floorPlaneAnchor?.detach()
            } catch (_: Exception) {
            }
            floorPlaneAnchor = null
            lockedFloorY = null
            pendingOpeningFirstCornerWorld = null
            latestHitWorldPos = null
            smoothedReticlePos = null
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

            applyPendingTorchRequest(currentSession)

            val frame = currentSession.update()
            frameCenterHits = null
            drawCameraBackground(frame)

            val camera = frame.camera
            val isTracking = camera.trackingState == TrackingState.TRACKING
            dispatchTrackingFailure(if (isTracking) null else camera.trackingFailureReason)
            if (!isTracking) {
                synchronized(stateLock) {
                    // Nothing may be captured from a stale aim point while tracking is lost.
                    latestHitWorldPos = null
                    latestWallProjection = null
                    smoothedReticlePos = null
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
            // GL-thread-owned list, refilled under the lock below and only read on this thread.
            val cornersSnapshot: List<FloatArray> = cornersScratch
            val placedElementsSnapshot: List<WallElement>
            val openingFirstSnapshot: FloatArray?
            val hiddenPointsSnapshot: List<FloatArray>
            val floorY: Float?

            synchronized(stateLock) {
                floorY = currentFloorYLocked()
                val cornerCount = floorCorners.size
                while (cornersScratch.size < cornerCount) cornersScratch.add(FloatArray(3))
                while (cornersScratch.size > cornerCount) cornersScratch.removeAt(cornersScratch.lastIndex)
                for (i in 0 until cornerCount) {
                    floorCorners[i].writeWorldPos(floorY, cornersScratch[i])
                }
                placedElementsSnapshot = placedWallElements
                openingFirstSnapshot = pendingOpeningFirstCornerWorld?.copyOf()
                hiddenPointsSnapshot = if (hiddenCornerPoints.isEmpty()) emptyList() else hiddenCornerPoints.toList()
            }

            val rawHitWorldPos = computeStableCenterHit(
                frame = frame,
                mode = mode,
                hasInverse = hasInverse,
                floorY = floorY,
                cornersWorld = cornersSnapshot
            )
            // Do not keep the native hit results alive longer than this frame needs them.
            frameCenterHits = null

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
            val openingOffsetMm: Double?
            val openingWallLenMm: Double?
            val openingPendingStartMm: Double?

            synchronized(stateLock) {
                latestHitWorldPos = hitWorldPos
                latestWallProjection = wallProj

                if (mode == ArScanMode.OPENING && wallProj != null) {
                    openingOffsetMm = wallProj.offsetMeters.toDouble() * 1000.0
                    openingWallLenMm = wallProj.wallLengthMeters.toDouble() * 1000.0
                    val start = pendingOpeningWallStart
                    openingPendingStartMm = if (start != null && start.first == wallProj.wallIndex) {
                        start.second.toDouble() * 1000.0
                    } else {
                        null
                    }
                } else {
                    openingOffsetMm = null
                    openingWallLenMm = null
                    openingPendingStartMm = null
                }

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
                liveHeightFromFloorMm = liveHeightMm,
                openingOffsetMm = openingOffsetMm,
                openingWallLenMm = openingWallLenMm,
                openingPendingStartMm = openingPendingStartMm
            )

            drawOverlays(
                mode = mode,
                corners = cornersSnapshot,
                placedElements = placedElementsSnapshot,
                openingFirstCorner = openingFirstSnapshot,
                hiddenPoints = hiddenPointsSnapshot,
                currentHit = hitWorldPos,
                aimedWall = wallProj?.wallIndex,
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
        val existingY: Float?
        val hasLockedFloor: Boolean
        synchronized(stateLock) {
            val existing = floorPlaneAnchor
            val existingTracking = existing != null && existing.trackingState == TrackingState.TRACKING
            if (existingTracking) {
                lockedFloorY = existing.pose.ty()
            }
            // Once the user has captured corners the floor height must never jump, otherwise
            // earlier and later corners would be measured at different heights.
            if (floorCorners.isNotEmpty() && lockedFloorY != null) return
            existingY = if (existingTracking) lockedFloorY else null
            hasLockedFloor = lockedFloorY != null
        }

        // Searching for a (lower) floor means a hit test plus a scan of all planes. Until a floor
        // is locked that runs every frame; afterwards ~5 Hz is plenty to notice a lower surface.
        val nowMs = SystemClock.elapsedRealtime()
        if (hasLockedFloor && nowMs - lastFloorSearchMs < FLOOR_SEARCH_INTERVAL_MS) return
        lastFloorSearchMs = nowMs

        val camY = frame.camera.pose.ty()
        val maxFloorY = camY - MIN_FLOOR_BELOW_CAMERA_M

        // Candidate 1: the horizontal plane the user is aiming at (if it is plausibly below them).
        val centerHit = centerHits(frame).firstOrNull { hit ->
            val t = hit.trackable
            t is Plane &&
                t.trackingState == TrackingState.TRACKING &&
                t.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                t.isPoseInPolygon(hit.hitPose) &&
                hit.hitPose.ty() < maxFloorY
        }

        // Candidate 2: the LOWEST sufficiently large upward-facing plane. Tables, beds and sofas
        // are also upward-facing planes, but the real floor is always the lowest one.
        val lowestPlane = currentSession.getAllTrackables(Plane::class.java)
            .filter {
                it.trackingState == TrackingState.TRACKING &&
                    it.subsumedBy == null &&
                    it.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                    it.centerPose.ty() < maxFloorY &&
                    it.extentX * it.extentZ >= 0.15f
            }
            .minByOrNull { it.centerPose.ty() }

        val centerY = centerHit?.hitPose?.ty()
        val lowestY = lowestPlane?.centerPose?.ty()
        val useLowest = lowestY != null && (centerY == null || lowestY < centerY - FLOOR_RELOCK_DROP_M)
        val candidateY = (if (useLowest) lowestY else centerY) ?: return

        // Keep the current lock unless a clearly lower surface (the real floor) has appeared.
        if (existingY != null && candidateY > existingY - FLOOR_RELOCK_DROP_M) return

        try {
            val anchor = if (useLowest) {
                lowestPlane.createAnchor(lowestPlane.centerPose)
            } else {
                (centerHit!!.trackable as Plane).createAnchor(centerHit.hitPose)
            }
            synchronized(stateLock) {
                if (floorCorners.isNotEmpty() && lockedFloorY != null) {
                    anchor.detach()
                    return
                }
                floorPlaneAnchor?.detach()
                floorPlaneAnchor = anchor
                lockedFloorY = anchor.pose.ty()
            }
        } catch (_: Exception) {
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
        // The ray lives in the GL-thread scratch arrays [rayOrigin] / [rayDir].
        val hasRay = hasInverse && computeCenterCameraRay()

        when (mode) {
            ArScanMode.FLOOR -> {
                // Best & smoothest: exact ray intersection with the locked infinite horizontal floor plane
                if (hasRay && floorY != null) {
                    val intersection = intersectRayWithHorizontalPlane(rayOrigin, rayDir, floorY)
                    if (intersection != null) return intersection
                }
                // Before floor plane is locked, only accept an actual HORIZONTAL_UPWARD_FACING Plane hit
                val planeHit = centerHits(frame).firstOrNull { hit ->
                    val t = hit.trackable
                    t is Plane &&
                        t.trackingState == TrackingState.TRACKING &&
                        t.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                        t.isPoseInPolygon(hit.hitPose)
                }
                return planeHit?.hitPose?.let { floatArrayOf(it.tx(), it.ty(), it.tz()) }
            }

            ArScanMode.CEILING -> {
                // Priority 1: a real detected ceiling plane. When the user aims at the ceiling itself,
                // the wall-plane intersection below would land on the wall extended ABOVE the ceiling
                // and over-read the height.
                planeHitTest(frame, Plane.Type.HORIZONTAL_DOWNWARD_FACING)?.let { return it }
                // Priority 2: Intersect center ray with the measured vertical wall planes
                // (aim at the wall/ceiling edge; works on plain white ceilings without features)
                if (hasRay && cornersWorld.size >= 3 && floorY != null) {
                    val wallHit = intersectRayWithMeasuredWalls(rayOrigin, rayDir, cornersWorld, floorY)
                    if (wallHit != null && wallHit[1] - floorY >= 1.2f) {
                        return wallHit
                    }
                }
                // Priority 3: depth point
                return depthHitTest(frame)
            }

            ArScanMode.OPENING -> {
                // Priority 1: Intersect center ray directly with the measured vertical walls from Step 1
                if (hasRay && cornersWorld.size >= 3 && floorY != null) {
                    val wallHit = intersectRayWithMeasuredWalls(rayOrigin, rayDir, cornersWorld, floorY)
                    if (wallHit != null) return wallHit
                }
                // Priority 2: ARCore vertical plane or depth point
                return fallbackArHitTest(frame, Plane.Type.VERTICAL)
            }

            ArScanMode.REVIEW -> return null
        }
    }

    private fun fallbackArHitTest(frame: Frame, preferredPlaneType: Plane.Type): FloatArray? =
        planeHitTest(frame, preferredPlaneType) ?: depthHitTest(frame)

    /**
     * Centre-of-screen hit test shared by every consumer within one frame (GL thread only):
     * ARCore is asked at most once per frame, and not at all when nobody needs it.
     */
    private fun centerHits(frame: Frame): List<HitResult> =
        frameCenterHits ?: frame.hitTest(viewportWidth / 2f, viewportHeight / 2f).also { frameCenterHits = it }

    private fun planeHitTest(frame: Frame, planeType: Plane.Type): FloatArray? =
        centerHits(frame).firstOrNull { hit ->
            val t = hit.trackable
            t is Plane &&
                t.trackingState == TrackingState.TRACKING &&
                t.type == planeType &&
                t.isPoseInPolygon(hit.hitPose)
        }?.let { floatArrayOf(it.hitPose.tx(), it.hitPose.ty(), it.hitPose.tz()) }

    private fun depthHitTest(frame: Frame): FloatArray? =
        centerHits(frame).firstOrNull { hit ->
            val t = hit.trackable
            t is DepthPoint && t.trackingState == TrackingState.TRACKING
        }?.let { floatArrayOf(it.hitPose.tx(), it.hitPose.ty(), it.hitPose.tz()) }

    /**
     * Unprojects screen center NDC `(0, 0)` into a world-space ray written to [rayOrigin] and
     * [rayDir] (unit length). Returns `false` when the ray could not be computed. GL thread only.
     */
    private fun computeCenterCameraRay(): Boolean {
        Matrix.multiplyMV(nearWorld, 0, invVpMatrix, 0, nearNdc, 0)
        Matrix.multiplyMV(farWorld, 0, invVpMatrix, 0, farNdc, 0)

        if (abs(nearWorld[3]) < 1e-6f || abs(farWorld[3]) < 1e-6f) return false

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
        if (len < 1e-6f) return false

        rayOrigin[0] = ox
        rayOrigin[1] = oy
        rayOrigin[2] = oz
        rayDir[0] = dx / len
        rayDir[1] = dy / len
        rayDir[2] = dz / len
        return true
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
        /** Wall under the aim while elements are being placed. */
        aimedWall: Int?,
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
            val vertexCount = corners.size + if (closed) 1 else 0
            val lineVertices = polyScratch(vertexCount * 3)
            for (idx in corners.indices) {
                val pt = corners[idx]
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
                floatCount = vertexCount * 3,
                mode = GLES20.GL_LINE_STRIP,
                r = 0.0f, g = 0.90f, b = 0.72f, a = 0.95f
            )
        }

        // 2. Preview line from last corner to current hit during FLOOR mode
        if (mode == ArScanMode.FLOOR && !hiddenCornerMode && corners.isNotEmpty() && currentHit != null) {
            val last = corners[corners.size - 1]
            GLES20.glLineWidth(5.0f)
            drawLine(
                last[0], last[1], last[2],
                currentHit[0], last[1], currentHit[2],
                r = 1.0f, g = 0.84f, b = 0.25f, a = 0.92f
            )
        }

        // 2b. Feet of the walls that meet in a hidden corner
        if (mode == ArScanMode.FLOOR && hiddenPoints.isNotEmpty()) {
            GLES20.glLineWidth(8.0f)
            for (start in hiddenPoints.indices step 2) {
                val from = hiddenPoints[start]
                val to = hiddenPoints.getOrNull(start + 1) ?: currentHit ?: continue
                drawLine(from[0], from[1], from[2], to[0], to[1], to[2], 1.0f, 0.65f, 0.0f, 0.95f)
            }
            for (point in hiddenPoints) {
                drawHorizontalRing(point, 0.035f, 1.0f, 0.65f, 0.0f, 1.0f)
            }
        }

        // 3. Floor corner markers (ring + short vertical corner pin + bright center point)
        if (corners.isNotEmpty()) {
            for (idx in corners.indices) {
                val pt = corners[idx]
                drawHorizontalRing(
                    center = pt,
                    radiusMeters = 0.045f,
                    r = 1.0f, g = 1.0f, b = 1.0f, a = 0.95f
                )
                // Short vertical corner pole (35 cm) so you can verify wall corner alignment
                GLES20.glLineWidth(4.0f)
                drawLine(
                    pt[0], pt[1], pt[2],
                    pt[0], pt[1] + 0.35f, pt[2],
                    0.0f, 0.90f, 0.72f, 0.75f
                )
            }
            val pointVertices = polyScratch(corners.size * 3)
            for (idx in corners.indices) {
                val pt = corners[idx]
                pointVertices[idx * 3] = pt[0]
                pointVertices[idx * 3 + 1] = pt[1]
                pointVertices[idx * 3 + 2] = pt[2]
            }
            drawPrimitives(
                vertices = pointVertices,
                floatCount = corners.size * 3,
                mode = GLES20.GL_POINTS,
                r = 0.0f, g = 0.90f, b = 0.72f, a = 1.0f,
                pointSize = 20.0f
            )
        }

        // 3b. Draw already-placed doors, windows, radiators, and niches directly in 3D on their walls
        if (corners.size >= 3 && placedElements.isNotEmpty()) {
            val baseFloorY = floorY ?: corners[0][1]
            for (elemIdx in placedElements.indices) {
                val elem = placedElements[elemIdx]
                if (elem.wallIndex !in corners.indices) continue
                val a = corners[elem.wallIndex]
                val b = corners[(elem.wallIndex + 1) % corners.size]
                val wx = b[0] - a[0]
                val wz = b[2] - a[2]
                val wLen = hypot(wx.toDouble(), wz.toDouble()).toFloat()
                if (wLen < 0.05f) continue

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

                val r: Float
                val g: Float
                val bl: Float
                when (elem.type) {
                    WallElementType.DOOR -> { r = 0.06f; g = 0.85f; bl = 0.50f }
                    WallElementType.WINDOW -> { r = 0.22f; g = 0.74f; bl = 0.97f }
                    WallElementType.RADIATOR -> { r = 0.96f; g = 0.62f; bl = 0.04f }
                    WallElementType.NICHE, WallElementType.CUSTOM -> { r = 0.66f; g = 0.33f; bl = 0.97f }
                    else -> {
                        val argb = Outlets.argb(elem.type)
                        r = (argb shr 16 and 0xFF) / 255f
                        g = (argb shr 8 and 0xFF) / 255f
                        bl = (argb and 0xFF) / 255f
                    }
                }

                // Thick floor highlight bar along the wall + 3D rectangular frame on the wall
                if (!elem.type.isOutlet) {
                    GLES20.glLineWidth(12.0f)
                    drawLine(
                        x0, baseFloorY + 0.015f, z0,
                        x1, baseFloorY + 0.015f, z1,
                        r, g, bl, 1.0f
                    )
                }

                val frameLoop = smallVerts
                frameLoop[0] = x0; frameLoop[1] = y0; frameLoop[2] = z0
                frameLoop[3] = x1; frameLoop[4] = y0; frameLoop[5] = z1
                frameLoop[6] = x1; frameLoop[7] = y1; frameLoop[8] = z1
                frameLoop[9] = x0; frameLoop[10] = y1; frameLoop[11] = z0
                GLES20.glLineWidth(6.0f)
                if (elem.type.isOutlet) {
                    // A frame of a few centimetres is found again only when it is filled.
                    drawPrimitives(frameLoop, 12, GLES20.GL_TRIANGLE_FAN, r, g, bl, 0.85f)
                    drawPrimitives(frameLoop, 12, GLES20.GL_LINE_LOOP, 1.0f, 1.0f, 1.0f, 0.95f)
                } else {
                    drawPrimitives(frameLoop, 12, GLES20.GL_LINE_LOOP, r, g, bl, 0.95f)
                }
            }
        }

        // 4. Opening segment highlighted directly along the measured wall line during OPENING mode
        if (mode == ArScanMode.OPENING) {
            if (openingFirstCorner != null && currentHit != null && measuresOpeningHeight) {
                // Element spanned between two opposite corners on the wall
                val spanned = smallVerts
                spanned[0] = openingFirstCorner[0]; spanned[1] = openingFirstCorner[1]; spanned[2] = openingFirstCorner[2]
                spanned[3] = currentHit[0]; spanned[4] = openingFirstCorner[1]; spanned[5] = currentHit[2]
                spanned[6] = currentHit[0]; spanned[7] = currentHit[1]; spanned[8] = currentHit[2]
                spanned[9] = openingFirstCorner[0]; spanned[10] = currentHit[1]; spanned[11] = openingFirstCorner[2]
                GLES20.glLineWidth(8.0f)
                drawPrimitives(spanned, 12, GLES20.GL_LINE_LOOP, 1.0f, 0.65f, 0.0f, 1.0f)
            } else if (openingFirstCorner != null && currentHit != null) {
                GLES20.glLineWidth(14.0f)
                drawLine(
                    openingFirstCorner[0], openingFirstCorner[1] + 0.015f, openingFirstCorner[2],
                    currentHit[0], currentHit[1] + 0.015f, currentHit[2],
                    r = 1.0f, g = 0.65f, b = 0.0f, a = 1.0f
                )
                // Vertical end-posts on the wall so the opening span is crystal clear
                GLES20.glLineWidth(5.0f)
                drawLine(
                    openingFirstCorner[0], openingFirstCorner[1], openingFirstCorner[2],
                    openingFirstCorner[0], openingFirstCorner[1] + 1.2f, openingFirstCorner[2],
                    1.0f, 0.65f, 0.0f, 0.9f
                )
                drawLine(
                    currentHit[0], currentHit[1], currentHit[2],
                    currentHit[0], currentHit[1] + 1.2f, currentHit[2],
                    1.0f, 0.65f, 0.0f, 0.9f
                )
            } else if (currentHit != null && aimPreview != null) {
                aimPreview?.let { drawAimPreview(it, currentHit, aimedWall, corners, floorY) }
            } else if (currentHit != null) {
                // Single sliding vertical guide on the wall before 1st point is tapped
                val guideFrom = if (measuresOpeningHeight) floorY ?: currentHit[1] else currentHit[1]
                val guideTo = if (measuresOpeningHeight) currentHit[1] else currentHit[1] + 1.2f
                GLES20.glLineWidth(5.0f)
                drawLine(
                    currentHit[0], guideFrom, currentHit[2],
                    currentHit[0], guideTo, currentHit[2],
                    1.0f, 0.78f, 0.2f, 0.85f
                )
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
                GLES20.glLineWidth(3.0f)
                drawLine(
                    currentHit[0], currentHit[1], currentHit[2],
                    currentHit[0], currentHit[1] + 2.4f, currentHit[2],
                    1.0f, 1.0f, 1.0f, 0.55f
                )
            } else if (mode == ArScanMode.CEILING && floorY != null) {
                // Vertical height measurement line from floor up to ceiling aim point
                GLES20.glLineWidth(5.0f)
                drawLine(
                    currentHit[0], floorY, currentHit[2],
                    currentHit[0], currentHit[1], currentHit[2],
                    1.0f, 0.84f, 0.25f, 0.92f
                )
            }
            draw3DCross(
                center = currentHit,
                armMeters = 0.04f,
                r = 1.0f, g = 1.0f, b = 1.0f, a = 0.95f
            )
        }

        GLES20.glDisable(GLES20.GL_BLEND)
    }

    /** Outline of [preview] around [hit], kept whole on the aimed wall. */
    private fun drawAimPreview(preview: AimPreview, hit: FloatArray, wallIndex: Int?, corners: List<FloatArray>, floorY: Float?) {
        if (wallIndex == null || wallIndex !in corners.indices) return
        val a = corners[wallIndex]
        val b = corners[(wallIndex + 1) % corners.size]
        val wallLength = hypot((b[0] - a[0]).toDouble(), (b[2] - a[2]).toDouble()).toFloat()
        if (wallLength < 0.05f) return
        val ux = (b[0] - a[0]) / wallLength
        val uz = (b[2] - a[2]) / wallLength
        val half = minOf(preview.widthMm / 2000f, wallLength / 2f)
        val middle = ((hit[0] - a[0]) * ux + (hit[2] - a[2]) * uz).coerceIn(half, wallLength - half)
        val floor = floorY ?: a[1]
        val height = preview.heightMm / 1000f
        val bottom = if (preview.standsOnFloor) floor else maxOf(floor, hit[1] - height / 2f)

        val x0 = a[0] + ux * (middle - half)
        val z0 = a[2] + uz * (middle - half)
        val x1 = a[0] + ux * (middle + half)
        val z1 = a[2] + uz * (middle + half)
        val outline = smallVerts
        outline[0] = x0; outline[1] = bottom; outline[2] = z0
        outline[3] = x1; outline[4] = bottom; outline[5] = z1
        outline[6] = x1; outline[7] = bottom + height; outline[8] = z1
        outline[9] = x0; outline[10] = bottom + height; outline[11] = z0
        drawPrimitives(outline, 12, GLES20.GL_TRIANGLE_FAN, 1.0f, 1.0f, 1.0f, 0.18f)
        GLES20.glLineWidth(6.0f)
        drawPrimitives(outline, 12, GLES20.GL_LINE_LOOP, 1.0f, 1.0f, 1.0f, 1.0f)
        if (!preview.standsOnFloor) {
            // Shows what the height is measured from
            GLES20.glLineWidth(3.0f)
            drawLine(hit[0], floor, hit[2], hit[0], bottom, hit[2], 1.0f, 1.0f, 1.0f, 0.6f)
        }
    }

    /** Returns the growable polyline scratch array with room for at least [floatCount] floats. */
    private fun polyScratch(floatCount: Int): FloatArray {
        if (polyVerts.size < floatCount) {
            polyVerts = FloatArray(maxOf(floatCount, polyVerts.size * 2))
        }
        return polyVerts
    }

    private fun drawHorizontalRing(
        center: FloatArray,
        radiusMeters: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ) {
        val verts = smallVerts
        for (i in 0 until RING_SEGMENTS) {
            verts[i * 3] = center[0] + RING_UNIT_COS[i] * radiusMeters
            verts[i * 3 + 1] = center[1]
            verts[i * 3 + 2] = center[2] + RING_UNIT_SIN[i] * radiusMeters
        }
        GLES20.glLineWidth(5.0f)
        drawPrimitives(verts, RING_SEGMENTS * 3, GLES20.GL_LINE_LOOP, r, g, b, a)
    }

    private fun draw3DCross(
        center: FloatArray,
        armMeters: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ) {
        val verts = smallVerts
        verts[0] = center[0] - armMeters; verts[1] = center[1]; verts[2] = center[2]
        verts[3] = center[0] + armMeters; verts[4] = center[1]; verts[5] = center[2]
        verts[6] = center[0]; verts[7] = center[1] - armMeters; verts[8] = center[2]
        verts[9] = center[0]; verts[10] = center[1] + armMeters; verts[11] = center[2]
        verts[12] = center[0]; verts[13] = center[1]; verts[14] = center[2] - armMeters
        verts[15] = center[0]; verts[16] = center[1]; verts[17] = center[2] + armMeters
        GLES20.glLineWidth(5.0f)
        drawPrimitives(verts, 18, GLES20.GL_LINES, r, g, b, a)
    }

    /** Draws one line segment using the shared small scratch array (GL thread only). */
    private fun drawLine(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        val verts = smallVerts
        verts[0] = x0; verts[1] = y0; verts[2] = z0
        verts[3] = x1; verts[4] = y1; verts[5] = z1
        drawPrimitives(verts, 6, GLES20.GL_LINES, r, g, b, a)
    }

    /**
     * Draws the first [floatCount] floats of [vertices] (xyz triples). The data is copied into the
     * single reusable [overlayVertexBuffer]; `glDrawArrays` consumes client-side vertex arrays
     * before it returns, so the buffer can be refilled by the next call. GL thread only.
     */
    private fun drawPrimitives(
        vertices: FloatArray,
        floatCount: Int,
        mode: Int,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
        pointSize: Float = 16.0f
    ) {
        if (overlayVertexBuffer.capacity() < floatCount) {
            overlayVertexBuffer = allocateFloatBuffer(maxOf(floatCount, overlayVertexBuffer.capacity() * 2))
        }
        val buffer = overlayVertexBuffer
        buffer.clear()
        buffer.put(vertices, 0, floatCount)
        buffer.position(0)
        GLES20.glUniform4f(overlayColorUniform, r, g, b, a)
        GLES20.glUniform1f(overlayPointSizeUniform, pointSize)
        GLES20.glVertexAttribPointer(overlayPositionAttrib, 3, GLES20.GL_FLOAT, false, 0, buffer)
        GLES20.glEnableVertexAttribArray(overlayPositionAttrib)
        GLES20.glDrawArrays(mode, 0, floatCount / 3)
        GLES20.glDisableVertexAttribArray(overlayPositionAttrib)
    }

    private fun dispatchTrackingUpdate(
        isTracking: Boolean,
        hasValidHit: Boolean,
        liveDistanceFromLastMm: Double?,
        liveHeightFromFloorMm: Double?,
        openingOffsetMm: Double? = null,
        openingWallLenMm: Double? = null,
        openingPendingStartMm: Double? = null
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
            onOpeningWallUpdate(openingOffsetMm, openingWallLenMm, openingPendingStartMm)
        }
    }

    private fun dispatchTrackingFailure(reason: TrackingFailureReason?) {
        if (trackingFailureReported && reason == lastReportedFailure) return
        trackingFailureReported = true
        lastReportedFailure = reason
        mainHandler.post { onTrackingFailureChanged(reason) }
    }

    private fun getDisplayRotation(context: Context): Int {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        return displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    }

    private fun createFloatBuffer(data: FloatArray): FloatBuffer {
        return allocateFloatBuffer(data.size).apply {
            put(data)
            position(0)
        }
    }

    private fun allocateFloatBuffer(floatCapacity: Int): FloatBuffer =
        ByteBuffer.allocateDirect(floatCapacity * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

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
        /** Corners closer than this to an existing corner are treated as accidental double taps. */
        private const val MIN_CORNER_SPACING_M = 0.10
        /** A floor candidate must be at least this far below the camera. */
        private const val MIN_FLOOR_BELOW_CAMERA_M = 0.4f
        /** A new surface must be this much lower than the locked one to replace it as the floor. */
        private const val FLOOR_RELOCK_DROP_M = 0.15f
        /** Once a floor is locked, look for a lower one only this often (~5 Hz). */
        private const val FLOOR_SEARCH_INTERVAL_MS = 200L
        /** Initial capacity (floats) of the shared overlay vertex buffer; it grows on demand. */
        private const val INITIAL_OVERLAY_BUFFER_FLOATS = 256
        /** Segment count of the horizontal marker rings, with the unit circle computed once. */
        private const val RING_SEGMENTS = 24
        private val RING_UNIT_COS = FloatArray(RING_SEGMENTS) { cos(2.0 * Math.PI * it / RING_SEGMENTS).toFloat() }
        private val RING_UNIT_SIN = FloatArray(RING_SEGMENTS) { sin(2.0 * Math.PI * it / RING_SEGMENTS).toFloat() }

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
