package io.github.victor_von_pooh.mlmobile.ui.common

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.needsConnect
import io.github.victor_von_pooh.mlmobile.data.toConnectProblem
import org.junit.Assert.assertEquals
import org.junit.Test

/** ML-Studio を読めなかった理由から, 画面の文と次の手への振り分けを確かめる. */
class ApiMessagesTest {
    private val all = listOf(
        ApiProblem.NoConnection,
        ApiProblem.BadConnection(ConnectProblem.BrokenLink),
        ApiProblem.Unauthorized,
        ApiProblem.TooManyFailures,
        ApiProblem.Unreachable,
        ApiProblem.NotFound,
        ApiProblem.ServerError(502),
        ApiProblem.UnexpectedStatus(302),
        ApiProblem.UnreadableBody,
    )

    @Test
    fun sortsProblemsIntoMessages() {
        val expected = listOf(
            Message(R.string.api_problem_no_connection),
            Message(R.string.api_problem_bad_connection),
            Message(R.string.api_problem_unauthorized),
            Message(R.string.problem_too_many_failures),
            // ML-Studio との接続の画面と同じ失敗は, 同じ文を使う
            Message(R.string.problem_unreachable),
            Message(R.string.api_problem_not_found),
            Message(R.string.api_problem_server_error),
            Message(R.string.problem_unexpected_status),
            Message(R.string.problem_unreadable_body),
        )
        assertEquals(expected, all.map(::apiProblemMessage))
    }

    @Test
    fun sendsToConnectOnlyWhenRetryCannotHelp() {
        // つなぐ先が無い, 形が合わない, トークンが合わない (401) は, ML-Studio との接続の画面へ案内する
        assertEquals(
            listOf(true, true, true, false, false, false, false, false, false),
            all.map { it.needsConnect },
        )
    }

    @Test
    fun keepsConnectScreenReasons() {
        // `GET /info` の失敗は, ML-Studio との接続の画面の理由に読み替える. 404 は「スマホ用の API が無い」
        assertEquals(ConnectProblem.NoMobileApi, ApiProblem.NotFound.toConnectProblem())
        assertEquals(ConnectProblem.UnexpectedStatus(502), ApiProblem.ServerError(502).toConnectProblem())
        assertEquals(ConnectProblem.Unauthorized, ApiProblem.Unauthorized.toConnectProblem())
        assertEquals(
            ConnectProblem.NotTailscaleAddress("x"),
            ApiProblem.BadConnection(ConnectProblem.NotTailscaleAddress("x")).toConnectProblem(),
        )
    }
}
