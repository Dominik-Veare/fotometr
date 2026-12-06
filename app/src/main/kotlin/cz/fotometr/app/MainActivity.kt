package cz.fotometr.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import cz.fotometr.app.data.ApartmentRepository
import cz.fotometr.app.data.backup.BackupManager
import cz.fotometr.app.data.photo.RoomPhotoStore
import cz.fotometr.app.domain.backup.InvalidBackupException
import cz.fotometr.app.domain.backup.ProjectBackup
import cz.fotometr.app.domain.export.ExportShareHelper
import cz.fotometr.app.ui.welcome.OnboardingGuideScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import cz.fotometr.app.data.billing.BillingManager
import cz.fotometr.app.data.billing.EntitlementStore
import cz.fotometr.app.domain.billing.FreeTierPolicy
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.ui.apartment.ApartmentEditorScreen
import cz.fotometr.app.ui.ar.ArRoomScannerScreen
import cz.fotometr.app.ui.billing.AboutAndPrivacyBottomSheet
import cz.fotometr.app.ui.billing.PaywallBottomSheet
import cz.fotometr.app.ui.common.Motion
import cz.fotometr.app.ui.common.blockPointerInput
import cz.fotometr.app.ui.common.rememberReduceMotion
import cz.fotometr.app.ui.projects.ProjectsScreen
import cz.fotometr.app.ui.room.RoomEditorScreen
import cz.fotometr.app.ui.theme.CanvasBackdropTheme
import cz.fotometr.app.ui.theme.FotometrTheme
import cz.fotometr.app.ui.welcome.WelcomeScreen

private sealed interface Screen {
    data object Welcome : Screen
    data object Guide : Screen
    data object Projects : Screen
    data class ApartmentDetail(val apartmentId: String) : Screen
    data class RoomEdit(val apartmentId: String, val roomId: String) : Screen
    data class ArScan(val apartmentId: String) : Screen
}

private val ScreenSaver = Saver<Screen, List<String>>(
    save = { screen ->
        when (screen) {
            is Screen.Welcome -> listOf("welcome")
            is Screen.Guide -> listOf("guide")
            is Screen.Projects -> listOf("projects")
            is Screen.ApartmentDetail -> listOf("apartment", screen.apartmentId)
            is Screen.RoomEdit -> listOf("room", screen.apartmentId, screen.roomId)
            is Screen.ArScan -> listOf("ar", screen.apartmentId)
        }
    },
    restore = { saved ->
        when (saved.firstOrNull()) {
            "welcome" -> Screen.Welcome
            "guide" -> Screen.Guide
            "projects" -> Screen.Projects
            "apartment" -> saved.getOrNull(1)?.let { Screen.ApartmentDetail(it) } ?: Screen.Projects
            "room" -> {
                val aptId = saved.getOrNull(1)
                val roomId = saved.getOrNull(2)
                if (aptId != null && roomId != null) Screen.RoomEdit(aptId, roomId) else Screen.Projects
            }
            "ar" -> saved.getOrNull(1)?.let { Screen.ArScan(it) } ?: Screen.Projects
            else -> Screen.Projects
        }
    }
)

/** Navigation depth; a higher target depth means forward navigation. */
private val Screen.depth: Int
    get() = when (this) {
        Screen.Welcome -> 0
        Screen.Guide -> 1
        Screen.Projects -> 2
        is Screen.ApartmentDetail -> 3
        is Screen.RoomEdit -> 4
        is Screen.ArScan -> 4
    }

private val Screen.contentKey: String
    get() = when (this) {
        Screen.Welcome -> "welcome"
        Screen.Guide -> "guide"
        Screen.Projects -> "projects"
        is Screen.ApartmentDetail -> "apartment/$apartmentId"
        is Screen.RoomEdit -> "room/$apartmentId/$roomId"
        is Screen.ArScan -> "ar/$apartmentId"
    }

