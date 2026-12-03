package io.github.victor_von_pooh.mlmobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 写真を縮小する計算 (Bitmap を使わない部分) を確認する. */
class PhotoPlanTest {
    @Test
    fun fitsLongSideAndKeepsAspectRatio() {
        // 4000 x 3000 の横長は, 長い辺 2048 に合わせて 2048 x 1536
        assertEquals(PixelSize(2048, 1536), fitSize(4000, 3000, 2048))
        // 縦長は高さが長い辺
        assertEquals(PixelSize(1536, 2048), fitSize(3000, 4000, 2048))
        // 正方形
        assertEquals(PixelSize(1024, 1024), fitSize(5000, 5000, 1024))
    }

    @Test
    fun doesNotEnlargeSmallPhotos() {
        assertEquals(PixelSize(640, 480), fitSize(640, 480, 2048))
        // ちょうど上限でも変えない
        assertEquals(PixelSize(2048, 100), fitSize(2048, 100, 2048))
    }

    @Test
    fun neverShrinksASideBelowOnePixel() {
        // 極端に細長い写真でも, 短い辺は 1 画素を下回らない
        assertEquals(PixelSize(2048, 1), fitSize(100_000, 10, 2048))
    }

    @Test
    fun shrunkPhotosStayFarBelowPixelLimit() {
        // 4000 万画素の上限ぎりぎり (と, それを超える) 大きさでも, 縮小した後は上限に収まる
        for ((w, h) in listOf(8000 to 5000, 20000 to 20000, 40000 to 1000, 1 to 100_000)) {
            for (attempt in shrinkAttempts) {
                val size = fitSize(w, h, attempt.maxSide)
                assertTrue("$w x $h -> $size", size.pixels <= PhotoLimits.MAX_PIXELS)
                assertTrue(maxOf(size.width, size.height) <= attempt.maxSide)
            }
        }
    }

    @Test
    fun attemptsGetSmallerAndStartAtTwoThousandPixels() {
        assertEquals(ShrinkAttempt(2048, 90), shrinkAttempts.first())
        // 長い辺は小さくなる一方で, 同じ長い辺の中では画質が下がる
        assertEquals(shrinkAttempts.map { it.maxSide }, shrinkAttempts.map { it.maxSide }.sortedDescending())
        assertEquals(listOf(2048, 2048, 1024, 1024, 512, 512), shrinkAttempts.map { it.maxSide })
        assertTrue(shrinkAttempts.all { it.quality in 1..100 })
    }

    @Test
    fun limitsAreBelowMachineLimits() {
        // ML-Studio の上限は 10 MiB と 4000 万画素. 送る側は枠の分の余裕を見た 10 MB
        assertTrue(PhotoLimits.MAX_BYTES < 10 * 1024 * 1024)
        assertEquals(40_000_000L, PhotoLimits.MAX_PIXELS)
    }

    @Test
    fun samplesPowerOfTwoKeepingAtLeastTargetSize() {
        // 8000 長辺で目標 2048: 2 で割ると 4000, 4 で 2000 (2048 未満) なので 2
        assertEquals(2, sampleSizeFor(8000, 6000, 2048))
        // 小さい写真は粗くしない
        assertEquals(1, sampleSizeFor(2000, 1500, 2048))
        assertEquals(1, sampleSizeFor(4095, 100, 2048))
        // 長辺が目標のちょうど 2 倍なら 2
        assertEquals(2, sampleSizeFor(4096, 3000, 2048))
        // 非常に大きい写真
        assertEquals(8, sampleSizeFor(20000, 15000, 2048))
        for ((w, h) in listOf(8000 to 6000, 20000 to 15000, 4096 to 10)) {
            val sample = sampleSizeFor(w, h, 2048)
            assertTrue(maxOf(w, h) / sample >= minOf(maxOf(w, h), 2048))
        }
    }

    @Test
    fun mapsExifOrientationToFlipAndRotation() {
        // 1 (そのまま) と未知の値は直さない
        assertEquals(OrientationFix(0, false), orientationFix(1))
        assertEquals(OrientationFix(0, false), orientationFix(0))
        assertEquals(OrientationFix(0, false), orientationFix(99))
        assertEquals(OrientationFix(0, true), orientationFix(2))
        assertEquals(OrientationFix(180, false), orientationFix(3))
        assertEquals(OrientationFix(180, true), orientationFix(4))
        assertEquals(OrientationFix(270, true), orientationFix(5))
        // 6 は縦に構えて撮った普通の写真 (右に 90 度回す)
        assertEquals(OrientationFix(90, false), orientationFix(6))
        assertEquals(OrientationFix(90, true), orientationFix(7))
        assertEquals(OrientationFix(270, false), orientationFix(8))
    }

    @Test
    fun swapsSidesForQuarterTurns() {
        val size = PixelSize(4000, 3000)
        assertEquals(PixelSize(3000, 4000), orientationFix(6).applyTo(size))
        assertEquals(PixelSize(3000, 4000), orientationFix(8).applyTo(size))
        assertEquals(PixelSize(3000, 4000), orientationFix(5).applyTo(size))
        assertEquals(size, orientationFix(3).applyTo(size))
        assertEquals(size, orientationFix(2).applyTo(size))
    }
}
