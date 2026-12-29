package cz.fotometr.app.ui.ar

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.opengl.GLSurfaceView
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.measuredSizeOf
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.room.CeilingHeightSheet
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

private sealed interface ArSetupState {
    data object Checking : ArSetupState
    data object Ready : ArSetupState
    data class Unavailable(val reason: String) : ArSetupState
}

/** How long a message such as "something is already here" stays before the usual hint returns. */
private const val MESSAGE_MS = 3000L

/**
 * Guided 4-step ARCore room scanner with one-handed bottom thumb controls
 * and graceful fallback to manual 2D entry when camera permission or ARCore is unavailable.
 */
@Composable
fun ArRoomScannerScreen(
    defaultRoomName: String,
    displayUnit: DisplayUnit,
    onRoomCaptured: (Room) -> Unit,
    onSwitchToManual: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDenied by remember { mutableStateOf(false) }
    /** Android does not ask again after repeated denial, only the system settings help then. */
    var permissionBlocked by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionDenied = !granted
        permissionBlocked = !granted && context.findActivity()
            ?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } == false
    }

    // The permission can be granted in the system settings meanwhile.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (!hasCameraPermission) {
        ArFallbackScreen(
            title = if (permissionDenied) {
                stringResource(R.string.ar_permission_denied_title)
            } else {
                stringResource(R.string.ar_permission_required_title)
            },
            message = stringResource(if (permissionBlocked) R.string.ar_permission_blocked else R.string.ar_permission_message),
            permissionButton = stringResource(if (permissionBlocked) R.string.ar_open_settings else R.string.ar_allow_camera),
            onPermissionButton = {
                if (permissionBlocked) {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    )
                } else {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            },
            onSwitchToManual = onSwitchToManual,
            onBack = onBack
        )
        return
    }

    var arSetupState by remember { mutableStateOf<ArSetupState>(ArSetupState.Checking) }
    var arSession by remember { mutableStateOf<Session?>(null) }
    var installRequested by remember { mutableStateOf(false) }
    var resumeTrigger by remember { mutableIntStateOf(0) }

    // Trigger re-check when returning from Google Play Services for AR install flow
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && installRequested && arSession == null) {
                resumeTrigger++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasCameraPermission, resumeTrigger) {
        if (arSession != null) return@LaunchedEffect
        arSetupState = ArSetupState.Checking

        var availability = ArCoreApk.getInstance().checkAvailability(context)
        var attempts = 0
        while (availability.isTransient && attempts < 15) {
            delay(200)
            availability = ArCoreApk.getInstance().checkAvailability(context)
            attempts++
        }

        if (!availability.isSupported) {
            arSetupState = ArSetupState.Unavailable(
                context.getString(R.string.ar_unavailable_not_supported)
            )
            return@LaunchedEffect
        }

        val activity = context.findActivity()
        if (activity == null) {
            arSetupState = ArSetupState.Unavailable(
                context.getString(R.string.ar_unavailable_no_activity)
            )
            return@LaunchedEffect
        }

        try {
            val installStatus = ArCoreApk.getInstance().requestInstall(activity, !installRequested)
            if (installStatus == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                installRequested = true
                return@LaunchedEffect
            }

            val session = Session(context)
            val config = Config(session).apply {
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                focusMode = Config.FocusMode.AUTO
                depthMode = if (session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                    Config.DepthMode.AUTOMATIC
                } else {
                    Config.DepthMode.DISABLED
                }
            }
            session.configure(config)
            arSession = session
            arSetupState = ArSetupState.Ready
        } catch (_: UnavailableUserDeclinedInstallationException) {
            arSetupState = ArSetupState.Unavailable(
                context.getString(R.string.ar_unavailable_install_declined)
            )
        } catch (_: UnavailableArcoreNotInstalledException) {
            arSetupState = ArSetupState.Unavailable(
                context.getString(R.string.ar_unavailable_not_installed)
            )
        } catch (_: UnavailableApkTooOldException) {
            arSetupState = ArSetupState.Unavailable(
                context.getString(R.string.ar_unavailable_apk_too_old)
            )
        } catch (_: UnavailableSdkTooOldException) {
            arSetupState = ArSetupState.Unavailable(
                context.getString(R.string.ar_unavailable_sdk_too_old)
            )
        } catch (_: UnavailableDeviceNotCompatibleException) {
            arSetupState = ArSetupState.Unavailable(
                context.getString(R.string.ar_unavailable_not_compatible)
            )
        } catch (e: Exception) {
            arSetupState = ArSetupState.Unavailable(
                context.getString(
                    R.string.ar_unavailable_start_failed,
                    e.localizedMessage ?: context.getString(R.string.ar_unknown_error)
                )
            )
        }
    }

    when (val setup = arSetupState) {
        ArSetupState.Checking -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0D1117))
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(color = AccentEmerald)
                    Text(
                        text = stringResource(R.string.ar_initializing),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }

        is ArSetupState.Unavailable -> {
            ArFallbackScreen(
                title = stringResource(R.string.ar_unavailable_title),
                message = setup.reason,
                onSwitchToManual = onSwitchToManual,
                onBack = onBack
            )
        }

        ArSetupState.Ready -> {
            val activeSession = arSession
            if (activeSession != null) {
                ArScannerActiveContent(
                    session = activeSession,
                    displayUnit = displayUnit,
                    defaultRoomName = defaultRoomName,
                    onRoomCaptured = onRoomCaptured,
                    onSwitchToManual = onSwitchToManual,
                    onBack = onBack
                )
            }
        }
    }
}

