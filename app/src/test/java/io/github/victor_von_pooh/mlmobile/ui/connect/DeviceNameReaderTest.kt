package io.github.victor_von_pooh.mlmobile.ui.connect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceNameReaderTest {
    @Test
    fun readsSettingFirst() {
        assertEquals("Taro の Pixel", DeviceNameReader({ "Taro の Pixel" }, "Google", "Pixel 8").read())
    }

    @Test
    fun fallsBackWhenSettingIsMissing() {
        assertEquals("Google Pixel 8", DeviceNameReader({ null }, "Google", "Pixel 8").read())
    }

    @Test
    fun returnsNullInsteadOfThrowingWhenSettingCannotBeRead() {
        val reader = DeviceNameReader({ throw SecurityException("読めない") }, "Google", "Pixel 8")

        assertNull(reader.read())
    }
}
