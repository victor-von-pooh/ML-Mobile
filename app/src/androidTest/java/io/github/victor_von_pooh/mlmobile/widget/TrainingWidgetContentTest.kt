package io.github.victor_von_pooh.mlmobile.widget

import io.github.victor_von_pooh.mlmobile.SAMPLE_SCREEN_NAMES
import io.github.victor_von_pooh.mlmobile.ui.common.joinSentences
import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionModifier
import androidx.glance.appwidget.action.StartActivityIntentAction
import androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest
import androidx.glance.appwidget.testing.unit.hasRunCallbackClickAction
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.GlanceNodeMatcher
import androidx.glance.testing.unit.MappedNode
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.MainActivity
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.notification.TrainingNotifier
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ウィジェットの中身が, 状態と大きさに合った文とボタンになることを確認する.
 *
 * Glance のテスト用の API で, [WidgetContent] が作る部品 (Glance のノード) を直接読む. ホーム画面にウィジェットを置く操作は実機で確認する (docs/DEVICE_CHECK.md).
 * 大きさは dp で渡すだけなので, 画面の広さには左右されない.
 */
@RunWith(AndroidJUnit4::class)
class TrainingWidgetContentTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val regular = DpSize(180.dp, 100.dp)
    private val small = DpSize(110.dp, 40.dp)

    private fun job(others: Int = 0, jobId: String? = null) =
        WidgetState.Job("p1", "解約の引き止め", "running", 12, 20, jobId = jobId, others = others, connection = 77, stateName = "実行中")

    private fun snapshot(state: WidgetState, failure: WidgetFailure? = null, at: Long = 0L) =
        WidgetSnapshot(state, at, failure)

    /** [snapshot] を [size] で描き, [check] で中身を確認する. */
    private fun render(
        snapshot: WidgetSnapshot?,
        size: DpSize,
        connection: Int? = null,
        check: GlanceAppWidgetUnitTest.() -> Unit,
    ) = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(size)
        provideComposable {
            GlanceTheme { WidgetContent(context, widgetText(snapshot, SAMPLE_SCREEN_NAMES), snapshot?.state, connection) }
        }
        check()
    }

    /** 「更新」のボタン. 文字で探すと「更新 9:00」の行にも当たるので, タップすると RefreshAction が動く部品として探す. */
    private val refreshButton = hasRunCallbackClickAction<RefreshAction>()

    /**
     * タップすると MainActivity を開く部品. 開く Intent の extras が, 渡した値と全く同じ (無いものは無い) ときだけ当たる.
     * Glance の `assertHasStartActivityClickAction` は extras を比べないので, Intent を取り出して直接読む.
     */
    private fun opensTraining(
        problemId: String? = null,
        problemName: String? = null,
        jobId: String? = null,
        connection: Int? = null,
    ) = GlanceNodeMatcher<MappedNode>("opens MainActivity with problem=$problemId job=$jobId connection=$connection") { node ->
        val action = node.value.emittable.modifier.foldIn<androidx.glance.action.Action?>(null) { found, element ->
            (element as? ActionModifier)?.action ?: found
        }
        val intent = (action as? StartActivityIntentAction)?.intent
        intent != null &&
            intent.component?.className == MainActivity::class.java.name &&
            intent.getStringExtra(TrainingNotifier.EXTRA_PROBLEM_ID) == problemId &&
            intent.getStringExtra(TrainingNotifier.EXTRA_PROBLEM_NAME) == problemName &&
            intent.getStringExtra(TrainingNotifier.EXTRA_JOB) == jobId &&
            (if (connection == null) !intent.hasExtra(TrainingNotifier.EXTRA_CONNECTION)
            else intent.getIntExtra(TrainingNotifier.EXTRA_CONNECTION, 0) == connection)
    }

    private fun updatedLine(snapshot: WidgetSnapshot) = widgetText(snapshot, SAMPLE_SCREEN_NAMES).updated.resolve(context)

    @Test
    fun regularShowsProblemStatusUpdatedTimeAndRefreshButton() {
        val s = snapshot(job())
        render(s, regular) {
            onNode(hasText("問題: 解約の引き止め")).assertExists()
            onNode(hasText("実行中 12 / 20")).assertExists()
            onNode(hasText(updatedLine(s))).assertExists()
            onNode(refreshButton).assertExists()
        }
    }

    @Test
    fun itemsJobShowsCountAndReadsItWithoutSlash() {
        val s = snapshot(WidgetState.Job("p1", "解約の引き止め", "running", null, null, items = 300, itemsTotal = 1200))
        render(s, regular) { onNode(hasText("実行中 300 / 1,200 件")).assertExists() }
        render(s, small) {
            onNode(hasText("実行中 300 / 1,200 件")).assertExists()
            onNode(hasContentDescription("問題: 解約の引き止め。実行中 1,200 件中 300 件。学習のタブを開く")).assertExists()
        }
    }

    @Test
    fun updatedTimeFollowsTheSnapshot() {
        val first = snapshot(job(), at = 0L)
        val later = snapshot(job(), at = 6 * 60 * 60 * 1000L)
        render(later, regular) {
            onNode(hasText(updatedLine(later))).assertExists()
            onNode(hasText(updatedLine(first))).assertDoesNotExist()
        }
    }

    @Test
    fun refreshButtonRunsRefreshActionAndIsLabeledRefresh() {
        render(snapshot(job()), regular) {
            onNode(refreshButton.and(hasText("更新"))).assertExists()
        }
    }

    @Test
    fun regularBodyOpensTrainingOfThatProblem() {
        val s = snapshot(job())
        val spoken = joinSentences(spokenParts(widgetText(s, SAMPLE_SCREEN_NAMES), WidgetSize.Regular).map { it.resolve(context) })
        render(s, regular, connection = 77) {
            onNode(hasContentDescription(spoken).and(opensTraining("p1", "解約の引き止め", connection = 77))).assertExists()
        }
    }

    @Test
    fun staleReadKeepsPreviousStatusAndShowsNotice() {
        render(snapshot(job(), WidgetFailure.Unreadable), regular) {
            onNode(hasText("実行中 12 / 20")).assertExists()
            onNode(hasText("最新の状態は読み込めませんでした。")).assertExists()
        }
    }

    @Test
    fun notConnectedShowsNoProblemAndAsksToConnect() {
        render(snapshot(WidgetState.NotConnected), regular) {
            onNode(hasText("ML-Studio に接続していません。アプリで接続してください。")).assertExists()
            onNode(hasText("問題: 解約の引き止め")).assertDoesNotExist()
            onNode(opensTraining()).assertExists()
        }
    }

    @Test
    fun reconnectedWidgetShowsOnlyTheNewProblem() {
        val renamed = WidgetState.Job("p2", "図形の仕分け", "running", 2, 5)
        render(snapshot(renamed), regular) {
            onNode(hasText("問題: 図形の仕分け")).assertExists()
            onNode(hasText("実行中 2 / 5")).assertExists()
            onNode(hasText("問題: 解約の引き止め")).assertDoesNotExist()
        }
    }

    @Test
    fun smallShowsOnlyOneStatusLineWithoutRefreshButton() {
        render(snapshot(job()), small) {
            onNode(hasText("実行中 12 / 20")).assertExists()
            onNode(refreshButton).assertDoesNotExist()
            onNode(hasText("問題: 解約の引き止め")).assertDoesNotExist()
        }
    }

    @Test
    fun smallBodyOpensTrainingOfThatProblem() {
        val s = snapshot(job())
        val spoken = joinSentences(spokenParts(widgetText(s, SAMPLE_SCREEN_NAMES), WidgetSize.Small).map { it.resolve(context) })
        render(s, small, connection = 77) {
            onNode(hasContentDescription(spoken).and(opensTraining("p1", "解約の引き止め", connection = 77))).assertExists()
        }
    }

    @Test
    fun smallMarksStaleStatus() {
        render(snapshot(job(), WidgetFailure.Unreadable), small) {
            onNode(hasText("実行中 12 / 20 (古い)")).assertExists()
        }
    }

    @Test
    fun backToRegularShowsAllPartsAgain() {
        val s = snapshot(job())
        render(s, small) { onNode(refreshButton).assertDoesNotExist() }
        render(s, regular) {
            onNode(hasText("問題: 解約の引き止め")).assertExists()
            onNode(refreshButton).assertExists()
        }
    }

    @Test
    fun noProblemShowsRunningJobWithItsProblemName() {
        render(snapshot(job(jobId = "j1")), regular) {
            onNode(hasText("問題: 解約の引き止め")).assertExists()
            onNode(hasText("実行中 12 / 20")).assertExists()
        }
    }

    @Test
    fun otherRunningJobsAreShownAsOthersAndDisappearAfterwards() {
        render(snapshot(job(others = 1, jobId = "j2")), regular) {
            onNode(hasText("実行中 12 / 20 (ほか 1 件)")).assertExists()
        }
        render(snapshot(job(others = 0, jobId = "j1")), regular) {
            onNode(hasText("実行中 12 / 20")).assertExists()
            onNode(hasText("実行中 12 / 20 (ほか 1 件)")).assertDoesNotExist()
        }
    }

    @Test
    fun runningJobBodyOpensTheCurveOfThatJob() {
        val s = snapshot(job(jobId = "job-a"))
        val spoken = joinSentences(spokenParts(widgetText(s, SAMPLE_SCREEN_NAMES), WidgetSize.Regular).map { it.resolve(context) })
        render(s, regular) {
            onNode(hasContentDescription(spoken).and(opensTraining("p1", "解約の引き止め", "job-a", 77))).assertExists()
            onNode(opensTraining("p1", "解約の引き止め", "job-b", 77)).assertDoesNotExist()
        }
    }

    @Test
    fun spokenTextReadsEpochWithoutSlashAndTellsWhatPressingDoes() {
        val s = snapshot(job())
        val time = updatedLine(s)
        render(s, regular) {
            onNode(hasContentDescription("問題: 解約の引き止め。実行中 20 エポック中 12。$time。学習のタブを開く")).assertExists()
            onNode(hasContentDescription(context.getString(R.string.widget_refresh_spoken))).assertExists()
        }
        render(s, small) {
            onNode(hasContentDescription("問題: 解約の引き止め。実行中 20 エポック中 12。学習のタブを開く")).assertExists()
        }
    }
}
