package com.voidstack.fitness.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * Downscales and re-encodes a photo for the vision API.
 *
 * The budget is deliberately tight — 1024 px on the long edge, JPEG quality 82 —
 * because a phone photo is 8-12 MB and a base64 payload has a 33% overhead. A
 * 12 MP image would be a ~16 MB request body: slow on mobile data, frequently
 * rejected by providers, and it would OOM a 3 GB device while encoding.
 *
 * Bitmaps are recycled as soon as they are no longer needed. On a low-RAM device a
 * decode-in, scale-out, recycle-in sequence is the difference between "works" and
 * "the camera screen dies on its second photo".
 */
object ImageEncoder {

    /** Longest edge of the transmitted image. */
    const val MAX_EDGE_PX = 1024

    /** Above this the bitmap is downscaled during decode, not after. */
    private const val JPEG_QUALITY = 82

    /**
     * Reads [uri], downscales in two passes and returns base64 JPEG.
     *
     * @return base64 payload without a data-URI prefix, or null when the image
     *         cannot be decoded (a corrupt file picker result, most often).
     */
    fun base64FromUri(uri: Uri, resolver: android.content.ContentResolver): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE_PX)
        }
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null

        try {
            base64FromBitmap(decoded)
        } finally {
            decoded.recycle()
        }
    }.getOrNull()

    /** Encodes an already-decoded bitmap, rotating and scaling as needed. */
    fun base64FromBitmap(bitmap: Bitmap, rotationDegrees: Int = 0): String? = runCatching {
        val scaled = scaleToFit(bitmap, MAX_EDGE_PX, rotationDegrees)
        try {
            val stream = ByteArrayOutputStream(scaled.byteCount.coerceAtMost(2_000_000))
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
            Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }.getOrNull()

    /**
     * Largest power-of-two subsample that keeps the long edge at or above
     * [target]. Decoding at 1/4 size first is what keeps peak memory low.
     */
    internal fun sampleSize(width: Int, height: Int, target: Int): Int {
        if (width <= 0 || height <= 0) return 1
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= target) {
            longest /= 2
            sample *= 2
        }
        return sample
    }

    /** Scales to fit the box and applies rotation in a single bitmap create. */
    internal fun scaleToFit(bitmap: Bitmap, maxEdge: Int, rotationDegrees: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        val scale = if (longest > maxEdge) maxEdge.toFloat() / longest else 1f
        if (scale == 1f && rotationDegrees == 0) return bitmap

        val matrix = Matrix().apply {
            if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
            if (scale != 1f) postScale(scale, scale)
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
