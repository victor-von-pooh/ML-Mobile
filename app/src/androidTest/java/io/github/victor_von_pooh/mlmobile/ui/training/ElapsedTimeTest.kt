package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.SnapshotSlot
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 学習タブのカードに表示される時刻と経過時間のテスト. 時計を差し替え, 待たずに時間を進める.
 *
 * ML-Studio のレスポンスも時計に合わせて進める (本物の ML-Studio は, 取得するたびに新しい経過の秒を返すため).
 * 期待する文は固定の値で書く.
 */
@RunWith(AndroidJUnit4::class)
class ElapsedTimeTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** 差し替えた時計 (ミリ秒). 最初に読み込む時刻は 1 秒目. */
    private var nowMs = START_MS

    /** 読み込んだ回数. 時計だけで進んでいることを確認するために数える. */
    private var loads = 0

    /** 最初に読み込んだ時点で, 動き始めて 125 秒たっているジョブ. */
    private val baseRunning = TrainingJob(
        job = "j2", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00",
        // 3 エポック目で残りが出ている (実際に近い値)
        epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0, remainingSec = 1062.0,
    )

    /** ML-Studio のレスポンス. 動いているジョブの経過の秒は, 時計が進んだ分だけ増える. */
    private fun serverRunning() =
        baseRunning.copy(elapsedSec = 125.0 + (nowMs - START_MS) / 1000.0)

    private fun liveViewModel() = TrainingViewModel(
        clock = { nowMs },
        loadJobs = {
            loads++
            ApiResult.Ok(listOf(serverRunning()))
        },
        stopJob = { error("止めない") },
    )

    private val curveFactory = { _: String ->
        viewModelFactory { initializer { CurveViewModel { ApiResult.Ok(Curve()) } } }
    }

    private fun showScreen(viewModel: TrainingViewModel, owner: LifecycleOwner? = null) {
        // 時計は止めておき, 時間はテストから進める
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { Screen(viewModel, owner) }
        settle()
    }

    @Composable
    private fun Screen(viewModel: TrainingViewModel, owner: LifecycleOwner?) {
        val content = @Composable {
            MLMobileTheme {
                TrainingScreen(
                    viewModel = viewModel,
                    problemName = "解約の引き止め",
                    curveViewModelFactory = curveFactory,
                    onOpenConnect = {},
                    clock = { nowMs },
                    // 読み込みの回数を数えて, 経過時間が時計だけで進むことを確認するため, 自動の再読み込みを止める
                    autoRefreshMs = null,
                )
            }
        }
        if (owner == null) content() else CompositionLocalProvider(LocalLifecycleOwner provides owner) { content() }
    }

    /** 読み込みの終わりと再描画を待つ. */
    private fun settle() {
        repeat(5) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    /** 時計を [ms] ミリ秒進め, 画面の時間も同じだけ進める. */
    private fun advance(ms: Long) {
        nowMs += ms
        composeRule.mainClock.advanceTimeBy(ms)
        settle()
    }

    /** 経過時間の行は, カードの数だけある. 1 枚のカードに表示されている経過時間の文だけを確認する. */
    private fun assertElapsed(text: String) {
        composeRule.onAllNodes(hasContentDescription("経過時間 $text")).assertCountEquals(1)
        composeRule.onAllNodes(hasContentDescription("経過時間", substring = true)).assertCountEquals(1)
    }

    @Test
    fun runningCardShowsStartAndElapsedButNotEndOrTaken() {
        showScreen(liveViewModel())

        composeRule.onAllNodes(hasContentDescription("開始時刻 11/30 21:05")).assertCountEquals(1)
        assertElapsed("2 分")
        // エポックの下に進捗バーが表示される (3 / 20 で 15%)
        composeRule.onAllNodes(hasStateDescription("15%")).assertCountEquals(1)
        composeRule.onAllNodes(hasContentDescription("残り時間", substring = true)).assertCountEquals(1)
        composeRule.onAllNodes(hasContentDescription("終了時刻", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasContentDescription("所要時間", substring = true)).assertCountEquals(0)
    }

    @Test
    fun finishedCardShowsStartEndAndTakenButNotElapsed() {
        val finished = TrainingJob(
            job = "j1", state = "completed", stateName = "完了", startedAt = "2026-11-30T21:25:00", finishedAt = "2026-11-30T21:35:00",
            epoch = EpochProgress(10.0, 10.0), elapsedSec = 600.0,
        )
        val viewModel = TrainingViewModel(
            clock = { nowMs }, loadJobs = { ApiResult.Ok(listOf(finished)) }, stopJob = { error("止めない") },
        )
        showScreen(viewModel)

        composeRule.onAllNodes(hasContentDescription("開始時刻 11/30 21:25")).assertCountEquals(1)
        composeRule.onAllNodes(hasContentDescription("終了時刻 11/30 21:35")).assertCountEquals(1)
        composeRule.onAllNodes(hasContentDescription("所要時間 10 分")).assertCountEquals(1)
        composeRule.onAllNodes(hasContentDescription("経過時間", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasContentDescription("残り時間", substring = true)).assertCountEquals(0)
        // 進捗バーは満ちている
        composeRule.onAllNodes(hasStateDescription("100%")).assertCountEquals(1)
        // 終わったジョブは時計が進んでも変わらない
        advance(10 * 60_000L)
        composeRule.onAllNodes(hasContentDescription("所要時間 10 分")).assertCountEquals(1)
    }

    @Test
    fun elapsedAdvancesEveryMinuteWithoutReloading() {
        showScreen(liveViewModel())
        assertElapsed("2 分")
        val loadsAtStart = loads

        // 表示が 2 分から 3 分に変わるのは 179.5 秒 (秒を四捨五入するため). その手前では変わらない
        advance(54_000L)
        assertElapsed("2 分")
        advance(500L)
        assertElapsed("3 分")
        advance(60_000L)
        assertElapsed("4 分")
        advance(60_000L)
        assertElapsed("5 分")
        // プルダウンで再取得していない
        assertEquals(loadsAtStart, loads)
    }

    @Test
    fun snapshotElapsedStaysAtSavedValue() {
        val slot = object : SnapshotSlot<List<TrainingJob>> {
            override suspend fun save(value: List<TrainingJob>) = Unit
            override suspend fun restore() = Snapshot(listOf(baseRunning), "2026-11-30T21:05:00")
        }
        val snapshotViewModel = TrainingViewModel(
            clock = { nowMs },
            loadJobs = { ApiResult.Failed(ApiProblem.Unreachable) },
            stopJob = { error("止めない") },
            openSnapshot = { slot },
        )
        val liveViewModel = liveViewModel()
        var useSnapshot by mutableStateOf(false)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            key(useSnapshot) { Screen(if (useSnapshot) snapshotViewModel else liveViewModel, null) }
        }
        settle()

        // 接続できている間は進む
        advance(54_500L)
        assertElapsed("3 分")

        // ML-Studio に接続できなくなり, 最後に読めた一覧が表示される. 時計が進んでも, 読めた時点の値のまま
        composeRule.runOnIdle { useSnapshot = true }
        settle()
        composeRule.onAllNodes(hasContentDescription("経過時間 2 分")).assertCountEquals(1)
        advance(180_000L)
        composeRule.onAllNodes(hasContentDescription("経過時間 2 分")).assertCountEquals(1)
        composeRule.onAllNodes(hasContentDescription("経過時間", substring = true)).assertCountEquals(1)
    }

    @Test
    fun elapsedNeverGoesBackAfterRestorationOrLeavingTheTab() {
        val viewModel = liveViewModel()
        var visible by mutableStateOf(true)
        val tester = StateRestorationTester(composeRule)
        composeRule.mainClock.autoAdvance = false
        tester.setContent { if (visible) Screen(viewModel, null) }
        settle()
        advance(54_500L + 60_000L)
        assertElapsed("4 分")

        // 横向きにして縦向きへ戻す
        tester.emulateSavedInstanceStateRestore()
        settle()
        assertElapsed("4 分")

        // 他のタブへ移って戻る
        composeRule.runOnIdle { visible = false }
        settle()
        composeRule.onAllNodes(hasContentDescription("経過時間", substring = true)).assertCountEquals(0)
        advance(1_000L)
        composeRule.runOnIdle { visible = true }
        settle()
        assertElapsed("4 分")
        // その後も進む
        advance(60_000L)
        assertElapsed("5 分")
    }

    @Test
    fun elapsedIncludesTimeSpentInBackgroundAfterReturning() {
        val owner = TestLifecycleOwner()
        owner.registry.currentState = Lifecycle.State.RESUMED
        val viewModel = liveViewModel()
        showScreen(viewModel, owner)
        assertElapsed("2 分")

        // ホーム画面へ戻る. 見えない間は時計を止める
        composeRule.runOnIdle { owner.registry.currentState = Lifecycle.State.CREATED }
        settle()
        val loadsInBackground = loads
        advance(120_000L)
        assertElapsed("2 分")

        // アプリへ戻った直後 (再取得する前) から, 動かなかった間の 2 分が加算されている
        composeRule.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        settle()
        assertEquals(loadsInBackground, loads)
        assertElapsed("4 分")

        // 前面に戻って再取得しても, 値は巻き戻らない
        composeRule.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        settle()
        assertElapsed("4 分")
    }

    /** ライフサイクルの状態を手動で変えられる LifecycleOwner. バックグラウンドに回り, フォアグラウンドに戻る動きを起こすために使う. */
    private class TestLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private companion object {
        const val START_MS = 1_000L
    }
}

private fun hasStateDescription(text: String) =
    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)
