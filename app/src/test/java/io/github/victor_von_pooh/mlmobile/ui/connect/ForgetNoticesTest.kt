package io.github.victor_von_pooh.mlmobile.ui.connect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForgetNoticesTest {
    private val first = ForgetNotice("B", "A")
    private val second = ForgetNotice("C", "A")

    @Test
    fun startsEmptyAndHoldsPostedNotice() {
        val notices = ForgetNotices()
        assertNull(notices.notice.value)

        notices.post(first)

        assertEquals(first, notices.notice.value)
    }

    @Test
    fun postReplacesAndClearEmpties() {
        val notices = ForgetNotices()
        notices.post(first)
        notices.post(second)
        assertEquals(second, notices.notice.value)

        notices.clear()

        assertNull(notices.notice.value)
    }

    @Test
    fun dismissKeepsNewerNotice() {
        val notices = ForgetNotices()
        notices.post(second)

        // 閉じたのが前の案内なら, 新しい案内は残す
        notices.dismiss(first)
        assertEquals(second, notices.notice.value)

        notices.dismiss(second)
        assertNull(notices.notice.value)
    }
}
