package io.github.victor_von_pooh.mlmobile.data

/**
 * ML-Studio につなげなかった理由.
 *
 * 理由ごとに型を分け, 画面の文は画面の側 (ui/connect/ConnectMessages.kt) で選ぶ.
 * ここに文を置かないのは, 文を strings.xml の 1 か所にまとめ, この層を Android に頼らない
 * Kotlin だけのコードにして JVM の単体テストで確かめられるようにするため.
 *
 * `sealed interface` は「この型の仲間はこのファイルの中の物だけ」と決める書き方.
 * `when` で振り分けるときに全ての仲間を書いたかをコンパイラが確かめてくれる.
 */
sealed interface ConnectProblem {
    // ---- QR コードの中身が合わない (ML-Studio に問い合わせる前に分かる物) ----

    /** `mlstudio://connect?` で始まらない. ML-Studio の QR コードではない. */
    data object NotConnectLink : ConnectProblem

    /** 古い形の QR コード (`v=1`. トークンをそのまま載せていた形) を読んだ. ML-Studio を新しい版にする. */
    data object OldLink : ConnectProblem

    /** QR コードの形の版 `v` が 2 でも 1 でもない. [version] は読んだ値 (無ければ空の文字). */
    data class UnsupportedLinkVersion(val version: String) : ConnectProblem

    /** 宛先 `url` か接続コード `code` が無いか, 形が崩れている. 覚えたトークンの形が崩れているときも. */
    data object BrokenLink : ConnectProblem

    /** 宛先が `http://<名前>.ts.net:<ポート>` の形でない. [url] は読んだ宛先. */
    data class NotTailscaleAddress(val url: String) : ConnectProblem

    // ---- ML-Studio に問い合わせて分かる物 ----

    /** 接続コードが使えない (`POST /pair` の 401). 合わないか, 期限が切れたか, もう使われた. */
    data object CodeRejected : ConnectProblem

    /**
     * 接続コードを送った後に通信が切れた (答えを待つ間の時間切れなど). ML-Studio が交換を済ませて
     * 接続コードが消えたかもしれないので, 同じ接続コードで試し直さず, QR コードを出し直してもらう.
     */
    data object PairInterrupted : ConnectProblem

    /** 接続コードを送った体が大きすぎて, ML-Studio が受け付けない (`POST /pair` の 413). */
    data object CodeTooLarge : ConnectProblem

    /** トークンが合わない (401). */
    data object Unauthorized : ConnectProblem

    /** トークンか接続コードの誤りが続いて, ML-Studio がしばらく受け付けない (429). */
    data object TooManyFailures : ConnectProblem

    /** ML-Studio に届かない (Tailscale が切れている, ML-Studio が動いていない, 時間切れなど). */
    data object Unreachable : ConnectProblem

    /** スマホ用の API が無い (404). ML-Studio を `--mobile` 無しで起動している. */
    data object NoMobileApi : ConnectProblem

    /** ML-Studio の API の版の並び [versions] に, このアプリが使う版が無い. */
    data class UnsupportedApiVersion(val versions: List<Int>) : ConnectProblem

    /** 上のどれでもない答えの番号 [status] が返った. */
    data class UnexpectedStatus(val status: Int) : ConnectProblem

    /**
     * 覚えていたトークンを読めなかった (鍵が無くなった, 暗号文が壊れた) ので, 覚えた物を消した.
     * 接続の画面で QR コードを読み直してもらう.
     */
    data object SavedTokenUnreadable : ConnectProblem

    /**
     * 覚えたトークンを, 一時の不具合で今は読めない. 覚えた物は消していない.
     * アプリを開き直してもらう.
     */
    data object SavedTokenTemporarilyUnreadable : ConnectProblem

    /** 覚えられる ML-Studio の件数の上限に届いていて, 新しい ML-Studio を足せない. 接続コードは使っていない. */
    data object StudioLimit : ConnectProblem

    /** つながったが, トークンを暗号にして端末に覚えられなかった. */
    data object CannotSaveToken : ConnectProblem

    /** 答えは 200 だが, 中身の JSON を読めない. */
    data object UnreadableBody : ConnectProblem
}