@Composable
private fun ArScannerActiveContent(
    session: Session,
    defaultRoomName: String,
    displayUnit: DisplayUnit,
    onRoomCaptured: (Room) -> Unit,
    onSwitchToManual: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current

    var currentStep by remember { mutableStateOf(ArScannerStep.FLOOR_CORNERS) }
    var isTracking by remember { mutableStateOf(false) }
    var hasValidHit by remember { mutableStateOf(false) }
    // Live AR readings change ~20x per second. They are kept as State objects that only
    // LiveReadout reads, so this large composable does not recompose on every tick.
    val liveDistanceFromLastMm = remember { mutableStateOf<Double?>(null) }
    val liveHeightFromFloorMm = remember { mutableStateOf<Double?>(null) }
    val liveOpeningLeftMm = remember { mutableStateOf<Double?>(null) }
    val liveOpeningRightMm = remember { mutableStateOf<Double?>(null) }
    val liveOpeningWidthMm = remember { mutableStateOf<Double?>(null) }
    val latestDisplayUnit by rememberUpdatedState(displayUnit)
    /** Why ARCore is not tracking; `null` while it tracks. NONE = still initialising. */
    var trackingFailure by remember { mutableStateOf<TrackingFailureReason?>(TrackingFailureReason.NONE) }
    /** Something went wrong just now; shown instead of the hint for a moment. */
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(message) {
        if (message != null) {
            delay(MESSAGE_MS)
            message = null
        }
    }

    val floorCorners = remember { mutableStateListOf<Point2D>() }
    var lockRightAngles by remember { mutableStateOf(true) }
    /** Number of captured points of a hidden corner, or null when corners are captured directly. */
    var hiddenCornerPoints by remember { mutableStateOf<Int?>(null) }
    var ceilingHeightMm by remember { mutableIntStateOf(2500) }
    var showManualHeightDialog by remember { mutableStateOf(false) }

    var selectedElementType by remember { mutableStateOf(WallElementType.DOOR) }
    /** Standard Czech door width preset in mm (600/700/800/900), or null for custom 2-point measurement. */
    var doorWidthPresetMm by remember { mutableStateOf<Int?>(800) }
    /** Standard Czech door height preset in mm (1970 = starší standard, 2100 = novější standard). */
    var doorHeightPresetMm by remember { mutableIntStateOf(1970) }
    var pendingOpeningStartWall by remember { mutableStateOf<WallPoint?>(null) }
    val wallElements = remember { mutableStateListOf<WallElement>() }
    /** Sockets or switches side by side in the next frame. */
    var outletCount by remember { mutableIntStateOf(1) }
    /** Doors of a standard width and outlets are placed at once, by their middle. */
    val singleTap = selectedElementType.isOutlet || (selectedElementType == WallElementType.DOOR && doorWidthPresetMm != null)
    val latestDoorHalfWidthMm by rememberUpdatedState(
        if (selectedElementType == WallElementType.DOOR) (doorWidthPresetMm ?: 0) / 2.0 else 0.0
    )

    var roomName by remember { mutableStateOf(defaultRoomName) }

    /** Whether the active camera config has a flash unit (queried once before the session runs). */
    var flashAvailable by remember { mutableStateOf(false) }
    /** Torch toggle state; always starts off and is reset whenever the session pauses. */
    var torchOn by remember { mutableStateOf(false) }

    val renderer = remember {
        ArGlRenderer(
            context = context,
            onTrackingUpdate = { tracking, validHit, distMm, heightMm ->
                isTracking = tracking
                hasValidHit = validHit
                // Rounded to what the pill can show, so sensor jitter below that does not update state.
                liveDistanceFromLastMm.value = distMm?.let { quantizeForDisplay(it, latestDisplayUnit) }
                liveHeightFromFloorMm.value = heightMm?.let { quantizeForDisplay(it, latestDisplayUnit) }
            },
            onTrackingFailureChanged = { reason -> trackingFailure = reason },
            onOpeningWallUpdate = { offsetMm, wallLenMm, pendingStartMm ->
                if (offsetMm == null || wallLenMm == null || wallLenMm <= 0.0) {
                    liveOpeningLeftMm.value = null
                    liveOpeningRightMm.value = null
                    liveOpeningWidthMm.value = null
                } else {
                    val growsToUsersRight = RoomGeometry.isClockwise(floorCorners)
                    val (rawLeft, rawRight, rawWidth) = if (pendingStartMm != null) {
                        val minOff = min(pendingStartMm, offsetMm).coerceIn(0.0, wallLenMm)
                        val maxOff = max(pendingStartMm, offsetMm).coerceIn(0.0, wallLenMm)
                        val distStart = minOff
                        val distEnd = (wallLenMm - maxOff).coerceAtLeast(0.0)
                        val l = if (growsToUsersRight) distStart else distEnd
                        val r = if (growsToUsersRight) distEnd else distStart
                        Triple(l, r, maxOff - minOff)
                    } else {
                        // To the edges of a door that is about to be placed, otherwise to the aim itself
                        val half = min(latestDoorHalfWidthMm, wallLenMm / 2.0)
                        val middle = offsetMm.coerceIn(half, wallLenMm - half)
                        val distStart = middle - half
                        val distEnd = wallLenMm - middle - half
                        val l = if (growsToUsersRight) distStart else distEnd
                        val r = if (growsToUsersRight) distEnd else distStart
                        Triple(l, r, null)
                    }
                    liveOpeningLeftMm.value = quantizeForDisplay(rawLeft, latestDisplayUnit)
                    liveOpeningRightMm.value = quantizeForDisplay(rawRight, latestDisplayUnit)
                    liveOpeningWidthMm.value = rawWidth?.let { quantizeForDisplay(it, latestDisplayUnit) }
                }
            },
            onTorchFailed = { requestedOn ->
                // Keep the toggle in sync with reality: a failed switch-on leaves the torch off.
                torchOn = !requestedOn
                Toast.makeText(context, R.string.ar_torch_failed, Toast.LENGTH_SHORT).show()
            }
        )
    }

    var glSurfaceView by remember { mutableStateOf<GLSurfaceView?>(null) }

    LaunchedEffect(lockRightAngles) {
        renderer.setLockRightAngles(lockRightAngles)
    }

    LaunchedEffect(renderer) {
        // Copies the list only when it actually changes, not on every recomposition.
        snapshotFlow { wallElements.toList() }.collect { elements ->
            renderer.setPlacedWallElements(elements)
        }
    }

    LaunchedEffect(selectedElementType, doorWidthPresetMm, doorHeightPresetMm, outletCount, ceilingHeightMm) {
        val doorWidth = doorWidthPresetMm
        // Only the edges of a door of unusual width are looked for at the floor.
        renderer.setMeasuresOpeningHeight(selectedElementType != WallElementType.DOOR || doorWidth != null)
        renderer.setAimPreview(
            when {
                selectedElementType.isOutlet -> AimPreview(
                    widthMm = Outlets.widthMm(min(outletCount, Outlets.maxCount(selectedElementType))),
                    heightMm = Outlets.FRAME_MM,
                    standsOnFloor = false
                )
                selectedElementType == WallElementType.DOOR && doorWidth != null ->
                    AimPreview(widthMm = doorWidth, heightMm = min(doorHeightPresetMm, ceilingHeightMm), standsOnFloor = true)
                else -> null
            }
        )
    }

    fun confirmByHaptics() = haptics.performHapticFeedback(HapticFeedbackType.LongPress)

    fun setHiddenCornerMode(enabled: Boolean) {
        renderer.setHiddenCornerMode(enabled)
        hiddenCornerPoints = if (enabled) 0 else null
        message = null
    }

    /** Elements stay only on walls that kept both their corners. */
    fun changeCorners(change: () -> Unit) {
        val before = floorCorners.size
        change()
        val unchangedWalls = min(before, floorCorners.size) - 1
        val removed = wallElements.removeAll { it.wallIndex >= unchangedWalls }
        message = if (removed) context.getString(R.string.ar_feedback_elements_removed) else null
    }

    fun captureFloorPoint() {
        // Never record a corner while tracking is lost (the warning pill says why).
        if (!isTracking) return
        if (hiddenCornerPoints == null) {
            val corner = renderer.captureFloorCorner() ?: return
            changeCorners { floorCorners.add(corner) }
            confirmByHaptics()
            return
        }
        when (val result = renderer.captureHiddenCornerPoint() ?: return) {
            HiddenCornerCapture.PointAdded -> {
                hiddenCornerPoints = (hiddenCornerPoints ?: 0) + 1
                message = null
                confirmByHaptics()
            }
            is HiddenCornerCapture.CornerAdded -> {
                setHiddenCornerMode(false)
                changeCorners { floorCorners.add(result.corner) }
                confirmByHaptics()
            }
            HiddenCornerCapture.TooClose ->
                message = context.getString(R.string.ar_hidden_corner_too_close)
            HiddenCornerCapture.WallsDoNotMeet -> {
                hiddenCornerPoints = 0
                message = context.getString(R.string.ar_hidden_corner_do_not_meet)
            }
            HiddenCornerCapture.AlreadyCaptured -> {
                hiddenCornerPoints = 0
                message = context.getString(R.string.ar_hidden_corner_already_captured)
            }
        }
    }

    fun undoFloorPoint() {
        val hiddenPoints = hiddenCornerPoints
        when {
            hiddenPoints != null && hiddenPoints > 0 -> {
                renderer.undoHiddenCornerPoint()
                hiddenCornerPoints = hiddenPoints - 1
                message = null
            }
            hiddenPoints != null -> setHiddenCornerMode(false)
            floorCorners.isNotEmpty() -> {
                renderer.undoFloorCorner()
                changeCorners { floorCorners.removeAt(floorCorners.lastIndex) }
            }
        }
    }

    /** ARCore keeps refining the captured corners, take their latest positions. */
    fun refreshCorners() {
        val refined = renderer.getRefinedFloorVerticesMm()
        if (refined.size == floorCorners.size) {
            floorCorners.clear()
            floorCorners.addAll(refined)
        }
    }

    fun cancelPendingOpening() {
        pendingOpeningStartWall = null
        renderer.setPendingOpeningFirstCorner(null)
    }

    /** Adds a door of a standard width or an outlet at the aim, or one corner of any other element. */
    fun captureElement() {
        val type = selectedElementType
        val element = if (singleTap) {
            val aim = renderer.peekCurrentWallPoint() ?: return
            if (type.isOutlet) {
                Outlets.place(
                    type = type,
                    wallIndex = aim.wallIndex,
                    centerOffsetMm = aim.offsetMm,
                    centerHeightMm = Outlets.snapHeightMm(type, aim.heightMm, wallElements),
                    count = min(outletCount, Outlets.maxCount(type)),
                    wallLengthMm = aim.wallLengthMm,
                    ceilingHeightMm = ceilingHeightMm
                )
            } else {
                val width = min(doorWidthPresetMm ?: return, max(100, aim.wallLengthMm))
                WallElement(
                    wallIndex = aim.wallIndex,
                    type = type,
                    offsetFromStartMm = (aim.offsetMm - width / 2).coerceIn(0, max(0, aim.wallLengthMm - width)),
                    widthMm = width,
                    heightMm = min(doorHeightPresetMm, ceilingHeightMm)
                )
            }
        } else {
            val point = renderer.captureOpeningPointOnWall() ?: return
            val start = pendingOpeningStartWall
            if (start == null) {
                pendingOpeningStartWall = point
                confirmByHaptics()
                return
            }
            pendingOpeningStartWall = null
            val from = min(start.offsetMm, point.offsetMm).coerceIn(0, point.wallLengthMm)
            val to = max(start.offsetMm, point.offsetMm).coerceIn(0, point.wallLengthMm)
            if (to - from < 150) {
                message = context.getString(R.string.ar_feedback_too_narrow)
                return
            }
            val size = measuredSizeOf(type, to - from, start.heightMm, point.heightMm, ceilingHeightMm)
            WallElement(
                wallIndex = start.wallIndex,
                type = type,
                offsetFromStartMm = from,
                widthMm = size.widthMm,
                heightMm = if (type == WallElementType.DOOR) min(doorHeightPresetMm, ceilingHeightMm) else size.heightMm,
                elevationMm = size.elevationMm,
                depthMm = size.depthMm
            )
        }
        if (RoomGeometry.hasWallElementOverlap(wallElements, element)) {
            message = context.getString(R.string.ar_feedback_overlap)
            return
        }
        wallElements.add(element)
        message = null
        confirmByHaptics()
    }

    LaunchedEffect(currentStep) {
        renderer.setScanMode(
            when (currentStep) {
                ArScannerStep.FLOOR_CORNERS -> ArScanMode.FLOOR
                ArScannerStep.CEILING_HEIGHT -> ArScanMode.CEILING
                ArScannerStep.OPENINGS -> ArScanMode.OPENING
                ArScannerStep.SAVE_ROOM -> ArScanMode.REVIEW
            }
        )
        if (currentStep != ArScannerStep.OPENINGS) cancelPendingOpening()
        // The save card covers the camera and hides the toggle, so do not leave the light burning.
        if (currentStep == ArScannerStep.SAVE_ROOM && torchOn) {
            torchOn = false
            renderer.requestTorch(false)
        }
    }

    var cameraUnavailable by remember { mutableStateOf(false) }
    var retryResume by remember { mutableStateOf<(() -> Unit)?>(null) }

    DisposableEffect(lifecycleOwner, session) {
        // Queried before the renderer gets the session, so no other thread is using it yet.
        flashAvailable = isFlashAvailable(context, session)
        renderer.setSession(session)

        fun resumeAr() {
            try {
                session.resume()
                glSurfaceView?.onResume()
                cameraUnavailable = false
            } catch (_: CameraNotAvailableException) {
                // Another app holds the camera: tell the user instead of showing a frozen image.
                cameraUnavailable = true
                torchOn = false
            }
        }
        retryResume = ::resumeAr

        fun pauseAr() {
            glSurfaceView?.onPause()
            // The GL thread is stopped now, so configuring here cannot race with session.update().
            // Reset the torch in the config, otherwise ARCore would switch it back on at resume.
            renderer.cancelTorchRequest()
            if (torchOn || renderer.isTorchApplied) {
                torchOn = false
                try {
                    val config = session.config
                    config.flashMode = Config.FlashMode.OFF
                    session.configure(config)
                    renderer.markTorchOff()
                } catch (_: Exception) {
                    // Pausing closes the camera anyway; nothing more to do here.
                }
            }
            try {
                session.pause()
            } catch (_: Exception) {
                // Ignore pause errors during teardown
            }
        }

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            resumeAr()
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumeAr()
                Lifecycle.Event.ON_PAUSE -> pauseAr()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            retryResume = null
            lifecycleOwner.lifecycle.removeObserver(observer)
            pauseAr()
            renderer.setSession(null)
            try {
                session.close()
            } catch (_: Exception) {
                // Ignore close errors
            }
        }
    }

    // Leaving mid-scan throws away every captured corner, so ask first once there is progress.
    var pendingExitAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun requestExit(action: () -> Unit) {
        val hasProgress = floorCorners.isNotEmpty() || currentStep != ArScannerStep.FLOOR_CORNERS
        if (hasProgress) pendingExitAction = action else action()
    }

    /** Back returns to the previous step and never deletes anything that was measured. */
    fun stepBack() {
        when (currentStep) {
            ArScannerStep.FLOOR_CORNERS -> if (hiddenCornerPoints != null) setHiddenCornerMode(false) else requestExit(onBack)
            ArScannerStep.CEILING_HEIGHT -> currentStep = ArScannerStep.FLOOR_CORNERS
            ArScannerStep.OPENINGS -> if (pendingOpeningStartWall != null) {
                cancelPendingOpening()
            } else {
                currentStep = ArScannerStep.CEILING_HEIGHT
            }
            ArScannerStep.SAVE_ROOM -> currentStep = ArScannerStep.OPENINGS
        }
    }
    BackHandler { stepBack() }

    pendingExitAction?.let { exitAction ->
        AlertDialog(
            onDismissRequest = { pendingExitAction = null },
            title = { Text(stringResource(R.string.ar_exit_title)) },
            text = { Text(stringResource(R.string.ar_exit_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingExitAction = null
                        exitAction()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.ar_exit_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingExitAction = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.ar_exit_dismiss))
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // ARCore OpenGL camera surface
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    preserveEGLContextOnPause = true
                    setEGLContextClientVersion(2)
                    setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                    // A screen timeout pauses the AR session and can shift already captured corners.
                    keepScreenOn = true
                    glSurfaceView = this
                }
            },
            update = { view ->
                glSurfaceView = view
            }
        )

        if (cameraUnavailable) CameraBusyCard(onRetry = { retryResume?.invoke() }, modifier = Modifier.align(Alignment.Center))

        val canCapture = isTracking && hasValidHit
        ArHud(
            step = currentStep,
            hint = when {
                cameraUnavailable -> null
                message != null -> ArHint(message.orEmpty(), warning = true)
                else -> trackingHint(trackingFailure, canUseTorch = flashAvailable && !torchOn) ?: stepHint(
                    step = currentStep,
                    aimReady = hasValidHit,
                    cornerCount = floorCorners.size,
                    hiddenCornerPoints = hiddenCornerPoints,
                    elementType = selectedElementType,
                    singleTap = singleTap,
                    halfway = pendingOpeningStartWall != null,
                    knownType = wallElements.any { it.type == selectedElementType }
                )
            },
            aimReady = canCapture,
            torchOn = torchOn.takeIf { flashAvailable && !cameraUnavailable },
            onBack = ::stepBack,
            onToggleTorch = {
                torchOn = !torchOn
                renderer.requestTorch(torchOn)
            },
            onSwitchToManual = { requestExit(onSwitchToManual) },
            readout = {
                if (canCapture) {
                    LiveReadout(
                        step = currentStep,
                        distanceMm = liveDistanceFromLastMm,
                        heightMm = liveHeightFromFloorMm,
                        leftMm = liveOpeningLeftMm,
                        rightMm = liveOpeningRightMm,
                        widthMm = liveOpeningWidthMm,
                        startHeightMm = pendingOpeningStartWall?.heightMm,
                        elementType = selectedElementType,
                        wallElements = wallElements,
                        displayUnit = displayUnit
                    )
                }
            }
        ) {
            when (currentStep) {
                ArScannerStep.FLOOR_CORNERS -> FloorPanel(
                    cornerCount = floorCorners.size,
                    canCapture = canCapture,
                    lockRightAngles = lockRightAngles,
                    onToggleLockRightAngles = { lockRightAngles = !lockRightAngles },
                    hiddenCornerPoints = hiddenCornerPoints,
                    onToggleHiddenCorner = { setHiddenCornerMode(hiddenCornerPoints == null) },
                    onUndo = ::undoFloorPoint,
                    onCapture = ::captureFloorPoint,
                    onContinue = {
                        refreshCorners()
                        currentStep = ArScannerStep.CEILING_HEIGHT
                    }
                )

                ArScannerStep.CEILING_HEIGHT -> CeilingPanel(
                    selectedHeightMm = ceilingHeightMm,
                    displayUnit = displayUnit,
                    canCapture = canCapture,
                    onSelectHeight = { ceilingHeightMm = it },
                    onEnterHeight = { showManualHeightDialog = true },
                    onCapture = {
                        renderer.captureCeilingHeightMm()?.let { measuredMm ->
                            ceilingHeightMm = measuredMm
                            confirmByHaptics()
                        }
                    },
                    onContinue = { currentStep = ArScannerStep.OPENINGS }
                )

                ArScannerStep.OPENINGS -> ElementsPanel(
                    type = selectedElementType,
                    doorWidthMm = doorWidthPresetMm,
                    doorHeightMm = doorHeightPresetMm,
                    outletCount = min(outletCount, Outlets.maxCount(selectedElementType)),
                    halfway = pendingOpeningStartWall != null,
                    canUndo = wallElements.isNotEmpty() || pendingOpeningStartWall != null,
                    canCapture = canCapture,
                    onSelectType = {
                        selectedElementType = it
                        cancelPendingOpening()
                    },
                    onSelectDoorWidth = {
                        doorWidthPresetMm = it
                        cancelPendingOpening()
                    },
                    onSelectDoorHeight = { doorHeightPresetMm = it },
                    onSelectCount = { outletCount = it },
                    onUndo = {
                        if (pendingOpeningStartWall != null) cancelPendingOpening() else wallElements.removeAt(wallElements.lastIndex)
                    },
                    onCapture = ::captureElement,
                    onContinue = {
                        refreshCorners()
                        currentStep = ArScannerStep.SAVE_ROOM
                    }
                )

                ArScannerStep.SAVE_ROOM -> SaveRoomCard(
                    roomOf = { straightened ->
                        val aligned = RoomGeometry.alignVerticesToLongestWall(floorCorners.toList())
                        // Straightening can shorten a wall.
                        RoomGeometry.fitWallElementsToWalls(
                            Room(
                                name = roomName,
                                vertices = if (straightened) RoomGeometry.autoOrthogonalize(aligned) else aligned,
                                ceilingHeightMm = ceilingHeightMm,
                                wallElements = wallElements.toList()
                            )
                        )
                    },
                    name = roomName,
                    onNameChange = { roomName = it },
                    displayUnit = displayUnit,
                    onSave = { room -> onRoomCaptured(room.copy(name = roomName.trim().ifEmpty { defaultRoomName })) },
                    modifier = Modifier.imePadding()
                )
            }
        }
    }

    if (showManualHeightDialog) {
        CeilingHeightSheet(
            currentHeightMm = ceilingHeightMm,
            displayUnit = displayUnit,
            onDismiss = { showManualHeightDialog = false },
            onSave = { newMm ->
                ceilingHeightMm = newMm
                showManualHeightDialog = false
            }
        )
    }
}