/**
 * Returns [live], or - only for a screen that is animating out - the last non-null value, so a
 * just-deleted room/apartment keeps its last frame during the exit transition.
 */
@Composable
private fun <T : Any> retainWhileLeaving(live: T?, isCurrent: Boolean): T? {
    val last = remember { arrayOfNulls<Any>(1) }
    if (live != null) last[0] = live
    @Suppress("UNCHECKED_CAST")
    return live ?: if (isCurrent) null else last[0] as T?
}

/** Leaves a screen whose entity no longer exists; runs after composition, never during it. */
@Composable
private fun RedirectEffect(screen: Screen, redirect: () -> Unit) {
    val currentRedirect by rememberUpdatedState(redirect)
    LaunchedEffect(screen) { currentRedirect() }
}

private val BackdropSaver = Saver<CanvasBackdropTheme, String>(
    save = { it.name },
    restore = { raw -> runCatching { CanvasBackdropTheme.valueOf(raw) }.getOrDefault(CanvasBackdropTheme.ARCHITECT) }
)

private val orphanPhotosCleaned = AtomicBoolean(false)

class MainActivity : ComponentActivity() {

    private lateinit var repository: ApartmentRepository
    private lateinit var entitlementStore: EntitlementStore
    private lateinit var billingManager: BillingManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        repository = ApartmentRepository.getInstance(this)
        entitlementStore = EntitlementStore(this, repository.database)
        billingManager = BillingManager(this, entitlementStore)
        billingManager.startConnection()

        setContent {
            FotometrTheme {
                FotometrApp(
                    activity = this,
                    repository = repository,
                    entitlementStore = entitlementStore,
                    billingManager = billingManager
                )
            }
        }
    }

    override fun onDestroy() {
        billingManager.destroy()
        super.onDestroy()
    }
}

