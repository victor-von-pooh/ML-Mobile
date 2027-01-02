package io.github.victor_von_pooh.mlmobile.widget

import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.data.RunningJobs
import io.github.victor_von_pooh.mlmobile.data.sortRunning
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable
import io.github.victor_von_pooh.mlmobile.ui.training.formatCount
import io.github.victor_von_pooh.mlmobile.ui.training.jobStateName
import io.github.victor_von_pooh.mlmobile.ui.training.usableTotal

/**
 * ウィジェットに表示する学習の状態.
 *
 * 最後に読んだ結果を [WidgetStore] に保存し, ウィジェットはこれを描くだけにする
 * (描くたびに通信すると, ホーム画面の描き直しのたびに ML-Studio へ問い合わせてしまうため).
 * 保存する値は JSON にするので `@Serializable`. 問題の識別子と名前はタップしたときに学習のタブを開く要求にも使う.
 * トークンと宛先 (URL) は持たない (ホーム画面に写るものに秘密を入れないため).
 */
@Serializable
sealed interface WidgetState {
    /** ML-Studio に接続していない. */
    @Serializable
    data object NotConnected : WidgetState

    /** 接続しているが, アプリで問題を選んでいない. どの問題にも実行中の学習が無い. */
    @Serializable
    data object NoProblem : WidgetState

    /** 選んだ問題 ([problemId], [problemName]) に学習がまだ無い. */
    @Serializable
    data class NoTraining(val problemId: String, val problemName: String) : WidgetState

    /**
     * 学習のジョブ 1 つ. 選んだ問題のジョブか, 問題を選んでいないときの実行中の学習 ([runningWidgetState]).
     *
     * @property state ジョブの状態の値 (`running` など. [JobState.of] で型にする)
     * @property epoch 今のエポック. 分からないときと, 件数で数える学習では null
     * @property epochTotal エポックの全体. 分からないときと, 件数で数える学習では null
     * @property jobId ジョブの識別子. 問題を選んでいないときの実行中の学習だけ持つ (タップしたときにその曲線まで開くため). 選んだ問題のジョブでは null
     * @property others 表示したジョブのほかに実行中の学習が何件あるか. 問題を選んでいないときだけ 1 以上になる
     * @property connection 読んだときの接続先のキー ([connectionKeyOf]). 問題を選んでいないときの実行中の学習だけ持つ
     *   (接続先が替わったら捨て, タップしたときも前の ML-Studio の問題を開かないため)
     * @property items 件数で数える学習の, 終えた件数. 分からないときと, エポックで数える学習では null
     * @property itemsTotal 件数で数える学習の, 全体の件数. 分からないときと, エポックで数える学習では null
     */
    // jobId != null は「問題を選んでいないときの実行中の 1 件」のフラグを兼ねる (選んだ問題のジョブは null)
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
        // 状態の名前 (ML-Studio が返す). 古い ML-Studio と, 名前を持つ前に保存した状態は null
        val stateName: String? = null,
        val items: Int? = null,
        val itemsTotal: Int? = null,
    ) : WidgetState

    /** 学習の状態を読めなかった (前に読めた状態が無いとき). [needsReconnect] は 401 で, 接続し直すと直る. */
    @Serializable
    data class Unreadable(
        val problemId: String,
        val problemName: String,
        val needsReconnect: Boolean,
    ) : WidgetState
}

/** 前に読めた状態を残したまま表示する, 再読み込みの失敗. */
@Serializable
enum class WidgetFailure {
    /** 読めなかった. 更新をタップするとやり直せる. */
    Unreadable,

    /** 401. アプリで接続し直す. */
    Reconnect,
}

/**
 * 最後に読んだ状態 [state] と, その時刻 [updatedAtMillis] (エポックミリ秒).
 *
 * @property failure 再読み込みに失敗したとき, [state] と [updatedAtMillis] は前に読めたもののまま残し, 失敗だけをここに持つ
 */
@Serializable
data class WidgetSnapshot(
    val state: WidgetState,
    val updatedAtMillis: Long,
    val failure: WidgetFailure? = null,
)

/**
 * アプリで選んでいる問題. ウィジェットが読めるよう, 選ぶたびに端末に保存する.
 *
 * @property connection 選んだときの接続先のキー (宛先の文字から作る数. 宛先そのものは保存しない).
 *   接続先が替わったら, この問題は別の ML-Studio のものなので忘れる
 */
@Serializable
data class WidgetProblem(val id: String, val name: String, val connection: Int)

