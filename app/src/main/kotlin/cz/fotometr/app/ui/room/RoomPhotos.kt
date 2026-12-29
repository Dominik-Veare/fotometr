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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import cz.fotometr.app.R
import cz.fotometr.app.data.photo.RoomPhotoStore
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.RoomPhoto
import cz.fotometr.app.ui.common.FitText
import cz.fotometr.app.ui.icons.FotometrIcons
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val THUMBNAIL_PX = 256
private const val WHOLE_ROOM = -1
private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f

/** Adds photos of a room or of one of its walls from the camera or the gallery. */
class PhotoCapture(
    val isImporting: Boolean,
    val takePhoto: (wallIndex: Int?) -> Unit,
    val pickPhotos: (wallIndex: Int?) -> Unit
)

/**
 * Belongs to the screen, not to a sheet: the photo then arrives even when the sheet is gone, as
 * after the activity was recreated behind the camera app.
 */
@Composable
fun rememberPhotoCapture(onAdd: (List<RoomPhoto>) -> Unit): PhotoCapture {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photoStore = remember(context) { RoomPhotoStore(context) }
    val latestOnAdd by rememberUpdatedState(onAdd)

    var pendingCapturePath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingWall by rememberSaveable { mutableStateOf(WHOLE_ROOM) }
    var isImporting by remember { mutableStateOf(false) }

    fun toast(message: Int) = Toast.makeText(context, context.getString(message), Toast.LENGTH_LONG).show()

    fun importPhotos(sources: List<Uri>, tempFile: File? = null) {
        val wallIndex = pendingWall.takeIf { it != WHOLE_ROOM }
        isImporting = true
        scope.launch {
            val names = withContext(Dispatchers.IO) {
                sources.mapNotNull(photoStore::importFromUri).also { tempFile?.delete() }
            }
            isImporting = false
            if (names.isNotEmpty()) latestOnAdd(names.map { RoomPhoto(it, wallIndex) })
            if (names.size < sources.size) toast(R.string.photo_load_failed)
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val tempFile = pendingCapturePath?.let(::File)
        pendingCapturePath = null
        if (tempFile == null) return@rememberLauncherForActivityResult
        if (saved) {
            importPhotos(listOf(Uri.fromFile(tempFile)), tempFile)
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
                toast(R.string.photo_camera_failed)
            }
        }
    }

    // The manifest declares CAMERA (for AR), so the system camera intent needs the runtime grant too.
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else toast(R.string.photo_camera_denied)
    }

    val pickPhotosLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) importPhotos(uris)
    }

    return PhotoCapture(
        isImporting = isImporting,
        takePhoto = { wallIndex ->
            pendingWall = wallIndex ?: WHOLE_ROOM
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) launchCamera() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        },
        pickPhotos = { wallIndex ->
            pendingWall = wallIndex ?: WHOLE_ROOM
            pickPhotosLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    )
}

/**
 * Photos of one wall, or all photos of the room when [wallIndex] is null, the newest first and
 * behind the buttons that add another one. A tap opens the photo over the whole screen.
 */
@Composable
fun PhotoStrip(
    room: Room,
    wallIndex: Int?,
    displayUnit: DisplayUnit,
    capture: PhotoCapture,
    onUpdateRoom: (Room) -> Unit
) {
    val photos = room.photos.filter { wallIndex == null || it.wallIndex == wallIndex }.asReversed()
    var openPhoto by remember { mutableStateOf<String?>(null) }

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        item {
            AddTile(FotometrIcons.Camera, stringResource(R.string.photo_take), enabled = !capture.isImporting) {
                capture.takePhoto(wallIndex)
            }
        }
        item {
            AddTile(FotometrIcons.Gallery, stringResource(R.string.photo_pick), enabled = !capture.isImporting) {
                capture.pickPhotos(wallIndex)
            }
        }
        if (capture.isImporting) {
            item {
                Tile { CircularProgressIndicator(modifier = Modifier.size(28.dp)) }
            }
        }
        items(photos, key = { it.fileName }) { photo ->
            PhotoTile(
                fileName = photo.fileName,
                description = photoCaption(room, photo, displayUnit),
                badge = if (wallIndex == null && photo.wallIndex != null) photoCaption(room, photo, displayUnit) else null,
                onClick = { openPhoto = photo.fileName }
            )
        }
    }

    val opened = photos.indexOfFirst { it.fileName == openPhoto }
    if (opened >= 0) {
        PhotoViewer(
            photos = photos,
            startIndex = opened,
            captionOf = { photoCaption(room, it, displayUnit) },
            onDelete = { photo ->
                val next = photos.getOrNull(photos.indexOf(photo) + 1) ?: photos.getOrNull(photos.indexOf(photo) - 1)
                openPhoto = next?.fileName
                onUpdateRoom(room.copy(photos = room.photos - photo))
            },
            onDismiss = { openPhoto = null }
        )
    }
}

