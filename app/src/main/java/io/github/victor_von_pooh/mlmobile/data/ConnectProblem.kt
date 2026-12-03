package io.github.victor_von_pooh.mlmobile.data

/**
 * ML-Studio に接続できなかった理由.
 *
 * 理由ごとに型を分け, 画面の文は画面の側 (ui/connect/ConnectMessages.kt) で選ぶ.
 * ここに文を置かないのは, 文を strings.xml の 1 か所にまとめ, この層を Android に頼らない
 * Kotlin だけのコードにして JVM の単体テストで確認できるようにするため.
 *
 * `sealed interface` は「この型の仲間はこのファイルの中のものだけ」と決める書き方.
 * `when` で振り分けるときに全ての仲間を書いたかをコンパイラが確認してくれる.
 */
sealed interface ConnectProblem {
    // ---- QR コードの中身が合わない (ML-Studio に問い合わせる前に分かるもの) ----

    /** `mlstudio://connect?` で始まらない. ML-Studio の QR コードではない. */
    data object NotConnectLink : ConnectProblem

    /** 古い形式の QR コード (`v=1`. トークンをそのまま載せていた形) を読んだ. ML-Studio を最新のバージョンに更新する. */
    data object OldLink : ConnectProblem

    /** QR コードの形式のバージョン `v` が 2 でも 1 でもない. [version] は読んだ値 (無ければ空の文字). */
    data class UnsupportedLinkVersion(val version: String) : ConnectProblem

    /** 宛先 `url` か接続コード `code` が無いか, 形が崩れている. 保存したトークンの形が崩れているときも. */
    data object BrokenLink : ConnectProblem

    /** 宛先が `http://<名前>.ts.net:<ポート>` の形でない. [url] は読んだ宛先. */
    data class NotTailscaleAddress(val url: String) : ConnectProblem

    // ---- ML-Studio に問い合わせて分かるもの ----

    /** 接続コードが使えない (`POST /pair` の 401). 合わないか, 期限が切れたか, もう使われた. */
    data object CodeRejected : ConnectProblem

    /**
     * 接続コードを送った後に通信が切れた (応答を待つ間の時間切れなど). ML-Studio が交換を済ませて
     * 接続コードが消えたかもしれないので, 同じ接続コードで試し直さず, QR コードを表示し直してもらう.
     */
    data object PairInterrupted : ConnectProblem

    /** 接続コードを送った体が大きすぎて, ML-Studio が受け付けない (`POST /pair` の 413). */
    data object CodeTooLarge : ConnectProblem

    /** トークンが合わない (401). */
    data object Unauthorized : ConnectProblem

    /** トークンか接続コードの誤りが続いて, ML-Studio がしばらく受け付けない (429). */
    data object TooManyFailures : ConnectProblem

    /** ML-Studio に届かない (Tailscale が切れている, 動いていない, 時間切れなど). */
    data object Unreachable : ConnectProblem

    /** スマホ用の API が無い (404). ML-Studio を `--mobile` 無しで起動している. */
    data object NoMobileApi : ConnectProblem

    /** ML-Studio の API のバージョンの並び [versions] に, このアプリが使うバージョンが無い. */
    data class UnsupportedApiVersion(val versions: List<Int>) : ConnectProblem

    /** 上のどれでもない状態コード [status] が返った. */
    data class UnexpectedStatus(val status: Int) : ConnectProblem

    /**
     * 保存したトークンを読めなかった (鍵が無くなった, 暗号文が壊れた) ので, 保存したものを消した.
     * 接続の画面で QR コードをもう一度読み取ってもらう.
     */
    data object SavedTokenUnreadable : ConnectProblem

    /**
     * 保存したトークンを, 一時の不具合で今は読めない. 保存したものは消していない.
     * アプリを開き直してもらう.
     */
    data object SavedTokenTemporarilyUnreadable : ConnectProblem

    /** 保存できる ML-Studio の件数の上限に届いていて, 新しい ML-Studio を追加できない. 接続コードは使っていない. */
    data object StudioLimit : ConnectProblem

    /** 接続できたが, トークンを暗号にして端末に保存できなかった. */
    data object CannotSaveToken : ConnectProblem

    /** 応答は 200 だが, 中身の JSON を読めない. */
    data object UnreadableBody : ConnectProblem
}