/** Why ARCore cannot follow the room right now, null while it can. */
@Composable
private fun trackingHint(reason: TrackingFailureReason?, canUseTorch: Boolean): ArHint? {
    val text = when (reason) {
        // Not known, or just starting: the hint of the step says what to do.
        null, TrackingFailureReason.NONE -> return null
        TrackingFailureReason.INSUFFICIENT_LIGHT -> if (canUseTorch) R.string.ar_tracking_low_light_torch else R.string.ar_tracking_low_light
        TrackingFailureReason.EXCESSIVE_MOTION -> R.string.ar_tracking_excessive_motion
        TrackingFailureReason.INSUFFICIENT_FEATURES -> R.string.ar_tracking_few_features
        TrackingFailureReason.CAMERA_UNAVAILABLE -> R.string.ar_camera_busy_title
        else -> R.string.ar_tracking_bad_state
    }
    return ArHint(stringResource(text), warning = true)
}

/** What to do now. Null once the user has done the same thing before and knows. */
@Composable
private fun stepHint(
    step: ArScannerStep,
    aimReady: Boolean,
    cornerCount: Int,
    hiddenCornerPoints: Int?,
    elementType: WallElementType,
    singleTap: Boolean,
    halfway: Boolean,
    knownType: Boolean
): ArHint? {
    val text = when (step) {
        ArScannerStep.FLOOR_CORNERS -> when {
            !aimReady -> return ArHint(stringResource(R.string.ar_hint_find_floor), sweep = true)
            hiddenCornerPoints != null -> when (hiddenCornerPoints) {
                0 -> R.string.ar_hidden_corner_1
                1 -> R.string.ar_hidden_corner_2
                2 -> R.string.ar_hidden_corner_3
                else -> R.string.ar_hidden_corner_4
            }
            cornerCount == 0 -> R.string.ar_hint_first_corner
            cornerCount == 1 -> R.string.ar_hint_next_corner
            cornerCount == 3 -> R.string.ar_hint_all_corners
            else -> return null
        }
        ArScannerStep.CEILING_HEIGHT -> R.string.ar_hint_ceiling
        ArScannerStep.OPENINGS -> when {
            !aimReady -> R.string.ar_hint_aim_wall
            halfway -> if (elementType == WallElementType.DOOR) R.string.ar_hint_door_end else R.string.ar_hint_element_end
            knownType -> return null
            singleTap -> R.string.ar_hint_center
            elementType == WallElementType.DOOR -> R.string.ar_hint_door_start
            else -> R.string.ar_hint_element_start
        }
        ArScannerStep.SAVE_ROOM -> return null
    }
    return ArHint(stringResource(text))
}

