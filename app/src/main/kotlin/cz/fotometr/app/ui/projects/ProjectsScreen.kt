package cz.fotometr.app.ui.projects

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.ApartmentPlacement
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.JobInfo
import cz.fotometr.app.ui.common.ChipFlow
import cz.fotometr.app.ui.icons.FotometrIcons
import cz.fotometr.app.ui.common.Motion
import cz.fotometr.app.ui.common.labelRes
import cz.fotometr.app.ui.common.rememberReduceMotion
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(
    apartments: List<Apartment>,
    displayUnit: DisplayUnit,
    /** Development-only demo project button; hidden in release builds. */
    showTestTools: Boolean = false,
    onSelectUnit: (DisplayUnit) -> Unit,
    onCreateApartment: (String) -> Unit,
    onCreateTestProject: () -> Unit,
    onOpenApartment: (String) -> Unit,
    onUpdateDetails: (apartmentId: String, name: String, job: JobInfo) -> Unit,
    onDeleteApartment: (String) -> Unit,
    /** Takes back [onDeleteApartment]. */
    onRestoreApartment: (Apartment) -> Unit,
    onOpenAbout: () -> Unit = {},
    onBackupProjects: () -> Unit = {},
    onRestoreProjects: () -> Unit = {},
    onOpenGuide: () -> Unit = {}
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var editedApartment by remember { mutableStateOf<Apartment?>(null) }
    var deletingApartment by remember { mutableStateOf<Apartment?>(null) }

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val deletedMessage = deletingApartment?.let { stringResource(R.string.projects_deleted, it.name) }.orEmpty()
    val undoLabel = stringResource(R.string.projects_delete_undo)

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = FotometrIcons.Ruler,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Fotometr", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showSettingsSheet = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(FotometrIcons.Settings, contentDescription = stringResource(R.string.projects_settings))
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateDialog = true },
                // The button hides its text from screen readers, so the icon carries the name.
                icon = { Icon(FotometrIcons.Add, contentDescription = stringResource(R.string.projects_new_project)) },
                text = { Text(stringResource(R.string.projects_new_project)) },
                modifier = Modifier.heightIn(min = 56.dp)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (apartments.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = FotometrIcons.Home,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        )
                        Text(
                            text = stringResource(R.string.projects_empty_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = stringResource(R.string.projects_empty_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = onRestoreProjects,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(FotometrIcons.Restore, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.projects_restore_from_backup))
                        }
                    }
                }
            } else {
                val reduceMotion = rememberReduceMotion()
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(apartments, key = { it.id }) { apartment ->
                        ProjectCard(
                            modifier = Modifier.animateItem(
                                fadeInSpec = Motion.itemFade(reduceMotion),
                                placementSpec = Motion.itemPlacement(reduceMotion),
                                fadeOutSpec = Motion.itemFade(reduceMotion)
                            ),
                            apartment = apartment,
                            onClick = { onOpenApartment(apartment.id) },
                            onEditDetails = { editedApartment = apartment },
                            onDelete = { deletingApartment = apartment }
                        )
                    }
                }
            }
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(onDismissRequest = { showSettingsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(stringResource(R.string.projects_settings), style = MaterialTheme.typography.titleLarge)

                Text(stringResource(R.string.projects_length_units), style = MaterialTheme.typography.titleMedium)
                ChipFlow {
                    DisplayUnit.entries.forEach { unit ->
                        FilterChip(
                            selected = unit == displayUnit,
                            onClick = { onSelectUnit(unit) },
                            label = { Text(stringResource(unit.labelRes())) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }

                HorizontalDivider()

                Text(stringResource(R.string.projects_backup_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = stringResource(R.string.projects_backup_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(
                    onClick = {
                        showSettingsSheet = false
                        onBackupProjects()
                    },
                    enabled = apartments.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                ) {
                    Icon(FotometrIcons.Save, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.projects_backup_to_file))
                }
                OutlinedButton(
                    onClick = {
                        showSettingsSheet = false
                        onRestoreProjects()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                ) {
                    Icon(FotometrIcons.Restore, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.projects_restore_from_file))
                }

                HorizontalDivider()

                if (showTestTools) {
                Text(stringResource(R.string.projects_testing_title), style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(
                    onClick = {
                        showSettingsSheet = false
                        onCreateTestProject()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                ) {
                    Icon(FotometrIcons.Science, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.projects_add_test_project))
                }
                }

                TextButton(
                    onClick = {
                        showSettingsSheet = false
                        onOpenGuide()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(FotometrIcons.Help, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.projects_open_guide))
                }

                TextButton(
                    onClick = {
                        showSettingsSheet = false
                        onOpenAbout()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(FotometrIcons.Info, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.projects_about_privacy))
                }

                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showCreateDialog) {
        val context = LocalContext.current
        val nextProjectName = remember {
            ApartmentPlacement.nextFreeName(apartments.map { it.name }) { context.getString(R.string.projects_default_name_numbered, it) }
        }
        val defaultProjectName = stringResource(R.string.default_project_name)
        NewProjectDialog(
            initialName = nextProjectName,
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                showCreateDialog = false
                onCreateApartment(name.ifBlank { defaultProjectName })
            }
        )
    }

    editedApartment?.let { apt ->
        ProjectDetailsSheet(
            apartment = apt,
            onDismiss = { editedApartment = null },
            onSave = { name, job -> onUpdateDetails(apt.id, name, job) }
        )
    }

    deletingApartment?.let { apt ->
        AlertDialog(
            onDismissRequest = { deletingApartment = null },
            title = { Text(stringResource(R.string.projects_delete_title)) },
            text = { Text(stringResource(R.string.projects_delete_message, apt.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingApartment = null
                        onDeleteApartment(apt.id)
                        scope.launch {
                            val result = snackbarHostState.showSnackbar(deletedMessage, undoLabel, duration = SnackbarDuration.Long)
                            if (result == SnackbarResult.ActionPerformed) onRestoreApartment(apt)
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingApartment = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun ProjectCard(
    apartment: Apartment,
    onClick: () -> Unit,
    onEditDetails: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalAreaSqM = remember(apartment.rooms) {
        apartment.rooms.sumOf { RoomGeometry.netFloorAreaSqM(it) }
    }
    val roomCount = apartment.rooms.size
    val roomLabel = pluralStringResource(R.plurals.projects_room_count, roomCount, roomCount)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProjectFloorPlanThumbnail(
                apartment = apartment,
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = apartment.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$roomLabel  •  ${RoomGeometry.formatArea(totalAreaSqM)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val place = apartment.job.address.ifBlank { apartment.job.client }
                if (place.isNotBlank()) {
                    Text(
                        text = place,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box {
                var menuOpen by remember { mutableStateOf(false) }
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(FotometrIcons.More, contentDescription = stringResource(R.string.projects_more_cd, apartment.name))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.project_details_edit)) },
                        leadingIcon = { Icon(FotometrIcons.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onEditDetails()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(FotometrIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

/** Crisp vector thumbnail of an apartment's rooms on a project list card. */
@Composable
private fun ProjectFloorPlanThumbnail(
    apartment: Apartment,
    modifier: Modifier = Modifier
) {
    val bgColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    val wallColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    val floorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
    val emptyIconColor = MaterialTheme.colorScheme.onSurfaceVariant

    val roomPolygons = remember(apartment.rooms) {
        apartment.rooms.mapNotNull { room ->
            if (room.vertices.size < 3) return@mapNotNull null
            val inner = RoomGeometry.roomWorldVertices(room)
            val outer = RoomGeometry.miteredOuterVertices(inner, room)
            inner to outer
        }
    }

    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        if (roomPolygons.isEmpty()) {
            Icon(
                FotometrIcons.Home,
                contentDescription = null,
                tint = emptyIconColor,
                modifier = Modifier.size(26.dp)
            )
        } else {
            val bounds = remember(roomPolygons) {
                RoomGeometry.boundingBox(roomPolygons.flatMap { it.second })
            }
            Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                val w = bounds.width.coerceAtLeast(1.0)
                val h = bounds.height.coerceAtLeast(1.0)
                val scale = minOf(size.width / w.toFloat(), size.height / h.toFloat())
                val offsetX = (size.width - w.toFloat() * scale) / 2f - bounds.minX.toFloat() * scale
                val offsetY = (size.height - h.toFloat() * scale) / 2f - bounds.minY.toFloat() * scale
                val path = Path()

                // Pass 1: fused outer wall silhouettes
                for ((_, outer) in roomPolygons) {
                    path.reset()
                    outer.forEachIndexed { idx, p ->
                        val sx = offsetX + p.xMm.toFloat() * scale
                        val sy = offsetY + p.yMm.toFloat() * scale
                        if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
                    }
                    path.close()
                    drawPath(path, color = wallColor)
                }
                // Pass 2: inner floor fills
                for ((inner, _) in roomPolygons) {
                    path.reset()
                    inner.forEachIndexed { idx, p ->
                        val sx = offsetX + p.xMm.toFloat() * scale
                        val sy = offsetY + p.yMm.toFloat() * scale
                        if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
                    }
                    path.close()
                    drawPath(path, color = floorColor)
                }
            }
        }
    }
}

@Composable
private fun NewProjectDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.projects_new_project)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.projects_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank()) onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.projects_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
