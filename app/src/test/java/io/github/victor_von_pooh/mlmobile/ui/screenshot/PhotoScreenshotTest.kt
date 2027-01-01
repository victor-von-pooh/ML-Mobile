package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoContent
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoHistoryFilter
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoHistoryFilterBar
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoSend
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 写真のタブの画面を, 明るい表示と暗い表示で撮影するテスト (DEVICE_CHECK から外した, 4 つのタブの暗い表示の確認のうち, 写真のタブの分).
 * 結果が表示された後の画面を撮る. 履歴の時刻は端末のタイムゾーンで変わるため, 履歴は空のままにする. 時刻を描かない絞り込みだけは, 履歴を渡して撮る.
 *
 * 撮影の設定と画像の置き場は `ProblemsScreenshotTest` と同じ. データは `PhotoScreenTest` と同じダミーを渡す.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = Screenshots.QUALIFIERS)
class PhotoScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val bundles = listOf(
        PhotoBundle("b1", "図形の分類", "image", kindName = "画像"),
        PhotoBundle("b2", "学習済みの分類", "ready", kindName = "学習済みのモデル"),
    )
    private val prediction = PhotoPrediction(
        id = "r1", bundle = "図形の分類",
        classes = listOf(PhotoClass("丸", 0.873), PhotoClass("四角", 0.127)),
        conclusion = "丸の可能性が高いです",
    )

    /** 赤の実験から作ったパッケージの結果. 種類と結論の代わりに判定が表示される. */
    private val redPrediction = PhotoPrediction(
        id = "r2", bundle = "図形の分類",
        experimentVerdictJson = Json.parseToJsonElement(
            """{"level": "bad", "reason": "比べる相手を明らかに下回りました。", "text": "20 枚中 3 枚だけ当たりました"}""",
        ),
    )

    private fun capture(name: String, darkTheme: Boolean, result: PhotoPrediction = prediction) =
        Screenshots.capture(composeRule, name, darkTheme) {
            PhotoContent(
                bundles = Loadable(value = bundles),
                selectedBundle = "b1",
                send = PhotoSend.Done(result),
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {},
                onTakePhoto = {}, onPickPhoto = {}, onResend = {},
            )
        }

    @Test
    fun light() = capture("photo_light", darkTheme = false)

    @Test
    fun dark() = capture("photo_dark", darkTheme = true)

    @Test
    fun redLight() = capture("photo_red_light", darkTheme = false, result = redPrediction)

    @Test
    fun redDark() = capture("photo_red_dark", darkTheme = true, result = redPrediction)

    private val history = listOf(
        historyEntry("h1", "b1", "図形の分類", "丸"),
        historyEntry("h2", "b2", "学習済みの分類", "四角"),
    )

    private fun historyEntry(id: String, bundleId: String, bundleName: String, top: String) = PhotoHistoryEntry(
        id = id, problemId = "p1", problemName = "図形の仕分け", bundleId = bundleId, bundleName = bundleName,
        savedAtMillis = 1_000L, classes = listOf(PhotoClass(top, 0.873)), conclusion = null,
    )

    /** 履歴の絞り込みで, パッケージと種類を 1 つずつ選択中にした状態のスクリーンショットを撮る. 選択中のチップにチェックアイコンが付く. */
    private fun captureHistoryFilter(name: String, darkTheme: Boolean) =
        Screenshots.capture(composeRule, name, darkTheme) {
            PhotoHistoryFilterBar(
                history = history,
                shownCount = 1,
                filter = PhotoHistoryFilter(bundleIds = setOf("b1"), classNames = setOf("丸")),
                onFilterChange = {},
            )
        }

    @Test
    fun historyFilterLight() = captureHistoryFilter("photo_history_filter_light", darkTheme = false)

    @Test
    fun historyFilterDark() = captureHistoryFilter("photo_history_filter_dark", darkTheme = true)
}
