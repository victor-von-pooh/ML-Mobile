package io.github.victor_von_pooh.mlmobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** QR コードの中身の解き方と, 宛先の検査を確かめる. */
class ConnectLinkTest {
    private val token = "abcdefghijklmnopqrstuvwxyz012345"

    @Test
    fun parsesLinkFromShell() {
        // 殻が作る形 (値は URL の形に符号化され, `:` は %3A, `/` は %2F になる)
        val text = "mlstudio://connect?v=1&url=http%3A%2F%2Fmac.example.ts.net%3A8000&token=$token"

        val result = ConnectLink.parse(text)

        assertEquals(LinkResult.Ok(Connection("http://mac.example.ts.net:8000", token)), result)
    }

    @Test
    fun decodesPercentInToken() {
        // 利用者が決めたトークンに `+` や `%` があると, 殻は %2B, %25 にする
        val text = "mlstudio://connect?v=1&url=http%3A%2F%2Fmac.example.ts.net%3A8000&token=a%2Bb%25c"

        val result = ConnectLink.parse(text) as LinkResult.Ok

        assertEquals("a+b%c", result.connection.token)
    }

    @Test
    fun refusesOtherText() {
        assertEquals(failed(ConnectProblem.NotConnectLink), ConnectLink.parse("https://example.com"))
        assertEquals(failed(ConnectProblem.NotConnectLink), ConnectLink.parse("mlstudio://other?v=1"))
    }

    @Test
    fun refusesOtherVersion() {
        val text = "mlstudio://connect?v=2&url=http%3A%2F%2Fmac.example.ts.net%3A8000&token=$token"

        assertEquals(failed(ConnectProblem.UnsupportedLinkVersion("2")), ConnectLink.parse(text))
    }

    @Test
    fun refusesMissingVersion() {
        val text = "mlstudio://connect?url=http%3A%2F%2Fmac.example.ts.net%3A8000&token=$token"

        assertEquals(failed(ConnectProblem.UnsupportedLinkVersion("")), ConnectLink.parse(text))
    }

    @Test
    fun refusesMissingOrBrokenValues() {
        val url = "http%3A%2F%2Fmac.example.ts.net%3A8000"
        val broken = listOf(
            // トークンが無い
            "mlstudio://connect?v=1&url=$url",
            // 宛先が空
            "mlstudio://connect?v=1&url=&token=$token",
            // `=` が無い
            "mlstudio://connect?v=1&url=$url&token",
            // 同じ名前が 2 度出る
            "mlstudio://connect?v=1&url=$url&token=$token&token=other",
            // `%` の後が崩れている
            "mlstudio://connect?v=1&url=$url&token=ab%zz",
            // トークンに空白 (ヘッダーに入れられない)
            "mlstudio://connect?v=1&url=$url&token=a%20b",
        )
        for (text in broken) {
            assertEquals(text, failed(ConnectProblem.BrokenLink), ConnectLink.parse(text))
        }
    }

    @Test
    fun refusesAddressOutsideTailscale() {
        val text = "mlstudio://connect?v=1&url=http%3A%2F%2F100.64.0.1%3A8000&token=$token"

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
            // https (殻は平文の http で待ち受ける)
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
    }

    @Test
    fun hidesTokenInToString() {
        val text = Connection("http://mac.example.ts.net:8000", token).toString()

        assertFalse(text.contains(token))
    }

    private fun failed(problem: ConnectProblem) = LinkResult.Failed(problem)
}
