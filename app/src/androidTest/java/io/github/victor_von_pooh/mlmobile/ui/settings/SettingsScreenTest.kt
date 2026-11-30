package io.github.victor_von_pooh.mlmobile.ui.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 設定の中身を, 保存や WorkManager に頼らずに確認する (値を受けて描き, 操作を関数で返すだけの部品のため). */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var disconnected = 0
    private var state by mutableStateOf(SettingsState(loaded = true))

    private fun show(initial: SettingsState = SettingsState(loaded = true), withPermissionCard: Boolean = false, versionName: String? = "0.1.0") {
        state = initial
        composeRule.setContent {
            MLMobileTheme {
                SettingsContent(
                    state = state,
                    versionName = versionName,
                    // 押したら画面の様子に反映する (本物の ViewModel が保存して流す動きの代わり)
                    onNotificationsChange = { state = state.copy(notificationsEnabled = it) },
                    onIntervalSelect = { state = state.copy(checkInterval = it) },
                    onDisconnect = { disconnected++ },
                    permissionContent = { if (withPermissionCard) Text("通知の許可の案内") },
                )
            }
        }
    }

    private val connected = SettingsState(
        loaded = true,
        connection = Connection("https://mac.example.ts.net:8765", "token"),
        studioName = "ML-Studio",
    )

    @Test
    fun switchTogglesFromWholeRowAndReadsState() {
        show()
        val row = composeRule.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch),
        )

        // 読み上げで状態が分かる (Role.Switch と on/off の状態を持つ)
        row.assertIsOn()
        // 行の文字を押しても切り替わる (スイッチだけでなく行全体が押せる)
        composeRule.onNodeWithText("学習の終わりを通知で知らせる").performClick()
        row.assertIsOff()
        composeRule.onNodeWithText("学習の終わりを通知で知らせる").performClick()
        row.assertIsOn()
    }

    @Test
    fun switchRowIsAtLeast48dpTall() {
        show()

        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun permissionGuideShowsOnlyWhileNotificationsAreOn() {
        show(withPermissionCard = true)
        composeRule.onNodeWithText("通知の許可の案内").assertIsDisplayed()

        composeRule.onNodeWithText("学習の終わりを通知で知らせる").performClick()

        composeRule.onNodeWithText("通知の許可の案内").assertDoesNotExist()
    }

    @Test
    fun intervalChoicesAreListedAndSelectable() {
        show()

        // 初めは 15 分が選ばれている
        composeRule.onNodeWithText("15 分").assertIsSelected()
        listOf("15 分", "30 分", "1 時間", "3 時間").forEach { composeRule.onNodeWithText(it).assertIsDisplayed() }

        composeRule.onNodeWithText("1 時間").performClick()

        composeRule.onNodeWithText("1 時間").assertIsSelected()
        assertEquals(CheckInterval.Hour1, state.checkInterval)
    }

    @Test
    fun showsStudioNameUrlAndVersion() {
        show(connected)

        composeRule.onNodeWithText("ML-Studio", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("https://mac.example.ts.net:8765").assertIsDisplayed()
        composeRule.onNodeWithText("0.1.0").assertIsDisplayed()
    }

    @Test
    fun withoutConnectionShowsNoteAndNoDisconnectButton() {
        show()

        composeRule.onNodeWithText("つないでいる ML-Studio はありません").assertIsDisplayed()
        composeRule.onNodeWithText("接続を解除する").assertDoesNotExist()
    }

    @Test
    fun disconnectAsksFirstThenDisconnects() {
        show(connected)

        composeRule.onNodeWithText("接続を解除する").performClick()
        // 確認の窓が先に出て, まだ解除していない
        composeRule.onNodeWithText("接続を解除しますか").assertIsDisplayed()
        assertEquals(0, disconnected)

        composeRule.onNode(hasText("解除する") and hasClickAction()).performClick()

        assertEquals(1, disconnected)
        composeRule.onNodeWithText("接続を解除しますか").assertDoesNotExist()
    }

    @Test
    fun cancelingTheDialogKeepsConnection() {
        show(connected)

        composeRule.onNodeWithText("接続を解除する").performClick()
        composeRule.onNodeWithText("やめる").performClick()

        assertEquals(0, disconnected)
        composeRule.onNodeWithText("接続を解除しますか").assertDoesNotExist()
    }

    @Test
    fun missingNameAndVersionAreSpokenAsNone() {
        show(connected.copy(studioName = null), versionName = null)

        // 「-」は記号として読まれるので, 読み上げは「なし」にする
        composeRule.onNode(hasContentDescription("ML-Studio の名前 なし")).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("版 なし")).assertIsDisplayed()
    }

    @Test
    fun showsNothingUntilLoaded() {
        show(SettingsState(loaded = false))

        composeRule.onNodeWithText("学習の終わりを通知で知らせる").assertDoesNotExist()
        composeRule.onNodeWithText("つないでいる ML-Studio はありません").assertDoesNotExist()
    }
}
