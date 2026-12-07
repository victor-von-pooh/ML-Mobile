package io.github.victor_von_pooh.mlmobile.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class SentencesTest {
    @Test
    fun emptyListIsEmpty() {
        assertEquals("", joinSentences(emptyList()))
    }

    @Test
    fun singleElementIsKeptAsIs() {
        assertEquals("接続しました", joinSentences(listOf("接続しました")))
        assertEquals("接続しました。", joinSentences(listOf("接続しました。")))
    }

    @Test
    fun middleSentenceEndingWithPeriodIsNotDoubled() {
        assertEquals("一つ目。二つ目", joinSentences(listOf("一つ目。", "二つ目")))
    }

    @Test
    fun middleSentenceWithoutPeriodGetsOne() {
        assertEquals("一つ目。二つ目。三つ目", joinSentences(listOf("一つ目", "二つ目。", "三つ目")))
    }

    @Test
    fun questionAndExclamationAreNotFollowedByPeriod() {
        assertEquals("止めますか？止めます！続けます", joinSentences(listOf("止めますか？", "止めます！", "続けます")))
    }

    @Test
    fun closingParenthesisGetsPeriod() {
        assertEquals("実行中 (古い)。次です", joinSentences(listOf("実行中 (古い)", "次です")))
    }

    @Test
    fun blankElementsAreDropped() {
        assertEquals("一つ目。二つ目", joinSentences(listOf("一つ目", "", " ", "二つ目")))
        assertEquals("二つ目", joinSentences(listOf("", "二つ目")))
        assertEquals("一つ目", joinSentences(listOf("一つ目", "")))
    }
}
