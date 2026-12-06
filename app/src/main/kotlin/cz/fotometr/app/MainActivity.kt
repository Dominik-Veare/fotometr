package cz.fotometr.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cz.fotometr.app.data.ApartmentRepository
import cz.fotometr.app.data.billing.BillingManager
import cz.fotometr.app.data.billing.EntitlementStore
import cz.fotometr.app.domain.billing.FreeTierPolicy
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.ui.apartment.ApartmentEditorScreen
import cz.fotometr.app.ui.ar.ArRoomScannerScreen
import cz.fotometr.app.ui.billing.AboutAndPrivacyBottomSheet
import cz.fotometr.app.ui.billing.PaywallBottomSheet
import cz.fotometr.app.ui.projects.ProjectsScreen
import cz.fotometr.app.ui.room.RoomEditorScreen
import cz.fotometr.app.ui.theme.CanvasBackdropTheme
import cz.fotometr.app.ui.theme.FotometrTheme
import cz.fotometr.app.ui.welcome.WelcomeScreen

private sealed interface Screen {
    data object Welcome : Screen
    data object Projects : Screen
    data class ApartmentDetail(val apartmentId: String) : Screen
    data class RoomEdit(val apartmentId: String, val roomId: String) : Screen
    data class ArScan(val apartmentId: String) : Screen
}

private val ScreenSaver = Saver<Screen, List<String>>(
    save = { screen ->
        when (screen) {
            is Screen.Welcome -> listOf("welcome")
            is Screen.Projects -> listOf("projects")
            is Screen.ApartmentDetail -> listOf("apartment", screen.apartmentId)
            is Screen.RoomEdit -> listOf("room", screen.apartmentId, screen.roomId)
            is Screen.ArScan -> listOf("ar", screen.apartmentId)
        }
    },
    restore = { saved ->
        when (saved.firstOrNull()) {
            "welcome" -> Screen.Welcome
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

private val BackdropSaver = Saver<CanvasBackdropTheme, String>(
    save = { it.name },
    restore = { raw -> runCatching { CanvasBackdropTheme.valueOf(raw) }.getOrDefault(CanvasBackdropTheme.ARCHITECT) }
)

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
                "Pozor: $corruptedCount uložených projektů se nepodařilo načíst.",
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
                "Změny se nepodařilo uložit. Zkontroluj volné místo v telefonu.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    var currentScreen by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf<Screen>(if (hasSeenWelcome) Screen.Projects else Screen.Welcome)
    }
    var canvasBackdrop by rememberSaveable(stateSaver = BackdropSaver) {
        mutableStateOf(CanvasBackdropTheme.ARCHITECT)
    }
    var activePaywallTrigger by remember { mutableStateOf<FreeTierPolicy.PaywallTrigger?>(null) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }

    val totalRoomsCount = remember(apartments) { apartments.sumOf { it.rooms.size } }

    // Automatically dismiss paywall once Pro is unlocked.
    LaunchedEffect(billingState.isPro) {
        if (billingState.isPro && activePaywallTrigger != null) {
            activePaywallTrigger = null
            Toast.makeText(context, "Plná verze Fotometru je aktivní!", Toast.LENGTH_SHORT).show()
        }
    }

    when (val screen = currentScreen) {
        is Screen.Welcome -> {
            WelcomeScreen(
                onStart = {
                    repository.markWelcomeSeen()
                    currentScreen = Screen.Projects
                }
            )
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
                }
            )
        }

        is Screen.ApartmentDetail -> {
            BackHandler { currentScreen = Screen.Projects }
            val apartment = apartments.firstOrNull { it.id == screen.apartmentId }
            if (apartment == null) {
                currentScreen = Screen.Projects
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
                        currentScreen = Screen.RoomEdit(apartment.id, room.id)
                    },
                    onStartArMeasure = {
                        currentScreen = Screen.ArScan(apartment.id)
                    },
                    onOpenRoomEditor = { roomId ->
                        currentScreen = Screen.RoomEdit(apartment.id, roomId)
                    },
                    onUpdateRoomTransform = { roomId, ox, oy, rot ->
                        repository.updateRoomTransform(apartment.id, roomId, ox, oy, rot)
                    },
                    onLinkSharedDoors = { rA, eA, rB, eB ->
                        repository.linkSharedDoors(apartment.id, rA, eA, rB, eB)
                    },
                    onUnlinkSharedDoor = { rId, eId ->
                        repository.unlinkSharedDoor(apartment.id, rId, eId)
                    },
                    onBack = { currentScreen = Screen.Projects }
                )
            }
        }

        is Screen.RoomEdit -> {
            BackHandler { currentScreen = Screen.ApartmentDetail(screen.apartmentId) }
            val apartment = apartments.firstOrNull { it.id == screen.apartmentId }
            val room = apartment?.rooms?.firstOrNull { it.id == screen.roomId }
            if (apartment == null || room == null) {
                currentScreen = Screen.ApartmentDetail(screen.apartmentId)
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
            BackHandler { currentScreen = Screen.ApartmentDetail(screen.apartmentId) }
            val apartment = apartments.firstOrNull { it.id == screen.apartmentId }
            if (apartment == null) {
                currentScreen = Screen.Projects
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
                    Toast.makeText(context, "Nepodařilo se otevřít prohlížeč.", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = {
                billingManager.clearStatusMessage()
                showAboutSheet = false
            }
        )
    }
}
