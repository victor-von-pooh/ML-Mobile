package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.hasLiveRegionSelfOrAncestor
import io.github.victor_von_pooh.mlmobile.ui.common.liveRegionAnnouncements
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 学習のタブで, 何がいつ読み上げられるかのテスト.
 * 読み上げられる文は, liveRegion が付いた要素の文で確認する. 期待する文は固定の文字列で書く.
 */
@RunWith(AndroidJUnit4::class)
class TrainingAnnouncementTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val running = TrainingJob(
        job = "j2", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00",
        epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0,
    )
    private val curve = Curve(
        monitor = "valid/loss",
        series = listOf(CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6)))),
    )

    private val state = mutableStateOf(Loadable<List<TrainingJob>>(value = listOf(running)))
    private val stop = mutableStateOf(StopState())
    private val rerun = mutableStateOf(RerunState())

    private fun show() {
        composeRule.setContent {
            MLMobileTheme {
                TrainingContent(
                    state = state.value,
                    problemName = "解約の引き止め",
                    selectedJob = null,
                    curve = Loadable(value = curve),
                    stop = stop.value,
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    rerun = rerun.value,
                )
            }
        }
    }

    @Test
    fun loadingAndProblemAreAnnouncedOnceEach() {
        state.value = Loadable()
        show()
        // 読み込む前は, 読み上げる文が無い
        assertEquals(emptyList<String>(), composeRule.liveRegionAnnouncements())

        state.value = Loadable(loading = true)
        composeRule.waitForIdle()
        assertEquals(listOf("ML-Studio から読み込んでいます…"), composeRule.liveRegionAnnouncements())

        state.value = Loadable(problem = ApiProblem.Unreachable)
        composeRule.waitForIdle()
        val announced = composeRule.liveRegionAnnouncements()
        assertEquals(1, announced.size)
        assertTrue(announced[0].startsWith("ML-Studio に接続できません"))
    }

    @Test
    fun epochProgressIsNotAnnounced() {
        show()
        assertEquals(emptyList<String>(), composeRule.liveRegionAnnouncements())

        // 更新してエポックが進んでも, liveRegion の読み上げには入らない
        state.value = Loadable(value = listOf(running.copy(epoch = EpochProgress(4.0, 20.0))), loadedAtMs = 1_000L)
        composeRule.waitForIdle()

        composeRule.onNode(hasContentDescription("エポック 4 / 20")).assert(!hasLiveRegionSelfOrAncestor)
        assertEquals(emptyList<String>(), composeRule.liveRegionAnnouncements())
    }

    @Test
    fun stateChangeIsAnnouncedOnceWithStateNameOnly() {
        show()
        assertEquals(emptyList<String>(), composeRule.liveRegionAnnouncements())

        state.value = Loadable(value = listOf(running.copy(state = "completed", stateName = "完了", epoch = EpochProgress(20.0, 20.0))))
        composeRule.waitForIdle()

        assertEquals(listOf("完了"), composeRule.liveRegionAnnouncements())
    }

    @Test
    fun stopRequestIsAnnouncedOnceFromAlwaysPresentContainer() {
        show()
        // 停止を要求する前は, liveRegion の読み上げが無い. ボタン自体は liveRegion に含まれない
        composeRule.onNodeWithText("学習を止める").assert(!hasLiveRegionSelfOrAncestor)
        assertEquals(emptyList<String>(), composeRule.liveRegionAnnouncements())

        stop.value = StopState(requestedJob = "j2")
        composeRule.waitForIdle()

        assertEquals(
            listOf("止めるよう要求しました。エポックの区切りで止まります。"),
            composeRule.liveRegionAnnouncements(),
        )
    }

    @Test
    fun rerunStartIsAnnouncedOnceFromAlwaysPresentContainer() {
        state.value = Loadable(value = listOf(running.copy(state = "completed", stateName = "完了", epoch = EpochProgress(20.0, 20.0))))
        show()
        // やり直す前は, liveRegion の読み上げが無い. ボタン自体は liveRegion に含まれない
        composeRule.onNodeWithText("同じ設定でやり直す").assert(!hasLiveRegionSelfOrAncestor)
        assertEquals(emptyList<String>(), composeRule.liveRegionAnnouncements())

        rerun.value = RerunState(startedFrom = "j2")
        composeRule.waitForIdle()

        assertEquals(listOf("新しい学習を開始しました。"), composeRule.liveRegionAnnouncements())
    }
}
