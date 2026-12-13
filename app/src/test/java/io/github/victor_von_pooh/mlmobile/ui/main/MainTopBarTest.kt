package io.github.victor_von_pooh.mlmobile.ui.main

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import io.github.victor_von_pooh.mlmobile.data.ConnectionState
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 上の帯 ([MainTopBar]) に, どのタブの画面の名前を入れても, Pixel 8 の縦向き (幅 411dp) で
 * 名前と「ML-Studio との接続」が 1 行に並ぶことを確認する (2 行になると, 上の帯が画面の頭を取るため).
 * ボタンの中の接続の状態は, 語の長い「再接続が必要」と「接続できない」で測る.
 * 名前は見出しとして読み上げ, ボタンは何のボタンかと接続の状態を続けて読む.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "ja-w411dp-h891dp-port-notnight-xxhdpi")
class MainTopBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun check(tab: MainTab, connection: ConnectionState = ConnectionState.NeedsConnect) {
        val title = ApplicationProvider.getApplicationContext<Application>().getString(tab.title)
        composeRule.setContent {
            MLMobileTheme { MainTopBar(title = title, useRail = false, onOpenConnect = {}, onOpenSettings = {}, connection = connection) }
        }
        val name = composeRule.onNodeWithText(title)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .getUnclippedBoundsInRoot()
        val connect = composeRule.onNodeWithTag(CONNECTION_BUTTON_TAG).getUnclippedBoundsInRoot()
        // 1 行なら, ボタンは名前と同じ行 (64dp の行) の中にある. 下の行へ回すと 64dp より下に来る
        assertTrue("${tab.name} の題で「ML-Studio との接続」が下の行へ回った", connect.top < name.bottom)
        assertTrue("${tab.name} の題で上の帯が 1 行に収まらない", connect.bottom <= 64.dp)
    }

    @Test
    fun problemsTitleFitsOneLine() = check(MainTab.Problems)

    @Test
    fun problemsTitleFitsOneLineWhenUnreachable() = check(MainTab.Problems, ConnectionState.Unreachable)

    @Test
    fun connectButtonReadsConnectionState() {
        composeRule.setContent {
            MLMobileTheme {
                MainTopBar(title = "問題の一覧と進捗", useRail = false, onOpenConnect = {}, onOpenSettings = {}, connection = ConnectionState.Connected)
            }
        }
        composeRule.onNodeWithContentDescription("ML-Studio との接続: 接続中").assertHasClickAction()
    }

    @Test
    fun trainingTitleFitsOneLine() = check(MainTab.Training)

    @Test
    fun resultsTitleFitsOneLine() = check(MainTab.Results)

    @Test
    fun photoTitleFitsOneLine() = check(MainTab.Photo)
}
