package io.github.victor_von_pooh.mlmobile.notification

import io.github.victor_von_pooh.mlmobile.testing.SAMPLE_SCREEN_NAMES
import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.FinalLoss
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.data.TrainingWarning
import io.github.victor_von_pooh.mlmobile.data.isFinished
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 通知の文の振り分けと, 通知をタップしたときの要求の作り方・渡し方を確認する. */
class TrainingNotificationTest {
    @Test
    fun titleForEachFinishedState() {
        assertEquals(R.string.notification_training_completed, finishedTitle(JobState.Completed))
        assertEquals(R.string.notification_training_stopped, finishedTitle(JobState.Stopped))
        assertEquals(R.string.notification_training_failed, finishedTitle(JobState.Failed))
    }

    @Test
    fun warningTitleUsesTheSameTextAsTheScreen() {
        assertEquals("loss が NaN か無限大になりました。", warningTitle(TrainingWarning.LossNotFinite, SAMPLE_SCREEN_NAMES))
        assertEquals("loss が下がっていません。", warningTitle(TrainingWarning.LossStalled, SAMPLE_SCREEN_NAMES))
        assertNull(warningTitle(TrainingWarning.None, SAMPLE_SCREEN_NAMES))
        // 名前の表を返さない古い ML-Studio では値のまま
        assertEquals("loss_stalled", warningTitle(TrainingWarning.LossStalled, ScreenNames.EMPTY))
    }

    @Test
    fun lossLineDependsOnSeries() {
        assertEquals("検証用の loss", lossSeriesName(FinalLoss(true, 0.1, 3.0), SAMPLE_SCREEN_NAMES))
        assertEquals("学習用の loss", lossSeriesName(FinalLoss(false, 0.1, 3.0), SAMPLE_SCREEN_NAMES))
        // 名前の表を返さない古い ML-Studio では系列の値のまま
        assertEquals("valid/loss", lossSeriesName(FinalLoss(true, 0.1, 3.0), ScreenNames.EMPTY))
    }

    @Test
    fun bodyCombinesProblemAndLossInAllFourCases() {
        assertEquals(
            NotificationBody("問題: A / 検証用の loss 0.123 (10 エポック目)", "問題: A\n検証用の loss 0.123 (10 エポック目)"),
            notificationBody("問題: A", "検証用の loss 0.123 (10 エポック目)"),
        )
        assertEquals(NotificationBody("問題: A", null), notificationBody("問題: A", null))
        assertEquals(NotificationBody("検証用の loss 0.123 (10 エポック目)", null), notificationBody(null, "検証用の loss 0.123 (10 エポック目)"))
        assertEquals(NotificationBody(null, null), notificationBody(null, null))
    }

    @Test
    fun noTitleForUnfinishedStates() {
        for (state in listOf(JobState.Running, JobState.Finishing, JobState.Unknown)) {
            assertNull(finishedTitle(state))
            assertFalse(state.isFinished)
        }
        // タイトルのある状態と, 通知する状態は同じ
        for (state in JobState.entries) assertEquals(state.isFinished, finishedTitle(state) != null)
        assertTrue(JobState.Completed.isFinished)
    }

    @Test
    fun requestKeepsValidIdAndTrimmedName() {
        assertEquals(
            TrainingOpenRequest("a1b2c3d4e5f6", "解約の引き止め"),
            trainingOpenRequestOf("a1b2c3d4e5f6", "  解約の引き止め "),
        )
        assertEquals(TrainingOpenRequest("a1b2c3d4e5f6", null), trainingOpenRequestOf("a1b2c3d4e5f6", null))
        assertEquals(TrainingOpenRequest("a1b2c3d4e5f6", null), trainingOpenRequestOf("a1b2c3d4e5f6", "   "))
        // 長すぎる名前は 80 字で切り詰める
        assertEquals(80, trainingOpenRequestOf("a1", "あ".repeat(500))!!.problemName!!.length)
    }

    @Test
    fun requestKeepsValidJobId() {
        assertEquals(
            TrainingOpenRequest("a1b2c3d4e5f6", "解約の引き止め", "20261201-0001"),
            trainingOpenRequestOf("a1b2c3d4e5f6", "解約の引き止め", "20261201-0001"),
        )
    }

    @Test
    fun requestWithoutJobIdOpensOnlyTab() {
        // 前のバージョンの通知はジョブの識別子を持たない. 問題だけの要求になる
        assertEquals(TrainingOpenRequest("a1", "名前", null), trainingOpenRequestOf("a1", "名前"))
        assertNull(trainingOpenRequestOf("a1", "名前", null)!!.jobId)
    }

    @Test
    fun requestDropsBadJobIdButKeepsProblem() {
        for (job in listOf("", "../etc", "a/b", "a b", "a?b", "%2e", "あ", "x".repeat(129))) {
            assertEquals("job=$job", TrainingOpenRequest("a1", "名前", null), trainingOpenRequestOf("a1", "名前", job))
        }
        // 問題の識別子が合わなければ, ジョブが合っていても要求を作らない
        assertNull(trainingOpenRequestOf("../x", "名前", "job-a"))
    }

    @Test
    fun requestKeepsValidResultIdAndDropsBadOne() {
        assertEquals(
            TrainingOpenRequest("a1", "名前", resultId = "r-20261201"),
            trainingOpenRequestOf("a1", "名前", resultId = "r-20261201"),
        )
        for (result in listOf("", "../etc", "a/b", "a b", "a?b", "あ", "x".repeat(129))) {
            assertNull("result=$result", trainingOpenRequestOf("a1", "名前", resultId = result)!!.resultId)
        }
    }

    @Test
    fun requestRejectsBadIds() {
        for (id in listOf(null, "", "../etc", "a/b", "a b", "a?b", "あ", "x".repeat(129))) {
            assertNull("id=$id", trainingOpenRequestOf(id, "名前"))
        }
    }

    @Test
    fun requestsAreHeldUntilConsumed() = runTest {
        val requests = TrainingOpenRequests()
        assertNull(requests.request.value)

        val first = TrainingOpenRequest("p1", "A")
        requests.post(first)
        assertEquals(first, requests.request.value)

        // 受けたら空になる
        requests.consume(first)
        assertNull(requests.request.value)

        // 受ける前に別の要求が来ていたら, 古い要求を受けても新しい要求は残る
        val second = TrainingOpenRequest("p2", null)
        requests.post(first)
        requests.post(second)
        requests.consume(first)
        assertEquals(second, requests.request.value)
    }

    @Test
    fun requestOfOtherConnectionIsNotForCurrentOne() {
        val request = trainingOpenRequestOf("p1", "A", "j1", connection = 111)
        assertTrue(request!!.isFor(111))
        // 切り替えた先 (タグが違う) や, 接続していないときは受けない
        assertFalse(request.isFor(222))
        assertFalse(request.isFor(null))
        // タグの無い要求 (ウィジェットなど) は接続先を問わない
        assertTrue(TrainingOpenRequest("p1", "A").isFor(222))
    }

    @Test
    fun clearEmptiesHeldRequest() {
        val requests = TrainingOpenRequests()
        requests.post(TrainingOpenRequest("p1", "A", connection = 111))
        requests.clear()
        assertNull(requests.request.value)
    }
}
