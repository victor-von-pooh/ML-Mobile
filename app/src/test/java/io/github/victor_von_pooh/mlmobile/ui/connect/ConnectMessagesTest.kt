package io.github.victor_von_pooh.mlmobile.ui.connect

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 接続できなかった理由から画面の文への振り分けを確認する. */
class ConnectMessagesTest {
    @Test
    fun sortsProblemsIntoMessages() {
        val cases = mapOf(
            ConnectProblem.NotConnectLink to Message(R.string.problem_not_connect_link),
            ConnectProblem.OldLink to Message(R.string.problem_old_link),
            ConnectProblem.UnsupportedLinkVersion("3") to
                Message(R.string.problem_unsupported_link_version, listOf("3")),
            ConnectProblem.UnsupportedLinkVersion("") to
                Message(R.string.problem_unsupported_link_version, listOf("-")),
            ConnectProblem.BrokenLink to Message(R.string.problem_broken_link),
            ConnectProblem.NotTailscaleAddress("http://100.64.0.1:8000") to
                Message(R.string.problem_not_tailscale_address, listOf("http://100.64.0.1:8000")),
            ConnectProblem.CodeRejected to Message(R.string.problem_code_rejected),
            ConnectProblem.CodeTooLarge to Message(R.string.problem_code_too_large),
            ConnectProblem.PairInterrupted to Message(R.string.problem_pair_interrupted),
            ConnectProblem.Unauthorized to Message(R.string.problem_unauthorized),
            ConnectProblem.TooManyFailures to Message(R.string.problem_too_many_failures),
            ConnectProblem.Unreachable to Message(R.string.problem_unreachable),
            ConnectProblem.NoMobileApi to Message(R.string.problem_no_mobile_api),
            ConnectProblem.UnsupportedApiVersion(listOf(2, 3)) to
                Message(R.string.problem_unsupported_api_version, listOf("2, 3", 1)),
            ConnectProblem.UnsupportedApiVersion(emptyList()) to
                Message(R.string.problem_unsupported_api_version, listOf("-", 1)),
            ConnectProblem.UnexpectedStatus(500) to Message(R.string.problem_unexpected_status),
            ConnectProblem.UnreadableBody to Message(R.string.problem_unreadable_body),
            ConnectProblem.SavedTokenUnreadable to Message(R.string.problem_saved_token_unreadable),
            ConnectProblem.SavedTokenTemporarilyUnreadable to Message(R.string.problem_saved_token_temporarily_unreadable),
            ConnectProblem.CannotSaveToken to Message(R.string.problem_cannot_save_token),
        )
        for ((problem, message) in cases) {
            assertEquals(problem.toString(), message, problemMessage(problem))
        }
    }

    @Test
    fun makesRefusedAddressDisplayable() {
        // 改行, 文字の向きを変える制御文字 (U+202E) を外す
        assertEquals("http://a.example.com:1", displayable("http://a.\nexample\u202E.com:1"))
        // 長いものは切り詰めて「…」を付ける
        val long = "http://" + "a".repeat(200)
        val shown = displayable(long)
        assertEquals(MAX_SHOWN_URL_LENGTH + 1, shown.length)
        assertTrue(shown.endsWith("…"))
        // 振り分けでも切り詰めたものを使う
        assertEquals(
            Message(R.string.problem_not_tailscale_address, listOf(shown)),
            problemMessage(ConnectProblem.NotTailscaleAddress(long)),
        )
    }

    @Test
    fun offersRetryOnlyForShellProblems() {
        // QR コードの中身かトークンが合わないときは, 試し直しても同じなので「もう一度接続する」を表示しない
        assertFalse(canRetry(ConnectProblem.NotConnectLink))
        assertFalse(canRetry(ConnectProblem.OldLink))
        // 接続コードが使えないときは, QR コードを表示し直して, もう一度読み取る
        assertFalse(canRetry(ConnectProblem.CodeRejected))
        assertFalse(canRetry(ConnectProblem.CodeTooLarge))
        // 送った後に切れたときは, 接続コードが消えたかもしれないので試し直さない
        assertFalse(canRetry(ConnectProblem.PairInterrupted))
        assertFalse(canRetry(ConnectProblem.NotTailscaleAddress("http://100.64.0.1:8000")))
        assertTrue(canRetry(ConnectProblem.Unreachable))
        assertFalse(canRetry(ConnectProblem.Unauthorized))
        assertTrue(canRetry(ConnectProblem.TooManyFailures))
        // 保存した値は消えているので QR コードをもう一度読み取る. 保存できなかったときは同じトークンで試し直せる
        assertFalse(canRetry(ConnectProblem.SavedTokenUnreadable))
        assertFalse(canRetry(ConnectProblem.SavedTokenTemporarilyUnreadable))
        assertTrue(canRetry(ConnectProblem.CannotSaveToken))
    }
}
