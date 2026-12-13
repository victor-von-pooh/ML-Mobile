package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.RunningState
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsViewModel
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 実行中の学習が有るときだけ, タブの帯の「学習」に点を付けることのテスト. 実行中の学習の有無は決まった値を渡す. */
@RunWith(AndroidJUnit4::class)
class RunningDotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)

    private val running = MutableStateFlow(RunningState.Unknown)

    /** 実行中の学習の有無を読んだ回数. */
    private val checks = AtomicInteger(0)

    private fun show(widthClass: WidthClass) {
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    widthClass = widthClass,
                    runningState = running,
                    onceHints = null,
                    checkRunning = { checks.incrementAndGet() },
                    problemsViewModelFactory = viewModelFactory { initializer { ProblemsViewModel { ApiResult.Ok(emptyList()) } } },
                )
            }
        }
    }

    private fun dots() = composeRule.onAllNodes(hasTestTag(RUNNING_DOT_TAG), useUnmergedTree = true)

    @Test
    fun showsDotOnlyWhileTrainingIsRunningOnBottomBar() {
        show(WidthClass.Compact)
        // 分からないときは付けない (動いていない学習を動いていると見せないため)
        dots().assertCountEquals(0)

        running.value = RunningState.Running
        composeRule.waitForIdle()
        dots().assertCountEquals(1)
        composeRule.onNode(hasTestTag(RUNNING_DOT_TAG), useUnmergedTree = true).assertIsDisplayed()
        // 点は色と形だけなので, タブの名前の読み上げに添える
        composeRule.onNode(hasContentDescription("学習、実行中の学習があります")).assertIsDisplayed()

        running.value = RunningState.Idle
        composeRule.waitForIdle()
        dots().assertCountEquals(0)
        composeRule.onAllNodes(hasContentDescription("実行中の学習があります", substring = true)).assertCountEquals(0)
    }

    @Test
    fun showsDotOnRail() {
        running.value = RunningState.Running
        show(WidthClass.Medium)

        composeRule.onNode(hasTestTag(TAB_RAIL_TAG)).assertIsDisplayed()
        dots().assertCountEquals(1)
    }

    @Test
    fun readsRunningJobsOutsideTrainingTabOnly() {
        show(WidthClass.Compact)
        // 問題のタブを表示したらすぐに読む (学習のタブを開かずに点を新しくするため)
        composeRule.waitUntil(5_000) { checks.get() >= 1 }

        // 学習のタブの中では「実行中の学習」の欄が読むので, ここでは読まない
        composeRule.onNodeWithText("学習").performClick()
        composeRule.waitForIdle()
        val onTraining = checks.get()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
        assertEquals(onTraining, checks.get())

        // 学習のタブから他のタブへ移ると, すぐに読み直す
        composeRule.onNodeWithText("問題").performClick()
        composeRule.waitUntil(5_000) { checks.get() > onTraining }
    }
}
