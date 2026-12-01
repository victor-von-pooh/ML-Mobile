package io.github.victor_von_pooh.mlmobile.tile

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.widget.WidgetFailure
import io.github.victor_von_pooh.mlmobile.widget.WidgetSnapshot
import io.github.victor_von_pooh.mlmobile.widget.WidgetState
import io.github.victor_von_pooh.mlmobile.widget.withOthers

/**
 * クイック設定のタイルに出す文の材料.
 *
 * 様子はホーム画面のウィジェットと同じ物 ([WidgetSnapshot]) を使い, ここでは文を選ぶだけにする.
 * 問題の名前は含めない (クイック設定は画面のロックの上からも開けるため).
 *
 * @property status 副題に出す状態. 狭い所に出るので短い語にする
 * @property statusSpoken 状態の読み上げ用の文 (「3 / 10」の「/」を読ませないため, エポックは言い換える)
 * @property notice 読み直しに失敗して前の様子を出しているときの, 読み上げに足す 1 文. 失敗していなければ null.
 *   見た目では副題に「(古い)」を添える
 * @property active タイルを明るく出す (`STATE_ACTIVE`) か. 学習が動いている間だけ true
 */
data class TileText(
    val status: Message,
    val statusSpoken: Message,
    val notice: Message?,
    val active: Boolean,
)

/** 覚えた様子 [snapshot] から, タイルの文を決める. null なら, まだ一度も読んでいない. */
fun tileTextOf(snapshot: WidgetSnapshot?): TileText {
    if (snapshot == null) {
        val never = Message(R.string.widget_never_updated)
        return TileText(never, never, notice = null, active = false)
    }
    val notice = when (snapshot.failure) {
        WidgetFailure.Unreadable -> Message(R.string.widget_notice_unreadable)
        WidgetFailure.Reconnect -> Message(R.string.widget_reconnect_compact)
        null -> null
    }
    return when (val state = snapshot.state) {
        WidgetState.NotConnected ->
            TileText(Message(R.string.tile_not_connected), Message(R.string.widget_not_connected_compact), notice, false)
        WidgetState.NoProblem -> plain(Message(R.string.tile_no_problem), notice)
        is WidgetState.NoTraining -> plain(Message(R.string.tile_no_training), notice)
        is WidgetState.Unreadable ->
            if (state.needsReconnect) {
                TileText(Message(R.string.tile_reconnect), Message(R.string.widget_reconnect_compact), notice, false)
            } else {
                TileText(Message(R.string.tile_unreadable), Message(R.string.widget_unreadable_compact), notice, false)
            }
        is WidgetState.Job -> jobText(state, notice).withOthers(state.others)
    }
}

/** 実行中の学習がほかにもあるとき, 状態に「(ほか N 件)」を添える. 名前は足さない. */
private fun TileText.withOthers(others: Int): TileText =
    copy(status = withOthers(status, others), statusSpoken = withOthers(statusSpoken, others))

private fun plain(status: Message, notice: Message?) = TileText(status, status, notice, active = false)

/** ジョブの状態の文. 動いている間は「実行中 3 / 10」, 他は学習のタブと同じ状態の語. */
private fun jobText(job: WidgetState.Job, notice: Message?): TileText =
    when (JobState.of(job.state)) {
        JobState.Running -> {
            val epoch = job.epoch
            val total = job.epochTotal
            when {
                epoch != null && total != null -> TileText(
                    Message(R.string.widget_running_of, listOf(epoch, total)),
                    Message(R.string.widget_running_spoken, listOf(epoch, total)),
                    notice,
                    active = true,
                )
                epoch != null -> Message(R.string.widget_running_current, listOf(epoch)).let { TileText(it, it, notice, true) }
                else -> Message(R.string.job_state_running).let { TileText(it, it, notice, true) }
            }
        }
        JobState.Finishing -> Message(R.string.job_state_finishing).let { TileText(it, it, notice, true) }
        JobState.Completed -> plain(Message(R.string.job_state_completed), notice)
        JobState.Stopped -> plain(Message(R.string.job_state_stopped), notice)
        JobState.Failed -> plain(Message(R.string.job_state_failed), notice)
        JobState.Unknown -> plain(Message(R.string.job_state_unknown), notice)
    }

/**
 * 覚えた様子がこれより古ければ, タイルを開いたときに読み直す (ミリ秒. 5 分).
 * ウィジェットの定期の仕事 (15 分) より短く, クイック設定を開くたびには通信しない長さ.
 */
const val TILE_STALE_MILLIS: Long = 5 * 60 * 1000L

/**
 * タイルを開いたときに読み直すかを決める. 覚えた様子が無いか, [TILE_STALE_MILLIS] より古いときに読み直す.
 * 覚えた時刻が今より後にある (端末の時計を戻した) ときも読み直す (古さを測れないため).
 *
 * 未接続 ([WidgetState.NotConnected]) のときは, 新しくても読み直す. 未接続は読み直しても通信せず,
 * つなぎ直した後の様子をすぐ出せるため (ウィジェットが無いと, つなぎ直しても覚えた「未接続」が消えない).
 * 問題を選んでいないときは, 全ての問題の実行中の学習を読むので, ほかの様子と同じく 5 分で読み直す.
 *
 * 読めなかったときは覚えた時刻が進まないので, ML-Studio が止まっている間は, 5 分を過ぎた後は開くたびに読み直す.
 * 走っている読み直しは使い回すので, 読み直しは重ならない ([io.github.victor_von_pooh.mlmobile.widget.TrainingWidgetUpdater.reloadForTile]).
 *
 * @param nowMillis 今の時刻 (エポックミリ秒)
 */
fun needsTileReload(snapshot: WidgetSnapshot?, nowMillis: Long): Boolean {
    if (snapshot == null) return true
    if (snapshot.state == WidgetState.NotConnected) return true
    val age = nowMillis - snapshot.updatedAtMillis
    return age < 0 || age >= TILE_STALE_MILLIS
}
