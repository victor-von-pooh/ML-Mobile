package io.github.victor_von_pooh.mlmobile.ui.common

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 時刻の文字を画面の「11/30 21:05」の形にする関数を確認する. */
class TimeFormatTest {
    @Test
    fun formatsTime() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        // 時差付きは端末のタイムゾーンに直す
        assertEquals("11/30 21:05", formatTime("2026-11-30T12:05:00+00:00", tokyo))
        // 時差が無ければ書かれた時刻のまま
        assertEquals("11/30 21:05", formatTime("2026-11-30T21:05:00", tokyo))
        assertNull(formatTime(null, tokyo))
        assertNull(formatTime("", tokyo))
        assertNull(formatTime("きのう", tokyo))
    }

    @Test
    fun formatsFullTimeWithYear() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        assertEquals("2026/11/30 21:05", formatFullTime("2026-11-30T12:05:00+00:00", tokyo))
        assertEquals("2026/1/5 09:30", formatFullTime("2026-01-05T09:30:00", tokyo))
        assertNull(formatFullTime(null, tokyo))
        assertNull(formatFullTime("きのう", tokyo))
    }
}
