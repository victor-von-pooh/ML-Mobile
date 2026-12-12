package io.github.victor_von_pooh.mlmobile.ui.settings

import io.github.victor_von_pooh.mlmobile.ui.common.DANGER_BUTTON_TAG
import androidx.compose.ui.test.hasTestTag
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.NotificationKinds
import io.github.victor_von_pooh.mlmobile.data.QuietHours
import io.github.victor_von_pooh.mlmobile.data.SavedStudio
import io.github.victor_von_pooh.mlmobile.ui.main.waitUntilCount
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 設定の中身を, 保存や WorkManager に頼らずに確認する (値を受けて描き, 操作を関数で返すだけの部品のため). */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val switched = mutableListOf<String>()
    private val removed = mutableListOf<String>()
    private var addTapped = 0
    private var state by mutableStateOf(SettingsState(loaded = true))

    private fun show(initial: SettingsState = SettingsState(loaded = true), withPermissionCard: Boolean = false, versionName: String? = "0.1.0") {
        state = initial
        composeRule.setContent {
            MLMobileTheme {
                SettingsContent(
                    state = state,
                    versionName = versionName,
                    // タップしたら画面の状態に反映する (本物の ViewModel が保存して流す動きの代わり)
                    onNotificationsChange = { state = state.copy(notificationsEnabled = it) },
                    onKindsChange = { kind, on ->
                        val k = state.kinds
                        state = state.copy(
                            kinds = when (kind) {
                                NotificationKind.Completed -> k.copy(completed = on)
                                NotificationKind.Stopped -> k.copy(stopped = on)
                                NotificationKind.Failed -> k.copy(failed = on)
                                NotificationKind.Warning -> k.copy(warning = on)
                                NotificationKind.Results -> k.copy(results = on)
                            },
                        )
                    },
                    onIntervalSelect = { state = state.copy(checkInterval = it) },
                    onQuietEnabledChange = { state = state.copy(quietHours = state.quietHours.copy(enabled = it)) },
                    onQuietStartChange = { state = state.copy(quietHours = state.quietHours.copy(startMinute = it)) },
                    onQuietEndChange = { state = state.copy(quietHours = state.quietHours.copy(endMinute = it)) },
                    onSwitch = { switched += it },
                    onRemove = { removed += it },
                    onAddStudio = { addTapped++ },
                    permissionContent = { if (withPermissionCard) Text("通知の許可の案内") },
                )
            }
        }
    }

    /** 「学習の終わりを通知する」の行. 終わり方ごとのスイッチも Role.Switch なので, 文でも絞る. */
    private val masterSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and
        hasText("学習の終わりを通知する")

    private val home = SavedStudio("https://home.example.ts.net:8765", "家の Mac", active = true)
    private val lab = SavedStudio("https://lab.example.ts.net:8765", "研究室の Mac", active = false)
    private val connected = SettingsState(loaded = true, studios = listOf(home))
    private val two = SettingsState(loaded = true, studios = listOf(home, lab))

    @Test
    fun switchTogglesFromWholeRowAndReadsState() {
        show()
        val row = composeRule.onNode(
            masterSwitch,
        )

        // 読み上げで状態が分かる (Role.Switch と on/off の状態を持つ)
        row.assertIsOn()
        // 行の文字をタップしても切り替わる (スイッチだけでなく行全体がタップできる)
        composeRule.onNodeWithText("学習の終わりを通知する").performClick()
        row.assertIsOff()
        composeRule.onNodeWithText("学習の終わりを通知する").performClick()
        row.assertIsOn()
    }

    @Test
    fun switchRowIsAtLeast48dpTall() {
        show()

        composeRule.onNode(masterSwitch)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun permissionGuideShowsOnlyWhileNotificationsAreOn() {
        show(withPermissionCard = true)
        composeRule.onNodeWithText("通知の許可の案内").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("学習の終わりを通知する").performClick()

        composeRule.onNodeWithText("通知の許可の案内").assertDoesNotExist()
    }

    @Test
    fun intervalChoicesAreListedAndSelectable() {
        show()

        // 初めは 15 分が選ばれている
        composeRule.onNodeWithText("15 分").assertIsSelected()
        listOf("15 分", "30 分", "1 時間", "3 時間").forEach { composeRule.onNodeWithText(it).performScrollTo().assertIsDisplayed() }

        composeRule.onNodeWithText("1 時間").performClick()

        composeRule.onNodeWithText("1 時間").assertIsSelected()
        assertEquals(CheckInterval.Hour1, state.checkInterval)
    }

    @Test
    fun showsStudioNameUrlAndVersion() {
        show(connected)

        composeRule.onNodeWithText("家の Mac").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("https://home.example.ts.net:8765").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("今使っています").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("0.1.0").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun listsAllStudiosAndOnlyOthersCanBeSwitchedTo() {
        show(two)

        composeRule.onNodeWithText("家の Mac").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("研究室の Mac").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("https://lab.example.ts.net:8765").performScrollTo().assertIsDisplayed()
        // 切り替えは今使っていない 1 件だけ. 削除は両方に表示される
        composeRule.onAllNodesWithText("切り替える").assertCountEquals(1)
        composeRule.onAllNodesWithText("削除").assertCountEquals(2)
    }

    @Test
    fun switchAsksFirstThenSwitches() {
        show(two)

        composeRule.onNodeWithText("切り替える").performScrollTo().performClick()
        // 確認のダイアログが先に表示され, まだ切り替えていない
        composeRule.onNodeWithText("ML-Studio を切り替えますか").assertIsDisplayed()
        composeRule.onNodeWithText("「研究室の Mac」に切り替えると、写真の履歴と選んでいる問題は消えます。").assertIsDisplayed()
        assertEquals(emptyList<String>(), switched)

        composeRule.onNode(hasText("切り替える") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()

        assertEquals(listOf(lab.url), switched)
    }

    @Test
    fun cancelingTheSwitchDialogDoesNotSwitch() {
        show(two)

        composeRule.onNodeWithText("切り替える").performScrollTo().performClick()
        composeRule.onNodeWithText("やめる").performClick()

        assertEquals(emptyList<String>(), switched)
    }

    @Test
    fun buttonsAreDisabledWhileBusy() {
        show(two.copy(busy = true))

        composeRule.onNodeWithText("切り替える").assertIsNotEnabled()
        composeRule.onNodeWithText("新しい ML-Studio を追加").assertIsNotEnabled()
    }

    @Test
    fun unnamedStudioShowsAnExplanationInsteadOfDash() {
        show(SettingsState(loaded = true, studios = listOf(SavedStudio("https://x.example.ts.net:8765", null, active = true))))

        composeRule.onNodeWithText("名前を読めていません").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun removeAsksFirstThenRemoves() {
        show(two)

        // 削除は取り消せないので, 画面のボタンもダイアログの実行のボタンも赤のボタン
        composeRule.onNode(hasContentDescription("研究室の Mac を削除") and hasTestTag(DANGER_BUTTON_TAG)).performScrollTo().performClick()
        // 確認のダイアログが先に表示され, まだ消していない
        composeRule.onNodeWithText("この ML-Studio を削除しますか").assertIsDisplayed()
        assertEquals(emptyList<String>(), removed)
        composeRule.onNode(hasText("削除する") and hasTestTag(DANGER_BUTTON_TAG)).assertIsDisplayed()
        composeRule.onNode(hasText("やめる") and hasTestTag(DANGER_BUTTON_TAG)).assertDoesNotExist()

        composeRule.onNode(hasText("削除する") and hasClickAction()).performClick()

        assertEquals(listOf(lab.url), removed)
        composeRule.onNodeWithText("この ML-Studio を削除しますか").assertDoesNotExist()
    }

    @Test
    fun cancelingTheRemoveDialogKeepsEverything() {
        show(two)

        composeRule.onNode(hasContentDescription("研究室の Mac を削除")).performScrollTo().performClick()
        composeRule.onNodeWithText("やめる").performClick()

        assertEquals(emptyList<String>(), removed)
        composeRule.onNodeWithText("この ML-Studio を削除しますか").assertDoesNotExist()
    }

    @Test
    fun addButtonOpensTheScanFlowWhileThereIsRoom() {
        show(connected)

        composeRule.onNodeWithText("新しい ML-Studio を追加").performScrollTo().performClick()

        assertEquals(1, addTapped)
    }

    @Test
    fun addButtonIsReplacedByNoteWhenFull() {
        val full = SettingsState(
            loaded = true,
            studios = List(5) { SavedStudio("https://s$it.example.ts.net:8765", "Mac $it", active = it == 0) },
        )
        show(full)

        composeRule.onNodeWithText("新しい ML-Studio を追加").assertDoesNotExist()
        composeRule.onNodeWithText("保存できるのは 5 件までです", substring = true).assertExists()
    }

    @Test
    fun switchProblemIsShown() {
        show(two.copy(switchProblem = SwitchProblem.Temporary))

        composeRule.onNodeWithText("保存した接続情報を今は読み込めません", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun withoutStudiosShowsNoteAndNoSwitchOrRemove() {
        show()

        composeRule.onNodeWithText("接続している ML-Studio はありません。").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("削除").assertCountEquals(0)
    }

    @Test
    fun missingNameAndVersionAreSpokenAsNone() {
        show(SettingsState(loaded = true, studios = listOf(SavedStudio("https://x.example.ts.net:8765", null, active = true))), versionName = null)

        // 「-」は記号として読まれるので, 読み上げは「なし」にする
        composeRule.onNode(hasContentDescription("バージョン なし")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun showsNothingUntilLoaded() {
        show(SettingsState(loaded = false))

        composeRule.onNodeWithText("学習の終わりを通知する").assertDoesNotExist()
        composeRule.onNodeWithText("接続している ML-Studio はありません。").assertDoesNotExist()
    }

    @Test
    fun kindSwitchesToggleIndependentlyAndReadState() {
        show()
        for (label in listOf("完了した学習を通知する", "中断した学習を通知する", "失敗した学習を通知する", "学習の警告を通知する", "新しい結果を通知する")) {
            // 既定は全てオン. タップできる大きさ (48dp 以上) で, 読み上げに Role.Switch の状態が付く
            composeRule.onNode(hasText(label) and hasClickAction()).performScrollTo().assertIsOn().assertHeightIsAtLeast(48.dp)
        }

        composeRule.onNode(hasText("中断した学習を通知する") and hasClickAction()).performClick()

        composeRule.onNode(hasText("中断した学習を通知する") and hasClickAction()).assertIsOff()
        composeRule.onNode(hasText("完了した学習を通知する") and hasClickAction()).assertIsOn()
        composeRule.onNode(hasText("失敗した学習を通知する") and hasClickAction()).assertIsOn()
        composeRule.onNode(hasText("学習の警告を通知する") and hasClickAction()).assertIsOn()
        composeRule.onNode(hasText("新しい結果を通知する") and hasClickAction()).performScrollTo().assertIsOn()
    }

    @Test
    fun resultsKindSwitchTurnsOffAndOnWithoutChangingOthers() {
        show()

        composeRule.onNode(hasText("新しい結果を通知する") and hasClickAction()).performScrollTo().performClick()

        composeRule.onNode(hasText("新しい結果を通知する") and hasClickAction()).performScrollTo().assertIsOff()
        composeRule.onNode(hasText("学習の警告を通知する") and hasClickAction()).assertIsOn()
        composeRule.onNode(hasText("完了した学習を通知する") and hasClickAction()).assertIsOn()

        composeRule.onNode(hasText("新しい結果を通知する") and hasClickAction()).performScrollTo().performClick()

        composeRule.onNode(hasText("新しい結果を通知する") and hasClickAction()).performScrollTo().assertIsOn()
    }

    @Test
    fun kindSwitchesAreIndentedMoreThanMasterSwitch() {
        show()

        // 行の左端ではなく文字の左端で比べる
        val master = composeRule.onNodeWithText("学習の終わりを通知する", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        for (label in listOf("完了した学習を通知する", "中断した学習を通知する", "失敗した学習を通知する", "学習の警告を通知する", "新しい結果を通知する")) {
            val kind = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
            assertTrue("$label は全体のスイッチより右にずれている", kind > master)
        }
        // どれか 1 つでもオンなら, 電池の補足は表示されない
        composeRule.onAllNodesWithText("全ての種類をオフにすると通知は表示されませんが", substring = true).assertCountEquals(0)
    }

    @Test
    fun kindSwitchesAreDisabledWhileNotificationsAreOff() {
        show(SettingsState(loaded = true, notificationsEnabled = false, kinds = NotificationKinds(completed = false)))

        for (label in listOf("完了した学習を通知する", "中断した学習を通知する", "失敗した学習を通知する", "学習の警告を通知する", "新しい結果を通知する")) {
            composeRule.onNode(hasText(label) and hasClickAction()).performScrollTo().assertIsNotEnabled()
        }
        // 全体をオフにしても, 保存した値は変わらない
        composeRule.onNode(hasText("完了した学習を通知する") and hasClickAction()).assertIsOff()
        composeRule.onNode(hasText("中断した学習を通知する") and hasClickAction()).assertIsOn()
    }

    @Test
    fun allKindsOffShowsBatteryNoteOnlyThen() {
        show(SettingsState(loaded = true, kinds = NotificationKinds(false, false, false, false, false)))
        composeRule.onNodeWithText("全ての種類をオフにすると通知は表示されませんが", substring = true).performScrollTo().assertIsDisplayed()

        composeRule.onNode(hasText("新しい結果を通知する") and hasClickAction()).performScrollTo().performClick()

        composeRule.onAllNodesWithText("全ての種類をオフにすると通知は表示されませんが", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("通知する種類を選びます", substring = true).performScrollTo().assertIsDisplayed()
    }

    private val quietSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and
        hasText("通知しない時間帯を使う")

    @Test
    fun quietHoursAreOffByDefaultAndHideTimes() {
        show()

        composeRule.onNode(quietSwitch).performScrollTo().assertIsOff()
        composeRule.onAllNodesWithText("開始時刻").assertCountEquals(0)
    }

    @Test
    fun turningOnQuietHoursShowsTimesAndReadsThemAloud() {
        show()
        composeRule.onNode(quietSwitch).performScrollTo().performClick()

        composeRule.onNode(quietSwitch).assertIsOn()
        // 「23:00」でなく「23 時 0 分」と読まれ, タップできる部品と分かる
        composeRule.onNode(hasContentDescription("開始時刻、23 時 0 分。タップして選び直します。") and hasClickAction()).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasContentDescription("終了時刻、7 時 0 分。タップして選び直します。") and hasClickAction()).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("23:00 から 7:00 までは通知しません。").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pickingStartTimeOpensTimePickerAndSavesChoice() {
        show(SettingsState(loaded = true, quietHours = QuietHours(enabled = true, startMinute = 23 * 60, endMinute = 7 * 60)))

        composeRule.onNode(hasContentDescription("開始時刻、23 時 0 分。タップして選び直します。")).performScrollTo().performClick()

        // ダイアログは非同期で表示されるので, 表示されるまで待つ
        val decide = hasText("OK") and hasClickAction() and hasAnyAncestor(isDialog())
        composeRule.waitUntilCount(decide)
        composeRule.onNode(hasText("開始時刻を選ぶ") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(decide).performClick()

        // 何も変えずに「OK」をタップすると, 同じ時刻のまま. ダイアログは閉じる
        composeRule.waitUntilCount(decide, count = 0)
        composeRule.onNode(hasContentDescription("開始時刻、23 時 0 分。タップして選び直します。")).assertIsDisplayed()
    }

    @Test
    fun timePickerCanSwitchToNumberInputAndBack() {
        show(SettingsState(loaded = true, quietHours = QuietHours(enabled = true)))
        composeRule.onNode(hasContentDescription("開始時刻、23 時 0 分。タップして選び直します。")).performScrollTo().performClick()

        val toInput = hasText("数字で入力する") and hasClickAction() and hasAnyAncestor(isDialog())
        composeRule.waitUntilCount(toInput)
        composeRule.onNode(toInput).assertHeightIsAtLeast(48.dp).performClick()

        val toDial = hasText("時計で選ぶ") and hasClickAction() and hasAnyAncestor(isDialog())
        composeRule.waitUntilCount(toDial)
        composeRule.onNode(toDial).performClick()
        composeRule.waitUntilCount(toInput)
    }

    @Test
    fun openTimePickerAndPartialInputSurviveRecreation() {
        val restoration = StateRestorationTester(composeRule)
        state = SettingsState(loaded = true, quietHours = QuietHours(enabled = true))
        restoration.setContent {
            MLMobileTheme {
                SettingsContent(
                    state = state,
                    versionName = "0.1.0",
                    onNotificationsChange = {},
                    onKindsChange = { _, _ -> },
                    onIntervalSelect = {},
                    onSwitch = {},
                    onRemove = {},
                    onAddStudio = {},
                )
            }
        }
        composeRule.onNode(hasContentDescription("開始時刻、23 時 0 分。タップして選び直します。")).performScrollTo().performClick()
        val toDial = hasText("時計で選ぶ") and hasClickAction() and hasAnyAncestor(isDialog())
        composeRule.waitUntilCount(hasText("数字で入力する") and hasClickAction() and hasAnyAncestor(isDialog()))
        composeRule.onNode(hasText("数字で入力する") and hasAnyAncestor(isDialog())).performClick()
        composeRule.waitUntilCount(toDial)
        // 選びかけの時刻: 時の欄を 5 に替える
        val fields = hasSetTextAction() and hasAnyAncestor(isDialog())
        composeRule.onAllNodes(fields).onFirst().performTextReplacement("5")

        // 画面の回転と同じに, 状態を保存して作り直す
        restoration.emulateSavedInstanceStateRestore()

        composeRule.waitUntilCount(toDial)
        composeRule.onNode(hasText("開始時刻を選ぶ") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onAllNodes(fields).onFirst().assertTextContains("5", substring = true)
        // ダイアログの外の行の時刻は, 「OK」をタップするまで変わらない
        composeRule.onNode(hasContentDescription("開始時刻、23 時 0 分。タップして選び直します。")).assertExists()
    }

    @Test
    fun cancelingTimePickerKeepsTime() {
        show(SettingsState(loaded = true, quietHours = QuietHours(enabled = true, startMinute = 22 * 60, endMinute = 6 * 60)))

        composeRule.onNode(hasContentDescription("終了時刻、6 時 0 分。タップして選び直します。")).performScrollTo().performClick()
        val cancel = hasText("やめる") and hasClickAction() and hasAnyAncestor(isDialog())
        composeRule.waitUntilCount(cancel)
        composeRule.onNode(cancel).performClick()

        composeRule.waitUntilCount(cancel, count = 0)
        composeRule.onNodeWithText("22:00 から 6:00 までは通知しません。").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pickedTimeChangesRowAndRangeText() {
        show(SettingsState(loaded = true, quietHours = QuietHours(enabled = true, startMinute = 23 * 60, endMinute = 7 * 60)))
        composeRule.onNode(hasContentDescription("開始時刻、23 時 0 分。タップして選び直します。")).performScrollTo().performClick()
        composeRule.waitUntilCount(hasText("数字で入力する") and hasClickAction() and hasAnyAncestor(isDialog()))
        composeRule.onNode(hasText("数字で入力する") and hasAnyAncestor(isDialog())).performClick()
        val fields = hasSetTextAction() and hasAnyAncestor(isDialog())
        composeRule.waitUntilCount(fields, count = 2)

        // ダイアログの 1 つ目の入力欄が時, 2 つ目が分
        composeRule.onAllNodes(fields)[0].performTextReplacement("22")
        composeRule.onAllNodes(fields)[1].performTextReplacement("30")
        val decide = hasText("OK") and hasClickAction() and hasAnyAncestor(isDialog())
        composeRule.onNode(decide).performClick()

        composeRule.waitUntilCount(decide, count = 0)
        composeRule.onNode(hasContentDescription("開始時刻、22 時 30 分。タップして選び直します。")).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("22:30 から 7:00 までは通知しません。").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun turningOffQuietHoursHidesTimeRows() {
        show(SettingsState(loaded = true, quietHours = QuietHours(enabled = true)))
        composeRule.onNode(quietSwitch).performScrollTo().assertIsOn()
        // オンのときは見つかることを先に確認する (でないと, 下の「0 件」が何も確認していないことになる)
        composeRule.onAllNodes(hasContentDescription("開始時刻", substring = true)).assertCountEquals(1)
        composeRule.onNode(hasContentDescription("開始時刻、23 時 0 分。タップして選び直します。")).performScrollTo().assertIsDisplayed()

        composeRule.onNode(quietSwitch).performClick()

        composeRule.onNode(quietSwitch).assertIsOff()
        composeRule.onAllNodes(hasContentDescription("開始時刻", substring = true)).assertCountEquals(0)
        composeRule.onAllNodesWithText("までは通知しません", substring = true).assertCountEquals(0)
    }

    @Test
    fun sameStartAndEndShowsNoteInsteadOfRange() {
        show(SettingsState(loaded = true, quietHours = QuietHours(enabled = true, startMinute = 8 * 60, endMinute = 8 * 60)))

        composeRule.onNodeWithText("開始時刻と終了時刻が同じときは", substring = true).performScrollTo().assertIsDisplayed()
    }
}
