package com.aether.camera

import android.content.ContentResolver
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * MediaStore writer for AETHER.
 *
 * Photos go to DCIM/Camera (visible to every gallery app), videos to
 * Movies/AETHER. Writes use the IS_PENDING dance so partial files never
 * appear in other apps, and EXIF is injected on the seekable MediaStore
 * file descriptor after the bytes land.
 */
object MediaSaver {

    const val PHOTO_RELATIVE_PATH = "DCIM/Camera"
    const val VIDEO_RELATIVE_PATH = "Movies/AETHER"

    fun dateStamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())

    fun imageName(tag: String): String = "IMG_AETHER_${dateStamp()}_$tag.jpg"
    fun dngName(tag: String): String = "IMG_AETHER_${dateStamp()}_${tag}_RAW.dng"
    fun videoName(): String = "VID_AETHER_${dateStamp()}.mp4"

    fun createPendingImage(resolver: ContentResolver, name: String, mimeType: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, PHOTO_RELATIVE_PATH)
            }
        }
        return try {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        } catch (e: Exception) {
            null
        }
    }

    fun publish(resolver: ContentResolver, uri: Uri) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            // Best effort: file remains valid even if the flag update fails.
        }
    }

    fun writeExif(resolver: ContentResolver, uri: Uri, tags: Map<String, String>) {
        try {
            val pfd = resolver.openFileDescriptor(uri, "rw") ?: return
            pfd.use {
                val exif = ExifInterface(it.fileDescriptor)
                for ((key, value) in tags) {
                    try {
                        exif.setAttribute(key, value)
                    } catch (e: Exception) {
                        // Unsupported tag on this device: skip, never fatal.
                    }
                }
                exif.saveAttributes()
            }
        } catch (e: Exception) {
            // EXIF is metadata; a failure must never lose the photograph.
        }
    }

    fun saveJpegBytes(
        resolver: ContentResolver,
        bytes: ByteArray,
        name: String,
        exifTags: Map<String, String> = emptyMap()
    ): Uri? {
        val uri = createPendingImage(resolver, name, "image/jpeg") ?: return null
        val out = resolver.openOutputStream(uri, "w") ?: return null
        out.use { it.write(bytes) }
        if (exifTags.isNotEmpty()) writeExif(resolver, uri, exifTags)
        publish(resolver, uri)
        return uri
    }

    fun saveBitmap(
        resolver: ContentResolver,
        bitmap: Bitmap,
        name: String,
        quality: Int = 92,
        exifTags: Map<String, String> = emptyMap()
    ): Uri? {
        val baos = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)) return null
        val tags = HashMap(exifTags)
        tags[ExifInterface.TAG_ORIENTATION] = ExifInterface.ORIENTATION_NORMAL.toString()
        return saveJpegBytes(resolver, baos.toByteArray(), name, tags)
    }

    fun videoContentValues(name: String): ContentValues = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.MediaColumns.RELATIVE_PATH, VIDEO_RELATIVE_PATH)
        }
    }

    private fun rational(v: Double): String {
        val n = (v * 1000).roundToInt()
        return "$n/1000"
    }

    /**
     * Standard EXIF tag set. [userComment] is where AETHER records honest
     * provenance: mode, frames merged, zoom and enhancement level.
     */
    fun exifTags(
        description: String,
        userComment: String,
        iso: Int? = null,
        exposureSeconds: Double? = null,
        fNumber: Double? = null,
        focalMm: Double? = null
    ): Map<String, String> {
        val tags = HashMap<String, String>()
        tags[ExifInterface.TAG_DATETIME_ORIGINAL] =
            SimpleDateFormat("yyyy:MM/dd HH:mm:ss", Locale.US).format(Date())
        tags[ExifInterface.TAG_MAKE] = Build.MANUFACTURER ?: "Android"
        tags[ExifInterface.TAG_MODEL] = Build.MODEL ?: "Android"
        tags[ExifInterface.TAG_SOFTWARE] = "AETHER 1.0.0"
        tags[ExifInterface.TAG_IMAGE_DESCRIPTION] = description.take(200)
        // ExifInterface user comment is best kept ASCII on some devices.
        tags[ExifInterface.TAG_USER_COMMENT] = userComment.take(240)
        if (iso != null) {
            tags[ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY] = iso.toString()
            tags[ExifInterface.TAG_ISO_SPEED_RATINGS] = iso.toString()
        }
        if (exposureSeconds != null && exposureSeconds > 0) {
            tags[ExifInterface.TAG_EXPOSURE_TIME] = rational(exposureSeconds)
        }
        if (fNumber != null && fNumber > 0) {
            tags[ExifInterface.TAG_F_NUMBER] = rational(fNumber)
        }
        if (focalMm != null && focalMm > 0) {
            tags[ExifInterface.TAG_FOCAL_LENGTH] = rational(focalMm)
        }
        return tags
    }

    /** Thumbnail loader: platform loadThumbnail on API 29+, sampled decode below. */
    fun loadThumbnail(resolver: ContentResolver, uri: Uri, sizePx: Int): Bitmap? {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return resolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
            }
        } catch (e: Exception) {
            // fall through to manual decode
        }
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, opts)
            }
        } catch (e: Exception) {
            null
        }
    }
}