/**
 * The only reader of the live values, so their ~20 updates a second recompose just these numbers
 * instead of the whole scanner.
 */
@Composable
private fun LiveReadout(
    step: ArScannerStep,
    distanceMm: State<Double?>,
    heightMm: State<Double?>,
    leftMm: State<Double?>,
    rightMm: State<Double?>,
    widthMm: State<Double?>,
    /** Height of the first of two points, null before it is captured. */
    startHeightMm: Int?,
    elementType: WallElementType,
    wallElements: List<WallElement>,
    displayUnit: DisplayUnit
) {
    fun length(mm: Double) = RoomGeometry.formatLength(mm, displayUnit)
    val height = heightMm.value
    val readout = when (step) {
        ArScannerStep.FLOOR_CORNERS -> AimReadout(distanceMm.value?.let(::length))
        ArScannerStep.CEILING_HEIGHT -> AimReadout(height?.takeIf { it >= 500.0 }?.let(::length))
        ArScannerStep.OPENINGS -> {
            val left = leftMm.value
            val right = rightMm.value
            val width = widthMm.value
            AimReadout(
                main = when {
                    elementType == WallElementType.DOOR -> width?.let(::length)
                    height == null -> null
                    elementType.isOutlet ->
                        "↕ ${length(Outlets.snapHeightMm(elementType, height.roundToInt(), wallElements).toDouble())}"
                    width != null && startHeightMm != null -> "${length(width)} × ${length(abs(height - startHeightMm))}"
                    else -> "↕ ${length(height)}"
                },
                detail = if (left != null && right != null) "← ${length(left)}   ${length(right)} →" else null
            )
        }
        ArScannerStep.SAVE_ROOM -> AimReadout(null)
    }
    AimReadoutPill(readout)
}

/**
 * Rounds a live AR reading to the resolution [RoomGeometry.formatLength] shows for [unit] (1 cm in metres,
 * 1 mm otherwise), so jitter below the displayed precision does not count as a new value.
 */
private fun quantizeForDisplay(mm: Double, unit: DisplayUnit): Double = when (unit) {
    DisplayUnit.METERS -> round(mm / 10.0) * 10.0
    DisplayUnit.CENTIMETERS, DisplayUnit.MILLIMETERS -> round(mm)
}

/** Whether the camera of the session's active camera config has a flash unit usable as a torch. */
private fun isFlashAvailable(context: Context, session: Session): Boolean = try {
    val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    cameraManager.getCameraCharacteristics(session.cameraConfig.cameraId)
        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
} catch (_: Exception) {
    false
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
