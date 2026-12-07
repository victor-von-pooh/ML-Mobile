package io.github.victor_von_pooh.mlmobile.data

/**
 * ML-Studio に問い合わせた結果. 読めたら [Ok], 読めなければ理由付きの [Failed].
 *
 * 型の引数 `T` は読めたものの型 (問題の一覧など). `out T` は「T を返すだけで受け取らない」という指定で,
 * これがあると `ApiResult<Nothing>` の [Failed] を, どの `ApiResult<T>` としても返せる.
 * [Ok] の型の引数は `V` と別の名前にする (外の `T` と同じ名前にすると, 同じものに見えて紛れるため).
 */
sealed interface ApiResult<out T> {
    data class Ok<V>(val value: V) : ApiResult<V>
    data class Failed(val problem: ApiProblem) : ApiResult<Nothing>
}

/**
 * ML-Studio への問い合わせが失敗した理由. どの経路でも同じ型で返す.
 *
 * ML-Studio との接続の画面だけが使う理由 (QR コードの中身, API のバージョン) は [ConnectProblem] に置き,
 * ここには全ての画面に共通のものだけを置く. 文は画面の側 (ui/common/ApiMessages.kt) で選ぶ.
 * 同じ番号でも経路で意味が違うもの (429 は, 読む経路ではトークンの誤りが続いたこと, 写真の推論では
 * 他の写真を処理中 (ML-Studio は写真を同時に 3 つまで受ける)) は, ここでは 1 つの仲間にし, 画面の側が経路に合う文を選ぶ
 * (写真の推論は ui/photo/PhotoLabels.kt. どちらの 429 も「しばらく待ってからもう一度」が次の手のため).
 */
sealed interface ApiProblem {
    /** 接続先を保存していない. ML-Studio との接続の画面で QR コードを読み取る. */
    data object NoConnection : ApiProblem

    /**
     * 保存した接続先の形が合わず, 送る前に断った ([problem] は形の理由).
     * 保存した値がどこかで書き換わっていても, ts.net の外にトークンを送らないため.
     */
    data class BadConnection(val problem: ConnectProblem) : ApiProblem

    /** トークンが合わない (401). ML-Studio を起動し直してトークンが変わったときなど. */
    data object Unauthorized : ApiProblem

    /**
 * 429. 読む経路では, トークンの誤りが続いて ML-Studio がこの端末からの要求を 60 秒止めている.
 * 写真の推論では, 他の写真を処理中 (同時に受けるのは 3 つまで).
 */
    data object TooManyFailures : ApiProblem

    /** ML-Studio に届かない (Tailscale が切れている, 動いていない, 接続するまでの時間切れなど). 原則として要求は送っていない. 想定外の例外を受けた読む処理などでも使い, その場合は送った後のこともある. */
    data object Unreachable : ApiProblem

    /**
     * 要求を送った後に接続が切れた場合と, 送る前か後か見分けられないネットワークのエラーの場合 (どちらも時間切れ以外).
     * 本文を読む途中で切れた場合も含む. ML-Studio には届いていて, 処理が続いている場合がある.
     * 学習のやり直し以外では [Unreachable] と同じに扱う. やり直しでは, 開始したか分からないことを伝える.
     */
    data object LostAfterSending : ApiProblem

    /**
     * 要求を送った後, 応答が決めた時間内に返らなかった. ML-Studio には届いていて, 処理は続いているかもしれない
     * (写真の推論で, ML-Studio の画面にも結果が残ることがある).
     */
    data object TimedOut : ApiProblem

    /** 読むものが無い (404). 問題やジョブが無いか, ML-Studio を `--mobile` 無しで起動している. */
    data object NotFound : ApiProblem

    /** ML-Studio か段階のアプリが応答できない (500 から 599. ML-Studio は段階が応答できないと 502 を返す). */
    data class ServerError(val status: Int) : ApiProblem

    /**
     * 上のどれでもない状態コード [status] が返った (転送の 3xx など).
     *
     * [detail] は, 学習のやり直しが 409 で断られ, ML-Studio が同時に動かせる学習の上限の文を返したときだけ入る
     * (それ以外の ML-Studio の文は持たない. 画面の言い方をアプリでそろえるため).
     */
    data class UnexpectedStatus(val status: Int, val detail: String? = null) : ApiProblem

    /** 応答は 200 だが, 中身の JSON を読めないか大きすぎる. */
    data object UnreadableBody : ApiProblem
}

/**
 * ML-Studio との接続の画面に戻って, QR コードをもう一度読み取るべき理由か.
 *
 * 保存した接続先が無いか, 形が合わないか, トークンが合わないときは, 同じ接続先で
 * 再読み込みしても同じ結果になるので, 「再読み込み」の代わりに ML-Studio との接続の画面へ案内する.
 */
val ApiProblem.needsConnect: Boolean
    get() = when (this) {
        ApiProblem.NoConnection, is ApiProblem.BadConnection, ApiProblem.Unauthorized -> true
        else -> false
    }

/**
 * 読めなかったときに, 最後に読めた一覧のキャッシュ ([SnapshotStore]) を表示してよい理由か.
 *
 * ML-Studio に届かない (Tailscale が切れている, Mac がスリープしている), 応答が遅い, ML-Studio か段階のアプリが応答できない,
 * の 3 つだけ. QR コードをもう一度読み取るべき理由 ([needsConnect]) や, 読むものが無い (404), 読めない応答のときは,
 * キャッシュが今の ML-Studio の中身と合わないかもしれないので表示しない.
 */
val ApiProblem.canShowSnapshot: Boolean
    get() = when (this) {
        ApiProblem.Unreachable, ApiProblem.LostAfterSending, ApiProblem.TimedOut, is ApiProblem.ServerError -> true
        else -> false
    }

/**
 * ML-Studio との接続の画面の理由 [ConnectProblem] に読み替える. `GET /info` の結果を表示するときに使う.
 *
 * ML-Studio との接続の画面では, 404 は「スマホ用の API が無い」と読む (`/info` は必ずある経路のため).
 */
fun ApiProblem.toConnectProblem(): ConnectProblem =
    when (this) {
        // NoConnection は保存したものを使う問い合わせだけで起きる. ML-Studio との接続の画面は保存したものを直接渡すので来ないが,
        // when の全ての仲間を書く決まりのため, 一番近い「読めない」にする
        ApiProblem.NoConnection -> ConnectProblem.BrokenLink
        is ApiProblem.BadConnection -> problem
        ApiProblem.Unauthorized -> ConnectProblem.Unauthorized
        ApiProblem.TooManyFailures -> ConnectProblem.TooManyFailures
        ApiProblem.Unreachable, ApiProblem.LostAfterSending, ApiProblem.TimedOut -> ConnectProblem.Unreachable
        ApiProblem.NotFound -> ConnectProblem.NoMobileApi
        is ApiProblem.ServerError -> ConnectProblem.UnexpectedStatus(status)
        is ApiProblem.UnexpectedStatus -> ConnectProblem.UnexpectedStatus(status)
        ApiProblem.UnreadableBody -> ConnectProblem.UnreadableBody
    }

/**
 * ネットワークのエラー (ML-Studio に届かない, 時間切れ, 接続が切れた) か.
 *
 * ML-Studio を起動し直した直後など, 少し待てば読めることがある. 401, 404, 400 などの ML-Studio の応答は,
 * 待っても変わらないので含めない.
 */
val ApiProblem.isNetworkError: Boolean
    get() = when (this) {
        ApiProblem.Unreachable, ApiProblem.LostAfterSending, ApiProblem.TimedOut -> true
        else -> false
    }