/** 接続先の宛先 [url] から, [WidgetProblem.connection] のキーを作る. */
fun connectionKeyOf(url: String): Int = url.hashCode()

/**
 * 読んだ結果から, ウィジェットに表示する状態を決める.
 *
 * @param connected 接続先を保存しているか
 * @param problem アプリで選んでいる問題. 無ければ null
 * @param result 問題の学習のジョブの一覧 (新しい順) を読んだ結果. 読んでいなければ null
 * @param running 問題を選んでいないときに読む, 全ての問題の実行中の学習. 読んでいなければ null
 * @param connection 今の接続先のキー ([connectionKeyOf]). 問題を選んでいないときの実行中の 1 件に持たせる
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
            // 接続先の形が壊れているのは保存していないのと同じ (接続し直すしかない)
            is ApiProblem.BadConnection, ApiProblem.NoConnection -> WidgetState.NotConnected
            ApiProblem.Unauthorized -> WidgetState.Unreadable(problem.id, problem.name, needsReconnect = true)
            else -> WidgetState.Unreadable(problem.id, problem.name, needsReconnect = false)
        }
        is ApiResult.Ok -> {
            // 動いているジョブを先に表示し, 無ければ一番新しいジョブを表示する
            val job = result.value.firstOrNull { it.jobState == JobState.Running || it.jobState == JobState.Finishing }
                ?: result.value.firstOrNull()
            if (job == null) {
                WidgetState.NoTraining(problem.id, problem.name)
            } else {
                WidgetState.Job(problem.id, problem.name, job.state, null, null, stateName = job.stateName).withProgress(job)
            }
        }
    }
}

/**
 * 問題を選んでいないときの状態を, 全ての問題の実行中の学習 [running] から決める.
 *
 * 開始時刻が最も新しい 1 件を表示し, 残りの件数を [WidgetState.Job.others] に入れる.
 * 実行中の学習が無いか, 読んでいないときは [WidgetState.NoProblem] にする. 接続先が無い失敗は [WidgetState.NotConnected].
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
                WidgetState.Job(
                    first.problem, first.problemName, first.job.state, null, null, first.job.job, items.size - 1, connection,
                    stateName = first.job.stateName,
                ).withProgress(first.job)
            }
        }
    }

/**
 * 新しく読んだ状態 [fresh] を, 前の状態 [previous] と合わせて保存する形にする.
 *
 * 読めなかったとき ([WidgetState.Unreadable]) は, 同じ問題の前に読めた状態があればそれと時刻を残し,
 * 失敗だけを [WidgetSnapshot.failure] に載せる (一時の失敗で, 見えていた状態を消さないため).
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
 * 問題を選んでいないときの状態を, 前の状態 [previous] と合わせて保存する形にする.
 *
 * 実行中の学習を読めなかった ([running] が失敗) とき, 前の状態が同じ接続先 [connection] の実行中の 1 件なら,
 * それと時刻を残して失敗だけを載せる (選んだ問題の [mergeSnapshot] と同じ. 一時の失敗で見えていた状態を消さないため).
 * 401 は [WidgetFailure.Reconnect]. 接続先が無い失敗 (未接続) と, 実行中の学習が 0 件の成功は新しい状態 [fresh] にする.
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

/** ジョブ [job] の進み具合を入れる. 件数で数える学習は件数だけ, 他はエポックだけを入れる. */
private fun WidgetState.Job.withProgress(job: TrainingJob): WidgetState.Job =
    if (job.countsItems) {
        val (current, total) = wholeNumbers(job.itemCount?.current, job.itemCount?.total)
        copy(items = current, itemsTotal = total)
    } else {
        val (current, total) = wholeNumbers(job.epoch?.current, job.epoch?.total)
        copy(epoch = current, epochTotal = total)
    }

/** 今の数と全体の数を整数の組にする. 使えない全体の数は分からないことにする (学習のタブと同じ [usableTotal]). */
private fun wholeNumbers(current: Double?, total: Double?): Pair<Int?, Int?> {
    val now = current?.takeIf { it.isFinite() } ?: return null to null
    return Math.round(now).toInt() to usableTotal(now, total)?.let { Math.round(it).toInt() }
}

