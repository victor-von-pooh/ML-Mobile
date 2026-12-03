package io.github.victor_von_pooh.mlmobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** QR コードの中身の解き方と, 宛先の検査を調べる. */
class ConnectLinkTest {
    private val token = "abcdefghijklmnopqrstuvwxyz012345"
    private val code = "AbCd-12_efGH3456"
    private val url = "http%3A%2F%2Fmac.example.ts.net%3A8000"

    @Test
    fun parsesVersionTwoLink() {
        // ML-Studio が作る形 (値は URL の形に符号化され, `:` は %3A, `/` は %2F になる)
        val text = "mlstudio://connect?v=2&url=$url&code=$code"

        val result = ConnectLink.parse(text)

        assertEquals(LinkResult.Ok(PairingLink("http://mac.example.ts.net:8000", code)), result)
    }

    @Test
    fun ignoresTokenInVersionTwoLink() {
        // v=2 の中身にトークンが混ざっていても読まない. 使うのは接続コードだけ
        val text = "mlstudio://connect?v=2&url=$url&code=$code&token=$token"

        val result = ConnectLink.parse(text) as LinkResult.Ok

        assertEquals(code, result.link.code)
        assertFalse(result.link.toString().contains(token))
    }

    @Test
    fun refusesOldVersionOneLink() {
        // 前の形 (トークンをそのまま載せた v=1) は, 形が合っていても読まずに断る
        val text = "mlstudio://connect?v=1&url=$url&token=$token"

        assertEquals(failed(ConnectProblem.OldLink), ConnectLink.parse(text))
    }

    @Test
    fun refusesOtherText() {
        assertEquals(failed(ConnectProblem.NotConnectLink), ConnectLink.parse("https://example.com"))
        assertEquals(failed(ConnectProblem.NotConnectLink), ConnectLink.parse("mlstudio://other?v=2"))
    }

    @Test
    fun refusesOtherVersion() {
        val text = "mlstudio://connect?v=3&url=$url&code=$code"

        assertEquals(failed(ConnectProblem.UnsupportedLinkVersion("3")), ConnectLink.parse(text))
    }

    @Test
    fun refusesMissingVersion() {
        val text = "mlstudio://connect?url=$url&code=$code"

        assertEquals(failed(ConnectProblem.UnsupportedLinkVersion("")), ConnectLink.parse(text))
    }

    @Test
    fun refusesMissingOrBrokenValues() {
        val broken = listOf(
            // 接続コードが無い (トークンだけでは読まない)
            "mlstudio://connect?v=2&url=$url",
            "mlstudio://connect?v=2&url=$url&token=$token",
            // 宛先が空, 接続コードが空
            "mlstudio://connect?v=2&url=&code=$code",
            "mlstudio://connect?v=2&url=$url&code=",
            // `=` が無い
            "mlstudio://connect?v=2&url=$url&code",
            // 同じ名前が 2 度現れる
            "mlstudio://connect?v=2&url=$url&code=$code&code=other",
            // `%` の後が崩れている
            "mlstudio://connect?v=2&url=$url&code=ab%zz",
            // 接続コードに URL に使える文字の他が混ざる (空白, 引用符)
            "mlstudio://connect?v=2&url=$url&code=a%20b",
            "mlstudio://connect?v=2&url=$url&code=a%22b",
            // 接続コードが長すぎる
            "mlstudio://connect?v=2&url=$url&code=${"a".repeat(65)}",
        )
        for (text in broken) {
            assertEquals(text, failed(ConnectProblem.BrokenLink), ConnectLink.parse(text))
        }
    }

    @Test
    fun refusesAddressOutsideTailscale() {
        val text = "mlstudio://connect?v=2&url=http%3A%2F%2F100.64.0.1%3A8000&code=$code"

        assertEquals(
            failed(ConnectProblem.NotTailscaleAddress("http://100.64.0.1:8000")),
            ConnectLink.parse(text),
        )
    }

    @Test
    fun acceptsTailscaleNames() {
        assertTrue(ConnectLink.isTailscaleAddress("http://mac.example.ts.net:8000"))
        assertTrue(ConnectLink.isTailscaleAddress("http://my-mac.tail-1234.ts.net:1"))
        assertTrue(ConnectLink.isTailscaleAddress("http://MAC.EXAMPLE.TS.NET:65535"))
    }

    @Test
    fun refusesOtherAddresses() {
        val refused = listOf(
            // IP だけ
            "http://100.64.0.1:8000",
            // ts.net で終わらない, ts.net の見せかけ
            "http://mac.example.com:8000",
            "http://mac.example.ts.net.evil.com:8000",
            "http://mac-ts.net:8000",
            "http://ts.net:8000",
            // https (ML-Studio は平文の http で待ち受ける)
            "https://mac.example.ts.net:8000",
            // ポートが無い, 範囲の外
            "http://mac.example.ts.net",
            "http://mac.example.ts.net:0",
            "http://mac.example.ts.net:65536",
            // 道, 問い, 利用者の名前が付いている
            "http://mac.example.ts.net:8000/",
            "http://mac.example.ts.net:8000/api",
            "http://mac.example.ts.net:8000?x=1",
            "http://user@mac.example.ts.net:8000",
            // 名前の区切りが `-` で始まる, 終わる, 空
            "http://-mac.example.ts.net:8000",
            "http://mac-.example.ts.net:8000",
            "http://mac..ts.net:8000",
            "http://mac_1.example.ts.net:8000",
        )
        for (url in refused) {
            assertFalse(url, ConnectLink.isTailscaleAddress(url))
        }
    }

    @Test
    fun checksSavedConnection() {
        assertEquals(null, ConnectLink.problemOf(Connection("http://mac.example.ts.net:8000", token)))
        assertEquals(
            ConnectProblem.NotTailscaleAddress("http://mac.example.com:8000"),
            ConnectLink.problemOf(Connection("http://mac.example.com:8000", token)),
        )
        assertEquals(
            ConnectProblem.BrokenLink,
            ConnectLink.problemOf(Connection("http://mac.example.ts.net:8000", "a b")),
        )
        // トークンは 256 字まで
        val longest = "a".repeat(ConnectLink.MAX_TOKEN_LENGTH)
        assertEquals(null, ConnectLink.problemOf(Connection("http://mac.example.ts.net:8000", longest)))
        assertEquals(
            ConnectProblem.BrokenLink,
            ConnectLink.problemOf(Connection("http://mac.example.ts.net:8000", longest + "a")),
        )
    }

    @Test
    fun checksPairingLink() {
        assertEquals(null, ConnectLink.problemOf(PairingLink("http://mac.example.ts.net:8000", code)))
        assertEquals(
            ConnectProblem.NotTailscaleAddress("http://mac.example.com:8000"),
            ConnectLink.problemOf(PairingLink("http://mac.example.com:8000", code)),
        )
        assertEquals(ConnectProblem.BrokenLink, ConnectLink.problemOf(PairingLink("http://mac.example.ts.net:8000", "a/b")))
    }

    @Test
    fun hidesCodeInToString() {
        assertFalse(PairingLink("http://mac.example.ts.net:8000", code).toString().contains(code))
    }

    @Test
    fun hidesTokenInToString() {
        val text = Connection("http://mac.example.ts.net:8000", token).toString()

        assertFalse(text.contains(token))
    }

    private fun failed(problem: ConnectProblem) = LinkResult.Failed(problem)
}
