package io.github.victor_von_pooh.mlmobile.data

import java.net.URLDecoder

/**
 * つなぐ先の殻. [url] は `http://<名前>.ts.net:<ポート>` の形, [token] はスマホ用のトークン.
 *
 * `data class` は値を入れる箱の型. 中身が同じなら `==` で等しくなり, `toString` も作られる.
 */
data class Connection(val url: String, val token: String) {
    /** トークンを記録や画面に出さないように, toString から外す. */
    override fun toString(): String = "Connection(url=$url, token=***)"
}

/** QR コードを解いた結果. 解けたら [Ok], 解けなければ理由付きの [Failed]. */
sealed interface LinkResult {
    data class Ok(val connection: Connection) : LinkResult
    data class Failed(val problem: ConnectProblem) : LinkResult
}

/**
 * 殻が出す QR コードの中身を解く.
 *
 * 中身の形は `mlstudio://connect?v=1&url=<殻の URL>&token=<トークン>` (値は URL の形に符号化).
 * 約束は ML-Studio の docs/DESIGN.md の「スマホ用の API」の「起動と QR コード」にある.
 *
 * Android の `android.net.Uri` を使わず文字の操作だけで解くのは, JVM の単体テストで
 * 端末なしに確かめられるようにするため (android.net.Uri は端末の上でしか動かない).
 */
object ConnectLink {
    /** QR コードの頭. この後ろに `?` と値が続く. */
    const val PREFIX = "mlstudio://connect?"

    /** このアプリが解ける QR コードの形の版. */
    const val VERSION = "1"

    /**
     * Tailscale の MagicDNS の名前の宛先の形.
     *
     * 名前の区切り (英数字で始まって終わり, 中に `-` を含めてよい) を `.` でつなぎ, `.ts.net` で終わる.
     * その後ろに `:` とポートが要り, 道 (`/...`), `?`, `#`, 利用者の名前 (`user@`) は許さない.
     * 殻が `--mobile-host` に受け付ける名前の決まりと同じにしている.
     */
    private val TAILSCALE_ADDRESS = Regex(
        """^http://((?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\.)+ts\.net):([0-9]{1,5})$""",
        RegexOption.IGNORE_CASE,
    )

    /** QR コードの中身 [text] を解く. */
    fun parse(text: String): LinkResult {
        if (!text.startsWith(PREFIX)) {
            return LinkResult.Failed(ConnectProblem.NotConnectLink)
        }
        val query = readQuery(text.removePrefix(PREFIX))
            ?: return LinkResult.Failed(ConnectProblem.BrokenLink)

        // 版を先に見る. 知らない版なら, 他の値の形が違っても版の違いとして知らせる
        val version = query["v"].orEmpty()
        if (version != VERSION) {
            return LinkResult.Failed(ConnectProblem.UnsupportedLinkVersion(version))
        }

        val url = query["url"]
        val token = query["token"]
        if (url == null || token == null) {
            return LinkResult.Failed(ConnectProblem.BrokenLink)
        }
        val connection = Connection(url = url, token = token)
        val problem = problemOf(connection)
        return if (problem == null) LinkResult.Ok(connection) else LinkResult.Failed(problem)
    }

    /**
     * つなぐ先 [connection] の宛先とトークンの形を確かめる. 合えば null, 合わなければ理由を返す.
     *
     * QR コードを解いたときに加えて, 覚えた値を読み戻したときと, 殻に送る直前にも使う
     * (覚えた値がどこかで書き換わっていても, ts.net の外にトークンを送らないため).
     */
    fun problemOf(connection: Connection): ConnectProblem? =
        when {
            connection.url.isEmpty() || connection.token.isEmpty() || !isHeaderSafe(connection.token) ->
                ConnectProblem.BrokenLink
            !isTailscaleAddress(connection.url) -> ConnectProblem.NotTailscaleAddress(connection.url)
            else -> null
        }

    /**
     * 宛先 [url] が `http://<名前>.ts.net:<ポート>` の形かを確かめる.
     *
     * アプリは平文の http を `ts.net` の名前にだけ許している (res/xml/network_security_config.xml).
     * 他の宛先は Android が通信を止めるので, つなぐ前にここで断り, 理由を画面に出す.
     */
    fun isTailscaleAddress(url: String): Boolean {
        val match = TAILSCALE_ADDRESS.matchEntire(url) ?: return false
        // groupValues[0] は全体, [1] は名前, [2] はポート
        val port = match.groupValues[2].toInt()
        return port in 1..65535
    }

    /**
     * `a=1&b=2` の形を名前と値の表にする. 値の `%xx` を元の文字に戻す.
     *
     * 同じ名前が 2 度出る, `=` が無い, `%` の後が崩れている, のどれかなら null を返す
     * (どちらの値を使うかで迷う中身は読まないため).
     */
    private fun readQuery(query: String): Map<String, String>? {
        val values = mutableMapOf<String, String>()
        for (pair in query.split("&")) {
            val parts = pair.split("=", limit = 2)
            if (parts.size != 2) return null
            val name = decode(parts[0]) ?: return null
            val value = decode(parts[1]) ?: return null
            if (name in values) return null
            values[name] = value
        }
        return values
    }

    /** `%xx` を元の文字に戻す. 崩れた `%` なら null. */
    private fun decode(text: String): String? =
        try {
            // URLDecoder は `+` を空白に変える. 殻は空白を `%20`, `+` を `%2B` にするので食い違わない.
            // 文字の符号を Charset の型で渡す形は Android 13 からなので, 名前 ("UTF-8") で渡す形を使う
            URLDecoder.decode(text, "UTF-8")
        } catch (_: IllegalArgumentException) {
            null
        }

    /** HTTP のヘッダーにそのまま入れられる文字 (ASCII の表示できる文字. 空白を除く) だけかを確かめる. */
    private fun isHeaderSafe(token: String): Boolean = token.all { it in '!'..'~' }
}
