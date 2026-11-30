package io.github.victor_von_pooh.mlmobile.widget

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable

/**
 * ウィジェットに出す学習の様子. 最後に読んだ結果を [WidgetStore] に覚え, ウィジェットはこれを描くだけにする
 * (描くたびに通信すると, ホーム画面の描き直しのたびに ML-Studio へ問い合わせてしまうため).
 *
 * 覚える値は JSON にするので `@Serializable`. 問題の識別子と名前は, ウィジェットを押したときに学習のタブを開く頼みにも使う.
 * トークンと宛先 (URL) は持たない (ホーム画面に写る物に秘密を入れないため).
 */
@Serializable
sealed interface WidgetState {
    /** ML-Studio につないでいない. */
    @Serializable
    data object NotConnected : WidgetState

    /** つないでいるが, アプリで問題を選んでいない. */
    @Serializable
    data object NoProblem : WidgetState

    /** 選んだ問題 ([problemId], [problemName]) に学習がまだ無い. */
    @Serializable
    data class NoTraining(val problemId: String, val problemName: String) : WidgetState

    /**
     * 選んだ問題の学習のジョブ 1 つ.
     *
     * @property state ジョブの状態の値 (`running` など. [JobState.of] で型にする)
     * @property epoch 今のエポック. 分からなければ null
     * @property epochTotal エポックの全体. 分からなければ null
     */
    @Serializable
    data class Job(
        val problemId: String,
        val problemName: String,
        val state: String?,
        val epoch: Int?,
        val epochTotal: Int?,
    ) : WidgetState

    /** 学習の様子を読めなかった. [needsReconnect] は 401 (トークンが合わない) で, つなぎ直すと直る. */
    @Serializable
    data class Unreadable(
        val problemId: String,
        val problemName: String,
        val needsReconnect: Boolean,
    ) : WidgetState
}

/** 最後に読んだ様子 [state] と, 読んだ時刻 [updatedAtMillis] (エポックミリ秒). */
@Serializable
data class WidgetSnapshot(val state: WidgetState, val updatedAtMillis: Long)

/** アプリで選んでいる問題. ウィジェットが読めるよう, 選ぶたびに端末に覚える. */
@Serializable
data class WidgetProblem(val id: String, val name: String)

/**
 * 読んだ結果から, ウィジェットに出す様子を決める.
 *
 * @param connected つなぐ先を覚えているか
 * @param problem アプリで選んでいる問題. 無ければ null
 * @param result 問題の学習のジョブの一覧 (新しい順) を読んだ結果. 読んでいなければ null
 */
fun widgetStateOf(
    connected: Boolean,
    problem: WidgetProblem?,
    result: ApiResult<List<TrainingJob>>?,
): WidgetState {
    if (!connected) return WidgetState.NotConnected
    if (problem == null) return WidgetState.NoProblem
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
 * エポックの進みを整数の組にする. 全体が 0 以下, 有限でない, 今のエポックより小さいときは全体を分からないことにする
 * (「3 / 0」を出さないため. 学習のタブの `epochMessage` と同じ決め).
 */
private fun epochOf(epoch: EpochProgress?): Pair<Int?, Int?> {
    val current = epoch?.current?.takeIf { it.isFinite() } ?: return null to null
    val total = epoch.total?.takeIf { it.isFinite() && it > 0 && it >= current }
    return Math.round(current).toInt() to total?.let { Math.round(it).toInt() }
}

/**
 * ウィジェットの 3 行の文の材料.
 *
 * @property problem 問題の行. 問題が決まらない様子では null
 * @property status 状態の行
 * @property updated 最後に更新した時刻の行
 */
data class WidgetText(val problem: Message?, val status: Message, val updated: Message)

private val UPDATED_FORMAT = DateTimeFormatter.ofPattern("H:mm")

/**
 * 様子 [state] を 3 行の文の材料にする. [snapshot] が null なら, まだ読んでいない.
 *
 * @param hideName 問題の名前を隠すか. 画面がロックされている間は隠す (通知がロック画面で名前を隠す決めと合わせる)
 * @param zone 時刻を出す時刻帯
 */
fun widgetText(snapshot: WidgetSnapshot?, hideName: Boolean, zone: ZoneId = ZoneId.systemDefault()): WidgetText {
    if (snapshot == null) {
        return WidgetText(null, Message(R.string.widget_never_updated), Message(R.string.value_none))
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
    val problem = name?.let {
        if (hideName) Message(R.string.widget_problem_hidden) else Message(R.string.widget_problem, listOf(it))
    }
    val status = when (state) {
        WidgetState.NotConnected -> Message(R.string.widget_not_connected)
        WidgetState.NoProblem -> Message(R.string.widget_no_problem)
        is WidgetState.NoTraining -> Message(R.string.widget_no_training)
        is WidgetState.Unreadable ->
            Message(if (state.needsReconnect) R.string.widget_reconnect else R.string.widget_unreadable)
        is WidgetState.Job -> jobMessage(state)
    }
    return WidgetText(problem, status, updated)
}

/** ジョブの状態の行. 動いている間は「学習中 12 / 20」, 終わった後は状態の文. */
private fun jobMessage(job: WidgetState.Job): Message =
    when (JobState.of(job.state)) {
        JobState.Running ->
            when {
                job.epoch != null && job.epochTotal != null ->
                    Message(R.string.widget_running_of, listOf(job.epoch, job.epochTotal))
                job.epoch != null -> Message(R.string.widget_running_current, listOf(job.epoch))
                else -> Message(R.string.widget_running)
            }
        JobState.Finishing -> Message(R.string.widget_finishing)
        JobState.Completed -> Message(R.string.widget_completed)
        JobState.Stopped -> Message(R.string.widget_stopped)
        JobState.Failed -> Message(R.string.widget_failed)
        JobState.Unknown -> Message(R.string.widget_unknown)
    }
