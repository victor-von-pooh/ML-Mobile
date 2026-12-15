package io.github.victor_von_pooh.mlmobile.ui.photo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.hasLiveRegionSelfOrAncestor
import io.github.victor_von_pooh.mlmobile.ui.common.liveRegionAnnouncements
import io.github.victor_von_pooh.mlmobile.ui.main.waitUntilCount
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 写真のタブで, 推論の結果と履歴と一括送信が TalkBack にどう読まれるかのテスト.
 * 読み上げの文, 役割, 状態, liveRegion を確認する. 期待する文は固定の文字列で書く.
 */
@RunWith(AndroidJUnit4::class)
class PhotoReadAloudTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val bundles = listOf(PhotoBundle("b1", "図形の分類", "image", kindName = "画像"))
    private val prediction = PhotoPrediction(
        id = "r1", bundle = "図形の分類",
        classes = listOf(PhotoClass("丸", 0.873), PhotoClass("四角", 0.127)),
        conclusion = "丸の可能性が高いです",
    )

    private var send by mutableStateOf<PhotoSend>(PhotoSend.Idle)

    private fun showPhoto() {
        composeRule.setContent {
            MLMobileTheme {
                PhotoContent(
                    bundles = Loadable(value = bundles),
                    selectedBundle = null,
                    send = send,
                    problemName = "図形の仕分け",
                    onRefresh = {}, onOpenConnect = {}, onSelectBundle = {},
                    onTakePhoto = {}, onPickPhoto = {}, onResend = {},
                )
            }
        }
    }

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    // ---- 推論の結果 ----

    @Test
    fun predictionReadsEachClassAndPercentOnce() {
        send = PhotoSend.Done(prediction)
        showPhoto()

        // 種類と百分率は 1 つの文「丸 87.3%」として読まれる. text は読まれず, この文だけが読まれる
        val row = composeRule.onNode(hasContentDescription("丸 87.3%")).performScrollTo().fetchSemanticsNode()
        assertEquals(listOf("丸 87.3%"), row.config.getOrNull(SemanticsProperties.ContentDescription))
        composeRule.onNode(hasContentDescription("四角 12.7%")).assertExists()
        composeRule.onAllNodes(hasContentDescription("丸 87.3%")).assertCountEquals(1)

        // 結果が表示されたことは, liveRegion の読み上げの中で 1 回だけ読まれる
        val announced = composeRule.liveRegionAnnouncements().joinToString("\n")
        assertEquals(1, Regex("87\\.3%").findAll(announced).count())
        assertEquals(1, Regex("12\\.7%").findAll(announced).count())
    }

    // ---- 一括送信の進捗 ----

    private fun done(number: Int) = BatchItem(
        number,
        BatchOutcome.Done(
            PhotoPrediction(id = "r$number", bundle = "図形の分類", classes = listOf(PhotoClass("丸", 0.873)), conclusion = null),
            finishedAtMillis = 1_764_549_000_000L,
        ),
        thumbnail = null,
    )

    @Test
    fun batchProgressIsAnnouncedOncePerPhotoAndListIsNotAnnounced() {
        send = PhotoSend.Batch(PhotoBatch(total = 3, items = listOf(done(1))))
        showPhoto()
        assertEquals(listOf("3 枚中 2 枚目を推論しています…"), composeRule.liveRegionAnnouncements())

        send = PhotoSend.Batch(PhotoBatch(total = 3, items = listOf(done(1), done(2))))
        composeRule.waitForIdle()
        assertEquals(listOf("3 枚中 3 枚目を推論しています…"), composeRule.liveRegionAnnouncements())

        // 終わると, 結果の枚数が 1 回だけ読まれる. 一覧と「やめる」は liveRegion に含まれない
        send = PhotoSend.Batch(PhotoBatch(total = 3, items = listOf(done(1), done(2), done(3)), running = false))
        composeRule.waitForIdle()
        assertEquals(listOf("3 枚のうち 3 枚の推論が成功しました。"), composeRule.liveRegionAnnouncements())
        composeRule.onNodeWithText("1 枚目: 丸 87.3%").performScrollTo().assert(!hasLiveRegionSelfOrAncestor)
    }

    @Test
    fun batchRowsAndCancelAreOperableButtons() {
        send = PhotoSend.Batch(PhotoBatch(total = 3, items = listOf(done(1), done(2))))
        showPhoto()

        composeRule.onNodeWithText("やめる").performScrollTo().assert(hasClickAction() and hasRole(Role.Button))
        composeRule.onNode(hasText("1 枚目: 丸 87.3%")).performScrollTo().assert(hasClickAction())
        // 行は 1 つのボタンで, タップすると「1 枚目の結果を開く」と読まれる
        val rowNode = composeRule.onNode(hasText("1 枚目: 丸 87.3%")).fetchSemanticsNode()
        assertEquals(Role.Button, rowNode.config.getOrNull(SemanticsProperties.Role))
        assertEquals("1 枚目の結果を開く", rowNode.config.getOrNull(SemanticsActions.OnClick)?.label)
    }

    // ---- 履歴 ----

    private fun entry(id: String, bundleId: String, bundleName: String, top: String) = PhotoHistoryEntry(
        id = id, problemId = "p1", problemName = "図形の仕分け", bundleId = bundleId, bundleName = bundleName,
        savedAtMillis = 1_764_549_000_000L, classes = listOf(PhotoClass(top, 0.873)), conclusion = null,
    )

    private val history = listOf(
        entry("h1", "b1", "図形の分類", "丸"),
        entry("h2", "b1", "図形の分類", "丸"),
        entry("h3", "b2", "文字", "あ"),
    )

    private var filter by mutableStateOf(PhotoHistoryFilter())

    private fun showHistory() {
        composeRule.setContent {
            MLMobileTheme {
                Column(modifier = androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())) {
                    PhotoHistorySection(
                        history = history,
                        limit = 50,
                        loadThumbnail = { ImageBitmap(8, 8) },
                        onDelete = {},
                        onClear = {},
                        filter = filter,
                        onFilterChange = { filter = it },
                    )
                }
            }
        }
    }

    @Test
    fun historyRowIsOneButtonAndThumbnailIsNotReadInList() {
        showHistory()

        // 行の文は「時刻, 推論パッケージの名前」と読まれる (時刻は端末の時間帯で変わるので, 後ろだけを固定で比べる)
        val rows = composeRule.onAllNodes(hasText("丸 87.3%") and hasClickAction())
        rows.assertCountEquals(2)
        val row = rows.fetchSemanticsNodes()[0]
        assertEquals(Role.Button, row.config.getOrNull(SemanticsProperties.Role))
        assertEquals("結果を開く", row.config.getOrNull(SemanticsActions.OnClick)?.label)
        val spoken = row.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        assertEquals(1, spoken.size)
        assertEquals(true, spoken[0].endsWith("、図形の分類"))
        // 時刻の部分が空でない
        assertEquals(true, spoken[0].removeSuffix("、図形の分類").isNotBlank())
        // 縮小画像は同じ行のテキストと内容が同じなので, 一覧では読まれない
        composeRule.onAllNodes(hasContentDescription("推論した写真", substring = true)).assertCountEquals(0)
    }

    @Test
    fun historyDetailReadsThumbnailAsPredictionSummary() {
        showHistory()

        composeRule.onAllNodes(hasText("あ 87.3%") and hasClickAction())[0].performScrollTo().performClick()

        composeRule.waitUntilCount(hasContentDescription("推論した写真。最も確からしい種類は あ 87.3%。"))
    }

    @Test
    fun filterGroupLabelsAreHeadingsDistinctFromBundleChoice() {
        showHistory()

        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        composeRule.onNodeWithText("履歴の絞り込み: 推論パッケージ").performScrollTo().assert(heading)
        composeRule.onNodeWithText("履歴の絞り込み: 最も確からしい種類").performScrollTo().assert(heading)
    }

    private fun chip(text: String) = composeRule.onNode(hasText(text) and hasClickAction() and hasRole(Role.Checkbox))

    @Test
    fun filterChipsReadSelectedStateAndCountIsAnnouncedOnce() {
        showHistory()

        chip("文字").performScrollTo().assertIsNotSelected()
        chip("図形の分類").assertIsNotSelected()
        // 絞り込む前は, 件数を読み上げない
        assertEquals(emptyList<String>(), composeRule.liveRegionAnnouncements())

        chip("文字").performClick()

        chip("文字").assertIsSelected()
        chip("図形の分類").assertIsNotSelected()
        assertEquals(listOf("3 件のうち 1 件を表示しています。"), composeRule.liveRegionAnnouncements())

        // 選択を解除すると, 件数の文は空になる
        chip("文字").performClick()
        chip("文字").assertIsNotSelected()
        assertEquals(emptyList<String>(), composeRule.liveRegionAnnouncements())
    }
}
