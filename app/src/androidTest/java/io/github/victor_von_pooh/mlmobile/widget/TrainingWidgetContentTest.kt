package io.github.victor_von_pooh.mlmobile.widget

import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.testing.unit.assertHasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.hasRunCallbackClickAction
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ウィジェットの中身が, 状態と大きさに合った文とボタンになることを確認する.
 *
 * Glance のテスト用の API で, [WidgetContent] が出す部品の木を直接読む. ホーム画面にウィジェットを置く操作は実機で確認する (docs/DEVICE_CHECK.md).
 * 大きさは dp で渡すだけなので, 画面の広さには左右されない.
 */
@RunWith(AndroidJUnit4::class)
class TrainingWidgetContentTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val regular = DpSize(180.dp, 100.dp)
    private val small = DpSize(110.dp, 40.dp)

    private fun job(others: Int = 0, jobId: String? = null) =
        WidgetState.Job("p1", "解約の引き止め", "running", 12, 20, jobId = jobId, others = others, connection = 77)

    private fun snapshot(state: WidgetState, failure: WidgetFailure? = null, at: Long = 0L) =
        WidgetSnapshot(state, at, failure)

    /** [snapshot] を [size] で描き, [check] で中身を確認する. */
    private fun render(
        snapshot: WidgetSnapshot?,
        size: DpSize,
        connection: Int? = null,
        check: androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest.() -> Unit,
    ) = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(size)
        provideComposable {
            GlanceTheme { WidgetContent(context, widgetText(snapshot), snapshot?.state, connection) }
        }
        check()
    }

    /** 「更新」のボタン. 文では探せない (「更新 9:00」の行にも当たるため) ので, 押すと RefreshAction が動くことで探す. */
    private val refreshButton = hasRunCallbackClickAction<RefreshAction>()

    private fun updatedLine(snapshot: WidgetSnapshot) = widgetText(snapshot).updated.resolve(context)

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
            onNode(refreshButton and hasText("更新")).assertExists()
        }
    }

    @Test
    fun regularBodyOpensTrainingOfThatProblem() {
        val s = snapshot(job())
        val spoken = spokenParts(widgetText(s), WidgetSize.Regular).joinToString(". ") { it.resolve(context) }
        render(s, regular, connection = 77) {
            onNode(hasContentDescription(spoken))
                .assertHasStartActivityClickAction(openTrainingIntent(context, s.state, 77))
        }
    }

    @Test
    fun staleReadKeepsPreviousStatusAndShowsNotice() {
        render(snapshot(job(), WidgetFailure.Unreadable), regular) {
            onNode(hasText("実行中 12 / 20")).assertExists()
            onNode(hasText("最新の様子は読めませんでした")).assertExists()
        }
    }

    @Test
    fun notConnectedShowsNoProblemAndAsksToConnect() {
        render(snapshot(WidgetState.NotConnected), regular) {
            onNode(hasText("ML-Studio につないでいません. アプリでつないでください")).assertExists()
            onNode(hasText("問題: 解約の引き止め")).assertDoesNotExist()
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
        val spoken = spokenParts(widgetText(s), WidgetSize.Small).joinToString(". ") { it.resolve(context) }
        render(s, small, connection = 77) {
            onNode(hasContentDescription(spoken))
                .assertHasStartActivityClickAction(openTrainingIntent(context, s.state, 77))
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
        val s = snapshot(job(jobId = "j2"))
        val spoken = spokenParts(widgetText(s), WidgetSize.Regular).joinToString(". ") { it.resolve(context) }
        render(s, regular) {
            onNode(hasContentDescription(spoken))
                .assertHasStartActivityClickAction(openTrainingIntent(context, s.state))
        }
    }

    @Test
    fun spokenTextReadsEpochWithoutSlashAndTellsWhatPressingDoes() {
        val s = snapshot(job())
        val time = updatedLine(s)
        render(s, regular) {
            onNode(hasContentDescription("問題: 解約の引き止め. 実行中 20 エポック中 12. $time. 学習のタブを開く")).assertExists()
            onNode(hasContentDescription(context.getString(R.string.widget_refresh_spoken))).assertExists()
        }
        render(s, small) {
            onNode(hasContentDescription("問題: 解約の引き止め. 実行中 20 エポック中 12. 学習のタブを開く")).assertExists()
        }
    }
}
