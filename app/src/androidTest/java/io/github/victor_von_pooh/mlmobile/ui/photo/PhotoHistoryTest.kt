package io.github.victor_von_pooh.mlmobile.ui.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryStore
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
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
 * 推論の後に履歴が 1 件増え, 押すと詳細が開き, 消せることを確かめる. 通信だけ決めた答えにする.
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
            loadBundles = { ApiResult.Ok(listOf(PhotoBundle("b1", "図形の分類", "image"))) },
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

    /** 推論を 1 回行い, 履歴の行が出るまで待つ. */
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
        composeRule.onNodeWithText("まだ履歴がありません. 写真で推論すると, ここに残ります").performScrollTo().assertIsDisplayed()

        inferOnce(viewModel)
        waitForRows(1)

        // 行は 48dp 以上の高さで押せる
        composeRule.onNodeWithText("丸 87.3%").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithText("丸 87.3%").performClick()

        // 詳細に縮小画像 (読み上げは結果の要約) と結果の全てが出る
        // 詳細の窓が出るのを待つ
        composeRule.waitUntilCount(hasText("履歴の詳細"))
        composeRule.onNodeWithText("履歴の詳細").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasContentDescription("推論した写真. 最も確からしい種類は 丸 87.3%")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasContentDescription("推論した写真. 最も確からしい種類は 丸 87.3%")).assertIsDisplayed()
        composeRule.onNodeWithText("推論の一式: 図形の分類").assertIsDisplayed()
        // 結論は直前の推論の結果の札と詳細の窓の 2 か所に出る
        assertEquals(2, composeRule.onAllNodesWithTextCount("丸の可能性が高いです"))

        composeRule.onNodeWithText("閉じる").performClick()
        composeRule.onNodeWithText("履歴の詳細").assertDoesNotExist()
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
        // JPEG の APP1 (EXIF) の印 0xFFE1 を持たない
        val hasExif = (0 until bytes.size - 1).any { bytes[it] == 0xFF.toByte() && bytes[it + 1] == 0xE1.toByte() }
        assertTrue("EXIF を含まない", !hasExif)
    }

    @Test
    fun deletesOneHistoryFromDetail() {
        val viewModel = show()
        inferOnce(viewModel)
        waitForRows(1)

        composeRule.onNodeWithText("丸 87.3%").performScrollTo().performClick()
        // 詳細の窓のボタンが出るのを待つ
        composeRule.waitUntilCount(hasText("この履歴を消す"))
        composeRule.onNodeWithText("この履歴を消す").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) { composeRule.onAllNodesWithTextCount("丸 87.3%") == 0 }
        composeRule.onNodeWithText("まだ履歴がありません. 写真で推論すると, ここに残ります").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun clearsAllAfterConfirmation() {
        val viewModel = show()
        inferOnce(viewModel)
        waitForRows(1)

        composeRule.onNodeWithText("この問題の履歴を全て消す").performScrollTo().performClick()
        // 確認の窓で取り消すと残る
        // 確認の窓が出るのを待つ
        composeRule.waitUntilCount(hasText("やめる"))
        composeRule.onNodeWithText("やめる").performClick()
        assertEquals(1, composeRule.onAllNodesWithTextCount("丸 87.3%"))

        composeRule.onNodeWithText("この問題の履歴を全て消す").performScrollTo().performClick()
        // 確認の窓が出るのを待つ
        composeRule.waitUntilCount(hasText("全て消す"))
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

        // 読み込み中でも出る
        composeRule.onNodeWithText("丸 87.3%").assertIsDisplayed()
        // 読めなかった (未接続) ときも出る
        composeRule.runOnUiThread {
            bundles.value = io.github.victor_von_pooh.mlmobile.ui.common.Loadable(problem = io.github.victor_von_pooh.mlmobile.data.ApiProblem.NoConnection)
        }
        composeRule.onNodeWithText("丸 87.3%").assertIsDisplayed()
    }
}
