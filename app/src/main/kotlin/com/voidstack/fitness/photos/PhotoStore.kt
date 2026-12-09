package com.voidstack.fitness.photos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Private progress-photo storage.
 *
 * Photos live under `filesDir/progress_photos`, never in the MediaStore and
 * never in a backup. The database stores only the filename, so restoring a DB
 * on another device cannot point at someone else's absolute path.
 *
 * Images are downscaled before the first write: a modern phone camera produces
 * 4–8 MB files, and a year of weekly photos would otherwise eat gigabytes.
 */
object PhotoStore {

    const val DIRECTORY = "progress_photos"
    const val MAX_DIMENSION = 1280
    private const val JPEG_QUALITY = 85

    fun directory(context: Context): File =
        File(context.filesDir, DIRECTORY).apply { mkdirs() }

    fun file(context: Context, name: String): File = File(directory(context), name)

    /**
     * Decodes, downscales and stores [uri].
     *
     * The sample size is computed from the decoded bounds first, so a 50 MP
     * image is never fully materialised in memory just to be thrown away.
     */
    fun save(context: Context, uri: Uri, id: String = UUID.randomUUID().toString()): String {
        val resolver = context.contentResolver
        return store(context, id) {
            resolver.openInputStream(uri) ?: error("Could not open the selected image")
        }
    }

    /**
     * The storage path behind [save], taking a fresh stream supplier so the
     * bounds pass and the pixel pass never share a consumed stream. Exposed for
     * tests: the system picker cannot be driven in a JVM test.
     */
    internal fun store(
        context: Context,
        id: String,
        openStream: () -> java.io.InputStream,
    ): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream().use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_DIMENSION * 2) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = openStream().use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("Could not decode the selected image")

        val longest = maxOf(decoded.width, decoded.height)
        val scaled = if (longest > MAX_DIMENSION) {
            val ratio = MAX_DIMENSION.toFloat() / longest
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true,
            ).also { if (it !== decoded) decoded.recycle() }
        } else {
            decoded
        }

        val name = "$id.jpg"
        FileOutputStream(file(context, name)).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        }
        scaled.recycle()
        return name
    }

    /** Removes one photo. A missing file is success, not an error. */
    fun delete(context: Context, name: String): Boolean {
        val target = file(context, name)
        if (!target.canonicalFile.startsWith(directory(context).canonicalFile)) return false
        return !target.exists() || target.delete()
    }

    /**
     * Deletes files that no database row references.
     *
     * Called on screen entry so a failed save or a half-completed delete cannot
     * leave permanent orphans. Only files ending in the store's own extension
     * are touched.
     */
    fun prune(context: Context, referenced: Set<String>): List<String> {
        val dir = directory(context)
        val removed = mutableListOf<String>()
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.extension.equals("jpg", ignoreCase = true) &&
                file.name !in referenced
            ) {
                if (file.delete()) removed += file.name
            }
        }
        return removed
    }
}
