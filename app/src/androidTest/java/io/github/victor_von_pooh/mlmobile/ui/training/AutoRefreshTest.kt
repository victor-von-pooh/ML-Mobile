package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.RunningJobs
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.notificationPermissionRule
import io.github.victor_von_pooh.mlmobile.ui.main.MainScreen
import io.github.victor_von_pooh.mlmobile.ui.main.MainViewModel
import io.github.victor_von_pooh.mlmobile.ui.main.WidthClass
import io.github.victor_von_pooh.mlmobile.ui.main.waitUntilCount
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith

/**
 * 動いている学習がある間に, 学習のタブが自動で再読み込みすることを確認する.
 * Mac で学習が終わったら, スワイプしなくてもカードが「完了」に変わり, 実行中の学習の欄から消えること.
 * 時計は止めておき, テストから進める (30 秒を待たないため).
 */
@RunWith(AndroidJUnit4::class)
class AutoRefreshTest {
    /** 通知を許可しておく. 未許可だと学習のタブの先頭に権限の案内が出て, 確認したい表示が画面の外に押し出されることがある. */
    @get:Rule(order = 0)
    val permission: TestRule = notificationPermissionRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val running = TrainingJob("job-r", "running", epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0)
    private val completed = running.copy(state = "completed", epoch = EpochProgress(20.0, 20.0), finishedAt = "2026-12-05T12:59:42")

    /** Mac で学習が終わったか. 真にすると, 次の読み込みから終わった状態を返す. */
    @Volatile
    private var finished = false

    /** ジョブの一覧を読んだ回数. */
    @Volatile
    private var loads = 0

    /** 実行中の学習の欄を読んだ回数. */
    @Volatile
    private var runningLoads = 0

    private fun trainingViewModel() = TrainingViewModel(
        clock = { 0L },
        loadJobs = {
            loads++
            ApiResult.Ok(listOf(if (finished) completed else running))
        },
        stopJob = { error("止めない") },
    )

    private fun runningViewModel() = RunningJobsViewModel(
        loadRunning = {
            runningLoads++
            ApiResult.Ok(RunningJobs(if (finished) emptyList() else listOf(RunningJob("p1", "解約の引き止め", running))))
        },
        clock = { 0L },
    )

    /** 実行中の学習の欄のカード. タップできるので, 見出しの問題の名前と区別できる. */
    private val sectionCard = hasText("解約の引き止め", substring = true) and hasClickAction()

    /** 曲線を読んだ回数. */
    @Volatile
    private var curveLoads = 0

    /** Mac で学習が終わった後に曲線を読んだ回数 (最後のエポックの点まで入った曲線を読んだ回数). */
    @Volatile
    private var curveLoadsAfterFinish = 0

    private val curveFactory = { _: String ->
        viewModelFactory {
            initializer {
                CurveViewModel {
                    curveLoads++
                    if (finished) curveLoadsAfterFinish++
                    ApiResult.Ok(Curve())
                }
            }
        }
    }

