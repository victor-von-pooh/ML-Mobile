package io.github.victor_von_pooh.mlmobile.ui.largefont

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** [largeFontReport] が, 崩した部品を崩れとして見つけること (見つけない調べ方では, 画面のテストが何も守らないため). */
@RunWith(AndroidJUnit4::class)
class LargeFontCheckTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun problemsOf(content: @androidx.compose.runtime.Composable () -> Unit): List<String> {
        composeRule.setContent { LargeFont { MLMobileTheme { content() } } }
        return composeRule.largeFontReport().problems
    }

    private fun assertFound(prefix: String, problems: List<String>) =
        assertTrue("「$prefix」が見つかるはず: $problems", problems.any { it.startsWith(prefix) })

    @Test
    fun findsTextCutSideways() {
        assertFound("文が切れている", problemsOf { Text("とても長い一続きの文です", softWrap = false, modifier = Modifier.width(40.dp)) })
    }

    @Test
    fun findsTextCutByFixedHeight() {
        assertFound("文が切れている", problemsOf { Text("高さを固定した文", modifier = Modifier.height(20.dp)) })
    }

    @Test
    fun findsOverlappingTexts() {
        assertFound("文が重なっている", problemsOf { Box { Text("上の文"); Text("下の文") } })
    }

    @Test
    fun findsSmallButton() {
        // Material 3 は小さなボタンの押せる範囲を 48dp に広げるので, その広げる仕組みを切って調べる
        assertFound(
            "押せる大きさが 48dp 未満",
            problemsOf {
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                    Button(onClick = {}, modifier = Modifier.height(30.dp)) { Text("押す") }
                }
            },
        )
    }

    @Test
    fun findsTextWiderThanScreen() {
        assertFound("横にはみ出している", problemsOf { Text("広い文", modifier = Modifier.requiredWidth(3000.dp)) })
    }

    @Test
    fun passesPlainText() {
        assertEquals(emptyList<String>(), problemsOf { Text("収まっている文") })
    }
}
