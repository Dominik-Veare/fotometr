package cz.fotometr.app

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cz.fotometr.app.data.ApartmentRepository
import cz.fotometr.app.domain.geometry.ApartmentEditing
import cz.fotometr.app.ui.apartment.ApartmentEditorScreen
import cz.fotometr.app.ui.ar.ArRoomScannerScreen
import cz.fotometr.app.ui.projects.ProjectsScreen
import cz.fotometr.app.ui.room.RoomEditorScreen
import cz.fotometr.app.ui.theme.FotometrTheme
import cz.fotometr.app.ui.welcome.WelcomeScreen

private sealed interface Screen {
    data object Welcome : Screen
    data object Projects : Screen
    data class ApartmentDetail(val apartmentId: String, val addManually: Boolean = false) : Screen
    data class RoomEdit(val apartmentId: String, val roomId: String) : Screen
    data class ArScan(val apartmentId: String) : Screen
}

/** Keeps the current screen when Android recreates the activity or restarts the process. */
private val ScreenSaver = listSaver<Screen, String>(
    save = { screen ->
        when (screen) {
            Screen.Welcome -> listOf("welcome")
            Screen.Projects -> listOf("projects")
            is Screen.ApartmentDetail -> listOf("apartment", screen.apartmentId)
            is Screen.RoomEdit -> listOf("room", screen.apartmentId, screen.roomId)
            is Screen.ArScan -> listOf("scan", screen.apartmentId)
        }
    },
    restore = { saved ->
        when (saved[0]) {
            "welcome" -> Screen.Welcome
            "apartment" -> Screen.ApartmentDetail(saved[1])
            "room" -> Screen.RoomEdit(saved[1], saved[2])
            "scan" -> Screen.ArScan(saved[1])
            else -> Screen.Projects
        }
    }
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FotometrTheme {
                FotometrApp()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Dark mode does not recreate the activity, so the system bar icons need a new color.
        enableEdgeToEdge()
    }
}

@Composable
private fun FotometrApp() {
    val context = LocalContext.current
    val repository = remember(context) { ApartmentRepository.getInstance(context) }
    val apartments by repository.apartments.collectAsState()
    val displayUnit by repository.displayUnit.collectAsState()

    val undoable by repository.undoable.collectAsState()

    var currentScreen by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf(if (repository.isWelcomeSeen) Screen.Projects else Screen.Welcome)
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
                unreadableNames = repository.unreadableNames,
                displayUnit = displayUnit,
                onSelectUnit = { repository.setDisplayUnit(it) },
                onCreateApartment = { name ->
                    val created = repository.createApartment(name)
                    currentScreen = Screen.ApartmentDetail(created.id)
                },
                onOpenApartment = { id ->
                    currentScreen = Screen.ApartmentDetail(id)
                },
                onRenameApartment = { id, newName ->
                    repository.renameApartment(id, newName)
                },
                onDeleteApartment = { id ->
                    repository.deleteApartment(id)
                }
            )
        }

        is Screen.ApartmentDetail -> {
            BackHandler { currentScreen = Screen.Projects }
            val apartment = apartments.firstOrNull { it.id == screen.apartmentId }
            if (apartment == null) {
                currentScreen = Screen.Projects
            } else {
                fun openRoom(roomId: String) {
                    repository.recordUndoPoint(apartment.id)
                    currentScreen = Screen.RoomEdit(apartment.id, roomId)
                }
                ApartmentEditorScreen(
                    apartment = apartment,
                    displayUnit = displayUnit,
                    startWithManualRoom = screen.addManually,
                    canUndo = apartment.id in undoable,
                    onUndo = { repository.undo(apartment.id) },
                    onAddManualRoom = { room ->
                        val placed = ApartmentEditing.besideOthers(apartment, room)
                        repository.addRoom(apartment.id, placed)
                        openRoom(placed.id)
                    },
                    onStartArMeasure = {
                        currentScreen = Screen.ArScan(apartment.id)
                    },
                    onOpenRoomEditor = ::openRoom,
                    onPlaceRoom = { roomId, ox, oy, rot, doorMatch ->
                        repository.placeRoom(apartment.id, roomId, ox, oy, rot, doorMatch)
                    },
                    onLinkSharedDoors = { elementA, elementB ->
                        repository.linkSharedDoors(apartment.id, elementA, elementB)
                    },
                    onUnlinkSharedDoor = { elementId ->
                        repository.unlinkSharedDoor(apartment.id, elementId)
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
            val apartment = apartments.firstOrNull { it.id == screen.apartmentId }
            if (apartment == null) {
                currentScreen = Screen.Projects
            } else {
                ArRoomScannerScreen(
                    displayUnit = displayUnit,
                    defaultRoomName = ApartmentEditing.nextRoomName(apartment),
                    onRoomCaptured = { scanned ->
                        val placed = ApartmentEditing.besideOthers(apartment, scanned)
                        repository.addRoom(apartment.id, placed)
                        repository.recordUndoPoint(apartment.id)
                        currentScreen = Screen.RoomEdit(apartment.id, placed.id)
                    },
                    onSwitchToManual = {
                        currentScreen = Screen.ApartmentDetail(apartment.id, addManually = true)
                    },
                    onBack = {
                        currentScreen = Screen.ApartmentDetail(apartment.id)
                    }
                )
            }
        }
    }
}
