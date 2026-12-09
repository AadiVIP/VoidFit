package com.voidstack.fitness.photos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Private photo storage.
 *
 * The failure modes that matter are not visual: an orphaned file after a failed
 * delete, a path that escapes the app directory, or a camera image stored at
 * full resolution. Each is checked against the actual files on disk.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class PhotoStoreTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PhotoStore.directory(context).deleteRecursively()
    }

    @After
    fun tearDown() {
        PhotoStore.directory(context).deleteRecursively()
    }

    @Test
    fun `stored image is downscaled into the private directory`() {
        val source = File(context.cacheDir, "huge.jpg")
        val bitmap = Bitmap.createBitmap(3_000, 2_000, Bitmap.Config.ARGB_8888)
        FileOutputStream(source).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()

        // The provider's stream is opened twice (bounds, then pixels), so the
        // supplier has to produce a fresh stream on each call.
        val name = PhotoStore.store(context, "huge") { source.inputStream() }

        val stored = PhotoStore.file(context, name)
        assertThat(stored.exists()).isTrue()
        assertThat(stored.parentFile!!.canonicalPath)
            .isEqualTo(PhotoStore.directory(context).canonicalPath)
        assertThat(name).endsWith(".jpg")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(stored.absolutePath, bounds)
        assertThat(maxOf(bounds.outWidth, bounds.outHeight)).isAtMost(PhotoStore.MAX_DIMENSION)
        assertThat(maxOf(bounds.outWidth, bounds.outHeight)).isGreaterThan(0)
    }

    @Test
    fun `delete removes the file and treats a missing file as success`() {
        val photo = File(PhotoStore.directory(context), "gone.jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }

        assertThat(PhotoStore.delete(context, photo.name)).isTrue()
        assertThat(photo.exists()).isFalse()
        assertThat(PhotoStore.delete(context, photo.name)).isTrue()
    }

    @Test
    fun `delete refuses a name that escapes the photo directory`() {
        val outside = File(context.filesDir, "secret.jpg").apply { writeText("nope") }

        assertThat(PhotoStore.delete(context, "../secret.jpg")).isFalse()
        assertThat(outside.exists()).isTrue()
        // An absolute path is not a photo name either; whatever the underlying
        // File resolution does, the file outside the directory must survive.
        PhotoStore.delete(context, outside.absolutePath)
        assertThat(outside.exists()).isTrue()
        outside.delete()
    }

    @Test
    fun `prune removes only unreferenced jpg files`() {
        val dir = PhotoStore.directory(context)
        val kept = File(dir, "kept.jpg").apply { writeBytes(byteArrayOf(1)) }
        val orphanUpper = File(dir, "orphan.JPG").apply { writeBytes(byteArrayOf(2)) }
        val orphanLower = File(dir, "orphan2.jpg").apply { writeBytes(byteArrayOf(3)) }
        val note = File(dir, "notes.txt").apply { writeText("keep me") }
        val nested = File(dir, "nested").apply { mkdirs() }
        val nestedFile = File(nested, "inside.jpg").apply { writeBytes(byteArrayOf(4)) }

        val removed = PhotoStore.prune(context, referenced = setOf("kept.jpg"))

        assertThat(removed).containsExactly("orphan.JPG", "orphan2.jpg")
        assertThat(kept.exists()).isTrue()
        assertThat(orphanUpper.exists()).isFalse()
        assertThat(orphanLower.exists()).isFalse()
        assertThat(note.exists()).isTrue()
        assertThat(nestedFile.exists()).isTrue()
    }

    @Test
    fun `prune keeps every referenced photo`() {
        val dir = PhotoStore.directory(context)
        val a = File(dir, "a.jpg").apply { writeBytes(byteArrayOf(1)) }
        val b = File(dir, "b.jpg").apply { writeBytes(byteArrayOf(2)) }

        assertThat(PhotoStore.prune(context, setOf("a.jpg", "b.jpg"))).isEmpty()
        assertThat(a.exists()).isTrue()
        assertThat(b.exists()).isTrue()
    }
}
