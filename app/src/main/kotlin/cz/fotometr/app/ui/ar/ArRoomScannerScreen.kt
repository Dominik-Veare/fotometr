package cz.fotometr.app.ui.ar

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.opengl.GLSurfaceView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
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
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.labelRes
import cz.fotometr.app.ui.icons.FotometrIcons
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class ArScannerStep(val stepNumber: Int, @StringRes val titleRes: Int) {
    FLOOR_CORNERS(1, R.string.ar_step_floor_corners),
    CEILING_HEIGHT(2, R.string.ar_step_ceiling_height),
    OPENINGS(3, R.string.ar_step_openings),
    SAVE_ROOM(4, R.string.ar_save_room)
}

private sealed interface ArSetupState {
    data object Checking : ArSetupState
    data object Ready : ArSetupState
    data class Unavailable(val reason: String) : ArSetupState
}

private val PillScrimColor = Color(0xBD0D1117)
private val AccentEmerald = Color(0xFF00E5B0)
private val WarningAmber = Color(0xFFFFB300)
private val WarningRed = Color(0xFFFF5252)
private val CeilingPresetsMm = listOf(2500, 2600, 2700, 3000)
private val QuickRoomNames = listOf(
    R.string.ar_room_living,
    R.string.ar_room_bedroom,
    R.string.ar_room_kitchen,
    R.string.ar_room_bathroom,
    R.string.ar_room_hallway
)

/**
 * Guided 4-step ARCore room scanner with one-handed bottom thumb controls
 * and graceful fallback to manual 2D entry when camera permission or ARCore is unavailable.
 */
