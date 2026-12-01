package io.github.victor_von_pooh.mlmobile.widget

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.data.RunningJobs
import io.github.victor_von_pooh.mlmobile.data.sortRunning
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable

/**
 * ウィジェットに出す学習の様子.
 *
 * 最後に読んだ結果を [WidgetStore] に覚え, ウィジェットはこれを描くだけにする
 * (描くたびに通信すると, ホーム画面の描き直しのたびに ML-Studio へ問い合わせてしまうため).
 * 覚える値は JSON にするので `@Serializable`. 問題の識別子と名前は, 押したときに学習のタブを開く頼みにも使う.
 * トークンと宛先 (URL) は持たない (ホーム画面に写る物に秘密を入れないため).
 */
@Serializable
sealed interface WidgetState {
    /** ML-Studio につないでいない. */
    @Serializable
    data object NotConnected : WidgetState

    /** つないでいるが, アプリで問題を選んでいない. どの問題にも実行中の学習が無い. */
    @Serializable
    data object NoProblem : WidgetState

    /** 選んだ問題 ([problemId], [problemName]) に学習がまだ無い. */
    @Serializable
    data class NoTraining(val problemId: String, val problemName: String) : WidgetState

    /**
     * 学習のジョブ 1 つ. 選んだ問題のジョブか, 問題を選んでいないときの実行中の学習 ([runningWidgetState]).
     *
     * @property state ジョブの状態の値 (`running` など. [JobState.of] で型にする)
     * @property epoch 今のエポック. 分からなければ null
     * @property epochTotal エポックの全体. 分からなければ null
     * @property jobId ジョブの識別子. 問題を選んでいないときの実行中の学習だけ持つ (押したときにその曲線まで開くため). 選んだ問題のジョブでは null
     * @property others 出したジョブのほかに実行中の学習が何件あるか. 問題を選んでいないときだけ 1 以上になる
     * @property connection 読んだときのつなぐ先の印 ([connectionKeyOf]). 問題を選んでいないときの実行中の学習だけ持つ
     *   (つなぐ先が替わったら捨て, 押したときも前の ML-Studio の問題を開かないため)
     */
    // jobId != null は「問題を選んでいないときの実行中の 1 件」の印を兼ねる (選んだ問題のジョブは null)
    @Serializable
    data class Job(
        val problemId: String,
        val problemName: String,
        val state: String?,
        val epoch: Int?,
        val epochTotal: Int?,
        val jobId: String? = null,
        val others: Int = 0,
        val connection: Int? = null,
    ) : WidgetState

    /** 学習の様子を読めなかった (前に読めた様子が無いとき). [needsReconnect] は 401 で, つなぎ直すと直る. */
    @Serializable
    data class Unreadable(
        val problemId: String,
        val problemName: String,
        val needsReconnect: Boolean,
    ) : WidgetState
}

/** 前に読めた様子を残したまま出す, 読み直しの失敗. */
@Serializable
enum class WidgetFailure {
    /** 読めなかった. 更新を押すとやり直せる. */
    Unreadable,

    /** 401. アプリでつなぎ直す. */
    Reconnect,
}

/**
 * 最後に読んだ様子 [state] と, その時刻 [updatedAtMillis] (エポックミリ秒).
 *
 * @property failure 読み直しに失敗したとき, [state] と [updatedAtMillis] は前に読めた物のまま残し, 失敗だけをここに持つ
 */
@Serializable
data class WidgetSnapshot(
    val state: WidgetState,
    val updatedAtMillis: Long,
    val failure: WidgetFailure? = null,
)

/**
 * アプリで選んでいる問題. ウィジェットが読めるよう, 選ぶたびに端末に覚える.
 *
 * @property connection 選んだときのつなぐ先の印 (宛先の文字から作る数. 宛先そのものは覚えない).
 *   つなぐ先が替わったら, この問題は別の ML-Studio の物なので忘れる
 */
@Serializable
data class WidgetProblem(val id: String, val name: String, val connection: Int)

/** つなぐ先の宛先 [url] から, [WidgetProblem.connection] の印を作る. */
fun connectionKeyOf(url: String): Int = url.hashCode()

