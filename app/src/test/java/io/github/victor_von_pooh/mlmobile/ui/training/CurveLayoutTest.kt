package io.github.victor_von_pooh.mlmobile.ui.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 曲線の余白と高さが, 文字の倍率に合わせて広がり, 線を描く高さは変わらないことを確かめる. */
class CurveLayoutTest {
    @Test
    fun plotHeightIsSameForEveryScale() {
        for (scale in listOf(0.85f, 1f, 1.3f, 1.5f, 2f)) {
            assertEquals("倍率 $scale", 188f, plotHeightFor(scale).value, 0.001f)
        }
    }

    @Test
    fun marginsGrowWithScaleButNeverShrink() {
        assertEquals(plotLeftFor(1f), plotLeftFor(0.85f))
        assertEquals(112f, plotLeftFor(2f).value, 0.001f)
        assertEquals(48f, plotBottomFor(2f).value, 0.001f)
        assertTrue(chartHeightFor(2f) > chartHeightFor(1f))
    }
}
