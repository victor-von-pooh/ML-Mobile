package io.github.victor_von_pooh.mlmobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceNameTest {
    @Test
    fun keepsPlainName() {
        assertEquals("Hiroki の Pixel", DeviceName.tidy("Hiroki の Pixel"))
    }

    @Test
    fun trimsSpacesAtBothEnds() {
        assertEquals("Pixel 8", DeviceName.tidy("  Pixel 8 　"))
    }

    @Test
    fun removesControlCharacters() {
        assertEquals("Pixel8", DeviceName.tidy("Pi\u0000xel\n\t8\u007f"))
    }

    @Test
    fun cutsToFortyCharacters() {
        val cut = DeviceName.tidy("a".repeat(41))
        assertEquals("a".repeat(40), cut)
        assertEquals("a".repeat(40), DeviceName.tidy("a".repeat(40)))
    }

    @Test
    fun doesNotSplitSurrogatePair() {
        // 絵文字は UTF-16 で 2 つの Char. 40 文字目が絵文字でも途中で切らない
        val cut = DeviceName.tidy("a".repeat(39) + "😀" + "b")
        assertEquals("a".repeat(39) + "😀", cut)
    }

    @Test
    fun returnsNullWhenNothingLeft() {
        assertNull(DeviceName.tidy(null))
        assertNull(DeviceName.tidy(""))
        assertNull(DeviceName.tidy(" \n\u0000\t"))
    }

    @Test
    fun choosesDeviceNameFirst() {
        assertEquals("Hiroki の Pixel", DeviceName.choose("Hiroki の Pixel", "Google", "Pixel 8"))
    }

    @Test
    fun fallsBackToManufacturerAndModel() {
        assertEquals("Google Pixel 8", DeviceName.choose(null, "Google", "Pixel 8"))
        assertEquals("Google Pixel 8", DeviceName.choose("  ", "Google", "Pixel 8"))
    }

    @Test
    fun fallbackWorksWithOnlyOneOfThem() {
        assertEquals("Pixel 8", DeviceName.choose(null, null, "Pixel 8"))
        assertEquals("Google", DeviceName.choose(null, "Google", ""))
    }

    @Test
    fun returnsNullWhenNoNameAvailable() {
        assertNull(DeviceName.choose(null, null, null))
        assertNull(DeviceName.choose("", "", " "))
    }
}
