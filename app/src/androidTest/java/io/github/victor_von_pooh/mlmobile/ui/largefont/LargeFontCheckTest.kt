package io.github.victor_von_pooh.mlmobile.ui.largefont

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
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
    fun findsRightToLeftTextCutSideways() {
        // アラビア文字の文は右から左へ書くので, はみ出しは左側に起きる
        assertFound(
            "文が切れている",
            problemsOf {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Text("هذه جملة عربية طويلة جدا لا تلتف", softWrap = false, modifier = Modifier.width(40.dp))
                }
            },
        )
    }

    @Test
    fun findsTextCutBySemanticsBoxInScrollableColumn() {
        // スクロールする列の中で, semantics を持つ小さな Box が文を切っている. 列がスクロールしても Box の中の文は見えるようにならない
        assertFound(
            "親に切られている",
            problemsOf {
                Column(Modifier.height(300.dp).verticalScroll(rememberScrollState())) {
                    Box(Modifier.height(20.dp).clipToBounds().semantics { }) {
                        Text("小さな Box に切られる大きな文", modifier = Modifier.requiredHeight(80.dp))
                    }
                    repeat(3) { Text("列の文 $it") }
                }
            },
        )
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
    fun judgesTouchTargetSize() {
        // 密度 2 のとき 48dp は 96px. 高さか幅のどちらかが足りなければ小さいと判定する
        assertTrue(isTouchTargetTooSmall(widthPx = 200f, heightPx = 60f, density = 2f))
        assertTrue(isTouchTargetTooSmall(widthPx = 60f, heightPx = 200f, density = 2f))
        assertEquals(false, isTouchTargetTooSmall(widthPx = 96f, heightPx = 96f, density = 2f))
    }

    @Test
    fun findsTextWiderThanScreen() {
        assertFound("横にはみ出している", problemsOf { Text("広い文", modifier = Modifier.requiredWidth(3000.dp)) })
    }

    @Test
    fun findsTextCutByParent() {
        assertFound(
            "親に切られている",
            problemsOf {
                Box(Modifier.height(20.dp).clipToBounds()) { Text("親に切られる大きな文", modifier = Modifier.requiredHeight(80.dp)) }
            },
        )
    }

    @Test
    fun passesTextInsideScrollableParent() {
        val problems = problemsOf {
            Column(Modifier.height(60.dp).verticalScroll(rememberScrollState())) {
                repeat(10) { Text("スクロールする列の文 $it") }
            }
        }
        assertTrue("切られているマークは表示されない: $problems", problems.none { it.startsWith("親に切られている") })
    }

    @Test
    fun passesWrappingText() {
        // 折り返す文は, コンテナが一番長い行の幅に縮んでも切れていない (didOverflowWidth の誤検出が起きないこと)
        assertEquals(emptyList<String>(), problemsOf { Text("長い文を折り返して何行かで出します".repeat(3), modifier = Modifier.width(200.dp)) })
    }

    @Test
    fun excludesEllipsizedText() {
        assertEquals(
            emptyList<String>(),
            problemsOf {
                Text("長い文を 1 行に省略して表示します. ".repeat(5), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(200.dp))
            },
        )
    }

    @Test
    fun passesPlainText() {
        assertEquals(emptyList<String>(), problemsOf { Text("収まっている文") })
    }
}