@Composable
private fun photoCaption(room: Room, photo: RoomPhoto, displayUnit: DisplayUnit): String {
    val wallIndex = photo.wallIndex?.takeIf { it in room.vertices.indices } ?: return stringResource(R.string.photo_of_room)
    return stringResource(R.string.room_wall_title, RoomGeometry.formatLength(RoomGeometry.wallLengthMm(room, wallIndex), displayUnit))
}

@Composable
private fun Tile(width: Dp = 104.dp, onClick: (() -> Unit)? = null, enabled: Boolean = true, content: @Composable () -> Unit) {
    val modifier = Modifier.size(width, 104.dp)
    val shape = RoundedCornerShape(16.dp)
    val color = MaterialTheme.colorScheme.surfaceVariant
    val box = @Composable { Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) { content() } }
    if (onClick == null) {
        Surface(modifier = modifier, shape = shape, color = color, content = box)
    } else {
        Surface(onClick = onClick, enabled = enabled, modifier = modifier, shape = shape, color = color, content = box)
    }
}

@Composable
private fun AddTile(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    // Narrower than a photo, so that the edge of the second photo shows there is more to scroll to.
    Tile(width = 84.dp, onClick = onClick, enabled = enabled) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 6.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            FitText(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun PhotoTile(fileName: String, description: String, badge: String?, onClick: () -> Unit) {
    val photo by rememberPhoto(fileName, THUMBNAIL_PX)
    Tile(onClick = onClick) {
        PhotoOrState(photo, description, ContentScale.Crop, Modifier.fillMaxSize())
        if (badge != null) {
            Box(contentAlignment = Alignment.BottomCenter, modifier = Modifier.fillMaxSize()) {
                FitText(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }
    }
}

/** Null while the photo is being decoded; a result without a bitmap when the file cannot be read. */
@Composable
private fun rememberPhoto(fileName: String, maxSizePx: Int): State<Result<Bitmap?>?> {
    val context = LocalContext.current
    return produceState<Result<Bitmap?>?>(initialValue = null, fileName) {
        value = withContext(Dispatchers.IO) { runCatching { RoomPhotoStore(context).load(fileName, maxSizePx) } }
    }
}

@Composable
private fun PhotoOrState(photo: Result<Bitmap?>?, description: String, contentScale: ContentScale, modifier: Modifier) {
    val bitmap = photo?.getOrNull()
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), contentDescription = description, contentScale = contentScale, modifier = modifier)
    } else if (photo != null) {
        Icon(FotometrIcons.Warning, contentDescription = stringResource(R.string.photo_load_failed))
    }
}

/** Photos over the whole screen: swipe to the next one, pinch or double-tap to read a detail. */
@Composable
private fun PhotoViewer(
    photos: List<RoomPhoto>,
    startIndex: Int,
    captionOf: @Composable (RoomPhoto) -> String,
    onDelete: (RoomPhoto) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val pager = rememberPagerState(initialPage = startIndex) { photos.size }
        val current = photos[pager.currentPage.coerceIn(photos.indices)]
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .safeDrawingPadding()
        ) {
            HorizontalPager(
                state = pager,
                key = { photos.getOrNull(it)?.fileName ?: it },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                photos.getOrNull(page)?.let { ZoomablePhoto(it.fileName, captionOf(it)) }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                val white = ButtonDefaults.textButtonColors(contentColor = Color.White)
                TextButton(onClick = { onDelete(current) }, colors = white, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(FotometrIcons.Delete, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_delete))
                }
                FitText(
                    text = captionOf(current),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDismiss, colors = white, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_close))
                }
            }
        }
    }
}

@Composable
private fun ZoomablePhoto(fileName: String, description: String) {
    val photo by rememberPhoto(fileName, Int.MAX_VALUE)
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    fun show(newScale: Float, newOffset: Offset) {
        scale = newScale.coerceIn(1f, MAX_ZOOM)
        val maxX = size.width * (scale - 1f) / 2f
        val maxY = size.height * (scale - 1f) / 2f
        offset = Offset(newOffset.x.coerceIn(-maxX, maxX), newOffset.y.coerceIn(-maxY, maxY))
    }

    val state = rememberTransformableState { zoom, pan, _ -> show(scale * zoom, offset * zoom + pan) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { tap ->
                    if (scale > 1f) {
                        show(1f, Offset.Zero)
                    } else {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        show(DOUBLE_TAP_ZOOM, (center - tap) * (DOUBLE_TAP_ZOOM - 1f))
                    }
                })
            }
            // At normal size a sideways drag belongs to the pager.
            .transformable(state, canPan = { scale > 1f })
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
    ) {
        PhotoOrState(photo, description, ContentScale.Fit, Modifier.fillMaxSize())
    }
}
