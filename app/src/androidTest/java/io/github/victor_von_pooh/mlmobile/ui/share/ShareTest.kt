package io.github.victor_von_pooh.mlmobile.ui.share

import io.github.victor_von_pooh.mlmobile.SAMPLE_SCREEN_NAMES
import android.content.Intent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.results.ResultDetailContent
import io.github.victor_von_pooh.mlmobile.ui.results.resultShareTextOf
import io.github.victor_von_pooh.mlmobile.NamedTheme
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 共有の操作のテスト. 共有シートは開かず, 渡された文と Intent の形を確認する. */
@RunWith(AndroidJUnit4::class)
class ShareTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val shared = mutableListOf<String>()

    private val red = InferenceResult(
        id = "secret-id-1", bundle = "赤のパッケージ", kind = "ready", kindName = "学習済みのモデル", createdAt = "2026-12-01T09:30:00",
        brief = Brief(decided = "決めた赤", verdict = "unreliable", reason = "当てにならない", next = "次の赤"),
        experimentVerdictJson = buildJsonObject {
            put("level", "bad")
            put("reason", "比べる相手を明らかに下回りました。")
        },
    )

    @Test
    fun shareIntentIsPlainTextSend() {
        val intent = shareIntent("こんにちは")
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("text/plain", intent.type)
        assertEquals("こんにちは", intent.getStringExtra(Intent.EXTRA_TEXT))
        // 写真や URL は付けない
        assertNull(intent.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM))
    }

    @Test
    fun detailShareButtonSendsTextAndWithholdsRedBriefUntilAcknowledged() {
        composeRule.setContent {
            var acknowledged by remember { mutableStateOf(false) }
            CompositionLocalProvider(LocalTextSharer provides TextSharer { shared += it }) {
                NamedTheme {
                    ResultDetailContent(
                        state = Loadable(value = listOf(red)),
                        resultId = red.id,
                        problemName = "解約の引き止め",
                        acknowledged = acknowledged,
                        onAcknowledge = { acknowledged = true },
                        onBack = {},
                    )
                }
            }
        }
        // 共有は「詳しく」の中
        composeRule.onNodeWithText("詳しく").performScrollTo().performClick()
        // 読み上げの名前とタップできる大きさ
        val button = composeRule.onNodeWithContentDescription("12/1 09:30 の結果を共有する")
        button.performScrollTo().assertHasClickAction().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        button.performClick()
        assertEquals(1, shared.size)
        // 先頭の行は画面と同じ題. パッケージの名前は入れない
        assertTrue(shared[0].startsWith("12/1 09:30 の結果\n"))
        assertFalse(shared[0].contains("赤のパッケージ"))
        assertTrue(shared[0].contains("学習の評価: 下回る。比べる相手を明らかに下回りました"))
        assertTrue(shared[0].contains("要約 (決めたこと、この結果、次にすること) は、学習の評価が比べる相手を明らかに下回ったため省いています。"))
        assertFalse(shared[0].contains("決めた赤"))
        assertFalse(shared[0].contains("secret-id-1"))

        composeRule.onNodeWithText("承知の上で結論を見る").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("12/1 09:30 の結果を共有する").performScrollTo().performClick()
        assertEquals(2, shared.size)
        assertTrue(shared[1].contains("決めたこと: 決めた赤"))
        assertTrue(shared[1].contains("この結果: 当てにならない"))
        assertFalse(shared[1].contains("省いています"))
    }

    @Test
    fun resultTextUsesRealStrings() {
        val text = resultShareTextOf(context, red, "12/1 09:30 の結果", "解約の引き止め", "p1", acknowledged = false, names = SAMPLE_SCREEN_NAMES)
        assertEquals(
            "12/1 09:30 の結果\n問題: 解約の引き止め\n種類: 学習済みのモデル\n推論した時刻: 2026/12/1 09:30\n" +
                "学習の評価: 下回る。比べる相手を明らかに下回りました。\n" +
                "要約 (決めたこと、この結果、次にすること) は、学習の評価が比べる相手を明らかに下回ったため省いています。",
            text,
        )
    }

    @Test
    fun resultTextOmitsProblemIdUsedAsName() {
        val text = resultShareTextOf(context, red, "12/1 09:30 の結果", "p-secret", "p-secret", acknowledged = true, names = SAMPLE_SCREEN_NAMES)
        assertTrue(text.contains("問題: -"))
        assertFalse(text.contains("p-secret"))
    }

    @Test
    fun chooserSharerDoesNotCrashWithoutReceivers() {
        // 共有を受ける側が無い環境でも落ちない (ChooserSharer の ActivityNotFoundException の扱い)
        composeRule.setContent {
            NamedTheme { ShareButton(bundleName = null, textProvider = { "本文" }) }
        }
        composeRule.onNodeWithContentDescription("推論の結果を共有する").assertHasClickAction()
    }

    @Test
    fun photoTextUsesRealStrings() {
        val text = photoShareText(
            context.words(), "学習済みの分類", "図形の仕分け", "12/1 09:30",
            listOf(PhotoClass("丸", 0.873)), "これは丸です",
        )
        assertEquals(
            "写真の推論の結果: 学習済みの分類\n問題: 図形の仕分け\n推論した時刻: 12/1 09:30\n確からしさの高い種類:\n丸 87.3%\n結論: これは丸です",
            text,
        )
    }
}
