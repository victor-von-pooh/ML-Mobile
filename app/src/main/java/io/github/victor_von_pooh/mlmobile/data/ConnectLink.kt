package io.github.victor_von_pooh.mlmobile.data

import java.net.URLDecoder

/**
 * 接続先の ML-Studio. [url] は `http://<名前>.ts.net:<ポート>` の形, [token] はスマホ用のトークン
 * (QR コードの接続コードと交換して受け取るもの).
 *
 * `data class` は値を入れる箱の型. 中身が同じなら `==` で等しくなり, `toString` も作られる.
 */
data class Connection(val url: String, val token: String) {
    /** トークンを記録や画面に出さないように, toString から外す. */
    override fun toString(): String = "Connection(url=$url, token=***)"
}

/**
 * QR コードから読んだ, 一度きりの接続コードと ML-Studio の宛先.
 *
 * QR コードにはスマホ用のトークンが載っていない. [code] を ML-Studio の `POST /pair` に送り,
 * 返ってきたトークンで [Connection] を作る (QR コードを見られても, 後から接続できないようにするため).
 *
 * @property url ML-Studio の宛先. `http://<名前>.ts.net:<ポート>` の形
 * @property code 接続コード. 5 分を過ぎた後や一度使われた後は, ML-Studio が受け付けない
 */
data class PairingLink(val url: String, val code: String) {
    /** 接続コードを記録や画面に出さないように, toString から外す. */
    override fun toString(): String = "PairingLink(url=$url, code=***)"
}

/** QR コードを解いた結果. 解けたら [Ok], 解けなければ理由付きの [Failed]. */
sealed interface LinkResult {
    data class Ok(val link: PairingLink) : LinkResult
    data class Failed(val problem: ConnectProblem) : LinkResult
}

/**
 * ML-Studio が表示する QR コードの中身を解く.
 *
 * 中身の形は `mlstudio://connect?v=2&url=<ML-Studio の URL>&code=<接続コード>` (値は URL の形に符号化).
 * 約束は ML-Studio の docs/DESIGN.md の「スマホ用の API」の「起動と QR コード」にある.
 *
 * Android の `android.net.Uri` を使わず文字の操作だけで解くのは, JVM の単体テストで
 * 端末なしに確認できるようにするため (android.net.Uri は端末の上でしか動かない).
 */
object ConnectLink {
    /** QR コードの頭. この後ろに `?` と値が続く. */
    const val PREFIX = "mlstudio://connect?"

    /** このアプリが解ける QR コードの形式のバージョン. */
    const val VERSION = "2"

    /**
     * 古い QR コードの形式のバージョン. トークンをそのまま載せていた形で, 今の ML-Studio は表示しない.
     * 読んだときは「未知のバージョン」と分けて, ML-Studio を最新のバージョンに更新するよう案内する.
     */
    const val OLD_VERSION = "1"

    /**
     * 接続コードの形. URL に使える文字 (英数字と `-` と `_`) だけの 1 字から 64 字まで.
     * ML-Studio が作るのは 16 字. 文字を絞るのは, そのまま JSON の文字列に入れても崩れないようにするため.
     */
    private val CODE = Regex("""^[A-Za-z0-9_-]{1,64}$""")

    /**
     * トークンの長さの上限. ML-Studio が作るトークンは 32 字で, 決めて渡すトークンも 24 字以上.
     * 上限を置くのは, 交換で受け取った長すぎる値を保存したり, ヘッダーに入れて送ったりしないため.
     */
    const val MAX_TOKEN_LENGTH = 256

    /**
     * Tailscale の MagicDNS の名前の宛先の形.
     *
     * 名前の区切り (英数字で始まって終わり, 中に `-` を含めてよい) を `.` で連結し, `.ts.net` で終わる.
     * その後ろに `:` とポートが必要で, パス (`/...`), `?`, `#`, 利用者の名前 (`user@`) は許さない.
     * ML-Studio が `--mobile-host` に受け付ける名前の決まりと同じにしている.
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

        // バージョンを先に見る. 未知のバージョンなら, 他の値の形が違ってもバージョンの違いとして返す
        val version = query["v"].orEmpty()
        if (version == OLD_VERSION) {
            return LinkResult.Failed(ConnectProblem.OldLink)
        }
        if (version != VERSION) {
            return LinkResult.Failed(ConnectProblem.UnsupportedLinkVersion(version))
        }

        // `token` は読まない (今の形の QR コードにトークンは載らない)
        val url = query["url"]
        val code = query["code"]
        if (url == null || code == null) {
            return LinkResult.Failed(ConnectProblem.BrokenLink)
        }
        val link = PairingLink(url = url, code = code)
        // ?.let { ... } は, 左が null でないときだけ中を動かす書き方. 理由があれば失敗として返す
        problemOf(link)?.let { return LinkResult.Failed(it) }
        return LinkResult.Ok(link)
    }

    /**
     * QR コードから読んだ [link] の宛先と接続コードの形を調べる. 合えば null, 合わなければ理由を返す.
     *
     * QR コードを解いたときに加えて, ML-Studio に送る直前にも使う.
     */
    fun problemOf(link: PairingLink): ConnectProblem? =
        when {
            link.url.isEmpty() || !CODE.matches(link.code) -> ConnectProblem.BrokenLink
            !isTailscaleAddress(link.url) -> ConnectProblem.NotTailscaleAddress(link.url)
            else -> null
        }

    /**
     * 接続先 [connection] の宛先とトークンの形を確認する. 合えば null, 合わなければ理由を返す.
     *
     * 接続コードと交換したトークンを受け取ったときに加えて, 保存した値を読み戻したときと, ML-Studio に送る直前にも使う
     * (保存した値がどこかで書き換わっていても, ts.net の外にトークンを送らないため).
     */
    fun problemOf(connection: Connection): ConnectProblem? =
        when {
            connection.url.isEmpty() ||
                connection.token.isEmpty() ||
                connection.token.length > MAX_TOKEN_LENGTH ||
                !isHeaderSafe(connection.token) ->
                ConnectProblem.BrokenLink
            !isTailscaleAddress(connection.url) -> ConnectProblem.NotTailscaleAddress(connection.url)
            else -> null
        }

    /**
     * 宛先 [url] が `http://<名前>.ts.net:<ポート>` の形かを確認する.
     *
     * アプリは平文の http を `ts.net` の名前にだけ許している (res/xml/network_security_config.xml).
     * 他の宛先は Android が通信を止めるので, 接続する前にここで断り, 理由を画面に表示する.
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
            // URLDecoder は `+` を空白に変える. ML-Studio は空白を `%20`, `+` を `%2B` にするので食い違わない.
            // 文字の符号を Charset の型で渡す形は Android 13 からなので, 名前 ("UTF-8") で渡す形を使う
            URLDecoder.decode(text, "UTF-8")
        } catch (_: IllegalArgumentException) {
            null
        }

    /** HTTP のヘッダーにそのまま入れられる文字 (ASCII の表示できる文字. 空白を除く) だけかを確認する. */
    private fun isHeaderSafe(token: String): Boolean = token.all { it in '!'..'~' }
}
