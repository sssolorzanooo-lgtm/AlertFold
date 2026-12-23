package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.R

private const val TAG = "ImageUtils"

object ImageUtils {
    fun resolveDrawableId(imageRef: String): Int? = when (imageRef) {
        "drawable:img_cam_driveway_far" -> R.drawable.img_cam_driveway_far
        "drawable:img_cam_walkway_side" -> R.drawable.img_cam_walkway_side
        "drawable:img_cam_porch_clear" -> R.drawable.img_cam_porch_clear
        "drawable:img_cam_night_gate" -> R.drawable.img_cam_night_gate
        else -> null
    }

    fun decodeScaledBitmap(context: Context, imageRef: String, maxEdgePx: Int): Bitmap? {
        return try {
            val drawableId = resolveDrawableId(imageRef)
            val raw = if (drawableId != null) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeResource(context.resources, drawableId, bounds)
                val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
                BitmapFactory.decodeResource(
                    context.resources,
                    drawableId,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            } else {
                val uri = Uri.parse(imageRef)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(
                        stream,
                        null,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                }
            } ?: return null

            val longest = maxOf(raw.width, raw.height)
            val scaled = if (longest > maxEdgePx) {
                val scale = maxEdgePx.toFloat() / longest.toFloat()
                Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true
                ).also { if (it !== raw) raw.recycle() }
            } else {
                raw
            }
            ensureSoftwareBitmap(scaled)
        } catch (e: Exception) {
            Log.e(TAG, "Failed decoding imageRef=$imageRef", e)
            null
        }
    }

    private fun calculateSampleSize(width: Int, height: Int, reqMaxEdge: Int): Int {
        var inSampleSize = 1
        val longest = maxOf(width, height)
        if (longest > reqMaxEdge) {
            var half = longest / 2
            while (half / inSampleSize >= reqMaxEdge) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    fun savePrivateThumbnail(context: Context, bitmap: Bitmap, maxEdgePx: Int = 1024): String? {
        return try {
            val dir = java.io.File(context.filesDir, "captured_thumbs").apply { mkdirs() }
            val softwareSource = ensureSoftwareBitmap(bitmap)
            val longest = maxOf(softwareSource.width, softwareSource.height)
            val toSave = if (longest > maxEdgePx) {
                val scale = maxEdgePx.toFloat() / longest.toFloat()
                Bitmap.createScaledBitmap(
                    softwareSource,
                    (softwareSource.width * scale).toInt().coerceAtLeast(1),
                    (softwareSource.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                softwareSource
            }
            val file = java.io.File(dir, "thumb_${java.util.UUID.randomUUID().toString().take(12)}.jpg")
            java.io.FileOutputStream(file).use { out ->
                toSave.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            if (toSave !== softwareSource && toSave !== bitmap) {
                toSave.recycle()
            }
            if (softwareSource !== bitmap) {
                softwareSource.recycle()
            }
            Uri.fromFile(file).toString()
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving private thumbnail", e)
            null
        }
    }

    private fun ensureSoftwareBitmap(bitmap: Bitmap): Bitmap {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        ) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
        } else {
            bitmap
        }
    }

    fun deletePrivateThumbnail(imageRef: String) {
        if (!imageRef.startsWith("file://")) return
        runCatching {
            val path = Uri.parse(imageRef).path ?: return
            if (path.contains("/captured_thumbs/")) {
                java.io.File(path).takeIf { it.exists() }?.delete()
            }
        }
    }

    fun pruneUnusedThumbnails(context: Context, activeImageRefs: Set<String>) {
        runCatching {
            val dir = java.io.File(context.filesDir, "captured_thumbs")
            if (!dir.exists()) return
            val keepPaths = activeImageRefs
                .filter { it.startsWith("file://") }
                .mapNotNull { Uri.parse(it).path }
                .toSet()
            dir.listFiles()?.forEach { file ->
                if (file.absolutePath !in keepPaths) {
                    file.delete()
                }
            }
        }
    }
}