@Composable
fun ArRoomScannerScreen(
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

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionDenied = !granted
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
            message = stringResource(R.string.ar_permission_message),
            canRetryPermission = true,
            onRetryPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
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
                canRetryPermission = false,
                onRetryPermission = {},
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
    displayUnit: DisplayUnit,
    onRoomCaptured: (Room) -> Unit,
    onSwitchToManual: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var currentStep by remember { mutableStateOf(ArScannerStep.FLOOR_CORNERS) }
    var isTracking by remember { mutableStateOf(false) }
    var hasValidHit by remember { mutableStateOf(false) }
    // Live AR readings change ~20x per second. They are kept as State objects that only
    // LiveMeasurementPill reads, so this large composable does not recompose on every tick.
    val liveDistanceFromLastMm = remember { mutableStateOf<Double?>(null) }
    val liveHeightFromFloorMm = remember { mutableStateOf<Double?>(null) }
    val liveOpeningLeftMm = remember { mutableStateOf<Double?>(null) }
    val liveOpeningRightMm = remember { mutableStateOf<Double?>(null) }
    val liveOpeningWidthMm = remember { mutableStateOf<Double?>(null) }
    val latestDisplayUnit by rememberUpdatedState(displayUnit)
    /** Why ARCore is not tracking; `null` while it tracks. NONE = still initialising. */
    var trackingFailure by remember { mutableStateOf<TrackingFailureReason?>(TrackingFailureReason.NONE) }
    /** Finished room waiting for the tape-measure accuracy check before it is handed over. */
    var pendingCalibrationRoom by remember { mutableStateOf<Room?>(null) }

    val floorCorners = remember { mutableStateListOf<Point2D>() }
    var lockRightAngles by remember { mutableStateOf(true) }
    var ceilingHeightMm by remember { mutableIntStateOf(2500) }
    var showManualHeightDialog by remember { mutableStateOf(false) }

    var selectedElementType by remember { mutableStateOf(WallElementType.DOOR) }
    /** Standard Czech door width preset in mm (600/700/800/900), or null for custom 2-point measurement. */
    var doorWidthPresetMm by remember { mutableStateOf<Int?>(800) }
    /** Standard Czech door height preset in mm (1970 = starší standard, 2100 = novější standard). */
    var doorHeightPresetMm by remember { mutableIntStateOf(1970) }
    var pendingOpeningStartWall by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val wallElements = remember { mutableStateListOf<WallElement>() }
    var openingFeedback by remember { mutableStateOf<String?>(null) }

    var roomName by remember { mutableStateOf(context.getString(R.string.ar_default_room_name)) }
    var orthogonalizeAngles by remember { mutableStateOf(true) }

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
                        val clamped = offsetMm.coerceIn(0.0, wallLenMm)
                        val distStart = clamped
                        val distEnd = (wallLenMm - clamped).coerceAtLeast(0.0)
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

    LaunchedEffect(currentStep) {
        renderer.setScanMode(
            when (currentStep) {
                ArScannerStep.FLOOR_CORNERS -> ArScanMode.FLOOR
                ArScannerStep.CEILING_HEIGHT -> ArScanMode.CEILING
                ArScannerStep.OPENINGS -> ArScanMode.OPENING
                ArScannerStep.SAVE_ROOM -> ArScanMode.REVIEW
            }
        )
        if (currentStep != ArScannerStep.OPENINGS) {
            pendingOpeningStartWall = null
            renderer.setPendingOpeningFirstCorner(null)
            openingFeedback = null
        }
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
    BackHandler { requestExit(onBack) }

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

        if (cameraUnavailable) {
            Surface(
                color = PillScrimColor,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.ar_camera_busy_title),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(R.string.ar_camera_busy_message),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = { retryResume?.invoke() },
                        modifier = Modifier.heightIn(min = 52.dp)
                    ) {
                        Text(stringResource(R.string.action_retry))
                    }
                }
            }
        }

        // Subtle center reticle indicator (matches center hit-test point)
        if (currentStep != ArScannerStep.SAVE_ROOM) {
            CenterAimReticle(
                isReady = isTracking && hasValidHit,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Top HUD (respecting status bar & camera cutout)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = PillScrimColor
                ) {
                    IconButton(
                        onClick = { requestExit(onBack) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = FotometrIcons.Back,
                            contentDescription = stringResource(R.string.action_back),
                            tint = Color.White
                        )
                    }
                }

                DarkPillBadge(
                    text = stringResource(R.string.ar_step_pill, currentStep.stepNumber, stringResource(currentStep.titleRes)),
                    bold = true
                )

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = PillScrimColor,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(onClick = { requestExit(onSwitchToManual) })
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = FotometrIcons.Edit,
                            contentDescription = stringResource(R.string.ar_manual_entry),
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "2D",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (currentStep != ArScannerStep.SAVE_ROOM) {
                // Step instruction pill
                val instructionText = when (currentStep) {
                    ArScannerStep.FLOOR_CORNERS -> when {
                        !hasValidHit -> stringResource(R.string.ar_instr_floor_find)
                        floorCorners.isEmpty() -> stringResource(R.string.ar_instr_floor_first_corner)
                        floorCorners.size < 3 -> stringResource(R.string.ar_instr_floor_next_corner, floorCorners.size)
                        else -> stringResource(R.string.ar_instr_floor_add_or_close, floorCorners.size)
                    }

                    ArScannerStep.CEILING_HEIGHT ->
                        stringResource(R.string.ar_instr_ceiling)

                    ArScannerStep.OPENINGS -> when {
                        selectedElementType == WallElementType.DOOR && doorWidthPresetMm != null ->
                            stringResource(
                                R.string.ar_instr_door_preset,
                                doorWidthPresetMm!! / 10,
                                doorHeightPresetMm / 10
                            )
                        pendingOpeningStartWall == null ->
                            stringResource(
                                R.string.ar_instr_element_start,
                                stringResource(selectedElementType.labelRes()).lowercase()
                            )
                        else ->
                            stringResource(R.string.ar_instr_element_end)
                    }

                    ArScannerStep.SAVE_ROOM -> ""
                }
                val showFloorSweep = currentStep == ArScannerStep.FLOOR_CORNERS && !hasValidHit && !cameraUnavailable
                DarkPillBadge(
                    text = instructionText,
                    leadingContent = if (showFloorSweep) {
                        { ArFloorSweepIndicator() }
                    } else {
                        null
                    }
                )

                // Why ARCore cannot track right now (not shown over the "camera busy" overlay).
                val trackingWarning = trackingFailure?.takeIf { !cameraUnavailable }
                if (trackingWarning != null) {
                    TrackingWarningPill(
                        reason = trackingWarning,
                        showTorchHint = flashAvailable && !torchOn
                    )
                }

                // Live measurement pill. In the floor step the warning pill above already says
                // "not tracking".
                val warningReplacesMeasurement =
                    trackingWarning != null && currentStep == ArScannerStep.FLOOR_CORNERS
                if (!warningReplacesMeasurement) {
                    LiveMeasurementPill(
                        step = currentStep,
                        isTracking = isTracking,
                        hasValidHit = hasValidHit,
                        liveDistanceFromLastMm = liveDistanceFromLastMm,
                        liveHeightFromFloorMm = liveHeightFromFloorMm,
                        liveOpeningLeftMm = liveOpeningLeftMm,
                        liveOpeningRightMm = liveOpeningRightMm,
                        liveOpeningWidthMm = liveOpeningWidthMm,
                        ceilingHeightMm = ceilingHeightMm,
                        hasPendingOpeningStart = pendingOpeningStartWall != null,
                        elementCount = wallElements.size,
                        openingFeedback = openingFeedback,
                        displayUnit = displayUnit
                    )
                }
            }
        }

        // Bottom thumb-zone controls, with the torch toggle riding on top of them at the right edge
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            if (flashAvailable && !cameraUnavailable && currentStep != ArScannerStep.SAVE_ROOM) {
                TorchToggleButton(
                    isOn = torchOn,
                    onToggle = {
                        val turnOn = !torchOn
                        torchOn = turnOn
                        renderer.requestTorch(turnOn)
                    },
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(end = 16.dp)
                )
            }

            when (currentStep) {
                ArScannerStep.FLOOR_CORNERS -> {
                    FloorStepBottomControls(
                        cornerCount = floorCorners.size,
                        canCapture = isTracking && hasValidHit,
                        lockRightAngles = lockRightAngles,
                        onToggleLockRightAngles = { lockRightAngles = !lockRightAngles },
                        onUndo = {
                            if (floorCorners.isNotEmpty()) {
                                renderer.undoFloorCorner()
                                floorCorners.removeAt(floorCorners.lastIndex)
                            }
                        },
                        onCaptureCorner = {
                            // Never record a corner while tracking is lost (the warning pill says why).
                            if (isTracking) {
                                renderer.captureFloorCorner()?.let { pt ->
                                    floorCorners.add(pt)
                                }
                            }
                        },
                        onCloseRoom = {
                            if (floorCorners.size >= 3) {
                                val refined = renderer.getRefinedFloorVerticesMm()
                                if (refined.size == floorCorners.size) {
                                    floorCorners.clear()
                                    floorCorners.addAll(refined)
                                }
                                currentStep = ArScannerStep.CEILING_HEIGHT
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    )
                }

                ArScannerStep.CEILING_HEIGHT -> {
                    CeilingStepBottomControls(
                        selectedHeightMm = ceilingHeightMm,
                        displayUnit = displayUnit,
                        canCapture = isTracking && hasValidHit,
                        onSelectPreset = { presetMm -> ceilingHeightMm = presetMm },
                        onOpenManualInput = { showManualHeightDialog = true },
                        onBackStep = { currentStep = ArScannerStep.FLOOR_CORNERS },
                        onCaptureCeiling = {
                            if (isTracking) {
                                renderer.captureCeilingHeightMm()?.let { measuredMm ->
                                    ceilingHeightMm = measuredMm
                                }
                            }
                        },
                        onContinue = { currentStep = ArScannerStep.OPENINGS },
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    )
                }

                ArScannerStep.OPENINGS -> {
                    OpeningsStepBottomControls(
                        selectedType = selectedElementType,
                        doorWidthPresetMm = doorWidthPresetMm,
                        doorHeightPresetMm = doorHeightPresetMm,
                        hasPendingFirstCorner = pendingOpeningStartWall != null,
                        addedCount = wallElements.size,
                        canCapture = isTracking && hasValidHit,
                        onSelectType = { type ->
                            selectedElementType = type
                            pendingOpeningStartWall = null
                            renderer.setPendingOpeningFirstCorner(null)
                            openingFeedback = null
                        },
                        onSelectDoorWidth = { wMm ->
                            doorWidthPresetMm = wMm
                            pendingOpeningStartWall = null
                            renderer.setPendingOpeningFirstCorner(null)
                        },
                        onSelectDoorHeight = { hMm ->
                            doorHeightPresetMm = hMm
                        },
                        onPlacePresetDoor = { toRight ->
                            val wMm = doorWidthPresetMm ?: return@OpeningsStepBottomControls
                            if (!isTracking) {
                                openingFeedback = context.getString(R.string.ar_feedback_tracking_lost)
                                return@OpeningsStepBottomControls
                            }
                            val pt = renderer.peekCurrentWallPoint() ?: return@OpeningsStepBottomControls
                            val (wallIdx, cursorOffMm, wallLenMm) = pt
                            val clampedW = min(wMm, max(100, wallLenMm))
                            // Offsets grow from the wall's start corner. Seen from inside the room that
                            // is the user's right only when the corners were captured clockwise.
                            val growsToUsersRight = RoomGeometry.isClockwise(floorCorners)
                            val offsetMm = if (toRight == growsToUsersRight) {
                                cursorOffMm.coerceIn(0, max(0, wallLenMm - clampedW))
                            } else {
                                (cursorOffMm - clampedW).coerceIn(0, max(0, wallLenMm - clampedW))
                            }
                            if (RoomGeometry.hasWallElementOverlap(wallElements, wallIdx, offsetMm, clampedW)) {
                                openingFeedback = context.getString(R.string.ar_feedback_overlap)
                                return@OpeningsStepBottomControls
                            }
                            val doorH = min(doorHeightPresetMm, ceilingHeightMm)
                            wallElements.add(
                                WallElement(
                                    wallIndex = wallIdx,
                                    type = WallElementType.DOOR,
                                    offsetFromStartMm = offsetMm,
                                    widthMm = clampedW,
                                    heightMm = doorH,
                                    elevationMm = 0,
                                    depthMm = 0
                                )
                            )
                            openingFeedback =
                                context.getString(R.string.ar_feedback_door_added, clampedW / 10, doorH / 10)
                        },
                        onUndoOrBack = {
                            when {
                                pendingOpeningStartWall != null -> {
                                    pendingOpeningStartWall = null
                                    renderer.setPendingOpeningFirstCorner(null)
                                    openingFeedback = context.getString(R.string.ar_feedback_start_cancelled)
                                }

                                wallElements.isNotEmpty() -> {
                                    wallElements.removeAt(wallElements.lastIndex)
                                    openingFeedback = context.getString(R.string.ar_feedback_last_removed)
                                }

                                else -> currentStep = ArScannerStep.CEILING_HEIGHT
                            }
                        },
                        onCaptureCorner = {
                            if (!isTracking) {
                                openingFeedback = context.getString(R.string.ar_feedback_tracking_lost)
                                return@OpeningsStepBottomControls
                            }
                            val captured = renderer.captureOpeningPointOnWall() ?: return@OpeningsStepBottomControls
                            val (wallIdx, offsetMm, wallLenMm) = captured
                            val start = pendingOpeningStartWall
                            if (start == null) {
                                pendingOpeningStartWall = wallIdx to offsetMm
                                openingFeedback = context.getString(R.string.ar_feedback_start_on_wall, wallIdx + 1)
                            } else {
                                pendingOpeningStartWall = null
                                val minOff = min(start.second, offsetMm).coerceIn(0, wallLenMm)
                                val maxOff = max(start.second, offsetMm).coerceIn(0, wallLenMm)
                                val widthMm = maxOff - minOff
                                if (widthMm < 150) {
                                    openingFeedback = context.getString(R.string.ar_feedback_too_narrow)
                                } else if (RoomGeometry.hasWallElementOverlap(wallElements, start.first, minOff, widthMm)) {
                                    openingFeedback = context.getString(R.string.ar_feedback_overlap)
                                } else {
                                    val (defH, defElev, defDepth) = when (selectedElementType) {
                                        WallElementType.DOOR -> Triple(min(doorHeightPresetMm, ceilingHeightMm), 0, 0)
                                        WallElementType.WINDOW -> Triple(min(1400, max(400, ceilingHeightMm - 900)), 900, 0)
                                        WallElementType.RADIATOR -> Triple(600, 150, 120)
                                        WallElementType.NICHE -> Triple(min(2200, ceilingHeightMm), 0, 400)
                                        WallElementType.CUSTOM -> Triple(600, 1000, 100)
                                    }
                                    wallElements.add(
                                        WallElement(
                                            wallIndex = start.first,
                                            type = selectedElementType,
                                            offsetFromStartMm = minOff,
                                            widthMm = widthMm,
                                            heightMm = defH,
                                            elevationMm = defElev,
                                            depthMm = defDepth
                                        )
                                    )
                                    openingFeedback = context.getString(
                                        R.string.ar_feedback_element_added,
                                        context.getString(selectedElementType.labelRes()),
                                        formatLength(widthMm.toDouble(), displayUnit)
                                    )
                                }
                            }
                        },
                        onFinish = { currentStep = ArScannerStep.SAVE_ROOM },
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    )
                }

                ArScannerStep.SAVE_ROOM -> {
                    val previewVertices = remember(floorCorners.toList(), orthogonalizeAngles) {
                        if (orthogonalizeAngles) orthogonalizePolygon(floorCorners.toList()) else floorCorners.toList()
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.56f))
                    ) {
                        SaveRoomBottomCard(
                            roomName = roomName,
                            onRoomNameChange = { roomName = it },
                            orthogonalizeAngles = orthogonalizeAngles,
                            onOrthogonalizeChange = { orthogonalizeAngles = it },
                            wallCount = previewVertices.size,
                            areaMm2 = computePolygonAreaMm2(previewVertices),
                            ceilingHeightMm = ceilingHeightMm,
                            elementsCount = wallElements.size,
                            displayUnit = displayUnit,
                            onBackStep = { currentStep = ArScannerStep.OPENINGS },
                            onSave = {
                                val alignedVertices = RoomGeometry.alignVerticesToLongestWall(previewVertices)
                                val finalRoom = Room(
                                    name = roomName.trim().ifEmpty { context.getString(R.string.ar_default_room_name) },
                                    vertices = alignedVertices,
                                    ceilingHeightMm = ceilingHeightMm,
                                    wallElements = wallElements.toList()
                                )
                                // Hand-over happens from the accuracy check dialog below.
                                pendingCalibrationRoom = finalRoom
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .imePadding()
                        )
                    }
                }
            }
        }
    }

    pendingCalibrationRoom?.let { scannedRoom ->
        AccuracyCheckDialog(
            room = scannedRoom,
            displayUnit = displayUnit,
            // Back returns to the save card; the scan itself stays intact in this screen.
            onBackToSave = { pendingCalibrationRoom = null },
            onFinish = { finalRoom ->
                pendingCalibrationRoom = null
                onRoomCaptured(finalRoom)
            }
        )
    }

    if (showManualHeightDialog) {
        ManualCeilingHeightDialog(
            initialHeightMm = ceilingHeightMm,
            displayUnit = displayUnit,
            onDismiss = { showManualHeightDialog = false },
            onConfirm = { newMm ->
                ceilingHeightMm = newMm
                showManualHeightDialog = false
            }
        )
    }
}

