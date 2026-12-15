package io.github.victor_von_pooh.mlmobile.ui.photo

import io.github.victor_von_pooh.mlmobile.ui.common.DANGER_BUTTON_TAG
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHeldVerdict
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryStore
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.ui.common.SELECTED_CHIP_ICON_TAG
import io.github.victor_von_pooh.mlmobile.ui.main.waitUntilCount
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 写真の履歴の画面のテスト. 本物の ViewModel と本物の保存先 (テスト用の一時のフォルダ) を使い,
 * 推論の後に履歴が 1 件増え, タップすると詳細が開き, 消せることを確認する. 通信だけ決めた応答にする.
 */
@RunWith(AndroidJUnit4::class)
class PhotoHistoryTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var directory: File

    private val prediction = PhotoPrediction(
        id = "r1", bundle = "図形の分類",
        classes = listOf(PhotoClass("丸", 0.873), PhotoClass("四角", 0.127)),
        conclusion = "丸の可能性が高いです",
    )

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        directory = File(context.cacheDir, "photo-history-test-${System.nanoTime()}")
    }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    /** 600x400 の単色の JPEG. 縮小画像にできる中身. */
    private fun sampleJpeg(): ByteArray {
        val bitmap = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun show(store: PhotoHistoryStore = PhotoHistoryStore(directory)): PhotoViewModel {
        val viewModel = PhotoViewModel(
            loadBundles = { ApiResult.Ok(listOf(PhotoBundle("b1", "図形の分類", "image", kindName = "画像"))) },
            upload = { _, _, _ -> ApiResult.Ok(prediction) },
            problemId = "p1",
            history = store,
        )
        composeRule.setContent {
            MLMobileTheme {
                PhotoScreen(viewModel = viewModel, problemName = "図形の仕分け", onOpenConnect = {})
            }
        }
        return viewModel
    }

    /** 推論を 1 回行い, 履歴の行が表示されるまで待つ. */
    private fun inferOnce(viewModel: PhotoViewModel) {
        val jpeg = sampleJpeg()
        composeRule.runOnUiThread { viewModel.submit { PrepareResult.Ready(jpeg) } }
    }

    private fun waitForRows(count: Int) {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTextCount("丸 87.3%") == count
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(hasText(text)).fetchSemanticsNodes().size

    @Test
    fun addsOneHistoryAfterInferenceAndOpensDetail() {
        val viewModel = show()
        composeRule.onNodeWithText("まだ履歴がありません。写真で推論すると、ここに残ります。").performScrollTo().assertIsDisplayed()

        inferOnce(viewModel)
        waitForRows(1)

        // 行は 48dp 以上の高さでタップできる
        composeRule.onNodeWithText("丸 87.3%").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithText("丸 87.3%").performClick()

        // 詳細に縮小画像 (読み上げは結果の要約) と結果の全てが表示される
        // 詳細のダイアログが表示されるのを待つ
        composeRule.waitUntilCount(hasText("履歴の詳細"))
        composeRule.onNodeWithText("履歴の詳細").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasContentDescription("推論した写真。最も確からしい種類は 丸 87.3%。")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasContentDescription("推論した写真。最も確からしい種類は 丸 87.3%。")).assertIsDisplayed()
        composeRule.onNodeWithText("推論パッケージ: 図形の分類").assertIsDisplayed()
        // 結論は直前の推論の結果のカードと詳細のダイアログの 2 か所に表示される
        assertEquals(2, composeRule.onAllNodesWithTextCount("丸の可能性が高いです"))

        composeRule.onNodeWithText("閉じる").performClick()
        composeRule.onNodeWithText("履歴の詳細").assertDoesNotExist()
    }

    @Test
    fun showsHeldVerdictForRedHistoryEntry() {
        val store = PhotoHistoryStore(directory)
        runBlocking {
            store.add(
                PhotoHistoryEntry(
                    id = "", problemId = "p1", problemName = "図形の仕分け", bundleId = "b1", bundleName = "図形の分類",
                    savedAtMillis = 1_000L,
                    heldVerdict = PhotoHeldVerdict("比べる相手を明らかに下回りました。", "20 枚中 3 枚だけ当たりました"),
                ),
                null,
            )
        }
        show(store)

        // 行は種類の代わりに「結論はまだ出していません」を題にする
        composeRule.waitUntilCount(hasText("結論はまだ出していません。"))
        // 行の副題の次の行に判定の見出しも表示する (一括の行と同じ)
        composeRule.onNodeWithText("比べる相手を明らかに下回りました。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("結論はまだ出していません。").performScrollTo().performClick()

        composeRule.waitUntilCount(hasText("履歴の詳細"))
        // 見出しは行と詳細の 2 か所に表示される
        assertEquals(2, composeRule.onAllNodesWithTextCount("比べる相手を明らかに下回りました。"))
        composeRule.onNodeWithText("20 枚中 3 枚だけ当たりました").assertIsDisplayed()
        composeRule.onNodeWithText("確からしさの高い種類").assertDoesNotExist()
        composeRule.onNodeWithText("承知の上で結論を見る").assertDoesNotExist()
    }

    @Test
    fun savedThumbnailIsSmallJpegWithoutExif() {
        val viewModel = show()
        inferOnce(viewModel)
        waitForRows(1)

        val files = directory.listFiles()!!.filter { it.name.endsWith(".jpg") }
        assertEquals(1, files.size)
        val bytes = files.single().readBytes()
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        assertEquals(256, maxOf(options.outWidth, options.outHeight))
        // JPEG の APP1 (EXIF) のマーカー 0xFFE1 を持たない
        val hasExif = (0 until bytes.size - 1).any { bytes[it] == 0xFF.toByte() && bytes[it + 1] == 0xE1.toByte() }
        assertTrue("EXIF を含まない", !hasExif)
    }

    @Test
    fun deletesOneHistoryFromDetail() {
        val viewModel = show()
        inferOnce(viewModel)
        waitForRows(1)

        composeRule.onNodeWithText("丸 87.3%").performScrollTo().performClick()
        // 詳細のダイアログのボタンが表示されるのを待つ
        composeRule.waitUntilCount(hasText("この履歴を消す"))
        composeRule.onNodeWithText("この履歴を消す").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) { composeRule.onAllNodesWithTextCount("丸 87.3%") == 0 }
        composeRule.onNodeWithText("まだ履歴がありません。写真で推論すると、ここに残ります。").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun clearsAllAfterConfirmation() {
        val viewModel = show()
        inferOnce(viewModel)
        waitForRows(1)

        composeRule.onNodeWithText("この問題の履歴を全て消す").performScrollTo().performClick()
        // 確認のダイアログで取り消すと残る
        // 確認のダイアログが表示されるのを待つ
        composeRule.waitUntilCount(hasText("やめる"))
        composeRule.onNodeWithText("やめる").performClick()
        assertEquals(1, composeRule.onAllNodesWithTextCount("丸 87.3%"))

        // 全て消すのは取り消せないので, 画面のボタンもダイアログの実行のボタンも赤のボタン
        composeRule.onNode(hasText("この問題の履歴を全て消す") and hasTestTag(DANGER_BUTTON_TAG)).performScrollTo().performClick()
        // 確認のダイアログが表示されるのを待つ
        composeRule.waitUntilCount(hasText("全て消す"))
        composeRule.onNode(hasText("全て消す") and hasTestTag(DANGER_BUTTON_TAG)).assertIsDisplayed()
        composeRule.onNodeWithText("全て消す").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) { composeRule.onAllNodesWithTextCount("丸 87.3%") == 0 }
        assertTrue(runBlocking { PhotoHistoryStore(directory).observe("p1").first() }.isEmpty())
    }

    @Test
    fun showsHistoryEvenWhileLoadingOrWhenNotConnected() {
        val store = PhotoHistoryStore(directory)
        val entry = kotlinx.coroutines.runBlocking {
            store.add(
                io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry(
                    id = "", problemId = "p1", problemName = "図形の仕分け", bundleId = "b1", bundleName = null,
                    savedAtMillis = 1_000L, classes = prediction.classes, conclusion = null,
                ),
                null,
            )
        }
        val bundles = androidx.compose.runtime.mutableStateOf(
            io.github.victor_von_pooh.mlmobile.ui.common.Loadable<List<PhotoBundle>>(loading = true),
        )
        composeRule.setContent {
            MLMobileTheme {
                PhotoContent(
                    bundles = bundles.value,
                    selectedBundle = null,
                    send = PhotoSend.Idle,
                    problemName = "図形の仕分け",
                    onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
                    history = listOf(entry),
                )
            }
        }

        // 読み込み中でも表示される
        composeRule.onNodeWithText("丸 87.3%").assertIsDisplayed()
        // 読めなかった (未接続) ときも表示される
        composeRule.runOnUiThread {
            bundles.value = io.github.victor_von_pooh.mlmobile.ui.common.Loadable(problem = io.github.victor_von_pooh.mlmobile.data.ApiProblem.NoConnection)
        }
        composeRule.onNodeWithText("丸 87.3%").assertIsDisplayed()
    }

    // ---- 絞り込み ----

    private fun seed(store: PhotoHistoryStore, count: Int, bundleId: String, bundleName: String, top: String, startAt: Long) {
        runBlocking {
            for (i in 0 until count) {
                store.add(
                    PhotoHistoryEntry(
                        id = "", problemId = "p1", problemName = "図形の仕分け", bundleId = bundleId, bundleName = bundleName,
                        savedAtMillis = startAt + i, classes = listOf(PhotoClass(top, 0.873)), conclusion = null,
                    ),
                    null,
                )
            }
        }
    }

    /** パッケージ「図形の分類」の 13 件 (種類は丸) と, パッケージ「文字」の 2 件 (種類はあ) を履歴に入れて画面を表示する. */
    private fun showSeeded() {
        val store = PhotoHistoryStore(directory)
        seed(store, 13, "b1", "図形の分類", "丸", 1_000L)
        seed(store, 2, "b2", "文字", "あ", 5_000L)
        show(store)
        composeRule.waitUntilCount(hasText("あ 87.3%"), count = 2)
    }

    /** 絞り込みのチップ. 履歴の行やパッケージの選び (ラジオボタン) の同じ文字と区別するため, チェックボックスの役割に絞る. */
    private fun chip(text: String) = composeRule.onNode(
        hasText(text) and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox),
    )

    private fun rowCount(text: String) = composeRule.onAllNodesWithTextCount(text)

    /** 選択中のチップのアイコンの数. アイコンはチップの中に入っているので, マージ前のセマンティクスツリー (useUnmergedTree) で数える. */
    private fun selectedIconCount() =
        composeRule.onAllNodes(hasTestTag(SELECTED_CHIP_ICON_TAG), useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun selectedChipsShowCheckIconAndUnselectedChipsDoNot() {
        showSeeded()

        assertEquals(0, selectedIconCount())

        chip("文字").performScrollTo().performClick()
        assertEquals(1, selectedIconCount())

        chip("あ").performScrollTo().performClick()
        assertEquals(2, selectedIconCount())

        chip("文字").performScrollTo().performClick()
        assertEquals(1, selectedIconCount())
    }

    @Test
    fun chipsNarrowListAndShowCount() {
        showSeeded()

        // 最初は何も選ばれていない. 件数の文は表示されない
        chip("図形の分類").performScrollTo().assertIsNotSelected().assertTouchHeightIsEqualTo(48.dp)
        composeRule.onAllNodesWithText("15 件のうち", substring = true).assertCountEquals(0)

        chip("文字").performScrollTo().performClick()
        chip("文字").assertIsSelected()
        composeRule.onNodeWithText("15 件のうち 2 件を表示しています。").assertIsDisplayed()
        assertEquals(2, rowCount("あ 87.3%"))
        assertEquals(0, rowCount("丸 87.3%"))

        // 種類のチップでも絞れる. 組の間は両方に当たるものだけ
        chip("丸").performScrollTo().performClick()
        composeRule.onNodeWithText("条件に合う履歴はありません。").assertExists()
    }

    @Test
    fun moreButtonActsOnFilteredList() {
        showSeeded()

        chip("図形の分類").performScrollTo().performClick()
        composeRule.onNodeWithText("15 件のうち 13 件を表示しています。").assertExists()
        // 絞り込んだ後の 13 件のうち 10 件を表示し, 残りは 3 件
        assertEquals(10, rowCount("丸 87.3%"))
        composeRule.onNodeWithText("もっと見る (残り 3 件)").performScrollTo().performClick()
        composeRule.waitUntilCount(hasText("丸 87.3%"), count = 13)
        composeRule.onAllNodesWithText("もっと見る", substring = true).assertCountEquals(0)
    }

    @Test
    fun clearsFilterWhenNothingMatches() {
        showSeeded()

        chip("文字").performScrollTo().performClick()
        chip("丸").performScrollTo().performClick()
        composeRule.onNodeWithText("条件に合う履歴はありません。").assertExists()
        assertEquals(0, rowCount("あ 87.3%"))

        composeRule.onNodeWithText("絞り込みを外す").performScrollTo().assertHasClickAction().performClick()
        composeRule.onAllNodesWithText("条件に合う履歴はありません。").assertCountEquals(0)
        chip("文字").assertIsNotSelected()
        assertEquals(2, rowCount("あ 87.3%"))
    }

    @Test
    fun clearAllDialogSaysItIgnoresFilterAndClearsEverything() {
        showSeeded()

        chip("文字").performScrollTo().performClick()
        composeRule.onNodeWithText("この問題の履歴を全て消す").performScrollTo().performClick()
        composeRule.waitUntilCount(hasText("絞り込みに関係なく", substring = true))
        composeRule.onNodeWithText("絞り込みに関係なく、この問題の履歴 15 件と、保存した縮小画像を全て消します。元には戻せません。")
            .assertExists()
        composeRule.onNodeWithText("全て消す").performClick()

        composeRule.waitUntilCount(hasText("まだ履歴がありません。写真で推論すると、ここに残ります。"))
        assertTrue(runBlocking { PhotoHistoryStore(directory).observe("p1").first() }.isEmpty())
    }

    private fun entryOf(id: String, bundleId: String, bundleName: String, top: String) = PhotoHistoryEntry(
        id = id, problemId = "p1", problemName = "図形の仕分け", bundleId = bundleId, bundleName = bundleName,
        savedAtMillis = 1_000L, classes = listOf(PhotoClass(top, 0.873)),
    )

    /** 履歴と絞り込みを外から決められる写真の画面を表示する. 絞り込みの今の値は [filterState] で見る. */
    private fun showHoisted(
        history: androidx.compose.runtime.MutableState<List<PhotoHistoryEntry>>,
        filterState: androidx.compose.runtime.MutableState<PhotoHistoryFilter>,
    ) {
        composeRule.setContent {
            MLMobileTheme {
                PhotoContent(
                    bundles = io.github.victor_von_pooh.mlmobile.ui.common.Loadable(loading = true),
                    selectedBundle = null,
                    send = PhotoSend.Idle,
                    problemName = "図形の仕分け",
                    onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
                    history = history.value,
                    historyFilter = PhotoHistoryFilterState(filterState.value) { filterState.value = it },
                )
            }
        }
    }

    @Test
    fun dropsFilterWhenHistoryBecomesEmpty() {
        val a = entryOf("a", "b1", "図形の分類", "丸")
        val b = entryOf("b", "b2", "文字", "あ")
        val history = androidx.compose.runtime.mutableStateOf(listOf(a, b))
        val filter = androidx.compose.runtime.mutableStateOf(PhotoHistoryFilter(bundleIds = setOf("b2")))
        showHoisted(history, filter)
        composeRule.onNodeWithText("2 件のうち 1 件を表示しています。").assertExists()

        // 1 件ずつ消して空になったら, 絞り込みも外れる
        composeRule.runOnUiThread { history.value = listOf(b) }
        composeRule.runOnUiThread { history.value = emptyList() }
        composeRule.waitUntil(timeoutMillis = 5_000) { !filter.value.isActive }
        assertTrue(!filter.value.isActive)
    }

    @Test
    fun dropsSelectionWhoseEntriesWereDeleted() {
        val a = entryOf("a", "b1", "図形の分類", "丸")
        val b = entryOf("b", "b2", "文字", "あ")
        val history = androidx.compose.runtime.mutableStateOf(listOf(a, b))
        val filter = androidx.compose.runtime.mutableStateOf(PhotoHistoryFilter(bundleIds = setOf("b2")))
        showHoisted(history, filter)
        assertEquals(0, composeRule.onAllNodesWithTextCount("丸 87.3%"))

        // 選んだパッケージの履歴を消すと, 選んだ項目が外れ, 残った履歴が表示される
        composeRule.runOnUiThread { history.value = listOf(a) }
        composeRule.waitUntil(timeoutMillis = 5_000) { !filter.value.isActive }
        composeRule.waitUntilCount(hasText("丸 87.3%"))
        composeRule.onAllNodesWithText("履歴の絞り込み: 推論パッケージ").assertCountEquals(0)
    }

    @Test
    fun goesBackToFirstTenWhenFilterChanges() {
        val store = PhotoHistoryStore(directory)
        seed(store, 25, "b1", "図形の分類", "丸", 1_000L)
        seed(store, 3, "b2", "文字", "あ", 5_000L)
        show(store)
        composeRule.waitUntilCount(hasText("あ 87.3%"), count = 3)

        // 新しい 3 件 (あ) と, 丸の 7 件で 10 件. 「もっと見る」で 20 件に増える
        assertEquals(7, rowCount("丸 87.3%"))
        composeRule.onNodeWithText("もっと見る (残り 18 件)").performScrollTo().performClick()
        composeRule.waitUntilCount(hasText("丸 87.3%"), count = 17)

        // 絞り込みを有効にしてから外すと, 先頭の 10 件に戻る
        chip("文字").performScrollTo().performClick()
        chip("文字").performScrollTo().performClick()
        composeRule.waitUntilCount(hasText("丸 87.3%"), count = 7)
    }
}
