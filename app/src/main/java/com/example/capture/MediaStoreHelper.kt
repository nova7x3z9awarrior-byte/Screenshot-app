package com.example.capture

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.CapturedScreenshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MediaStoreHelper {

    private const val SUBDIR_SCREENSHOTS = "Screenshots"

    private fun generateFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return "Screenshot_$stamp.png"
    }

    /**
     * Saves a lossless PNG screenshot directly into Pictures/Screenshots using scoped MediaStore
     * on Android 10+ and FileProvider-backed content:// URIs + MediaScanner on Android 7–9.
     */
    suspend fun saveScreenshotPng(
        context: Context,
        bitmap: Bitmap,
    ): CapturedScreenshot? = withContext(Dispatchers.IO) {
        val fileName = generateFileName()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/$SUBDIR_SCREENSHOTS",
                )
                put(MediaStore.Images.Media.WIDTH, bitmap.width)
                put(MediaStore.Images.Media.HEIGHT, bitmap.height)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null

            return@withContext try {
                resolver.openOutputStream(uri)?.let { raw ->
                    BufferedOutputStream(raw, 64 * 1024).use { out ->
                        val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        if (!ok) {
                            resolver.delete(uri, null, null)
                            return@withContext null
                        }
                        out.flush()
                    }
                } ?: run {
                    resolver.delete(uri, null, null)
                    return@withContext null
                }
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                CapturedScreenshot(
                    uri = uri,
                    width = bitmap.width,
                    height = bitmap.height,
                )
            } catch (_: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                null
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                SUBDIR_SCREENSHOTS,
            )
            if (!dir.exists() && !dir.mkdirs()) {
                return@withContext null
            }
            val file = File(dir, fileName)
            return@withContext try {
                BufferedOutputStream(FileOutputStream(file), 64 * 1024).use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        file.delete()
                        return@withContext null
                    }
                    out.flush()
                }
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf("image/png"),
                    null,
                )
                // Use FileProvider content:// URI to avoid FileUriExposedException on Android 7–9
                val contentUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
                CapturedScreenshot(
                    uri = contentUri,
                    legacyPath = file.absolutePath,
                    width = bitmap.width,
                    height = bitmap.height,
                )
            } catch (_: Exception) {
                runCatching { file.delete() }
                null
            }
        }
    }

    /**
     * Deletes the real screenshot file from MediaStore (and legacy path on API 24–28).
     */
    suspend fun deleteScreenshot(
        context: Context,
        screenshot: CapturedScreenshot,
    ): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val legacyPath = screenshot.legacyPath
            if (legacyPath != null) {
                val file = File(legacyPath)
                val deleted = !file.exists() || file.delete()
                MediaScannerConnection.scanFile(context, arrayOf(legacyPath), null, null)
                deleted
            } else if (screenshot.uri.scheme == "content") {
                val deletedRows = context.contentResolver.delete(screenshot.uri, null, null)
                deletedRows > 0
            } else {
                val path = screenshot.uri.path
                if (path != null) {
                    val file = File(path)
                    val deleted = !file.exists() || file.delete()
                    MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
                    deleted
                } else {
                    false
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Opens the exact captured screenshot directly inside the phone's default Gallery app.
     */
    fun openInDefaultGallery(context: Context, screenshot: CapturedScreenshot) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(screenshot.uri, "image/png")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.msg_no_gallery, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(context, R.string.msg_no_gallery, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Creates a compact, memory-efficient thumbnail for the left-side floating preview.
     */
    fun createPreviewThumbnail(source: Bitmap, maxWidthPx: Int = 260, maxHeightPx: Int = 460): Bitmap {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)
        val scale = minOf(
            maxWidthPx.toFloat() / srcW.toFloat(),
            maxHeightPx.toFloat() / srcH.toFloat(),
            1f,
        )
        val dstW = (srcW * scale).toInt().coerceAtLeast(1)
        val dstH = (srcH * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, dstW, dstH, true)
        return if (scaled === source) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            scaled
        }
    }
}
