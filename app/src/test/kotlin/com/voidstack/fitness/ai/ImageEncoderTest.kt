package com.voidstack.fitness.ai

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Downscale maths, without an Android bitmap in sight.
 *
 * `sampleSize` is the part that prevents an OOM on a 12 MP capture, so it is
 * pinned to the exact power-of-two sequence rather than "roughly right".
 */
class ImageEncoderTest {

    @Test
    fun `small images are not subsampled`() {
        assertThat(ImageEncoder.sampleSize(800, 600, 1024)).isEqualTo(1)
        assertThat(ImageEncoder.sampleSize(1024, 1024, 1024)).isEqualTo(1)
    }

    @Test
    fun `large images subsample by powers of two`() {
        assertThat(ImageEncoder.sampleSize(2048, 1536, 1024)).isEqualTo(2)
        assertThat(ImageEncoder.sampleSize(4096, 3072, 1024)).isEqualTo(4)
        assertThat(ImageEncoder.sampleSize(8192, 6144, 1024)).isEqualTo(8)
    }

    @Test
    fun `the longest edge decides the sample size`() {
        assertThat(ImageEncoder.sampleSize(4000, 1000, 1024)).isEqualTo(2)
        assertThat(ImageEncoder.sampleSize(1000, 4000, 1024)).isEqualTo(2)
    }

    @Test
    fun `degenerate dimensions do not loop`() {
        assertThat(ImageEncoder.sampleSize(0, 0, 1024)).isEqualTo(1)
        assertThat(ImageEncoder.sampleSize(-5, 100, 1024)).isEqualTo(1)
    }

    @Test
    fun `max edge constant is a sane payload budget`() {
        assertThat(ImageEncoder.MAX_EDGE_PX).isEqualTo(1024)
    }
}
