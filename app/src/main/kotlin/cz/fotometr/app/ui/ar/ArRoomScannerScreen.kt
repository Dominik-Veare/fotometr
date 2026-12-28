package cz.fotometr.app.ui.ar

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.opengl.GLSurfaceView
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.RoomEditing
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.geometry.measuredSizeOf
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.RoomNameField
import cz.fotometr.app.ui.room.CeilingHeightSheet
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min

private enum class ArScannerStep(val stepNumber: Int, val titleCs: String) {
    FLOOR_CORNERS(1, "Rohy podlahy"),
    CEILING_HEIGHT(2, "Výška stropu"),
    OPENINGS(3, "Okna, dveře a prvky"),
    SAVE_ROOM(4, "Uložit místnost")
}

private sealed interface ArSetupState {
    data object Checking : ArSetupState
    data object Ready : ArSetupState
    data class Unavailable(val reasonCs: String) : ArSetupState
}

private val PillScrimColor = Color(0xBD0D1117)
private val AccentEmerald = Color(0xFF00E5B0)
private val CeilingPresetsMm = listOf(2500, 2600, 2700, 3000)

/**
 * Guided 4-step ARCore room scanner with one-handed bottom thumb controls
 * and graceful fallback to manual 2D entry when camera permission or ARCore is unavailable.
 */
