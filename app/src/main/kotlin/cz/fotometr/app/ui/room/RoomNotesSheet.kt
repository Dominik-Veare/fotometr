package cz.fotometr.app.ui.room

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import cz.fotometr.app.R
import cz.fotometr.app.data.photo.RoomPhotoStore
import cz.fotometr.app.ui.icons.FotometrIcons
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_NOTE_LENGTH = 500

/**
 * Bottom sheet for a room's free-text note and one reference photo. Nothing is reported until the
 * user taps "Uložit", so the editor gets a single undoable change. Replaced / removed photo files
 * are intentionally left on disk (undo may bring them back; orphans are cleaned up at app start).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomNotesSheet(
    note: String,
    photoFileName: String?,
    onDismiss: () -> Unit,
    onSave: (note: String, photoFileName: String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photoStore = remember(context) { RoomPhotoStore(context) }

    var noteText by rememberSaveable { mutableStateOf(note.take(MAX_NOTE_LENGTH)) }
    var draftPhotoFileName by rememberSaveable { mutableStateOf(photoFileName) }
    // Temp file handed to the camera app; saveable because the activity may be recreated meanwhile.
    var pendingCapturePath by rememberSaveable { mutableStateOf<String?>(null) }
    var showReplaceOptions by rememberSaveable { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }

    fun importPhoto(source: Uri, tempFile: File? = null) {
        isImporting = true
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                val name = photoStore.importFromUri(source)
                tempFile?.delete()
                name
            }
            isImporting = false
            if (imported != null) {
                draftPhotoFileName = imported
                showReplaceOptions = false
            } else {
                Toast.makeText(context, context.getString(R.string.notes_photo_load_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val tempFile = pendingCapturePath?.let(::File)
        pendingCapturePath = null
        if (tempFile == null) return@rememberLauncherForActivityResult
        if (saved) {
            importPhoto(Uri.fromFile(tempFile), tempFile)
        } else {
            scope.launch { withContext(Dispatchers.IO) { tempFile.delete() } }
        }
    }

    fun launchCamera() {
        scope.launch {
            val launched = runCatching {
                val (file, uri) = withContext(Dispatchers.IO) { photoStore.createCameraTarget() }
                pendingCapturePath = file.absolutePath
                takePictureLauncher.launch(uri)
            }.isSuccess
            if (!launched) {
                pendingCapturePath = null
                Toast.makeText(context, context.getString(R.string.notes_camera_failed), Toast.LENGTH_LONG).show()
            }
        }
    }

    // The manifest declares CAMERA (for AR), so the system camera intent needs the runtime grant too.
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            launchCamera()
        } else {
            Toast.makeText(context, context.getString(R.string.notes_camera_denied), Toast.LENGTH_LONG).show()
        }
    }

    val pickPhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) importPhoto(uri)
    }

    fun onTakePhotoClick() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) launchCamera() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    fun onPickPhotoClick() {
        pickPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.notes_title), style = MaterialTheme.typography.titleLarge)

            OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it.take(MAX_NOTE_LENGTH) },
                label = { Text(stringResource(R.string.notes_note_label)) },
                minLines = 3,
                maxLines = 8,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                supportingText = {
                    Text(
                        text = "${noteText.length}/$MAX_NOTE_LENGTH",
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )

            Text(stringResource(R.string.notes_photo_title), style = MaterialTheme.typography.titleMedium)

            val currentPhoto = draftPhotoFileName
            if (currentPhoto != null) {
                // null = still decoding; Result with null bitmap = file missing / unreadable
                val photo by produceState<Result<Bitmap?>?>(initialValue = null, currentPhoto) {
                    value = null
                    value = withContext(Dispatchers.IO) { runCatching { photoStore.load(currentPhoto, 1024) } }
                }
                val bitmap = photo?.getOrNull()
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.notes_photo_title),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Text(
                            text = stringResource(if (photo == null) R.string.notes_photo_loading else R.string.notes_photo_load_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { showReplaceOptions = !showReplaceOptions },
                        enabled = !isImporting,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                    ) {
                        Text(stringResource(R.string.notes_replace))
                    }
                    OutlinedButton(
                        onClick = {
                            draftPhotoFileName = null
                            showReplaceOptions = false
                        },
                        enabled = !isImporting,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                    ) {
                        Text(stringResource(R.string.notes_remove), color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (currentPhoto == null || showReplaceOptions) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = ::onTakePhotoClick,
                        enabled = !isImporting,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                    ) {
                        Icon(FotometrIcons.Camera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.notes_take_photo), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = ::onPickPhotoClick,
                        enabled = !isImporting,
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 52.dp)
                    ) {
                        Icon(FotometrIcons.Gallery, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.notes_pick_gallery), maxLines = 1)
                    }
                }
            }

            if (isImporting) {
                Text(
                    text = stringResource(R.string.notes_saving_photo),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                onClick = { onSave(noteText.trim(), draftPhotoFileName) },
                enabled = !isImporting,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
