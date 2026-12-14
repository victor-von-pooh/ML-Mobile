package io.github.victor_von_pooh.mlmobile.ui.common

import io.github.victor_von_pooh.mlmobile.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** 段の呼び名が ML-Studio の段のカードの題と同じ形になることを確認する. */
class PartTitleTest {
    private val parts = listOf("1 段目", "傘")

    @Test
    fun defaultNameShowsOnlyOrder() {
        // 名前が既定の「<段の順> 段目」なら, 名前を付けずに「1 段目」
        assertEquals(Message(R.string.part_title_order, listOf(1)), partTitleMessage(parts, "1 段目"))
    }

    @Test
    fun namedPartShowsOrderAndName() {
        // 名前を付けた段は「2 段目「傘」」
        assertEquals(Message(R.string.part_title_named, listOf(2, "傘")), partTitleMessage(parts, "傘"))
    }

    @Test
    fun defaultNameInOtherOrderIsNamed() {
        // 既定の形でも順と合わない名前 (2 番目の段の名前が「1 段目」) は, 名前として括弧で添える
        assertEquals(
            Message(R.string.part_title_named, listOf(2, "1 段目")),
            partTitleMessage(listOf("天気", "1 段目"), "1 段目"),
        )
    }

    @Test
    fun unlistedPartIsCalledByName() {
        // 段の並びに無い段 (古い値, 並びを読めていないとき) は順が分からないので「「天気」の段」
        assertEquals(Message(R.string.part_title_unlisted, listOf("天気")), partTitleMessage(parts, "天気"))
        assertEquals(Message(R.string.part_title_unlisted, listOf("傘")), partTitleMessage(emptyList(), "傘"))
    }
}