@Composable
fun ArRoomScannerScreen(
    displayUnit: DisplayUnit,
    defaultRoomName: String,
    onRoomCaptured: (Room) -> Unit,
    onSwitchToManual: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // The running scanner replaces this with its own step by step handler.
    BackHandler(onBack = onBack)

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
                "Přístup ke kameře byl zamítnut"
            } else {
                "Vyžadován přístup ke kameře"
            },
            message = if (permissionBlocked) {
                stringResource(R.string.camera_blocked)
            } else {
                "Pro AR měření místnosti potřebuje Fotometr přístup ke kameře. " +
                    "Můžeš ho povolit, nebo zadat místnost ručně."
            },
            permissionButton = stringResource(if (permissionBlocked) R.string.open_settings else R.string.allow_camera),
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
                "Toto zařízení nepodporuje Google ARCore. Místnost můžeš snadno zadat ručně."
            )
            return@LaunchedEffect
        }

        val activity = context.findActivity()
        if (activity == null) {
            arSetupState = ArSetupState.Unavailable(
                "Nepodařilo se spustit AR kameru. Zadej místnost ručně."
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
                "Instalace Služeb Google Play pro AR byla zrušena. Můžeš pokračovat ručním zadáním."
            )
        } catch (_: UnavailableArcoreNotInstalledException) {
            arSetupState = ArSetupState.Unavailable(
                "Služby Google Play pro AR nejsou nainstalovány."
            )
        } catch (_: UnavailableApkTooOldException) {
            arSetupState = ArSetupState.Unavailable(
                "Je vyžadována novější verze Služeb Google Play pro AR."
            )
        } catch (_: UnavailableSdkTooOldException) {
            arSetupState = ArSetupState.Unavailable(
                "Aplikace vyžaduje aktualizaci pro podporu ARCore na tomto zařízení."
            )
        } catch (_: UnavailableDeviceNotCompatibleException) {
            arSetupState = ArSetupState.Unavailable(
                "Toto zařízení není kompatibilní s ARCore. Zadej místnost ručně."
            )
        } catch (e: Exception) {
            arSetupState = ArSetupState.Unavailable(
                "AR kameru se nepodařilo spustit (${e.localizedMessage ?: "neznámá chyba"})."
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
                        text = "Inicializuji AR kameru…",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }

        is ArSetupState.Unavailable -> {
            ArFallbackScreen(
                title = "AR měření není dostupné",
                message = setup.reasonCs,
                permissionButton = null,
                onPermissionButton = {},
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
    displayUnit: DisplayUnit,
    defaultRoomName: String,
    onRoomCaptured: (Room) -> Unit,
    onSwitchToManual: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current

    // Walking around with the phone takes minutes without touching the display.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    var currentStep by remember { mutableStateOf(ArScannerStep.FLOOR_CORNERS) }
    var isTracking by remember { mutableStateOf(false) }
    var hasValidHit by remember { mutableStateOf(false) }
    var liveDistanceFromLastMm by remember { mutableStateOf<Double?>(null) }
    var liveHeightFromFloorMm by remember { mutableStateOf<Double?>(null) }

    val floorCorners = remember { mutableStateListOf<Point2D>() }
    var lockRightAngles by remember { mutableStateOf(true) }
    /** Number of captured points of a hidden corner, or null when corners are captured directly. */
    var hiddenCornerPoints by remember { mutableStateOf<Int?>(null) }
    var floorFeedback by remember { mutableStateOf<String?>(null) }
    var ceilingHeightMm by remember { mutableIntStateOf(2500) }
    var showManualHeightDialog by remember { mutableStateOf(false) }

    var selectedElementType by remember { mutableStateOf(WallElementType.DOOR) }
    /** Standard Czech door width preset in mm (600/700/800/900), or null for custom 2-point measurement. */
    var doorWidthPresetMm by remember { mutableStateOf<Int?>(800) }
    /** Standard Czech door height preset in mm (1970 = starší standard, 2100 = novější standard). */
    var doorHeightPresetMm by remember { mutableIntStateOf(1970) }
    var pendingOpeningStartWall by remember { mutableStateOf<WallPoint?>(null) }
    val wallElements = remember { mutableStateListOf<WallElement>() }
    var openingFeedback by remember { mutableStateOf<String?>(null) }

    var roomName by remember { mutableStateOf(defaultRoomName) }
    var orthogonalizeAngles by remember { mutableStateOf(true) }
    /** What to do after the user agrees to throw the measurement away. */
    var discardAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val tooCloseText = stringResource(R.string.hidden_corner_too_close)
    val doNotMeetText = stringResource(R.string.hidden_corner_do_not_meet)
    val elementsRemovedText = stringResource(R.string.elements_removed)

    val renderer = remember {
        ArGlRenderer(context) { tracking, validHit, distMm, heightMm ->
            isTracking = tracking
            hasValidHit = validHit
            liveDistanceFromLastMm = distMm
            liveHeightFromFloorMm = heightMm
        }
    }

    var glSurfaceView by remember { mutableStateOf<GLSurfaceView?>(null) }

    LaunchedEffect(lockRightAngles) {
        renderer.setLockRightAngles(lockRightAngles)
    }

    fun setHiddenCornerMode(enabled: Boolean) {
        renderer.setHiddenCornerMode(enabled)
        hiddenCornerPoints = if (enabled) 0 else null
        floorFeedback = null
    }

    /** Elements stay only on walls that kept both their corners. */
    fun changeCorners(change: () -> Unit) {
        val before = floorCorners.size
        change()
        val unchangedWalls = min(before, floorCorners.size) - 1
        val removed = wallElements.removeAll { it.wallIndex >= unchangedWalls }
        floorFeedback = if (removed) elementsRemovedText else null
    }

    fun captureFloorPoint() {
        if (hiddenCornerPoints == null) {
            val corner = renderer.captureFloorCorner() ?: return
            changeCorners { floorCorners.add(corner) }
        } else {
            when (val result = renderer.captureHiddenCornerPoint() ?: return) {
                HiddenCornerCapture.PointAdded -> {
                    hiddenCornerPoints = (hiddenCornerPoints ?: 0) + 1
                    floorFeedback = null
                }
                is HiddenCornerCapture.CornerAdded -> {
                    setHiddenCornerMode(false)
                    changeCorners { floorCorners.add(result.corner) }
                }
                HiddenCornerCapture.TooClose -> {
                    floorFeedback = tooCloseText
                    return
                }
                HiddenCornerCapture.WallsDoNotMeet -> {
                    hiddenCornerPoints = 0
                    floorFeedback = doNotMeetText
                    return
                }
            }
        }
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun undoFloorPoint() {
        val hiddenPoints = hiddenCornerPoints
        when {
            hiddenPoints != null && hiddenPoints > 0 -> {
                renderer.undoHiddenCornerPoint()
                hiddenCornerPoints = hiddenPoints - 1
                floorFeedback = null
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

    fun leave(action: () -> Unit) {
        if (floorCorners.isEmpty()) action() else discardAction = action
    }

    /** Back never deletes anything that was measured. */
    fun stepBack() {
        when (currentStep) {
            ArScannerStep.FLOOR_CORNERS -> if (hiddenCornerPoints != null) setHiddenCornerMode(false) else leave(onBack)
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

    LaunchedEffect(selectedElementType) {
        renderer.setMeasuresOpeningHeight(selectedElementType != WallElementType.DOOR)
    }

    LaunchedEffect(wallElements.size, wallElements.toList()) {
        renderer.setPlacedWallElements(wallElements.toList())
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
            cancelPendingOpening()
            openingFeedback = null
        }
    }

    DisposableEffect(lifecycleOwner, session) {
        renderer.setSession(session)

        fun resumeAr() {
            try {
                session.resume()
                glSurfaceView?.onResume()
            } catch (_: CameraNotAvailableException) {
                // Handled gracefully on next resume
            }
        }

        fun pauseAr() {
            glSurfaceView?.onPause()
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
                    glSurfaceView = this
                }
            },
            update = { view ->
                glSurfaceView = view
            }
        )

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
                        onClick = ::stepBack,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Zpět",
                            tint = Color.White
                        )
                    }
                }

                DarkPillBadge(
                    text = "Krok ${currentStep.stepNumber}/4 • ${currentStep.titleCs}",
                    bold = true
                )

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = PillScrimColor,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable { leave(onSwitchToManual) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Ruční 2D zadání",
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
                        !hasValidHit -> "Namiř nejprve na volnou podlahu a pomalu pohybuj telefonem"
                        hiddenCornerPoints != null -> stringResource(
                            when (hiddenCornerPoints) {
                                0 -> R.string.hidden_corner_1
                                1 -> R.string.hidden_corner_2
                                2 -> R.string.hidden_corner_3
                                else -> R.string.hidden_corner_4
                            }
                        )
                        floorCorners.isEmpty() -> "Srovnej svislou linku s 1. rohem a klepni na Přidat roh"
                        floorCorners.size < 3 -> "Namiř na další roh (přidáno: ${floorCorners.size})"
                        else -> "Přidej další roh, nebo klepni na Uzavřít (${floorCorners.size})"
                    }

                    ArScannerStep.CEILING_HEIGHT ->
                        "Namiř na horní hranu stěny u stropu a klepni na spoušť, nebo vyber výšku níže"

                    ArScannerStep.OPENINGS -> when {
                        selectedElementType == WallElementType.DOOR && doorWidthPresetMm != null ->
                            "Namiř na okraj dveří na stěně a klepni ← Doleva nebo Doprava → (${doorWidthPresetMm!! / 10}×${doorHeightPresetMm / 10} cm)"
                        selectedElementType == WallElementType.DOOR ->
                            if (pendingOpeningStartWall == null) "Namiř na jeden okraj dveří" else "Namiř na druhý okraj dveří"
                        pendingOpeningStartWall == null -> stringResource(R.string.opening_first_corner)
                        else -> stringResource(R.string.opening_second_corner)
                    }

                    ArScannerStep.SAVE_ROOM -> ""
                }
                DarkPillBadge(text = instructionText)

                // Live measurement pill
                val measurementText = when (currentStep) {
                    ArScannerStep.FLOOR_CORNERS -> when {
                        !isTracking -> "Hledám povrch – pomalu pohybuj telefonem"
                        !hasValidHit -> "Namiř na podlahu"
                        floorFeedback != null -> floorFeedback.orEmpty()
                        hiddenCornerPoints != null -> stringResource(R.string.hidden_corner)
                        liveDistanceFromLastMm != null ->
                            "Stěna: ${RoomGeometry.formatLength(liveDistanceFromLastMm!!, displayUnit)}"
                        else -> "Podlaha zaměřena"
                    }

                    ArScannerStep.CEILING_HEIGHT -> {
                        val selectedLabel = "Výška: ${RoomGeometry.formatLength(ceilingHeightMm.toDouble(), displayUnit)}"
                        val arHeight = liveHeightFromFloorMm
                        if (isTracking && hasValidHit && arHeight != null && arHeight >= 500.0) {
                            "$selectedLabel  •  AR: ${RoomGeometry.formatLength(arHeight, displayUnit)}"
                        } else {
                            selectedLabel
                        }
                    }

                    ArScannerStep.OPENINGS -> {
                        val live = liveDistanceFromLastMm
                        val liveLabel = when {
                            live == null -> "Namiř na stěnu"
                            pendingOpeningStartWall != null -> "Šířka: ${RoomGeometry.formatLength(live, displayUnit)}"
                            else -> "Od rohu: ${RoomGeometry.formatLength(live, displayUnit)}"
                        }
                        val height = liveHeightFromFloorMm.takeIf { live != null && selectedElementType != WallElementType.DOOR }
                        val heightLabel = height?.let { "  •  Od podlahy: ${RoomGeometry.formatLength(it, displayUnit)}" }.orEmpty()
                        "$liveLabel$heightLabel  •  ${openingFeedback ?: "Prvky: ${wallElements.size}"}"
                    }

                    ArScannerStep.SAVE_ROOM -> ""
                }

                DarkPillBadge(
                    text = measurementText,
                    accentDotColor = if (isTracking && hasValidHit) AccentEmerald else Color(0xFFFFB300),
                    bold = true
                )
            }
        }

        // Bottom thumb-zone controls
        when (currentStep) {
            ArScannerStep.FLOOR_CORNERS -> {
                FloorStepBottomControls(
                    cornerCount = floorCorners.size,
                    canCapture = isTracking && hasValidHit,
                    lockRightAngles = lockRightAngles,
                    onToggleLockRightAngles = { lockRightAngles = !lockRightAngles },
                    hiddenCornerPoints = hiddenCornerPoints,
                    onToggleHiddenCorner = { setHiddenCornerMode(hiddenCornerPoints == null) },
                    onUndo = ::undoFloorPoint,
                    onCaptureCorner = ::captureFloorPoint,
                    onCloseRoom = {
                        if (floorCorners.size >= 3) {
                            refreshCorners()
                            floorFeedback = null
                            currentStep = ArScannerStep.CEILING_HEIGHT
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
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
                    onBackStep = ::stepBack,
                    onCaptureCeiling = {
                        renderer.captureCeilingHeightMm()?.let { measuredMm ->
                            ceilingHeightMm = measuredMm
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    onContinue = { currentStep = ArScannerStep.OPENINGS },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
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
                        cancelPendingOpening()
                        openingFeedback = null
                    },
                    onSelectDoorWidth = { wMm ->
                        doorWidthPresetMm = wMm
                        cancelPendingOpening()
                    },
                    onSelectDoorHeight = { hMm ->
                        doorHeightPresetMm = hMm
                    },
                    onPlacePresetDoor = { toRight ->
                        val wMm = doorWidthPresetMm ?: return@OpeningsStepBottomControls
                        val pt = renderer.peekCurrentWallPoint() ?: return@OpeningsStepBottomControls
                        val (wallIdx, cursorOffMm, wallLenMm) = pt
                        val clampedW = min(wMm, max(100, wallLenMm))
                        val offsetMm = if (toRight) {
                            cursorOffMm.coerceIn(0, max(0, wallLenMm - clampedW))
                        } else {
                            (cursorOffMm - clampedW).coerceIn(0, max(0, wallLenMm - clampedW))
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
                        openingFeedback = "Dveře ${clampedW / 10}×${doorH / 10} cm přidány"
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onBackStep = ::stepBack,
                    onRemoveLast = {
                        if (wallElements.isNotEmpty()) {
                            wallElements.removeAt(wallElements.lastIndex)
                            openingFeedback = "Poslední prvek odebrán"
                        }
                    },
                    onCaptureCorner = {
                        val point = renderer.captureOpeningPointOnWall() ?: return@OpeningsStepBottomControls
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        val start = pendingOpeningStartWall
                        if (start == null) {
                            pendingOpeningStartWall = point
                            openingFeedback = "Začátek na stěně S${point.wallIndex + 1}"
                            return@OpeningsStepBottomControls
                        }
                        pendingOpeningStartWall = null
                        val from = min(start.offsetMm, point.offsetMm).coerceIn(0, point.wallLengthMm)
                        val to = max(start.offsetMm, point.offsetMm).coerceIn(0, point.wallLengthMm)
                        if (to - from < 150) {
                            openingFeedback = "Příliš úzký prvek (pod 15 cm), zkus to znovu"
                            return@OpeningsStepBottomControls
                        }
                        val type = selectedElementType
                        val size = measuredSizeOf(type, to - from, start.heightMm, point.heightMm, ceilingHeightMm)
                        wallElements.add(
                            WallElement(
                                wallIndex = start.wallIndex,
                                type = type,
                                offsetFromStartMm = from,
                                widthMm = size.widthMm,
                                heightMm = if (type == WallElementType.DOOR) min(doorHeightPresetMm, ceilingHeightMm) else size.heightMm,
                                elevationMm = size.elevationMm,
                                depthMm = size.depthMm
                            )
                        )
                        val added = wallElements.last()
                        openingFeedback = "${type.labelCs} ${RoomGeometry.formatLength(added.widthMm.toDouble(), displayUnit)} × " +
                            RoomGeometry.formatLength(added.heightMm.toDouble(), displayUnit)
                    },
                    onFinish = {
                        refreshCorners()
                        currentStep = ArScannerStep.SAVE_ROOM
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                )
            }

            ArScannerStep.SAVE_ROOM -> {
                val scannedRoom = remember(floorCorners.toList(), wallElements.toList(), orthogonalizeAngles, ceilingHeightMm) {
                    val aligned = RoomEditing.alignToAxes(floorCorners.toList())
                    RoomEditing.clampElementsToWalls(
                        Room(
                            name = defaultRoomName,
                            vertices = if (orthogonalizeAngles) RoomGeometry.autoOrthogonalize(aligned) else aligned,
                            ceilingHeightMm = ceilingHeightMm,
                            wallElements = wallElements.toList()
                        )
                    )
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
                        wallCount = scannedRoom.vertices.size,
                        area = RoomGeometry.formatArea(RoomGeometry.netFloorAreaSqM(scannedRoom)),
                        ceilingHeightMm = ceilingHeightMm,
                        elementsCount = wallElements.size,
                        displayUnit = displayUnit,
                        onBackStep = ::stepBack,
                        onSave = {
                            onRoomCaptured(scannedRoom.copy(name = roomName.trim().ifEmpty { defaultRoomName }))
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

    discardAction?.let { action ->
        AlertDialog(
            onDismissRequest = { discardAction = null },
            title = { Text(stringResource(R.string.discard_title)) },
            text = {
                Text(pluralStringResource(R.plurals.discard_text, floorCorners.size, floorCorners.size))
            },
            confirmButton = {
                TextButton(onClick = { discardAction = null }) { Text(stringResource(R.string.discard_continue)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        discardAction = null
                        action()
                    }
                ) {
                    Text(stringResource(R.string.discard_confirm), color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }
}

@Composable
private fun FloorStepBottomControls(
    cornerCount: Int,
    canCapture: Boolean,
    lockRightAngles: Boolean,
    onToggleLockRightAngles: () -> Unit,
    hiddenCornerPoints: Int?,
    onToggleHiddenCorner: () -> Unit,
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ArChip(
                selected = lockRightAngles,
                onClick = onToggleLockRightAngles,
                text = if (lockRightAngles) "Pravé úhly: ZAP" else "Pravé úhly: VYP"
            )
            ArChip(
                selected = hiddenCornerPoints != null,
                onClick = onToggleHiddenCorner,
                text = stringResource(R.string.hidden_corner)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Undo button (>= 48dp)
            FilledScrimButton(
                onClick = onUndo,
                enabled = cornerCount > 0 || hiddenCornerPoints != null,
                modifier = Modifier.defaultMinSize(minWidth = 88.dp, minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_undo))
            }

            // Primary 68dp shutter button
            val captureText = if (hiddenCornerPoints == null) {
                "Přidat roh"
            } else {
                stringResource(R.string.hidden_corner_capture, hiddenCornerPoints + 1)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ArShutterButton(
                    enabled = canCapture,
                    contentDescription = captureText,
                    accentColor = if (hiddenCornerPoints == null) Color.White else Color(0xFFFFB300),
                    onClick = onCaptureCorner
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = captureText,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Close polygon button (>= 48dp)
            Button(
                onClick = onCloseRoom,
                enabled = cornerCount >= 3 && hiddenCornerPoints == null,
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
                    text = "Uzavřít ($cornerCount)",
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
                            text = RoomGeometry.formatLength(presetMm.toDouble(), DisplayUnit.METERS),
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
                        "Ručně (${RoomGeometry.formatLength(selectedHeightMm.toDouble(), displayUnit)})"
                    } else {
                        "Zadat ručně"
                    }
                    Text(text = customLabel, fontWeight = FontWeight.SemiBold)
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Edit,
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
                Text("Zpět")
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ArShutterButton(
                    enabled = canCapture,
                    contentDescription = "Změřit strop",
                    onClick = onCaptureCeiling
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Změřit strop",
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
                Text("Pokračovat", fontWeight = FontWeight.Bold)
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
    onBackStep: () -> Unit,
    onRemoveLast: () -> Unit,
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
                            text = type.labelCs,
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
                listOf(600 to "60", 700 to "70", 800 to "80", 900 to "90", null to "Vlastní").forEach { (wMm, label) ->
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
                listOf(1970 to "v:197", 2100 to "v:210").forEach { (hMm, label) ->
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
                    Text("← Doleva", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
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
                    Text("Doprava →", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }

        if (addedCount > 0 && !hasPendingFirstCorner) {
            FilledScrimButton(onClick = onRemoveLast, enabled = true, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.remove_last_element))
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
                onClick = onBackStep,
                enabled = true,
                modifier = Modifier.defaultMinSize(minWidth = 88.dp, minHeight = 48.dp)
            ) {
                Text(if (hasPendingFirstCorner) "Zrušit" else "Zpět")
            }

            if (!(selectedType == WallElementType.DOOR && doorWidthPresetMm != null)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ArShutterButton(
                        enabled = canCapture,
                        contentDescription = if (hasPendingFirstCorner) "2. bod prvku" else "1. bod prvku",
                        accentColor = if (hasPendingFirstCorner) Color(0xFFFFB300) else Color.White,
                        onClick = onCaptureCorner
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (hasPendingFirstCorner) "Konec" else "Začátek",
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
                    text = if (addedCount > 0) "Dokončit" else "Přeskočit",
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
    area: String,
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
                text = "Uložit místnost",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            RoomNameField(name = roomName, onNameChange = onRoomNameChange)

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
                        text = "Narovnat úhly na 90°",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Automaticky srovná stěny v toleranci ±5°",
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
                    SummaryMetric(label = "Stěny", value = "$wallCount")
                    SummaryMetric(label = "Plocha", value = area)
                    SummaryMetric(
                        label = "Strop",
                        value = RoomGeometry.formatLength(ceilingHeightMm.toDouble(), displayUnit)
                    )
                    SummaryMetric(label = "Prvky", value = "$elementsCount")
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.scan_accuracy),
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
                    Text("Zpět")
                }

                Button(
                    onClick = onSave,
                    modifier = Modifier
                        .weight(2f)
                        .heightIn(min = 52.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Uložit místnost",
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
private fun ArFallbackScreen(
    title: String,
    message: String,
    permissionButton: String?,
    onPermissionButton: () -> Unit,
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
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Zpět"
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "AR skener místnosti",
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
                            imageVector = if (permissionButton != null) Icons.Filled.Warning else Icons.Filled.ViewInAr,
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
                if (permissionButton != null) {
                    OutlinedButton(
                        onClick = onPermissionButton,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Text(permissionButton)
                    }
                }

                Button(
                    onClick = onSwitchToManual,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Text(
                        text = "Přejít na ruční 2D zadání",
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
                    Text("Zpět")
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
    bold: Boolean = false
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
            if (accentDotColor != null) {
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

@Composable
private fun ArChip(selected: Boolean, onClick: () -> Unit, text: String) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = PillScrimColor,
            labelColor = Color.White,
            selectedContainerColor = AccentEmerald,
            selectedLabelColor = Color(0xFF062019)
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Color.White.copy(alpha = 0.35f)
        ),
        modifier = Modifier.height(48.dp)
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
