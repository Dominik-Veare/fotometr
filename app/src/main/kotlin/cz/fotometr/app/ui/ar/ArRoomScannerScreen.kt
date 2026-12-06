package cz.fotometr.app.ui.ar

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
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
private val QuickRoomNames = listOf("Obývák", "Ložnice", "Kuchyně", "Koupelna", "Chodba")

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
                "Přístup ke kameře byl zamítnut"
            } else {
                "Vyžadován přístup ke kameře"
            },
            message = "Pro AR měření místnosti potřebuje Fotometr přístup ke kameře. " +
                "Můžete oprávnění povolit, nebo přejít na ruční 2D zadání.",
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
                "Toto zařízení nepodporuje Google ARCore. Místnost můžete snadno zadat v ručním 2D editoru."
            )
            return@LaunchedEffect
        }

        val activity = context.findActivity()
        if (activity == null) {
            arSetupState = ArSetupState.Unavailable(
                "Nepodařilo se spustit AR kameru. Použijte prosím ruční 2D zadání."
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
                "Instalace Služeb Google Play pro AR byla zrušena. Můžete pokračovat v ručním 2D zadání."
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
                "Toto zařízení není kompatibilní s ARCore. Použijte ruční 2D zadání."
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
    var liveDistanceFromLastMm by remember { mutableStateOf<Double?>(null) }
    var liveHeightFromFloorMm by remember { mutableStateOf<Double?>(null) }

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

    var roomName by remember { mutableStateOf("Místnost 1") }
    var orthogonalizeAngles by remember { mutableStateOf(true) }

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
            pendingOpeningStartWall = null
            renderer.setPendingOpeningFirstCorner(null)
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
            title = { Text("Ukončit měření?") },
            text = { Text("Rozpracované měření místnosti se neuloží a zaměřené rohy se ztratí.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingExitAction = null
                        exitAction()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Ukončit", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingExitAction = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Pokračovat v měření")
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
                        .clickable(onClick = { requestExit(onSwitchToManual) })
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
                        !hasValidHit -> "Naměřte nejprve na volnou podlahu a pomalu pohybujte telefonem"
                        floorCorners.isEmpty() -> "Srovnejte svislou linku s 1. rohem a klepněte na Přidat roh"
                        floorCorners.size < 3 -> "Namiřte na další roh (přidáno: ${floorCorners.size})"
                        else -> "Přidejte další roh nebo klepněte na Uzavřít (${floorCorners.size})"
                    }

                    ArScannerStep.CEILING_HEIGHT ->
                        "Namiřte na horní hranu stěny u stropu a klepněte na spoušť, nebo vyberte výšku níže"

                    ArScannerStep.OPENINGS -> when {
                        selectedElementType == WallElementType.DOOR && doorWidthPresetMm != null ->
                            "Namiřte na okraj dveří na stěně a klepněte ← Doleva nebo Doprava → (${doorWidthPresetMm!! / 10}×${doorHeightPresetMm / 10} cm)"
                        pendingOpeningStartWall == null ->
                            "Namiřte na začátek prvku (${selectedElementType.labelCs.lowercase()}) přímo na stěně"
                        else ->
                            "Přejeďte po stěně na konec prvku a klepněte na spoušť"
                    }

                    ArScannerStep.SAVE_ROOM -> ""
                }
                DarkPillBadge(text = instructionText)

                // Live measurement pill
                val measurementText = when (currentStep) {
                    ArScannerStep.FLOOR_CORNERS -> when {
                        !isTracking -> "Hledám povrch – pomalu pohybujte telefonem"
                        !hasValidHit -> "Namiřte na podlahu"
                        liveDistanceFromLastMm != null ->
                            "Stěna: ${formatLength(liveDistanceFromLastMm!!, displayUnit)}"
                        else -> "Podlaha zaměřena"
                    }

                    ArScannerStep.CEILING_HEIGHT -> {
                        val selectedLabel = "Výška: ${formatLength(ceilingHeightMm.toDouble(), displayUnit)}"
                        val arHeight = liveHeightFromFloorMm
                        if (isTracking && hasValidHit && arHeight != null && arHeight >= 500.0) {
                            "$selectedLabel  •  AR: ${formatLength(arHeight, displayUnit)}"
                        } else {
                            selectedLabel
                        }
                    }

                    ArScannerStep.OPENINGS -> {
                        val live = liveDistanceFromLastMm
                        val liveLabel = when {
                            live == null -> "Namiřte na stěnu"
                            pendingOpeningStartWall != null -> "Šířka: ${formatLength(live, displayUnit)}"
                            else -> "Od rohu: ${formatLength(live, displayUnit)}"
                        }
                        val countLabel = "Prvky: ${wallElements.size}"
                        val fb = openingFeedback
                        if (fb != null) "$liveLabel  •  $fb" else "$liveLabel  •  $countLabel"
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
                    onUndo = {
                        if (floorCorners.isNotEmpty()) {
                            renderer.undoFloorCorner()
                            floorCorners.removeAt(floorCorners.lastIndex)
                        }
                    },
                    onCaptureCorner = {
                        renderer.captureFloorCorner()?.let { pt ->
                            floorCorners.add(pt)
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
                    onBackStep = { currentStep = ArScannerStep.FLOOR_CORNERS },
                    onCaptureCeiling = {
                        renderer.captureCeilingHeightMm()?.let { measuredMm ->
                            ceilingHeightMm = measuredMm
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
                        val pt = renderer.peekCurrentWallPoint() ?: return@OpeningsStepBottomControls
                        val (wallIdx, cursorOffMm, wallLenMm) = pt
                        val clampedW = min(wMm, max(100, wallLenMm))
                        val offsetMm = if (toRight) {
                            cursorOffMm.coerceIn(0, max(0, wallLenMm - clampedW))
                        } else {
                            (cursorOffMm - clampedW).coerceIn(0, max(0, wallLenMm - clampedW))
                        }
                        if (RoomGeometry.hasWallElementOverlap(wallElements, wallIdx, offsetMm, clampedW)) {
                            openingFeedback = "Na tomto místě už je jiný prvek"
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
                        openingFeedback = "Dveře ${clampedW / 10}×${doorH / 10} cm přidáno"
                    },
                    onUndoOrBack = {
                        when {
                            pendingOpeningStartWall != null -> {
                                pendingOpeningStartWall = null
                                renderer.setPendingOpeningFirstCorner(null)
                                openingFeedback = "Začátek zrušen"
                            }

                            wallElements.isNotEmpty() -> {
                                wallElements.removeAt(wallElements.lastIndex)
                                openingFeedback = "Poslední prvek odebrán"
                            }

                            else -> currentStep = ArScannerStep.CEILING_HEIGHT
                        }
                    },
                    onCaptureCorner = {
                        val captured = renderer.captureOpeningPointOnWall() ?: return@OpeningsStepBottomControls
                        val (wallIdx, offsetMm, wallLenMm) = captured
                        val start = pendingOpeningStartWall
                        if (start == null) {
                            pendingOpeningStartWall = wallIdx to offsetMm
                            openingFeedback = "Začátek na stěně #${wallIdx + 1}"
                        } else {
                            pendingOpeningStartWall = null
                            val minOff = min(start.second, offsetMm).coerceIn(0, wallLenMm)
                            val maxOff = max(start.second, offsetMm).coerceIn(0, wallLenMm)
                            val widthMm = maxOff - minOff
                            if (widthMm < 150) {
                                openingFeedback = "Příliš úzký prvek (< 15 cm), zkuste znovu"
                            } else if (RoomGeometry.hasWallElementOverlap(wallElements, start.first, minOff, widthMm)) {
                                openingFeedback = "Na tomto místě už je jiný prvek"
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
                                openingFeedback =
                                    "${selectedElementType.labelCs} přidáno (${formatLength(widthMm.toDouble(), displayUnit)})"
                            }
                        }
                    },
                    onFinish = { currentStep = ArScannerStep.SAVE_ROOM },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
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
                            val finalRoom = Room(
                                name = roomName.trim().ifEmpty { "Místnost 1" },
                                vertices = previewVertices,
                                ceilingHeightMm = ceilingHeightMm,
                                wallElements = wallElements.toList()
                            )
                            onRoomCaptured(finalRoom)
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
                    text = if (lockRightAngles) "Pravé úhly 90°: ZAP" else "Pravé úhly 90°: VYP",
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
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = "Zpět",
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Zpět")
            }

            // Primary 68dp shutter button
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ArShutterButton(
                    enabled = canCapture,
                    contentDescription = "Přidat roh",
                    onClick = onCaptureCorner
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Přidat roh",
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
                        "Ručně (${formatLength(selectedHeightMm.toDouble(), displayUnit)})"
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
                    Text("← Doleva (${doorWidthPresetMm / 10} cm)", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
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
                    Text("Doprava (${doorWidthPresetMm / 10} cm) →", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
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
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = "Zpět",
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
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
                text = "Uložit místnost",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = roomName,
                onValueChange = onRoomNameChange,
                label = { Text("Název místnosti") },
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
                QuickRoomNames.forEach { presetName ->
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
                    SummaryMetric(label = "Plocha", value = formatArea(areaMm2))
                    SummaryMetric(
                        label = "Strop",
                        value = formatLength(ceilingHeightMm.toDouble(), displayUnit)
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
                    text = "Poznámka: AR měření mívá odchylku ±1–3 cm. Pro přesné kótování doporučujeme délky stěn přeměřit metrem či digitálním laserem a jedním klepnutím je v 2D editoru upravit.",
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
        title = { Text("Výška stropu ($unitLabel)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = textValue,
                    onValueChange = { input ->
                        textValue = input.filter { it.isDigit() }
                    },
                    label = { Text("Výška v $unitLabel") },
                    suffix = { Text(unitLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = textValue.isNotEmpty() && parsedMm == null,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Zadejte hodnotu v rozmezí 1,00 m až 10,00 m.",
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
                Text("Použít")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Zrušit")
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
                            imageVector = if (canRetryPermission) Icons.Filled.Warning else Icons.Filled.ViewInAr,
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
                        Text("Povolit kameru")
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

// ---------------------------------------------------------------------------
// Pure geometry & formatting helpers (self-contained for AR scanner flow)
// ---------------------------------------------------------------------------

private fun projectOpeningToNearestWall(
    vertices: List<Point2D>,
    firstLocal: Triple<Double, Double, Double>,
    secondLocal: Triple<Double, Double, Double>,
    type: WallElementType,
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
        label = type.labelCs,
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

private fun formatArea(areaMm2: Double): String {
    val csLocale = Locale.forLanguageTag("cs-CZ")
    return String.format(csLocale, "%.2f m²", areaMm2 / 1_000_000.0)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
