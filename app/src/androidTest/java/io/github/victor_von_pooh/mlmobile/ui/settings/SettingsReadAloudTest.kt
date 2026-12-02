package io.github.victor_von_pooh.mlmobile.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.QuietHours
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 設定の画面で, スイッチと選択肢が TalkBack にどう読まれるかのテスト. 読み上げの文と役割と状態を, 固定の値で確認する. */
@RunWith(AndroidJUnit4::class)
class SettingsReadAloudTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var state by mutableStateOf(SettingsState(loaded = true))

    private fun show(initial: SettingsState = SettingsState(loaded = true)) {
        state = initial
        composeRule.setContent {
            MLMobileTheme {
                SettingsContent(
                    state = state,
                    versionName = "0.1.0",
                    onNotificationsChange = { state = state.copy(notificationsEnabled = it) },
                    onKindsChange = { _, _ -> },
                    onIntervalSelect = { state = state.copy(checkInterval = it) },
                    onQuietEnabledChange = { state = state.copy(quietHours = state.quietHours.copy(enabled = it)) },
                    onQuietStartChange = {},
                    onQuietEndChange = {},
                    onSwitch = {},
                    onRemove = {},
                    onAddStudio = {},
                    permissionContent = {},
                )
            }
        }
    }

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    @Test
    fun intervalChoicesAreReadAsOneGroupWithSelectedChoice() {
        show()

        // 見出し「確認の間隔」の次に, 4 つのラジオボタンが 1 つのグループとして並ぶ.
        // グループには名前を付けない (付けると「確認の間隔」が 2 回読み上げられる)
        composeRule.onNodeWithText("確認の間隔").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        val radios = composeRule.onAllNodes(hasRole(Role.RadioButton))
        radios.assertCountEquals(4)
        val parents = radios.fetchSemanticsNodes().map { it.parent }
        assertEquals(1, parents.map { it?.id }.distinct().size)
        assertNull(parents[0]?.config?.getOrNull(SemanticsProperties.ContentDescription))

        // 選んでいる選択肢だけが「選択済み」と読まれ, 別の項目を選ぶと「選択済み」がそちらに移る
        composeRule.onNode(hasRole(Role.RadioButton) and hasText("15 分")).assertIsSelected()
        listOf("30 分", "1 時間", "3 時間").forEach {
            composeRule.onNode(hasRole(Role.RadioButton) and hasText(it)).performScrollTo().assertIsNotSelected()
        }
        composeRule.onNode(hasRole(Role.RadioButton) and hasText("1 時間")).performClick()
        composeRule.onNode(hasRole(Role.RadioButton) and hasText("1 時間")).assertIsSelected()
        composeRule.onNode(hasRole(Role.RadioButton) and hasText("15 分")).assertIsNotSelected()
    }

    @Test
    fun everySwitchRowIsReadAsSwitchWithItsState() {
        show()

        // 全体のスイッチ 1 つ, 終わり方ごとの 5 つ, 時間帯の 1 つ
        val switches = composeRule.onAllNodes(hasRole(Role.Switch))
        switches.assertCountEquals(7)
        // 7 つ全てに, オンかオフの状態が付いている
        switches.fetchSemanticsNodes().forEach {
            assertNotNull(it.config.getOrNull(SemanticsProperties.ToggleableState))
        }
        composeRule.onNode(hasRole(Role.Switch) and hasText("学習の終わりを通知で知らせる")).assertIsOn()
    }

    @Test
    fun quietHoursSwitchAndTimeRowsAreReadWithRoles() {
        show(SettingsState(loaded = true, quietHours = QuietHours(enabled = true)))

        composeRule.onNode(hasRole(Role.Switch) and hasText("知らせを出さない時間帯を使う")).performScrollTo().assertIsOn()
        // 時刻の行は, text でなく 1 つのボタンとして読まれる
        composeRule.onNode(hasContentDescription("始まりの時刻, 23 時 0 分. 押して選び直します"))
            .performScrollTo()
            .assert(hasRole(Role.Button))
        composeRule.onNode(hasContentDescription("終わりの時刻, 7 時 0 分. 押して選び直します"))
            .performScrollTo()
            .assert(hasRole(Role.Button))
    }
}
