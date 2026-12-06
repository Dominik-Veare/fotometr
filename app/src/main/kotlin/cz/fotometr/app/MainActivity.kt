package cz.fotometr.app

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cz.fotometr.app.data.ApartmentRepository
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.ui.apartment.ApartmentEditorScreen
import cz.fotometr.app.ui.ar.ArRoomScannerScreen
import cz.fotometr.app.ui.projects.ProjectsScreen
import cz.fotometr.app.ui.room.RoomEditorScreen
import cz.fotometr.app.ui.theme.FotometrTheme
import cz.fotometr.app.ui.welcome.WelcomeScreen

private sealed interface Screen {
    data object Welcome : Screen
    data object Projects : Screen
    data class ApartmentDetail(val apartmentId: String) : Screen
    data class RoomEdit(val apartmentId: String, val roomId: String) : Screen
    data class ArScan(val apartmentId: String) : Screen
}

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
}

@Composable
private fun FotometrApp() {
    val context = LocalContext.current
    val repository = remember(context) { ApartmentRepository.getInstance(context) }
    val apartments by repository.apartments.collectAsState()
    val displayUnit by repository.displayUnit.collectAsState()

    var currentScreen by remember { mutableStateOf<Screen>(Screen.Welcome) }

    when (val screen = currentScreen) {
        is Screen.Welcome -> {
            WelcomeScreen(
                onStart = { currentScreen = Screen.Projects }
            )
        }

        is Screen.Projects -> {
            ProjectsScreen(
                apartments = apartments,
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
                ApartmentEditorScreen(
                    apartment = apartment,
                    displayUnit = displayUnit,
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
}
