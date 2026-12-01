package io.github.victor_von_pooh.mlmobile.data

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 知らせを出さない時間帯 ([QuietHours]) の判定を確かめる. */
class QuietHoursTest {
    private fun at(h: Int, m: Int = 0) = LocalTime.of(h, m)

    private val overnight = QuietHours(enabled = true, startMinute = 23 * 60, endMinute = 7 * 60)
    private val daytime = QuietHours(enabled = true, startMinute = 13 * 60, endMinute = 15 * 60)

    @Test
    fun defaultIsNotUsed() {
        assertFalse(QuietHours().enabled)
        assertFalse(QuietHours().isQuietAt(at(23, 30)))
    }

    @Test
    fun notQuietWhenDisabledEvenInsideRange() {
        assertFalse(overnight.copy(enabled = false).isQuietAt(at(2)))
    }

    @Test
    fun rangeAcrossMidnightCoversBothSides() {
        assertTrue(overnight.isQuietAt(at(23, 30)))
        assertTrue(overnight.isQuietAt(at(0)))
        assertTrue(overnight.isQuietAt(at(3, 15)))
        assertFalse(overnight.isQuietAt(at(12)))
        assertFalse(overnight.isQuietAt(at(22, 59)))
    }

    @Test
    fun startIsIncludedAndEndIsExcluded() {
        assertTrue(overnight.isQuietAt(at(23, 0)))
        assertTrue(overnight.isQuietAt(at(6, 59)))
        assertFalse(overnight.isQuietAt(at(7, 0)))
        assertTrue(daytime.isQuietAt(at(13, 0)))
        assertFalse(daytime.isQuietAt(at(15, 0)))
    }

    @Test
    fun rangeWithinOneDay() {
        assertTrue(daytime.isQuietAt(at(14)))
        assertFalse(daytime.isQuietAt(at(12, 59)))
        assertFalse(daytime.isQuietAt(at(23)))
    }

    @Test
    fun sameStartAndEndMeansNotUsed() {
        val same = QuietHours(enabled = true, startMinute = 8 * 60, endMinute = 8 * 60)
        assertTrue(same.isEmptyRange)
        assertEquals(false, same.isQuietAt(at(8)))
        assertEquals(false, same.isQuietAt(at(20)))
    }
}