/**
 * 読んだ結果から, ウィジェットに出す様子を決める.
 *
 * @param connected つなぐ先を覚えているか
 * @param problem アプリで選んでいる問題. 無ければ null
 * @param result 問題の学習のジョブの一覧 (新しい順) を読んだ結果. 読んでいなければ null
 * @param running 問題を選んでいないときに読む, 全ての問題の実行中の学習. 読んでいなければ null
 * @param connection 今のつなぐ先の印 ([connectionKeyOf]). 問題を選んでいないときの実行中の 1 件に持たせる
 */
fun widgetStateOf(
    connected: Boolean,
    problem: WidgetProblem?,
    result: ApiResult<List<TrainingJob>>?,
    running: ApiResult<RunningJobs>? = null,
    connection: Int? = null,
): WidgetState {
    if (!connected) return WidgetState.NotConnected
    if (problem == null) return runningWidgetState(running, connection)
    return when (result) {
        null -> WidgetState.Unreadable(problem.id, problem.name, needsReconnect = false)
        is ApiResult.Failed -> when (result.problem) {
            // つなぐ先の形が壊れているのは, 覚えていないのと同じ (つなぎ直すしかない)
            is ApiProblem.BadConnection, ApiProblem.NoConnection -> WidgetState.NotConnected
            ApiProblem.Unauthorized -> WidgetState.Unreadable(problem.id, problem.name, needsReconnect = true)
            else -> WidgetState.Unreadable(problem.id, problem.name, needsReconnect = false)
        }
        is ApiResult.Ok -> {
            // 動いているジョブを先に出し, 無ければ一番新しいジョブを出す
            val job = result.value.firstOrNull { it.jobState == JobState.Running || it.jobState == JobState.Finishing }
                ?: result.value.firstOrNull()
            if (job == null) {
                WidgetState.NoTraining(problem.id, problem.name)
            } else {
                val (current, total) = epochOf(job.epoch)
                WidgetState.Job(problem.id, problem.name, job.state, current, total)
            }
        }
    }
}

/**
 * 問題を選んでいないときの様子を, 全ての問題の実行中の学習 [running] から決める.
 *
 * 開始時刻が最も新しい 1 件を出し, 残りの件数を [WidgetState.Job.others] に入れる.
 * 実行中の学習が無いか, 読んでいないときは [WidgetState.NoProblem] にする. つなぐ先が無い失敗は [WidgetState.NotConnected].
 * 読めなかった失敗もここでは [WidgetState.NoProblem] にする. 前に読めた 1 件を残す判断は [mergeRunningSnapshot] が行う.
 */
fun runningWidgetState(running: ApiResult<RunningJobs>?, connection: Int? = null): WidgetState =
    when (running) {
        null -> WidgetState.NoProblem
        is ApiResult.Failed -> when (running.problem) {
            is ApiProblem.BadConnection, ApiProblem.NoConnection -> WidgetState.NotConnected
            else -> WidgetState.NoProblem
        }
        is ApiResult.Ok -> {
            val items = sortRunning(running.value.items)
            val first = items.firstOrNull()
            if (first == null) {
                WidgetState.NoProblem
            } else {
                val (current, total) = epochOf(first.job.epoch)
                WidgetState.Job(first.problem, first.problemName, first.job.state, current, total, first.job.job, items.size - 1, connection)
            }
        }
    }

/**
 * 新しく読んだ様子 [fresh] を, 前の様子 [previous] と合わせて覚える形にする.
 *
 * 読めなかったとき ([WidgetState.Unreadable]) は, 同じ問題の前に読めた様子があればそれと時刻を残し,
 * 失敗だけを [WidgetSnapshot.failure] に載せる (一時の失敗で, 見えていた様子を消さないため).
 */
fun mergeSnapshot(previous: WidgetSnapshot?, fresh: WidgetState, nowMillis: Long): WidgetSnapshot {
    if (fresh is WidgetState.Unreadable && previous != null) {
        val previousId = when (val state = previous.state) {
            is WidgetState.Job -> state.problemId
            is WidgetState.NoTraining -> state.problemId
            else -> null
        }
        if (previousId == fresh.problemId) {
            return previous.copy(failure = if (fresh.needsReconnect) WidgetFailure.Reconnect else WidgetFailure.Unreadable)
        }
    }
    return WidgetSnapshot(fresh, nowMillis)
}

