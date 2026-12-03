package io.github.victor_von_pooh.mlmobile.ui.photo

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.apiProblemMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 写真で推論の値から文への振り分けを確認する. */
class PhotoLabelsTest {
    @Test
    fun formatsPercentWithOneDecimal() {
        assertEquals("87.3%", percentText(0.873))
        assertEquals("100.0%", percentText(1.0))
        assertEquals("0.0%", percentText(0.0))
        assertEquals("0.4%", percentText(0.0042))
        // 範囲の外は収め, 数でない値は「-」
        assertEquals("100.0%", percentText(1.5))
        assertEquals("0.0%", percentText(-0.2))
        assertEquals("-", percentText(Double.NaN))
    }

    @Test
    fun choosesSelectedBundleOrFirst() {
        val bundles = listOf(PhotoBundle("b1"), PhotoBundle("b2"))

        assertEquals("b2", effectiveBundle(bundles, "b2"))
        // まだ選んでいない, または一覧から消えたときは先頭
        assertEquals("b1", effectiveBundle(bundles, null))
        assertEquals("b1", effectiveBundle(bundles, "gone"))
        // 一覧が空か読めていなければ無し
        assertNull(effectiveBundle(emptyList(), "b1"))
        assertNull(effectiveBundle(null, "b1"))
    }

    @Test
    fun batchMessagesNeverAskToSendAgain() {
        // まとめて送るときは送り直す写真が無いので, 待つ理由は「写真を選び直してください」で終える
        val retryable = listOf(
            ApiProblem.TooManyFailures, ApiProblem.NoConnection, ApiProblem.Unreachable,
            ApiProblem.TimedOut, ApiProblem.ServerError(502),
        )
        val ids = retryable.map { batchProblemMessage(it).id }
        assertEquals(
            listOf(
                R.string.photo_batch_problem_busy, R.string.photo_batch_problem_connection_changed,
                R.string.photo_batch_problem_unreachable, R.string.photo_batch_problem_timed_out,
                R.string.photo_batch_problem_server_error,
            ),
            ids,
        )
        // 写真そのものの理由は 1 枚用の文と同じ
        assertEquals(photoProblemMessage(ApiProblem.UnexpectedStatus(413)), batchProblemMessage(ApiProblem.UnexpectedStatus(413)))
    }

    @Test
    fun sortsPhotoStatusesIntoMessages() {
        val cases = mapOf(
            // 400: 写真が読めない, またはこのパッケージが写真を受け付けない
            ApiProblem.UnexpectedStatus(400) to R.string.photo_problem_unreadable,
            ApiProblem.UnexpectedStatus(413) to R.string.photo_problem_too_large,
            ApiProblem.UnexpectedStatus(415) to R.string.photo_problem_unsupported,
            // 429: 他の写真を処理中
            ApiProblem.TooManyFailures to R.string.photo_problem_busy,
            ApiProblem.NotFound to R.string.photo_problem_not_found,
            ApiProblem.Unreachable to R.string.photo_problem_unreachable,
            // 送った後の時間切れは「届かない」と別の文
            ApiProblem.TimedOut to R.string.photo_problem_timed_out,
            ApiProblem.ServerError(502) to R.string.photo_problem_server_error,
        )
        for ((problem, id) in cases) {
            assertEquals(problem.toString(), Message(id), photoProblemMessage(problem))
        }
    }

    @Test
    fun otherProblemsUseCommonMessages() {
        // 接続先の問題と, 思わない応答は他の画面と同じ文
        val common = listOf(
            ApiProblem.NoConnection,
            ApiProblem.BadConnection(ConnectProblem.BrokenLink),
            ApiProblem.Unauthorized,
            ApiProblem.UnexpectedStatus(302),
            ApiProblem.UnreadableBody,
        )
        for (problem in common) {
            assertEquals(problem.toString(), apiProblemMessage(problem), photoProblemMessage(problem))
        }
    }

    @Test
    fun resendsOnlyWhenWaitingCanHelp() {
        // 待てば成功するかもしれない理由
        for (problem in listOf(ApiProblem.Unreachable, ApiProblem.TimedOut, ApiProblem.TooManyFailures, ApiProblem.ServerError(502), ApiProblem.UnreadableBody, ApiProblem.UnexpectedStatus(302))) {
            assertTrue(problem.toString(), canResend(problem))
        }
        // 同じ写真を送り直しても同じ結果の理由と, 接続先を見直す理由
        for (problem in listOf(
            ApiProblem.UnexpectedStatus(400), ApiProblem.UnexpectedStatus(413), ApiProblem.UnexpectedStatus(415),
            ApiProblem.NotFound, ApiProblem.Unauthorized, ApiProblem.NoConnection,
            ApiProblem.BadConnection(ConnectProblem.BrokenLink),
        )) {
            assertFalse(problem.toString(), canResend(problem))
        }
    }

    @Test
    fun sortsPrepareFailuresIntoMessages() {
        assertEquals(Message(R.string.photo_failure_unreadable), prepareFailureMessage(PrepareFailure.Unreadable))
        assertEquals(Message(R.string.photo_failure_too_large), prepareFailureMessage(PrepareFailure.TooLarge))
        assertEquals(Message(R.string.photo_failure_no_camera), prepareFailureMessage(PrepareFailure.NoCamera))
    }
}
