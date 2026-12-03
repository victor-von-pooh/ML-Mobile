package io.github.victor_von_pooh.mlmobile.ui.photo

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.apiProblemMessage
import java.util.Locale

// 写真で推論の値から画面の文への振り分け. 文でなく strings.xml の番号 (Message) を返す
// (JVM の単体テストで振り分けを確認できるようにするため. ui/results/ResultsLabels.kt と同じ考え).

/**
 * 確からしさ [probability] (0 から 1 の割合) を百分率の文字にする. 例: 0.873 は「87.3%」.
 * 範囲の外は 0 から 1 に収め, 数でない値 (NaN) は「-」にする.
 *
 * `Locale.ROOT` は, 端末の言語によらず小数点を「.」にするための指定 (言語によっては「,」になるため).
 */
fun percentText(probability: Double): String {
    if (probability.isNaN()) return "-"
    return String.format(Locale.ROOT, "%.1f%%", probability.coerceIn(0.0, 1.0) * 100)
}

/**
 * 推論に使うパッケージの識別子. 選んだパッケージ [selected] が一覧 [bundles] にあればそれ, 無ければ (まだ選んでいない,
 * 再読み込みで一覧から消えた) 一覧の先頭. 一覧が空か読めていなければ null.
 */
fun effectiveBundle(bundles: List<PhotoBundle>?, selected: String?): String? =
    bundles?.firstOrNull { it.id == selected }?.id ?: bundles?.firstOrNull()?.id

/**
 * 写真を送った後の失敗 [problem] の文 (何が起きたか + 何をするか). 番号は画面に表示しない.
 *
 * 写真の経路で意味が決まる番号は ML-Studio の文の意味に合わせてここで選び, 他は共通の文 ([apiProblemMessage]) を使う.
 * - 400: 写真が読めない, またはこのパッケージが写真を受け付けない (番号が同じで, 次の操作も「別の写真か別のパッケージ」で同じ)
 * - 413: 写真が大きすぎる. 415: JPEG と PNG 以外
 * - 429: 他の写真を処理中 (ML-Studio は写真を同時に 3 つまで受け付ける)
 * - 404: パッケージが無い
 */
fun photoProblemMessage(problem: ApiProblem): Message =
    when (problem) {
        ApiProblem.TooManyFailures -> Message(R.string.photo_problem_busy)
        ApiProblem.NotFound -> Message(R.string.photo_problem_not_found)
        ApiProblem.Unreachable, ApiProblem.LostAfterSending -> Message(R.string.photo_problem_unreachable)
        ApiProblem.TimedOut -> Message(R.string.photo_problem_timed_out)
        is ApiProblem.ServerError -> Message(R.string.photo_problem_server_error)
        is ApiProblem.UnexpectedStatus ->
            when (problem.status) {
                400 -> Message(R.string.photo_problem_unreadable)
                413 -> Message(R.string.photo_problem_too_large)
                415 -> Message(R.string.photo_problem_unsupported)
                else -> apiProblemMessage(problem)
            }
        else -> apiProblemMessage(problem)
    }

/**
 * 同じ写真を送り直して成功する可能性があるか. 待てば成功する理由 (接続できない, 処理中, ML-Studio の不調) だけ真.
 * 写真そのものの問題 (読めない, 大きすぎる, 種類) とパッケージが無いことは, 同じ写真を送り直しても同じ結果なので偽
 * (利用者は別の写真か別のパッケージを選ぶ). 接続先の見直しが必要な理由も偽 (ML-Studio との接続の画面へ案内する).
 */
fun canResend(problem: ApiProblem): Boolean =
    when (problem) {
        ApiProblem.Unreachable, ApiProblem.LostAfterSending, ApiProblem.TimedOut, ApiProblem.TooManyFailures, is ApiProblem.ServerError, ApiProblem.UnreadableBody -> true
        is ApiProblem.UnexpectedStatus -> problem.status !in setOf(400, 413, 415)
        else -> false
    }

/** 写真を送れる形にできなかった理由 [failure] の文. */
fun prepareFailureMessage(failure: PrepareFailure): Message =
    when (failure) {
        PrepareFailure.Unreadable -> Message(R.string.photo_failure_unreadable)
        PrepareFailure.TooLarge -> Message(R.string.photo_failure_too_large)
        PrepareFailure.NoCamera -> Message(R.string.photo_failure_no_camera)
    }

/** まとめて送るとき, 失敗した写真の後をどうするか. */
enum class BatchFailureKind {
    /** この写真だけの問題 (大きすぎる, 読めないなど). 次の写真は続けて送る. */
    PerPhoto,

    /** ML-Studio の不調 (接続できない, タイムアウト, 内部の不具合). 続くようなら止める. */
    Trouble,

    /** 続けても同じ失敗を重ねる (他の写真を処理中の 429 が送り直しても続く, 接続の見直し, パッケージが無い). すぐ止める. */
    Stop,
}

/**
 * まとめて送った 1 枚の失敗 [problem] の扱い. 429 (他の写真を処理中) は呼ぶ側が 1 回送り直した後の結果なので,
 * 429, 接続先の見直しが必要な理由, パッケージが無い理由では送り続けずに止める.
 */
fun batchFailureKind(problem: ApiProblem): BatchFailureKind =
    when (problem) {
        ApiProblem.TooManyFailures, ApiProblem.NoConnection, is ApiProblem.BadConnection,
        ApiProblem.Unauthorized, ApiProblem.NotFound -> BatchFailureKind.Stop
        ApiProblem.Unreachable, ApiProblem.LostAfterSending, ApiProblem.TimedOut, is ApiProblem.ServerError, ApiProblem.UnreadableBody ->
            BatchFailureKind.Trouble
        is ApiProblem.UnexpectedStatus ->
            if (problem.status in setOf(400, 413, 415)) BatchFailureKind.PerPhoto else BatchFailureKind.Trouble
    }

/**
 * まとめて送った写真の失敗 [problem] の文. 1 枚ずつの送り直しのボタンが無いので, 「もう一度送ってください」で終わる
 * 1 枚用の文は使わず, 待ってから写真を選び直す案内にする. 写真そのものの理由は 1 枚用の文と同じ.
 */
fun batchProblemMessage(problem: ApiProblem): Message =
    when (problem) {
        ApiProblem.TooManyFailures -> Message(R.string.photo_batch_problem_busy)
        ApiProblem.NoConnection -> Message(R.string.photo_batch_problem_connection_changed)
        ApiProblem.Unreachable, ApiProblem.LostAfterSending -> Message(R.string.photo_batch_problem_unreachable)
        ApiProblem.TimedOut -> Message(R.string.photo_batch_problem_timed_out)
        is ApiProblem.ServerError -> Message(R.string.photo_batch_problem_server_error)
        else -> photoProblemMessage(problem)
    }

/** 止めた理由 [problem] の短い要約. 読み上げで伝える文 (まとめて送る状態の 1 行) に入れる. */
fun batchStopReason(problem: ApiProblem): Message =
    when (problem) {
        ApiProblem.TooManyFailures -> Message(R.string.photo_batch_reason_busy)
        ApiProblem.NoConnection -> Message(R.string.photo_batch_reason_connection_changed)
        ApiProblem.NotFound -> Message(R.string.photo_batch_reason_not_found)
        ApiProblem.Unauthorized, is ApiProblem.BadConnection -> Message(R.string.photo_batch_reason_connection)
        else -> Message(R.string.photo_batch_reason_trouble)
    }