/**
 * Live AR measurement pill. The only reader of the two live values, so their ~20 Hz updates
 * recompose just this pill instead of the whole scanner screen.
 */
@Composable
private fun LiveMeasurementPill(
    step: ArScannerStep,
    isTracking: Boolean,
    hasValidHit: Boolean,
    liveDistanceFromLastMm: State<Double?>,
    liveHeightFromFloorMm: State<Double?>,
    liveOpeningLeftMm: State<Double?>,
    liveOpeningRightMm: State<Double?>,
    liveOpeningWidthMm: State<Double?>,
    ceilingHeightMm: Int,
    hasPendingOpeningStart: Boolean,
    elementCount: Int,
    openingFeedback: String?,
    displayUnit: DisplayUnit
) {
    val measurementText = when (step) {
        ArScannerStep.FLOOR_CORNERS -> {
            val live = liveDistanceFromLastMm.value
            when {
                !isTracking -> stringResource(R.string.ar_measure_searching)
                !hasValidHit -> stringResource(R.string.ar_measure_aim_floor)
                live != null ->
                    stringResource(R.string.ar_measure_wall, formatLength(live, displayUnit))
                else -> stringResource(R.string.ar_measure_floor_found)
            }
        }

        ArScannerStep.CEILING_HEIGHT -> {
            val selectedLabel = stringResource(
                R.string.ar_measure_height,
                formatLength(ceilingHeightMm.toDouble(), displayUnit)
            )
            val arHeight = liveHeightFromFloorMm.value
            if (isTracking && hasValidHit && arHeight != null && arHeight >= 500.0) {
                "$selectedLabel  •  AR: ${formatLength(arHeight, displayUnit)}"
            } else {
                selectedLabel
            }
        }

        ArScannerStep.OPENINGS -> {
            val left = liveOpeningLeftMm.value
            val right = liveOpeningRightMm.value
            val openW = liveOpeningWidthMm.value
            val live = liveDistanceFromLastMm.value
            val liveLabel = when {
                left != null && right != null -> {
                    val corners = "← ${formatLength(left, displayUnit)} | ${formatLength(right, displayUnit)} →"
                    if (hasPendingOpeningStart && openW != null) {
                        "${stringResource(R.string.ar_measure_width, formatLength(openW, displayUnit))}  •  $corners"
                    } else {
                        corners
                    }
                }
                live == null -> stringResource(R.string.ar_measure_aim_wall)
                hasPendingOpeningStart ->
                    stringResource(R.string.ar_measure_width, formatLength(live, displayUnit))
                else -> stringResource(R.string.ar_measure_from_corner, formatLength(live, displayUnit))
            }
            val countLabel = stringResource(R.string.ar_measure_elements, elementCount)
            if (openingFeedback != null) "$liveLabel  •  $openingFeedback" else "$liveLabel  •  $countLabel"
        }

        ArScannerStep.SAVE_ROOM -> ""
    }

    DarkPillBadge(
        text = measurementText,
        accentDotColor = if (isTracking && hasValidHit) AccentEmerald else Color(0xFFFFB300),
        bold = true
    )
}