/**
 * 問題を選んでいないときの様子を, 前の様子 [previous] と合わせて覚える形にする.
 *
 * 実行中の学習を読めなかった ([running] が失敗) とき, 前の様子が同じつなぐ先 [connection] の実行中の 1 件なら,
 * それと時刻を残して失敗だけを載せる (選んだ問題の [mergeSnapshot] と同じ. 一時の失敗で見えていた様子を消さないため).
 * 401 は [WidgetFailure.Reconnect]. つなぐ先が無い失敗 (未接続) と, 実行中の学習が 0 件の成功は, 新しい様子 [fresh] にする.
 */
fun mergeRunningSnapshot(
    previous: WidgetSnapshot?,
    fresh: WidgetState,
    running: ApiResult<RunningJobs>?,
    connection: Int?,
    nowMillis: Long,
): WidgetSnapshot {
    val kept = previous?.state as? WidgetState.Job
    if (running is ApiResult.Failed && fresh == WidgetState.NoProblem && kept?.jobId != null && kept.connection == connection) {
        return previous.copy(failure = if (running.problem == ApiProblem.Unauthorized) WidgetFailure.Reconnect else WidgetFailure.Unreadable)
    }
    return WidgetSnapshot(fresh, nowMillis)
}

/**
 * エポックの進みを整数の組にする. 全体が 0 以下, 有限でない, 今のエポックより小さいときは全体を分からないことにする
 * (「3 / 0」を出さないため. 学習のタブの `epochMessage` と同じ決め).
 */
private fun epochOf(epoch: EpochProgress?): Pair<Int?, Int?> {
    val current = epoch?.current?.takeIf { it.isFinite() } ?: return null to null
    val total = epoch.total?.takeIf { it.isFinite() && it > 0 && it >= current }
    return Math.round(current).toInt() to total?.let { Math.round(it).toInt() }
}

/**
 * ウィジェットの文の材料.
 *
 * @property problem 問題の行. 問題が決まらない様子では null
 * @property status 状態の行
 * @property statusSpoken 状態の行の読み上げ用の文 (「12 / 20」の「/」を読ませないため, エポックは言い換える)
 * @property notice 読み直しに失敗したときの 1 行. 失敗していなければ null
 * @property updated 最後に更新した時刻の行
 * @property compactStatus 小さい表示 ([WidgetSize.Small]) の 1 行に出す状態. 長い案内は短くする
 */
data class WidgetText(
    val problem: Message?,
    val status: Message,
    val statusSpoken: Message,
    val notice: Message?,
    val updated: Message,
    val compactStatus: Message,
)

/** ウィジェットを置く大きさの区分. */
enum class WidgetSize {
    /** 小さい表示. 横 2 マス × 縦 1 マスほどで, 状態の 1 行だけを出し, 更新のボタンは出さない. */
    Small,

    /** 通常の表示. 横 3 マス × 縦 2 マス以上で, 問題の名前, 状態, 更新の時刻, 更新のボタンを出す. */
    Regular,
}

/**
 * この幅か高さに届かないウィジェットを [WidgetSize.Small] にする.
 * Responsive の `LocalSize` は, [TrainingWidget] が持つ 2 つの目安 (110 × 40dp と 180 × 100dp) のどちらかになる.
 */
private val REGULAR_MIN_HEIGHT = 100.dp
private val REGULAR_MIN_WIDTH = 180.dp

/** ホーム画面で割り当てられた大きさ [width] × [height] から, 大きさの区分を決める. */
fun widgetSizeOf(width: Dp, height: Dp): WidgetSize =
    if (width < REGULAR_MIN_WIDTH || height < REGULAR_MIN_HEIGHT) WidgetSize.Small else WidgetSize.Regular

/**
 * 読み上げる文を, 大きさ [size] ごとに並べる.
 *
 * どちらの大きさでも問題の名前と状態を含める (小さい大きさは見える文字が状態だけなので, 読み上げで補う).
 * 最後に, 押すと学習のタブが開くことを添える. 小さい大きさでは更新の時刻を読まない (見えていないため).
 */
