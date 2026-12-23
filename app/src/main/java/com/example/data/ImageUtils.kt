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
            if (longest > maxEdgePx) {
                val scale = maxEdgePx.toFloat() / longest.toFloat()
                val scaled = Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== raw) raw.recycle()
                scaled
            } else {
                raw
            }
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
}
