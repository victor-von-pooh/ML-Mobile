package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoContent
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoSend
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 写真のタブの画面を, 明るい表示と暗い表示で撮影するテスト (DEVICE_CHECK から外した, 4 つのタブの暗い表示の確認のうち, 写真のタブの分).
 * 結果が出た後の画面を撮る. 履歴の時刻は端末のタイムゾーンで変わるため, 履歴は空のままにする.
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
        PhotoBundle("b1", "図形の分類", "image"),
        PhotoBundle("b2", "既製の分類", "ready"),
    )
    private val prediction = PhotoPrediction(
        id = "r1", bundle = "図形の分類",
        classes = listOf(PhotoClass("丸", 0.873), PhotoClass("四角", 0.127)),
        conclusion = "丸の可能性が高いです",
    )

    private fun capture(name: String, darkTheme: Boolean) =
        Screenshots.capture(composeRule, name, darkTheme) {
            PhotoContent(
                bundles = Loadable(value = bundles),
                selectedBundle = "b1",
                send = PhotoSend.Done(prediction),
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {},
                onTakePhoto = {}, onPickPhoto = {}, onResend = {},
            )
        }

    @Test
    fun light() = capture("photo_light", darkTheme = false)

    @Test
    fun dark() = capture("photo_dark", darkTheme = true)
}