fun spokenParts(text: WidgetText, size: WidgetSize): List<Message> =
    listOfNotNull(
        text.problem,
        text.statusSpoken,
        text.notice,
        text.updated.takeIf { size == WidgetSize.Regular },
        Message(R.string.widget_open_spoken),
    )

private val UPDATED_FORMAT = DateTimeFormatter.ofPattern("H:mm")

/**
 * 様子 [snapshot] を文の材料にする. null なら, まだ更新していない.
 *
 * @param zone 時刻を出す時刻帯
 */
fun widgetText(snapshot: WidgetSnapshot?, zone: ZoneId = ZoneId.systemDefault()): WidgetText {
    if (snapshot == null) {
        val never = Message(R.string.widget_never_updated)
        return WidgetText(null, never, never, null, Message(R.string.value_none), never)
    }
    val state = snapshot.state
    val time = Instant.ofEpochMilli(snapshot.updatedAtMillis).atZone(zone).format(UPDATED_FORMAT)
    val updated = Message(R.string.widget_updated, listOf(time))
    val name = when (state) {
        is WidgetState.NoTraining -> state.problemName
        is WidgetState.Job -> state.problemName
        is WidgetState.Unreadable -> state.problemName
        WidgetState.NotConnected, WidgetState.NoProblem -> null
    }
    val problem = name?.let { Message(R.string.widget_problem, listOf(it)) }
    val notice = when (snapshot.failure) {
        WidgetFailure.Unreadable -> Message(R.string.widget_notice_unreadable)
        WidgetFailure.Reconnect -> Message(R.string.widget_reconnect)
        null -> null
    }
    val status: Message
    var compact: Message? = null
    var spoken: Message? = null
    when (state) {
        WidgetState.NotConnected -> {
            status = Message(R.string.widget_not_connected)
            compact = Message(R.string.widget_not_connected_compact)
        }
        WidgetState.NoProblem -> {
            status = Message(R.string.widget_no_problem)
            compact = Message(R.string.widget_no_problem_compact)
        }
        is WidgetState.NoTraining -> {
            status = Message(R.string.widget_no_training)
            compact = Message(R.string.widget_no_training_compact)
        }
        is WidgetState.Unreadable -> {
            status = Message(if (state.needsReconnect) R.string.widget_reconnect else R.string.widget_unreadable)
            compact = Message(if (state.needsReconnect) R.string.widget_reconnect_compact else R.string.widget_unreadable_compact)
        }
        is WidgetState.Job -> {
            status = withOthers(jobMessage(state), state.others)
            if (JobState.of(state.state) == JobState.Running && state.epoch != null && state.epochTotal != null) {
                spoken = withOthers(Message(R.string.widget_running_spoken, listOf(state.epoch, state.epochTotal)), state.others)
            }
        }
    }
    return WidgetText(problem, status, spoken ?: status, notice, updated, compact ?: status)
}

/** 状態の文 [message] に「(ほか N 件)」を添える. [others] が 0 のときは [message] のまま. */
fun withOthers(message: Message, others: Int): Message =
    if (others > 0) Message(R.string.widget_with_others, listOf(message, others)) else message

/** ジョブの状態の行. 動いている間は「実行中 12 / 20」, 終わった後は通知と同じ文. 状態の語は学習のタブと同じ. */
private fun jobMessage(job: WidgetState.Job): Message =
    when (JobState.of(job.state)) {
        JobState.Running ->
            when {
                job.epoch != null && job.epochTotal != null ->
                    Message(R.string.widget_running_of, listOf(job.epoch, job.epochTotal))
                job.epoch != null -> Message(R.string.widget_running_current, listOf(job.epoch))
                else -> Message(R.string.job_state_running)
            }
        JobState.Finishing -> Message(R.string.job_state_finishing)
        JobState.Completed -> Message(R.string.notification_training_completed)
        JobState.Stopped -> Message(R.string.notification_training_stopped)
        JobState.Failed -> Message(R.string.notification_training_failed)
        JobState.Unknown -> Message(R.string.job_state_unknown)
    }
