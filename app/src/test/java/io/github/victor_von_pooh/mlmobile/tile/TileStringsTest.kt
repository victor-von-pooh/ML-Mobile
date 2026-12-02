package io.github.victor_von_pooh.mlmobile.tile

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.w3c.dom.Element

/**
 * タイルの文 (strings.xml の `tile_` で始まるもの) が, 値を差し込む引数 (`%1$s` など) を持たないことを確認する.
 * 問題の名前をタイルに入れない決まり (ロック画面からも見えるため) を, 文の側でも守るため.
 */
class TileStringsTest {
    @Test
    fun tileStringsTakeNoArguments() {
        // 単体テストはモジュール (app) の場所で動くので, 置き場からの相対の道で読める
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/values/strings.xml"))
        val nodes = document.getElementsByTagName("string")
        val tileStrings = (0 until nodes.length)
            .map { nodes.item(it) as Element }
            .filter { it.getAttribute("name").startsWith("tile_") }
            .associate { it.getAttribute("name") to it.textContent }

        assertEquals(
            setOf("tile_label", "tile_not_connected", "tile_no_problem", "tile_no_training", "tile_unreadable", "tile_reconnect"),
            tileStrings.keys,
        )
        for ((name, text) in tileStrings) {
            assertFalse(name, text.contains('%'))
        }
    }
}