@Composable
private fun FloorStepBottomControls(
    cornerCount: Int,
    canCapture: Boolean,
    lockRightAngles: Boolean,
    onToggleLockRightAngles: () -> Unit,
    onUndo: () -> Unit,
    onCaptureCorner: () -> Unit,
    onCloseRoom: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 90° Right-angle lock toggle pill in thumb reach
        FilterChip(
            selected = lockRightAngles,
            onClick = onToggleLockRightAngles,
            label = {
                Text(
                    text = stringResource(
                        if (lockRightAngles) R.string.ar_right_angles_on else R.string.ar_right_angles_off
                    ),
                    fontWeight = FontWeight.SemiBold
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                containerColor = PillScrimColor,
                labelColor = Color.White,
                selectedContainerColor = AccentEmerald,
                selectedLabelColor = Color(0xFF062019)
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = lockRightAngles,
                borderColor = Color.White.copy(alpha = 0.35f),
                selectedBorderColor = AccentEmerald
            ),
            modifier = Modifier.height(48.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Undo button (>= 48dp)
            FilledScrimButton(
                onClick = onUndo,
                enabled = cornerCount > 0,
                modifier = Modifier.defaultMinSize(minWidth = 88.dp, minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = FotometrIcons.Undo,
                    contentDescription = stringResource(R.string.ar_undo),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.ar_undo))
            }

            // Primary 68dp shutter button
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ArShutterButton(
                    enabled = canCapture,
                    contentDescription = stringResource(R.string.ar_add_corner),
                    onClick = onCaptureCorner
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.ar_add_corner),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Close polygon button (>= 48dp)
            Button(
                onClick = onCloseRoom,
                enabled = cornerCount >= 3,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentEmerald,
                    contentColor = Color(0xFF062019),
                    disabledContainerColor = PillScrimColor,
                    disabledContentColor = Color.White.copy(alpha = 0.45f)
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier.defaultMinSize(minWidth = 104.dp, minHeight = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.ar_close_room, cornerCount),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun CeilingStepBottomControls(
    selectedHeightMm: Int,
    displayUnit: DisplayUnit,
    canCapture: Boolean,
    onSelectPreset: (Int) -> Unit,
    onOpenManualInput: () -> Unit,
    onBackStep: () -> Unit,
    onCaptureCeiling: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1-tap ceiling height presets + manual input chip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CeilingPresetsMm.forEach { presetMm ->
                val selected = selectedHeightMm == presetMm
                FilterChip(
                    selected = selected,
                    onClick = { onSelectPreset(presetMm) },
                    label = {
                        Text(
                            text = formatLength(presetMm.toDouble(), DisplayUnit.METERS),
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = PillScrimColor,
                        labelColor = Color.White,
                        selectedContainerColor = AccentEmerald,
                        selectedLabelColor = Color(0xFF062019)
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = Color.White.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }

            FilterChip(
                selected = selectedHeightMm !in CeilingPresetsMm,
                onClick = onOpenManualInput,
                label = {
                    val customLabel = if (selectedHeightMm !in CeilingPresetsMm) {
                        stringResource(
                            R.string.ar_height_manual_value,
                            formatLength(selectedHeightMm.toDouble(), displayUnit)
                        )
                    } else {
                        stringResource(R.string.ar_height_enter_manually)
                    }
                    Text(text = customLabel, fontWeight = FontWeight.SemiBold)
                },
                leadingIcon = {
                    Icon(
                        imageVector = FotometrIcons.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = PillScrimColor,
                    labelColor = Color.White,
                    iconColor = Color.White,
                    selectedContainerColor = AccentEmerald,
                    selectedLabelColor = Color(0xFF062019),
                    selectedLeadingIconColor = Color(0xFF062019)
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selectedHeightMm !in CeilingPresetsMm,
                    borderColor = Color.White.copy(alpha = 0.25f)
                ),
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }

        // Thumb action bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledScrimButton(
                onClick = onBackStep,
                enabled = true,
                modifier = Modifier.defaultMinSize(minWidth = 88.dp, minHeight = 48.dp)
            ) {
                Text(stringResource(R.string.action_back))
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ArShutterButton(
                    enabled = canCapture,
                    contentDescription = stringResource(R.string.ar_measure_ceiling),
                    onClick = onCaptureCeiling
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.ar_measure_ceiling),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Button(
                onClick = onContinue,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentEmerald,
                    contentColor = Color(0xFF062019)
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier.defaultMinSize(minWidth = 104.dp, minHeight = 48.dp)
            ) {
                Text(stringResource(R.string.action_continue), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun OpeningsStepBottomControls(
    selectedType: WallElementType,
    doorWidthPresetMm: Int?,
    doorHeightPresetMm: Int,
    hasPendingFirstCorner: Boolean,
    addedCount: Int,
    canCapture: Boolean,
    onSelectType: (WallElementType) -> Unit,
    onSelectDoorWidth: (Int?) -> Unit,
    onSelectDoorHeight: (Int) -> Unit,
    onPlacePresetDoor: (toRight: Boolean) -> Unit,
    onUndoOrBack: () -> Unit,
    onCaptureCorner: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Horizontal element type selector chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WallElementType.entries.forEach { type ->
                val selected = type == selectedType
                FilterChip(
                    selected = selected,
                    onClick = { onSelectType(type) },
                    label = {
                        Text(
                            text = stringResource(type.labelRes()),
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = PillScrimColor,
                        labelColor = Color.White,
                        selectedContainerColor = AccentEmerald,
                        selectedLabelColor = Color(0xFF062019)
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = Color.White.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        // Standard Czech door width (60/70/80/90/Vlastní) & height (197/210) chips
        if (selectedType == WallElementType.DOOR) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(600 to "60", 700 to "70", 800 to "80", 900 to "90", null to stringResource(R.string.ar_door_width_custom)).forEach { (wMm, label) ->
                    val selected = doorWidthPresetMm == wMm
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectDoorWidth(wMm) },
                        label = { Text(if (wMm != null) "$label cm" else label, fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = PillScrimColor,
                            labelColor = Color.White,
                            selectedContainerColor = Color(0xFFFFB300),
                            selectedLabelColor = Color(0xFF1F1600)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = Color.White.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
                listOf(
                    1970 to stringResource(R.string.ar_door_height_chip, 197),
                    2100 to stringResource(R.string.ar_door_height_chip, 210)
                ).forEach { (hMm, label) ->
                    val selected = doorHeightPresetMm == hMm
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectDoorHeight(hMm) },
                        label = { Text(label, fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = PillScrimColor,
                            labelColor = Color.White,
                            selectedContainerColor = AccentEmerald,
                            selectedLabelColor = Color(0xFF062019)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = Color.White.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }

        // 1-tap Left/Right placement buttons when a standard door width is selected
        if (selectedType == WallElementType.DOOR && doorWidthPresetMm != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onPlacePresetDoor(false) },
                    enabled = canCapture,
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0F172A),
                        disabledContainerColor = PillScrimColor,
                        disabledContentColor = Color.White.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                ) {
                    Text(stringResource(R.string.ar_door_place_left, doorWidthPresetMm / 10), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = { onPlacePresetDoor(true) },
                    enabled = canCapture,
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0F172A),
                        disabledContainerColor = PillScrimColor,
                        disabledContentColor = Color.White.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                ) {
                    Text(stringResource(R.string.ar_door_place_right, doorWidthPresetMm / 10), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }

        // Thumb action bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledScrimButton(
                onClick = onUndoOrBack,
                enabled = true,
                modifier = Modifier.defaultMinSize(minWidth = 88.dp, minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = FotometrIcons.Undo,
                    contentDescription = stringResource(R.string.ar_undo),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(
                        if (hasPendingFirstCorner) R.string.action_cancel else R.string.action_back
                    )
                )
            }

            if (!(selectedType == WallElementType.DOOR && doorWidthPresetMm != null)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ArShutterButton(
                        enabled = canCapture,
                        contentDescription = stringResource(
                            if (hasPendingFirstCorner) {
                                R.string.ar_element_second_point
                            } else {
                                R.string.ar_element_first_point
                            }
                        ),
                        accentColor = if (hasPendingFirstCorner) Color(0xFFFFB300) else Color.White,
                        onClick = onCaptureCorner
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            if (hasPendingFirstCorner) R.string.ar_element_end else R.string.ar_element_start
                        ),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Button(
                onClick = onFinish,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentEmerald,
                    contentColor = Color(0xFF062019)
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier.defaultMinSize(minWidth = 104.dp, minHeight = 48.dp)
            ) {
                Text(
                    text = stringResource(if (addedCount > 0) R.string.ar_finish else R.string.action_skip),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun SaveRoomBottomCard(
    roomName: String,
    onRoomNameChange: (String) -> Unit,
    orthogonalizeAngles: Boolean,
    onOrthogonalizeChange: (Boolean) -> Unit,
    wallCount: Int,
    areaMm2: Double,
    ceilingHeightMm: Int,
    elementsCount: Int,
    displayUnit: DisplayUnit,
    onBackStep: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.ar_save_room),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = roomName,
                onValueChange = onRoomNameChange,
                label = { Text(stringResource(R.string.ar_room_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Quick room name chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickRoomNames.forEach { presetNameRes ->
                    val presetName = stringResource(presetNameRes)
                    val selected = roomName.equals(presetName, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { onRoomNameChange(presetName) },
                        label = { Text(presetName) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }

            // Orthogonalize 90° toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onOrthogonalizeChange(!orthogonalizeAngles) },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.ar_orthogonalize_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = stringResource(R.string.ar_orthogonalize_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = orthogonalizeAngles,
                    onCheckedChange = onOrthogonalizeChange
                )
            }

            // Summary metrics card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    SummaryMetric(label = stringResource(R.string.ar_metric_walls), value = "$wallCount")
                    SummaryMetric(label = stringResource(R.string.ar_metric_area), value = formatArea(areaMm2))
                    SummaryMetric(
                        label = stringResource(R.string.ar_metric_ceiling),
                        value = formatLength(ceilingHeightMm.toDouble(), displayUnit)
                    )
                    SummaryMetric(label = stringResource(R.string.ar_metric_elements), value = "$elementsCount")
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.ar_accuracy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onBackStep,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                ) {
                    Text(stringResource(R.string.action_back))
                }

                Button(
                    onClick = onSave,
                    modifier = Modifier
                        .weight(2f)
                        .heightIn(min = 52.dp)
                ) {
                    Icon(
                        imageVector = FotometrIcons.Check,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.ar_save_room),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ManualCeilingHeightDialog(
    initialHeightMm: Int,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val unitLabel = when (displayUnit) {
        DisplayUnit.METERS -> "cm"
        DisplayUnit.CENTIMETERS -> "cm"
        DisplayUnit.MILLIMETERS -> "mm"
    }
    val initialText = when (displayUnit) {
        DisplayUnit.MILLIMETERS -> initialHeightMm.toString()
        else -> (initialHeightMm / 10).toString()
    }
    var textValue by remember { mutableStateOf(initialText) }

    val parsedMm = remember(textValue, displayUnit) {
        val raw = textValue.trim().toIntOrNull() ?: return@remember null
        val mm = if (displayUnit == DisplayUnit.MILLIMETERS) raw else raw * 10
        if (mm in 1000..10000) mm else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ar_height_dialog_title, unitLabel)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = textValue,
                    onValueChange = { input ->
                        textValue = input.filter { it.isDigit() }
                    },
                    label = { Text(stringResource(R.string.ar_height_field_label, unitLabel)) },
                    suffix = { Text(unitLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = textValue.isNotEmpty() && parsedMm == null,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.ar_height_range_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { parsedMm?.let(onConfirm) },
                enabled = parsedMm != null,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.ar_apply))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/**
 * "Kontrola přesnosti": one tape/laser measurement of the longest wall rescales the whole AR plan.
 * Cannot be dismissed by an outside tap; [onFinish] always receives a room (corrected or unchanged).
 */
@Composable
private fun AccuracyCheckDialog(
    room: Room,
    displayUnit: DisplayUnit,
    onBackToSave: () -> Unit,
    onFinish: (Room) -> Unit
) {
    val wallLengths = remember(room) { RoomGeometry.allWallLengthsMm(room) }
    val wallIndex = remember(wallLengths) {
        wallLengths.indices.maxByOrNull { wallLengths[it] } ?: 0
    }
    val arLengthMm = remember(wallLengths, wallIndex) {
        (wallLengths.getOrNull(wallIndex) ?: 0.0).roundToInt()
    }
    val cornerCount = room.vertices.size.coerceAtLeast(1)
    val fromCorner = wallIndex + 1
    val toCorner = (wallIndex + 1) % cornerCount + 1

    val initialText = remember(arLengthMm, displayUnit) {
        when (displayUnit) {
            DisplayUnit.METERS -> String.format(Locale.US, "%.3f", arLengthMm / 1000.0)
                .trimEnd('0').let { if (it.endsWith('.')) it + "0" else it }
                .replace('.', ',')
            DisplayUnit.CENTIMETERS -> String.format(Locale.US, "%.1f", arLengthMm / 10.0)
                .removeSuffix(".0")
                .replace('.', ',')
            DisplayUnit.MILLIMETERS -> arLengthMm.toString()
        }
    }
    var inputText by remember(initialText) { mutableStateOf(initialText) }
    var deviationError by remember { mutableStateOf(false) }

    val parsedMm: Int? = remember(inputText, displayUnit) {
        val value = inputText.trim().replace(',', '.').toDoubleOrNull() ?: return@remember null
        val mm = when (displayUnit) {
            DisplayUnit.METERS -> (value * 1000.0).roundToInt()
            DisplayUnit.CENTIMETERS -> (value * 10.0).roundToInt()
            DisplayUnit.MILLIMETERS -> value.roundToInt()
        }
        mm.takeIf { it > 0 }
    }

    AlertDialog(
        onDismissRequest = onBackToSave,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.ar_accuracy_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.ar_accuracy_intro),
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            text = stringResource(
                                R.string.ar_accuracy_wall_by_ar,
                                fromCorner,
                                RoomGeometry.formatLength(arLengthMm.toDouble(), displayUnit)
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.ar_accuracy_wall_hint, fromCorner, toCorner),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { raw ->
                        inputText = if (displayUnit == DisplayUnit.MILLIMETERS) {
                            raw.filter { it.isDigit() }
                        } else {
                            raw.filter { it.isDigit() || it == '.' || it == ',' }
                        }
                        deviationError = false
                    },
                    label = { Text(stringResource(R.string.ar_accuracy_real_length, displayUnit.suffix)) },
                    suffix = { Text(displayUnit.suffix) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (displayUnit == DisplayUnit.MILLIMETERS) {
                            KeyboardType.Number
                        } else {
                            KeyboardType.Decimal
                        }
                    ),
                    isError = parsedMm == null || deviationError,
                    supportingText = {
                        when {
                            parsedMm == null -> Text(stringResource(R.string.ar_accuracy_enter_length, displayUnit.suffix))
                            deviationError -> Text(stringResource(R.string.ar_accuracy_deviation_error))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val measuredMm = parsedMm ?: return@Button
                    if (measuredMm == arLengthMm) {
                        // Value left as AR measured it: nothing to correct.
                        onFinish(room)
                        return@Button
                    }
                    val corrected = RoomGeometry.calibrateRoomToWall(room, wallIndex, measuredMm.toDouble())
                    if (corrected == null) {
                        deviationError = true
                    } else {
                        onFinish(corrected)
                    }
                },
                enabled = parsedMm != null,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.ar_accuracy_correct), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onFinish(room) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.action_skip))
            }
        }
    )
}

@Composable
private fun ArFallbackScreen(
    title: String,
    message: String,
    canRetryPermission: Boolean,
    onRetryPermission: () -> Unit,
    onSwitchToManual: () -> Unit,
    onBack: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = FotometrIcons.Back,
                        contentDescription = stringResource(R.string.action_back)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.ar_fallback_header),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(80.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (canRetryPermission) FotometrIcons.Warning else FotometrIcons.ArScan,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (canRetryPermission) {
                    OutlinedButton(
                        onClick = onRetryPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Text(stringResource(R.string.ar_allow_camera))
                    }
                }

                Button(
                    onClick = onSwitchToManual,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Text(
                        text = stringResource(R.string.ar_switch_to_manual),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                TextButton(
                    onClick = onBack,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.action_back))
                }
            }
        }
    }
}

@Composable
private fun DarkPillBadge(
    text: String,
    modifier: Modifier = Modifier,
    accentDotColor: Color? = null,
    bold: Boolean = false,
    leadingContent: (@Composable () -> Unit)? = null
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = PillScrimColor,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (leadingContent != null) {
                leadingContent()
            } else if (accentDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(accentDotColor)
                )
            }
            Text(
                text = text,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** Prominent "why AR is not tracking" pill: dark scrim, amber/red accent, white text. */
@Composable
private fun TrackingWarningPill(
    reason: TrackingFailureReason,
    modifier: Modifier = Modifier,
    /** Flash exists and is off: point the user to the torch button instead of the room lights. */
    showTorchHint: Boolean = false
) {
    val text = stringResource(
        when (reason) {
            TrackingFailureReason.INSUFFICIENT_LIGHT ->
                if (showTorchHint) R.string.ar_tracking_low_light_torch else R.string.ar_tracking_low_light
            TrackingFailureReason.EXCESSIVE_MOTION -> R.string.ar_tracking_excessive_motion
            TrackingFailureReason.INSUFFICIENT_FEATURES -> R.string.ar_tracking_few_features
            TrackingFailureReason.CAMERA_UNAVAILABLE -> R.string.ar_tracking_camera_unavailable
            TrackingFailureReason.BAD_STATE -> R.string.ar_tracking_bad_state
            else -> R.string.ar_tracking_searching
        }
    )
    val accent = when (reason) {
        TrackingFailureReason.BAD_STATE, TrackingFailureReason.CAMERA_UNAVAILABLE -> WarningRed
        else -> WarningAmber
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = Color(0xE60D1117),
        border = BorderStroke(2.dp, accent)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = FotometrIcons.Warning,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = text,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/** Round 52dp torch toggle: dark scrim + white icon when off, amber + dark icon when on. */
@Composable
private fun TorchToggleButton(
    isOn: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = if (isOn) WarningAmber else PillScrimColor,
        border = BorderStroke(1.dp, if (isOn) WarningAmber else Color.White.copy(alpha = 0.35f))
    ) {
        IconButton(
            onClick = onToggle,
            modifier = Modifier.size(52.dp)
        ) {
            Icon(
                imageVector = if (isOn) FotometrIcons.FlashOn else FotometrIcons.FlashOff,
                contentDescription = stringResource(
                    if (isOn) R.string.ar_torch_turn_off else R.string.ar_torch_turn_on
                ),
                tint = if (isOn) Color(0xFF1F1600) else Color.White
            )
        }
    }
}

@Composable
private fun FilledScrimButton(
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = PillScrimColor,
            contentColor = Color.White,
            disabledContainerColor = PillScrimColor.copy(alpha = 0.45f),
            disabledContentColor = Color.White.copy(alpha = 0.4f)
        ),
        border = BorderStroke(1.dp, Color.White.copy(alpha = if (enabled) 0.25f else 0.1f)),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = modifier,
        content = content
    )
}

@Composable
private fun ArShutterButton(
    enabled: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    accentColor: Color = Color.White
) {
    val outerColor = if (enabled) accentColor else Color.White.copy(alpha = 0.35f)
    val innerColor = if (enabled) AccentEmerald else Color.White.copy(alpha = 0.2f)

    Box(
        modifier = Modifier
            .size(68.dp)
            .clip(CircleShape)
            .background(PillScrimColor)
            .border(width = 4.dp, color = outerColor, shape = CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(CircleShape)
                .background(innerColor)
        )
    }
}

@Composable
private fun CenterAimReticle(
    isReady: Boolean,
    modifier: Modifier = Modifier
) {
    val color = if (isReady) AccentEmerald else Color.White.copy(alpha = 0.7f)
    Box(
        modifier = modifier.size(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .border(2.dp, color, CircleShape)
        )
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

// ---------------------------------------------------------------------------
// Pure geometry & formatting helpers (self-contained for AR scanner flow)
// ---------------------------------------------------------------------------

private fun projectOpeningToNearestWall(
    vertices: List<Point2D>,
    firstLocal: Triple<Double, Double, Double>,
    secondLocal: Triple<Double, Double, Double>,
    type: WallElementType,
    label: String,
    ceilingHeightMm: Int
): WallElement? {
    if (vertices.size < 3) return null

    val midX = (firstLocal.first + secondLocal.first) / 2.0
    val midY = (firstLocal.second + secondLocal.second) / 2.0

    var bestWallIdx = -1
    var bestDist = Double.MAX_VALUE

    for (i in vertices.indices) {
        val a = vertices[i]
        val b = vertices[(i + 1) % vertices.size]
        val dist = pointToSegmentDistance(midX, midY, a.xMm, a.yMm, b.xMm, b.yMm)
        if (dist < bestDist) {
            bestDist = dist
            bestWallIdx = i
        }
    }
    if (bestWallIdx < 0) return null

    val a = vertices[bestWallIdx]
    val b = vertices[(bestWallIdx + 1) % vertices.size]
    val dx = b.xMm - a.xMm
    val dy = b.yMm - a.yMm
    val wallLen = hypot(dx, dy)
    if (wallLen < 100.0) return null

    val ux = dx / wallLen
    val uy = dy / wallLen

    val proj1 = ((firstLocal.first - a.xMm) * ux + (firstLocal.second - a.yMm) * uy).coerceIn(0.0, wallLen)
    val proj2 = ((secondLocal.first - a.xMm) * ux + (secondLocal.second - a.yMm) * uy).coerceIn(0.0, wallLen)

    val offsetMm = min(proj1, proj2).roundToInt()
    val widthMm = abs(proj2 - proj1).roundToInt()
    if (widthMm < 100) return null

    val z1 = firstLocal.third.coerceIn(0.0, ceilingHeightMm.toDouble())
    val z2 = secondLocal.third.coerceIn(0.0, ceilingHeightMm.toDouble())
    val rawElevationMm = min(z1, z2).roundToInt()
    val rawHeightMm = abs(z2 - z1).roundToInt()

    val elevationMm = if (type == WallElementType.DOOR && rawElevationMm < 200) 0 else rawElevationMm
    val heightMm = max(rawHeightMm, if (type == WallElementType.DOOR) 1970 else 200)
        .coerceAtMost((ceilingHeightMm - elevationMm).coerceAtLeast(200))

    return WallElement(
        wallIndex = bestWallIdx,
        type = type,
        label = label,
        offsetFromStartMm = offsetMm,
        widthMm = widthMm,
        heightMm = heightMm,
        elevationMm = elevationMm
    )
}

private fun pointToSegmentDistance(
    px: Double,
    py: Double,
    ax: Double,
    ay: Double,
    bx: Double,
    by: Double
): Double {
    val dx = bx - ax
    val dy = by - ay
    val lenSq = dx * dx + dy * dy
    if (lenSq < 1e-6) return hypot(px - ax, py - ay)
    val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0.0, 1.0)
    val projX = ax + t * dx
    val projY = ay + t * dy
    return hypot(px - projX, py - projY)
}

/**
 * Snaps wall segment angles within ±5° of 90° multiples relative to the first wall,
 * keeping edge lengths faithful and closing the polygon cleanly.
 */
private fun orthogonalizePolygon(vertices: List<Point2D>, toleranceDeg: Double = 5.0): List<Point2D> {
    if (vertices.size < 3) return vertices
    val tolRad = Math.toRadians(toleranceDeg)
    val baseAngle = atan2(
        vertices[1].yMm - vertices[0].yMm,
        vertices[1].xMm - vertices[0].xMm
    )

    val result = mutableListOf(vertices[0])
    for (i in 0 until vertices.size - 1) {
        val a = vertices[i]
        val b = vertices[i + 1]
        val len = hypot(b.xMm - a.xMm, b.yMm - a.yMm)
        val rawAngle = atan2(b.yMm - a.yMm, b.xMm - a.xMm)
        val snappedAngle = snapAngleTo90(rawAngle, baseAngle, tolRad)
        val prev = result.last()
        result.add(
            Point2D(
                xMm = prev.xMm + cos(snappedAngle) * len,
                yMm = prev.yMm + sin(snappedAngle) * len
            )
        )
    }

    // For 4-corner orthogonal rooms, close the last corner cleanly at the perpendicular intersection
    if (result.size == 4) {
        val closingAngle = atan2(
            vertices[0].yMm - vertices[3].yMm,
            vertices[0].xMm - vertices[3].xMm
        )
        val snappedClosing = snapAngleTo90(closingAngle, baseAngle, tolRad)
        if (abs(normalizeAngle(closingAngle - snappedClosing)) <= tolRad) {
            val prevEdgeAngle = atan2(
                result[3].yMm - result[2].yMm,
                result[3].xMm - result[2].xMm
            )
            val intersection = lineIntersection(
                result[2], prevEdgeAngle,
                result[0], snappedClosing
            )
            if (intersection != null) {
                result[3] = intersection
            }
        }
    }

    return result
}

private fun snapAngleTo90(angleRad: Double, baseAngleRad: Double, toleranceRad: Double): Double {
    val rel = angleRad - baseAngleRad
    val nearestQuarter = round(rel / (PI / 2.0)) * (PI / 2.0)
    val diff = abs(normalizeAngle(rel - nearestQuarter))
    return if (diff <= toleranceRad) baseAngleRad + nearestQuarter else angleRad
}

private fun normalizeAngle(rad: Double): Double {
    var a = rad
    while (a > PI) a -= 2.0 * PI
    while (a < -PI) a += 2.0 * PI
    return a
}

private fun lineIntersection(
    p1: Point2D,
    angle1: Double,
    p2: Point2D,
    angle2: Double
): Point2D? {
    val dx1 = cos(angle1)
    val dy1 = sin(angle1)
    val dx2 = cos(angle2)
    val dy2 = sin(angle2)
    val denom = dx1 * dy2 - dy1 * dx2
    if (abs(denom) < 1e-6) return null
    val t = ((p2.xMm - p1.xMm) * dy2 - (p2.yMm - p1.yMm) * dx2) / denom
    return Point2D(p1.xMm + t * dx1, p1.yMm + t * dy1)
}

private fun computePolygonAreaMm2(vertices: List<Point2D>): Double {
    if (vertices.size < 3) return 0.0
    var sum = 0.0
    for (i in vertices.indices) {
        val a = vertices[i]
        val b = vertices[(i + 1) % vertices.size]
        sum += (a.xMm * b.yMm) - (b.xMm * a.yMm)
    }
    return abs(sum) * 0.5
}

private fun formatLength(mm: Double, unit: DisplayUnit): String {
    val csLocale = Locale.forLanguageTag("cs-CZ")
    return when (unit) {
        DisplayUnit.METERS -> String.format(csLocale, "%.2f m", mm / 1000.0)
        DisplayUnit.CENTIMETERS -> String.format(csLocale, "%.1f cm", mm / 10.0)
        DisplayUnit.MILLIMETERS -> "${mm.roundToInt()} mm"
    }
}

/**
 * Rounds a live AR reading to the resolution [formatLength] shows for [unit] (1 cm in metres,
 * 1 mm otherwise), so jitter below the displayed precision does not count as a new value.
 */
private fun quantizeForDisplay(mm: Double, unit: DisplayUnit): Double = when (unit) {
    DisplayUnit.METERS -> round(mm / 10.0) * 10.0
    DisplayUnit.CENTIMETERS, DisplayUnit.MILLIMETERS -> round(mm)
}

private fun formatArea(areaMm2: Double): String {
    val csLocale = Locale.forLanguageTag("cs-CZ")
    return String.format(csLocale, "%.2f m²", areaMm2 / 1_000_000.0)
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

/**
 * Compact native-Compose sweeping-phone cue shown while ARCore is searching for the floor plane.
 * Static when system "remove animations" is enabled.
 */
@Composable
private fun ArFloorSweepIndicator(modifier: Modifier = Modifier) {
    val reduceMotion = cz.fotometr.app.ui.common.rememberReduceMotion()
    val phase = if (reduceMotion) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "ar_floor_sweep")
        transition.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "sweep_phase"
        ).value
    }

    Canvas(modifier = modifier.size(width = 28.dp, height = 20.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.6.dp.toPx()
        // Subtle dotted floor arc underneath
        drawLine(
            color = Color(0xFF06D6A0).copy(alpha = 0.65f),
            start = androidx.compose.ui.geometry.Offset(w * 0.12f, h * 0.86f),
            end = androidx.compose.ui.geometry.Offset(w * 0.88f, h * 0.86f),
            strokeWidth = strokePx,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        // Small tilted phone outline sweeping left-right
        val phoneW = w * 0.34f
        val phoneH = h * 0.62f
        val cx = w * 0.5f + phase * (w * 0.22f)
        val cy = h * 0.42f
        val rectTopLeft = androidx.compose.ui.geometry.Offset(cx - phoneW / 2f, cy - phoneH / 2f)
        drawRoundRect(
            color = Color.White,
            topLeft = rectTopLeft,
            size = androidx.compose.ui.geometry.Size(phoneW, phoneH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokePx)
        )
        drawCircle(
            color = Color(0xFF06D6A0),
            radius = 1.4.dp.toPx(),
            center = androidx.compose.ui.geometry.Offset(cx, cy + phoneH * 0.25f)
        )
    }
}