    private fun showScreen(
        viewModel: TrainingViewModel,
        runningJobs: RunningJobsViewModel? = null,
        owner: LifecycleOwner? = null,
    ) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val content = @Composable {
                MLMobileTheme {
                    TrainingScreen(
                        viewModel = viewModel,
                        problemName = "解約の引き止め",
                        curveViewModelFactory = curveFactory,
                        onOpenConnect = {},
                        runningJobs = runningJobs,
                        clock = { 0L },
                    )
                }
            }
            if (owner == null) content() else CompositionLocalProvider(LocalLifecycleOwner provides owner) { content() }
        }
        settle()
    }

    /** 読み込みの終わりと再描画を待つ. */
    private fun settle() {
        repeat(5) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    private fun advance(ms: Long) {
        composeRule.mainClock.advanceTimeBy(ms)
        settle()
    }

    /**
     * 状態の名前が [name] のカードの数を確認する. 状態の名前はカードの読み上げの最初の文.
     * タップできる欄だけを数える (状態が変わったときに読み上げる, 見えない小さなノードを数えないため).
     */
    private fun assertState(name: String, count: Int) {
        composeRule.onAllNodes(hasContentDescription(name) and hasClickAction()).assertCountEquals(count)
    }

    @Test
    fun runningCardTurnsCompletedWithoutSwipe() {
        showScreen(trainingViewModel())
        assertState("実行中", 1)
        val loadsAtStart = loads

        // Mac で学習が終わる. 30 秒たつ前は読み直さない
        finished = true
        advance(AUTO_REFRESH_MS - 1_000L)
        assertEquals(loadsAtStart, loads)
        assertState("実行中", 1)

        // 30 秒たつと読み直し, カードが「完了」に変わる
        advance(1_000L)
        assertState("完了", 1)
        assertState("実行中", 0)
        // 状態が変わったことを読み上げで伝える
        composeRule.onAllNodes(hasContentDescription("完了") and SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
            .assertCountEquals(1)

        // 動いている学習が無くなったので, それ以上は読み直さない
        val loadsAfterFinish = loads
        advance(AUTO_REFRESH_MS * 3)
        assertEquals(loadsAfterFinish, loads)
    }

    @Test
    fun runningSectionDropsFinishedJobWithoutSwipe() {
        showScreen(trainingViewModel(), runningViewModel())
        composeRule.onAllNodes(sectionCard).assertCountEquals(1)
        composeRule.onAllNodes(hasText("実行中の学習はありません。")).assertCountEquals(0)

        finished = true
        advance(AUTO_REFRESH_MS)

        // 上の欄も一覧も, 終わった状態に変わる
        composeRule.onAllNodes(sectionCard).assertCountEquals(0)
        composeRule.onAllNodes(hasText("実行中の学習はありません。")).assertCountEquals(1)
        assertState("完了", 1)
    }

    @Test
    fun keepsRefreshingWhileJobRuns() {
        showScreen(trainingViewModel(), runningViewModel())
        val loadsAtStart = loads
        val runningLoadsAtStart = runningLoads

        advance(AUTO_REFRESH_MS)
        advance(AUTO_REFRESH_MS)

        // 動いている間は, 30 秒ごとに一覧と欄の両方を読み直す
        assertEquals(loadsAtStart + 2, loads)
        assertEquals(runningLoadsAtStart + 2, runningLoads)
        assertState("実行中", 2)
    }

    @Test
    fun doesNotRefreshWhileNotVisible() {
        val owner = TestLifecycleOwner()
        owner.registry.currentState = Lifecycle.State.RESUMED
        showScreen(trainingViewModel(), owner = owner)

        // ホーム画面へ戻る. 見えない間は読み直さない
        composeRule.runOnIdle { owner.registry.currentState = Lifecycle.State.CREATED }
        settle()
        val loadsInBackground = loads
        advance(AUTO_REFRESH_MS * 3)
        assertEquals(loadsInBackground, loads)

        // 見えるようになると, また 30 秒ごとに読み直す
        composeRule.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        settle()
        advance(AUTO_REFRESH_MS)
        assertEquals(loadsInBackground + 1, loads)
    }

    @Test
    fun stopsAfterLoadFails() {
        var fail = false
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = {
                loads++
                if (fail) ApiResult.Failed(ApiProblem.NotFound) else ApiResult.Ok(listOf(running))
            },
            stopJob = { error("止めない") },
        )
        showScreen(viewModel)

        // ML-Studio から読めなくなる. 1 回は読み直して失敗し, その後は止まる (前に読めた一覧は残る)
        fail = true
        advance(AUTO_REFRESH_MS)
        val loadsAfterFailure = loads
        advance(AUTO_REFRESH_MS * 3)
        assertEquals(loadsAfterFailure, loads)
        assertState("実行中", 1)
    }

    @Test
    fun resumesAfterSwipeReadsAgain() {
        var fail = false
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = {
                loads++
                if (fail) ApiResult.Failed(ApiProblem.NotFound) else ApiResult.Ok(listOf(running))
            },
            stopJob = { error("止めない") },
        )
        showScreen(viewModel)
        fail = true
        advance(AUTO_REFRESH_MS)
        val loadsAfterFailure = loads
        advance(AUTO_REFRESH_MS * 2)
        assertEquals(loadsAfterFailure, loads)

        // ML-Studio から読めるようになり, スワイプで読み直す. 読めたので, また 30 秒ごとに読み直す
        fail = false
        composeRule.runOnIdle { viewModel.refresh() }
        settle()
        val loadsAfterSwipe = loads
        assertEquals(loadsAfterFailure + 1, loadsAfterSwipe)
        advance(AUTO_REFRESH_MS)
        assertEquals(loadsAfterSwipe + 1, loads)
    }

    @Test
    fun curveReadsOnceMoreAfterJobFinishes() {
        val viewModel = trainingViewModel()
        viewModel.select("job-r")
        showScreen(viewModel)
        val curveLoadsAtStart = curveLoads

        // 動いている間は, 一覧と一緒に曲線も読み直す
        advance(AUTO_REFRESH_MS)
        assertEquals(curveLoadsAtStart + 1, curveLoads)

        // Mac で学習が終わる. 一覧と同じ回に読んだ曲線は終わる直前のものかもしれないので, 終わったと分かった後にもう 1 回読む.
        // 一覧が先に読めた場合は, その回の曲線は読まず, 終わったと分かった後の 1 回だけになる. どちらでも, 終わった後の曲線を読んでいる
        finished = true
        advance(AUTO_REFRESH_MS)
        assertState("完了", 1)
        assertTrue(curveLoadsAfterFinish >= 1)

        // 終わった後は読み直さない
        val curveLoadsAfterFinishAtEnd = curveLoads
        advance(AUTO_REFRESH_MS * 3)
        assertEquals(curveLoadsAfterFinishAtEnd, curveLoads)
    }

    @Test
    fun runningSectionRefreshesWithoutSelectedProblem() {
        val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)
        val runningJobs = runningViewModel()
        // 問題を選んでいない状態から始める. 作るのは setContent の外にする (Compose の中で ViewModel を作らないため)
        val mainViewModel = MainViewModel(SavedStateHandle())
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    mainViewModel = mainViewModel,
                    runningJobsViewModelFactory = viewModelFactory { initializer { runningJobs } },
                    curveViewModelFactory = curveFactory,
                )
            }
        }
        composeRule.onNodeWithText("学習").performClick()
        composeRule.waitUntilCount(sectionCard)

        // 時計を止めてから Mac で学習が終わり, 30 秒たつと欄から消える
        composeRule.mainClock.autoAdvance = false
        finished = true
        advance(AUTO_REFRESH_MS)
        composeRule.onAllNodes(hasText("実行中の学習はありません。")).assertCountEquals(1)
    }

    /** ライフサイクルの状態を手動で変えられる LifecycleOwner. バックグラウンドに回り, フォアグラウンドに戻る動きを起こすために使う. */
    private class TestLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }
}
