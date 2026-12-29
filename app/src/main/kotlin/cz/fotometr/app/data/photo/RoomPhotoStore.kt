package cz.fotometr.app.data.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/**
 * Room photos live as down-scaled JPEGs in the app's private `files/room_photos` folder; a room
 * only stores the file name. All methods do file I/O: call them off the main thread.
 */
class RoomPhotoStore(context: Context) {

    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, DIR_NAME)

    private fun safeName(fileName: String): String? {
        val base = File(fileName).name
        if (base.isBlank() || base == "." || base == "..") return null
        return base
    }

    fun file(fileName: String): File = File(dir, safeName(fileName) ?: "invalid")

    /** Decodes a stored photo no larger than roughly [maxSizePx] on its longer side. */
    fun load(fileName: String, maxSizePx: Int = MAX_SIZE_PX): Bitmap? {
        val source = file(fileName)
        if (!source.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSizePx)
        }
        return BitmapFactory.decodeFile(source.path, options)
    }

    /**
     * Copies the picture behind [source] (photo picker or camera result) into the store,
     * down-scaled and upright. Returns the new file name, or `null` if it could not be read.
     */
    fun importFromUri(source: Uri): String? = runCatching {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIZE_PX)
        }
        val decoded = resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: return null
        val rotationDeg = resolver.openInputStream(source)?.use { stream ->
            when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f

        val longer = maxOf(decoded.width, decoded.height)
        val scale = if (longer > MAX_SIZE_PX) MAX_SIZE_PX.toFloat() / longer else 1f
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postRotate(rotationDeg)
        }
        val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)

        dir.mkdirs()
        val fileName = "${UUID.randomUUID()}.jpg"
        file(fileName).outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        if (upright !== decoded) decoded.recycle()
        upright.recycle()
        fileName
    }.getOrNull()

    /** Empty temp file + content Uri to hand to the camera app (`ActivityResultContracts.TakePicture`). */
    fun createCameraTarget(): Pair<File, Uri> {
        val captureDir = File(appContext.cacheDir, CAPTURE_DIR_NAME).apply { mkdirs() }
        val target = File(captureDir, "capture-${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.photos", target)
        return target to uri
    }

    /**
     * Removes photos no room refers to any more (deleted rooms and photos). Fresh files are left
     * alone: one of them may be a photo just coming back from the camera app.
     */
    fun deleteOrphans(referencedFileNames: Set<String>) {
        val freshSince = System.currentTimeMillis() - FRESH_MS
        val unused = dir.listFiles().orEmpty().filter { it.name !in referencedFileNames }
        val captures = File(appContext.cacheDir, CAPTURE_DIR_NAME).listFiles().orEmpty()
        (unused + captures).forEach { if (it.lastModified() < freshSince) it.delete() }
    }

    fun readBase64(fileName: String): String? {
        val source = file(fileName)
        if (!source.isFile) return null
        return Base64.encodeToString(source.readBytes(), Base64.NO_WRAP)
    }

    /** Stores a photo from a backup under [fileName] unless that file already exists. */
    fun writeBase64(fileName: String, base64: String) {
        val clean = safeName(fileName) ?: return
        val target = File(dir, clean)
        if (target.exists()) return
        val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return
        dir.mkdirs()
        target.writeBytes(bytes)
    }

    private fun sampleSize(width: Int, height: Int, maxSizePx: Int): Int {
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= maxSizePx) sample *= 2
        return sample
    }

    companion object {
        private const val DIR_NAME = "room_photos"
        private const val CAPTURE_DIR_NAME = "photo_capture"
        private const val MAX_SIZE_PX = 1600
        private const val JPEG_QUALITY = 85
        private const val FRESH_MS = 24 * 60 * 60 * 1000L
    }
}