/**
 * ウィジェットの文の入力データ.
 *
 * @property problem 問題の行. 問題が決まらない状態では null
 * @property status 状態の行
 * @property statusSpoken 状態の行の読み上げ用の文 (「12 / 20」の「/」を読ませないため, エポックと件数は言い換える)
 * @property notice 再読み込みに失敗したときの 1 行. 失敗していなければ null
 * @property updated 最後に更新した時刻の行
 * @property compactStatus 小さい表示 ([WidgetSize.Small]) の 1 行に表示する状態. 長い案内は短くする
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
    /** 小さい表示. 横 2 マス × 縦 1 マスほどで, 状態の 1 行だけを表示し, 更新のボタンは表示しない. */
    Small,

    /** 通常の表示. 横 3 マス × 縦 2 マス以上で, 問題の名前, 状態, 更新の時刻, 更新のボタンを表示する. */
    Regular,
}

/**
 * この幅か高さに届かないウィジェットを [WidgetSize.Small] にする.
 * Responsive の `LocalSize` は [TrainingWidget] が持つ 2 つの目安 (110 × 40dp と 180 × 100dp) のどちらかになる.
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
 * 最後に, タップすると学習のタブが開くことを添える. 小さい大きさでは更新の時刻を読まない (見えていないため).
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
 * 状態 [snapshot] を文の入力データにする. null なら, まだ更新していない.
 *
 * @param names ML-Studio から受け取った名前の表. 「実行中 12 / 20」の「実行中」に使う
 * @param zone 時刻を表示するタイムゾーン
 */
fun widgetText(snapshot: WidgetSnapshot?, names: ScreenNames, zone: ZoneId = ZoneId.systemDefault()): WidgetText {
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
            val job = jobText(state, names)
            status = withOthers(job.status, state.others)
            spoken = withOthers(job.spoken, state.others)
        }
    }
    return WidgetText(problem, status, spoken ?: status, notice, updated, compact ?: status)
}

/** 状態の文 [message] に「(ほか N 件)」を添える. [others] が 0 のときは [message] のまま. */
fun withOthers(message: Message, others: Int): Message =
    if (others > 0) Message(R.string.widget_with_others, listOf(message, others)) else message

/**
 * 「実行中 12 / 20」の「実行中」. ML-Studio が返す段階の状態の名前の表 ([ScreenNames.STATES] の `running`) から出す.
 * 表に無ければ値のまま. ウィジェットとタイルが使う.
 */
fun runningName(names: ScreenNames): String = names.name(ScreenNames.STATES, RUNNING_KEY)

/** 段階の状態の名前の表の, 実行中のキー. */
private const val RUNNING_KEY = "running"

/** 状態の行 [status] と, その読み上げ用の文 [spoken]. 言い換えが要らなければ同じ文. */
data class StatusText(val status: Message, val spoken: Message = status)

/**
 * 動いているジョブ [job] の状態の文. エポックで数える学習は「実行中 12 / 20」, 件数で数える学習は「実行中 300 / 1,200 件」.
 * 数が分からなければ状態の名前だけにする. ウィジェットとタイルが使う.
 */
fun runningText(job: WidgetState.Job, names: ScreenNames): StatusText {
    val running = runningName(names)
    return when {
        job.items != null && job.itemsTotal != null -> {
            val args = listOf(running, formatCount(job.items), formatCount(job.itemsTotal))
            StatusText(Message(R.string.widget_running_items_of, args), Message(R.string.widget_running_items_spoken, args))
        }
        job.items != null -> StatusText(Message(R.string.widget_running_items_current, listOf(running, formatCount(job.items))))
        job.epoch != null && job.epochTotal != null -> {
            val args = listOf(running, job.epoch, job.epochTotal)
            StatusText(Message(R.string.widget_running_of, args), Message(R.string.widget_running_spoken, args))
        }
        job.epoch != null -> StatusText(Message(R.string.widget_running_current, listOf(running, job.epoch)))
        else -> StatusText(jobStateName(job.stateName, job.state))
    }
}

/** ジョブの状態の文. 動いている間は [runningText], 終わった後は通知と同じ文. 状態の語は学習のタブと同じ. */
private fun jobText(job: WidgetState.Job, names: ScreenNames): StatusText =
    when (JobState.of(job.state)) {
        JobState.Running -> runningText(job, names)
        JobState.Finishing, JobState.Unknown -> StatusText(jobStateName(job.stateName, job.state))
        JobState.Completed -> StatusText(Message(R.string.notification_training_completed))
        JobState.Stopped -> StatusText(Message(R.string.notification_training_stopped))
        JobState.Failed -> StatusText(Message(R.string.notification_training_failed))
    }