@Composable
private fun FotometrApp(
    activity: ComponentActivity,
    repository: ApartmentRepository,
    entitlementStore: EntitlementStore,
    billingManager: BillingManager
) {
    val context = LocalContext.current
    val isLoaded by repository.isLoaded.collectAsState()
    val hasSeenWelcome by repository.hasSeenWelcome.collectAsState()
    val corruptedCount by repository.corruptedApartmentsCount.collectAsState()
    val apartments by repository.apartments.collectAsState()
    val displayUnit by repository.displayUnit.collectAsState()
    val billingState by billingManager.state.collectAsState()
    val freeExportsUsed by entitlementStore.freeExportsUsed.collectAsState()

    if (!isLoaded) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        return
    }

    LaunchedEffect(corruptedCount) {
        if (corruptedCount > 0) {
            Toast.makeText(
                context,
                context.resources.getQuantityString(
                    R.plurals.app_corrupted_projects_warning,
                    corruptedCount,
                    corruptedCount
                ),
                Toast.LENGTH_LONG
            ).show()
            repository.dismissCorruptedWarning()
        }
    }

    val storageErrorCount by repository.storageErrorCount.collectAsState()
    LaunchedEffect(storageErrorCount) {
        if (storageErrorCount > 0) {
            Toast.makeText(
                context,
                context.getString(R.string.app_storage_error),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    var currentScreen by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf<Screen>(if (hasSeenWelcome) Screen.Projects else Screen.Welcome)
    }
    var roomZoomPivotX by rememberSaveable { mutableFloatStateOf(0.5f) }
    var roomZoomPivotY by rememberSaveable { mutableFloatStateOf(0.5f) }
    var canvasBackdrop by rememberSaveable(stateSaver = BackdropSaver) {
        mutableStateOf(CanvasBackdropTheme.ARCHITECT)
    }
    var activePaywallTrigger by remember { mutableStateOf<FreeTierPolicy.PaywallTrigger?>(null) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }

    // `apartments` must not be read in this root scope: every repository emission would re-run the
    // whole body. It is read only inside the screen slots below (and in click-time lambdas), so an
    // emission recomposes just the screen that shows the data.
    val totalRoomsCount by remember { derivedStateOf { apartments.sumOf { it.rooms.size } } }
    val undoDepth by repository.undoDepth.collectAsState()

    val scope = rememberCoroutineScope()
    val photoStore = remember { RoomPhotoStore(context) }
    val backupManager = remember { BackupManager(context, repository, photoStore) }

    // Photos of deleted rooms / replaced photos are only removed once per process launch, so that
    // undo can still bring a room and its photo back even across configuration changes (e.g. dark mode).
    LaunchedEffect(Unit) {
        if (!orphanPhotosCleaned.compareAndSet(false, true)) return@LaunchedEffect
        val referenced = repository.apartments.value
            .flatMap { it.rooms }
            .mapNotNull { it.photoFileName }
            .toSet()
        withContext(Dispatchers.IO) { runCatching { photoStore.deleteOrphans(referenced) } }
    }

    val backupSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ProjectBackup.MIME_TYPE)
    ) { uri ->
        if (uri != null) {
            val snapshot = repository.apartments.value
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching { backupManager.writeBackup(uri, snapshot) }.isSuccess
                }
                if (!ok) ExportShareHelper.deleteDocumentQuietly(context, uri)
                Toast.makeText(
                    context,
                    if (ok) {
                        context.getString(R.string.backup_saved, snapshot.size)
                    } else {
                        context.getString(R.string.backup_save_failed)
                    },
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val backupOpenLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { backupManager.readBackup(uri) } }
                val backup = result.getOrNull()
                if (backup == null) {
                    val reason = (result.exceptionOrNull() as? InvalidBackupException)?.reason
                    val message = when (reason) {
                        InvalidBackupException.Reason.NEWER_VERSION ->
                            context.getString(R.string.backup_newer_version)
                        InvalidBackupException.Reason.EMPTY -> context.getString(R.string.backup_empty)
                        InvalidBackupException.Reason.NOT_A_BACKUP -> context.getString(R.string.backup_not_a_backup)
                        null -> context.getString(R.string.backup_read_failed)
                    }
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    return@launch
                }
                val current = repository.apartments.value
                val decision = FreeTierPolicy.canImportBackup(
                    isPro = billingManager.state.value.isPro,
                    currentApartmentCount = current.size,
                    currentRoomCount = current.sumOf { it.rooms.size },
                    importedApartmentCount = backup.apartments.size,
                    importedRoomCount = backup.apartments.sumOf { it.rooms.size }
                )
                if (decision is FreeTierPolicy.AccessDecision.RequiresPro) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.backup_over_free_limit),
                        Toast.LENGTH_LONG
                    ).show()
                    billingManager.clearStatusMessage()
                    activePaywallTrigger = decision.trigger
                    return@launch
                }
                val restoredSuffix = context.getString(R.string.app_restored_suffix)
                val added = withContext(Dispatchers.IO) {
                    runCatching { backupManager.restore(backup, restoredSuffix) }.getOrDefault(-1)
                }
                val message = when {
                    added < 0 -> context.getString(R.string.backup_restore_failed)
                    added == 0 -> context.getString(R.string.backup_nothing_new)
                    else -> context.getString(R.string.backup_restored_count, added)
                }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    // Automatically dismiss paywall once Pro is unlocked.
    LaunchedEffect(billingState.isPro) {
        if (billingState.isPro && activePaywallTrigger != null) {
            activePaywallTrigger = null
            Toast.makeText(context, context.getString(R.string.app_pro_active_toast), Toast.LENGTH_SHORT).show()
        }
    }

    val reduceMotion = rememberReduceMotion()
    val layoutDirection = LocalLayoutDirection.current
    val sharedAxisSlidePx = with(LocalDensity.current) { Motion.SharedAxisSlide.roundToPx() } *
        if (layoutDirection == LayoutDirection.Rtl) -1 else 1

    AnimatedContent(
        targetState = currentScreen,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        transitionSpec = {
            val from = initialState
            val to = targetState
            when {
                reduceMotion -> Motion.none()
                // Camera / GL surface: never slide or alpha-blend it.
                to is Screen.ArScan -> Motion.revealSurfaceScreen()
                from is Screen.ArScan -> Motion.coverSurfaceScreen()
                // Spatial zoom into / out of a specific room on the apartment canvas.
                from is Screen.ApartmentDetail && to is Screen.RoomEdit ->
                    Motion.zoomIntoRoom(TransformOrigin(roomZoomPivotX, roomZoomPivotY))
                from is Screen.RoomEdit && to is Screen.ApartmentDetail ->
                    Motion.zoomOutFromRoom(TransformOrigin(roomZoomPivotX, roomZoomPivotY))
                // Onboarding and the project list have no spatial relationship.
                (from is Screen.Projects && to.depth < from.depth) ||
                    (to is Screen.Projects && from.depth < to.depth) -> Motion.fadeThrough()
                to.depth > from.depth -> Motion.sharedAxisX(sharedAxisSlidePx)
                else -> Motion.sharedAxisX(-sharedAxisSlidePx)
            }
        },
        // Stable per-screen key: data changes inside a screen never retrigger the transition.
        contentKey = { it.contentKey },
        label = "screen_transition"
    ) { screen ->
        // `screen` is the screen this slot renders; during a transition the outgoing slot still
        // renders the previous one and must stay passive (no back handling, no redirects, no input).
        val isCurrent = screen == currentScreen
        Box(
            modifier = Modifier
                .fillMaxSize()
                .blockPointerInput(!isCurrent)
        ) {
            when (screen) {
                is Screen.Welcome -> {
                    WelcomeScreen(
                        onStart = {
                            repository.markWelcomeSeen()
                            currentScreen = Screen.Guide
                        }
                    )
                }

                is Screen.Guide -> {
                    // The guide handles back itself on pages 2-3; on the first page back leaves the guide.
                    BackHandler(enabled = isCurrent) { currentScreen = Screen.Projects }
                    OnboardingGuideScreen(onFinish = { currentScreen = Screen.Projects })
                }

                is Screen.Projects -> {
                    ProjectsScreen(
                        apartments = apartments,
                        displayUnit = displayUnit,
                        isPro = billingState.isPro,
                        formattedPrice = billingState.formattedPrice,
                        freeExportsUsed = freeExportsUsed,
                        showTestTools = BuildConfig.DEBUG,
                        onSelectUnit = { repository.setDisplayUnit(it) },
                        onRequestCreateApartment = {
                            when (val decision = FreeTierPolicy.canCreateApartment(billingState.isPro, apartments.size)) {
                                FreeTierPolicy.AccessDecision.Allowed -> true
                                is FreeTierPolicy.AccessDecision.RequiresPro -> {
                                    billingManager.clearStatusMessage()
                                    activePaywallTrigger = decision.trigger
                                    false
                                }
                            }
                        },
                        onCreateApartment = { name ->
                            val created = repository.createApartment(name)
                            currentScreen = Screen.ApartmentDetail(created.id)
                        },
                        onCreateTestProject = {
                            val test = repository.createTestProject()
                            currentScreen = Screen.ApartmentDetail(test.id)
                        },
                        onOpenApartment = { id ->
                            currentScreen = Screen.ApartmentDetail(id)
                        },
                        onRenameApartment = { id, newName ->
                            repository.renameApartment(id, newName)
                        },
                        onDeleteApartment = { id ->
                            repository.deleteApartment(id)
                        },
                        onOpenPaywall = {
                            billingManager.clearStatusMessage()
                            activePaywallTrigger = FreeTierPolicy.PaywallTrigger.MANUAL_UPGRADE
                        },
                        onOpenAbout = {
                            billingManager.clearStatusMessage()
                            showAboutSheet = true
                        },
                        onBackupProjects = {
                            val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                            runCatching {
                                backupSaveLauncher.launch(
                                    context.getString(R.string.backup_file_name, stamp) + ".${ProjectBackup.FILE_EXTENSION}"
                                )
                            }.onFailure {
                                Toast.makeText(context, context.getString(R.string.app_no_file_picker), Toast.LENGTH_LONG).show()
                            }
                        },
                        onRestoreProjects = {
                            runCatching { backupOpenLauncher.launch(arrayOf("*/*")) }.onFailure {
                                Toast.makeText(context, context.getString(R.string.app_no_file_picker), Toast.LENGTH_LONG).show()
                            }
                        },
                        onOpenGuide = { currentScreen = Screen.Guide }
                    )
                }

                is Screen.ApartmentDetail -> {
                    BackHandler(enabled = isCurrent) { currentScreen = Screen.Projects }
                    val apartment = retainWhileLeaving(apartments.firstOrNull { it.id == screen.apartmentId }, isCurrent)
                    if (apartment == null) {
                        if (isCurrent) RedirectEffect(screen) { currentScreen = Screen.Projects }
                    } else {
                        ApartmentEditorScreen(
                            apartment = apartment,
                            displayUnit = displayUnit,
                            backdrop = canvasBackdrop,
                            onCycleBackdrop = { canvasBackdrop = canvasBackdrop.next() },
                            isPro = billingState.isPro,
                            freeExportsRemaining = FreeTierPolicy.remainingFreeExports(billingState.isPro, freeExportsUsed),
                            canAddRoom = {
                                FreeTierPolicy.canAddRoom(billingState.isPro, totalRoomsCount) is FreeTierPolicy.AccessDecision.Allowed
                            },
                            onRequireRoomUpgrade = {
                                billingManager.clearStatusMessage()
                                activePaywallTrigger = FreeTierPolicy.PaywallTrigger.ROOM_LIMIT
                            },
                            canExport = {
                                FreeTierPolicy.canExport(billingState.isPro, freeExportsUsed) is FreeTierPolicy.AccessDecision.Allowed
                            },
                            onRequireExportUpgrade = {
                                billingManager.clearStatusMessage()
                                activePaywallTrigger = FreeTierPolicy.PaywallTrigger.EXPORT_LIMIT
                            },
                            onExportCompleted = {
                                if (!billingState.isPro) {
                                    entitlementStore.recordFreeExport()
                                }
                            },
                            onAddManualRoom = { room ->
                                repository.upsertRoom(apartment.id, room)
                                roomZoomPivotX = 0.5f
                                roomZoomPivotY = 0.5f
                                currentScreen = Screen.RoomEdit(apartment.id, room.id)
                            },
                            onStartArMeasure = {
                                currentScreen = Screen.ArScan(apartment.id)
                            },
                            onOpenRoomEditor = { roomId, pivotX, pivotY ->
                                roomZoomPivotX = pivotX
                                roomZoomPivotY = pivotY
                                currentScreen = Screen.RoomEdit(apartment.id, roomId)
                            },
                            onUpdateRoomTransform = { roomId, ox, oy, rot ->
                                repository.updateRoomTransform(apartment.id, roomId, ox, oy, rot)
                            },
                            onLinkSharedDoors = { rA, eA, rB, eB ->
                                if (!repository.linkSharedDoors(apartment.id, rA, eA, rB, eB)) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.app_doors_not_adjacent),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            onUnlinkSharedDoor = { rId, eId ->
                                repository.unlinkSharedDoor(apartment.id, rId, eId)
                            },
                            canUndo = (undoDepth[apartment.id] ?: 0) > 0,
                            onUndo = { repository.undo(apartment.id) },
                            onDuplicateRoom = { roomId ->
                                val decision = FreeTierPolicy.canAddRoom(billingState.isPro, totalRoomsCount)
                                if (decision is FreeTierPolicy.AccessDecision.RequiresPro) {
                                    billingManager.clearStatusMessage()
                                    activePaywallTrigger = decision.trigger
                                } else {
                                    val source = apartment.rooms.firstOrNull { it.id == roomId }
                                    if (source != null) {
                                        repository.duplicateRoom(apartment.id, roomId, context.getString(R.string.app_room_copy_name, source.name))
                                    }
                                }
                            },
                            onBack = { currentScreen = Screen.Projects }
                        )
                    }
                }

                is Screen.RoomEdit -> {
                    BackHandler(enabled = isCurrent) { currentScreen = Screen.ApartmentDetail(screen.apartmentId) }
                    val liveApartment = apartments.firstOrNull { it.id == screen.apartmentId }
                    val apartment = retainWhileLeaving(liveApartment, isCurrent)
                    val room = retainWhileLeaving(liveApartment?.rooms?.firstOrNull { it.id == screen.roomId }, isCurrent)
                    if (apartment == null || room == null) {
                        if (isCurrent) RedirectEffect(screen) { currentScreen = Screen.ApartmentDetail(screen.apartmentId) }
                    } else {
                        RoomEditorScreen(
                            room = room,
                            displayUnit = displayUnit,
                            backdrop = canvasBackdrop,
                            onCycleBackdrop = { canvasBackdrop = canvasBackdrop.next() },
                            onUpdateRoom = { updated ->
                                repository.upsertRoom(apartment.id, updated)
                            },
                            onDeleteRoom = {
                                repository.deleteRoom(apartment.id, room.id)
                                currentScreen = Screen.ApartmentDetail(apartment.id)
                            },
                            onBack = { currentScreen = Screen.ApartmentDetail(apartment.id) }
                        )
                    }
                }

                is Screen.ArScan -> {
                    BackHandler(enabled = isCurrent) { currentScreen = Screen.ApartmentDetail(screen.apartmentId) }
                    val apartment = retainWhileLeaving(apartments.firstOrNull { it.id == screen.apartmentId }, isCurrent)
                    if (apartment == null) {
                        if (isCurrent) RedirectEffect(screen) { currentScreen = Screen.Projects }
                    } else {
                        ArRoomScannerScreen(
                            displayUnit = displayUnit,
                            onRoomCaptured = { rawRoom ->
                                val placed = if (apartment.rooms.isEmpty()) {
                                    rawRoom
                                } else {
                                    val box = RoomGeometry.apartmentBoundingBox(apartment)
                                    rawRoom.copy(
                                        offsetXMm = box.maxX + Room.DEFAULT_WALL_THICKNESS_MM,
                                        offsetYMm = box.minY
                                    )
                                }
                                repository.upsertRoom(apartment.id, placed)
                                currentScreen = Screen.RoomEdit(apartment.id, placed.id)
                            },
                            onSwitchToManual = {
                                currentScreen = Screen.ApartmentDetail(apartment.id)
                            },
                            onBack = {
                                currentScreen = Screen.ApartmentDetail(apartment.id)
                            }
                        )
                    }
                }
            }
        }
    }

    activePaywallTrigger?.let { trigger ->
        PaywallBottomSheet(
            trigger = trigger,
            billingState = billingState,
            onPurchaseClick = { billingManager.launchPurchaseFlow(activity) },
            onRestoreClick = { billingManager.restorePurchases() },
            onDismiss = {
                billingManager.clearStatusMessage()
                activePaywallTrigger = null
            }
        )
    }

    if (showAboutSheet) {
        AboutAndPrivacyBottomSheet(
            billingState = billingState,
            onUpgradeClick = {
                billingManager.clearStatusMessage()
                activePaywallTrigger = FreeTierPolicy.PaywallTrigger.MANUAL_UPGRADE
            },
            onRestoreClick = { billingManager.restorePurchases() },
            onOpenPrivacyPolicyUrl = { url ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.onFailure {
                    Toast.makeText(context, context.getString(R.string.app_browser_open_failed), Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = {
                billingManager.clearStatusMessage()
                showAboutSheet = false
            }
        )
    }
}
