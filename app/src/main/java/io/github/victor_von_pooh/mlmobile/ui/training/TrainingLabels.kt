package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.apiProblemMessage
import io.github.victor_von_pooh.mlmobile.ui.common.secondsBetween
import java.time.ZoneId
import java.util.Locale

// ジョブの値から画面の文への振り分け. 文でなく strings.xml の番号 (Message) を返す
// (JVM の単体テストで振り分けを確かめられるようにするため. ui/problems/ProblemLabels.kt と同じ考え).

/** ジョブの状態の名前. ML-Studio の画面と同じ語 (知らない値は「不明」). */
@StringRes
fun jobStateName(state: JobState): Int =
    when (state) {
        JobState.Running -> R.string.job_state_running
        JobState.Finishing -> R.string.job_state_finishing
        JobState.Completed -> R.string.job_state_completed
        JobState.Stopped -> R.string.job_state_stopped
        JobState.Failed -> R.string.job_state_failed
        JobState.Unknown -> R.string.job_state_unknown
    }

/**
 * エポックの進み [epoch] の文. 「3 / 20」の形. 今のエポックが分からなければ「-」,
 * 全体が分からなければ今のエポックだけを出す.
 */
fun epochMessage(epoch: EpochProgress?): Message {
    val current = epoch?.current ?: return Message(R.string.value_none)
    // 全体が 0 以下, 有限でない, 今のエポックより小さいときは分からないのと同じ (「3 / 0」を出さないため)
    val total = epoch.total?.takeIf { it.isFinite() && it > 0 && it >= current }
        ?: return Message(R.string.training_epoch_current, listOf(current.toWhole()))
    return Message(R.string.training_epoch_of, listOf(current.toWhole(), total.toWhole()))
}

/** 小数で来たエポックの数を整数に丸める (エポックは数えるので, 小数点以下は出さない). */
private fun Double.toWhole(): Int = Math.round(this).toInt()

/**
 * 秒 [seconds] を「1 分 5 秒」のような文にする. 分からなければ (null) 「-」.
 *
 * 1 分に満たなければ秒だけ, 1 時間に満たなければ分と秒, 以上は時間と分 (小さい単位は切り捨てる).
 * 負の値は 0 秒として出す.
 */
fun durationMessage(seconds: Double?): Message {
    if (seconds == null) return Message(R.string.value_none)
    val total = Math.round(seconds.coerceAtLeast(0.0))
    return when {
        total < 60 -> Message(R.string.duration_seconds, listOf(total))
        total < 3600 -> Message(R.string.duration_minutes, listOf(total / 60, total % 60))
        else -> Message(R.string.duration_hours, listOf(total / 3600, total % 3600 / 60))
    }
}

/**
 * 動いているジョブの経過の秒を, 読み込んだ時刻 [loadedAtMs] から今 [nowMs] までの分だけ進める (どちらもミリ秒).
 * 読んだ [elapsedSec] は読んだ時点の値なので, 次に読むまでの間を札の側で足す.
 * 経過の秒が無いか有限でなければ null. 今が読んだ時刻より前なら進めない.
 */
fun liveElapsedSec(elapsedSec: Double?, loadedAtMs: Long, nowMs: Long): Double? {
    if (elapsedSec == null || !elapsedSec.isFinite()) return null
    return elapsedSec + (nowMs - loadedAtMs).coerceAtLeast(0L) / 1000.0
}

/**
 * 動いている間の経過時間 [seconds] の文. 分の単位で出す (札は 1 分ごとにしか更新しないため).
 * 1 分に満たなければ「1 分未満」, 1 時間に満たなければ「12 分」, 以上は「1 時間 5 分」. 分からなければ「-」.
 */
fun elapsedMessage(seconds: Double?): Message {
    if (seconds == null || !seconds.isFinite()) return Message(R.string.value_none)
    val total = Math.round(seconds.coerceAtLeast(0.0))
    return when {
        total < 60 -> Message(R.string.duration_under_minute)
        total < 3600 -> Message(R.string.duration_minutes_only, listOf(total / 60))
        else -> Message(R.string.duration_hours, listOf(total / 3600, total % 3600 / 60))
    }
}

/**
 * 終わったジョブの掛かった時間 (秒). ML-Studio が実験に書いた時間 (`elapsed_sec`) を使い,
 * 無ければ始めた時刻から終わった時刻までを数える. どちらも出せなければ null.
 */
fun takenSec(job: TrainingJob, zone: ZoneId = ZoneId.systemDefault()): Double? =
    job.elapsedSec?.takeIf { it.isFinite() } ?: secondsBetween(job.startedAt, job.finishedAt, zone)

/** 使える全体のエポック数. 0 以下, 有限でない, 今のエポックより小さい値は分からないのと同じ ([epochMessage] と同じ決まり). */
private fun usableTotal(epoch: EpochProgress?): Double? {
    val current = epoch?.current ?: return null
    return epoch.total?.takeIf { it.isFinite() && it > 0 && it >= current }
}

/** エポックの進みの割合 (0 から 1). 今のエポックか全体が分からなければ null (棒を出さない). */
fun epochFraction(epoch: EpochProgress?): Float? {
    val total = usableTotal(epoch) ?: return null
    val current = epoch?.current ?: return null
    if (!current.isFinite()) return null
    return (current / total).toFloat().coerceIn(0f, 1f)
}

/** 進みの棒の読み上げの文「20 エポック中 12」. 棒を出さないときは null. */
fun epochProgressMessage(epoch: EpochProgress?): Message? {
    val total = usableTotal(epoch) ?: return null
    val current = epoch?.current ?: return null
    return Message(R.string.training_epoch_progress_description, listOf(Math.round(total).toInt(), Math.round(current).toInt()))
}

/**
 * 学習を止める操作が失敗した理由 [problem] の文. 読む操作とは言い方が違う物 (止められない 409, ジョブが無い 404)
 * だけを分け, 他は [apiProblemMessage] と同じ.
 *
 * 409 は 3 つの場合 (もう終わっている, 後の処理中, 段階が止められなかった) をまとめて 1 つの文にする
 * (ML-Studio の文を出さず, アプリの言い方をそろえるため).
 */
fun stopProblemMessage(problem: ApiProblem): Message =
    when {
        problem is ApiProblem.UnexpectedStatus && problem.status == 409 -> Message(R.string.training_stop_conflict)
        problem == ApiProblem.NotFound -> Message(R.string.training_stop_not_found)
        else -> apiProblemMessage(problem)
    }

/**
 * グラフの縦の値 [value] の文字. 値の大きさに合わせて桁を変える (損失は 0.3 のように小さいことも, 120 のように大きいこともあるため).
 *
 * 100 以上は整数, 1 以上は小数 2 桁, 0.01 以上は小数 3 桁, それより小さければ指数の形 (例: 1.50e-04).
 * `Locale.ROOT` は, 端末の言語に関わらず小数点を「.」にするための指定.
 */
fun formatValue(value: Double): String {
    val size = kotlin.math.abs(value)
    return when {
        value == 0.0 -> "0"
        size >= 100 -> String.format(Locale.ROOT, "%.0f", value)
        size >= 1 -> String.format(Locale.ROOT, "%.2f", value)
        size >= 0.01 -> String.format(Locale.ROOT, "%.3f", value)
        else -> String.format(Locale.ROOT, "%.2e", value)
    }
}

/** グラフの横のエポック [epoch] の文字. 整数なら整数で, 小数なら小数 1 桁で出す. */
fun formatEpoch(epoch: Double): String =
    if (epoch == Math.rint(epoch)) epoch.toLong().toString() else String.format(Locale.ROOT, "%.1f", epoch)

/**
 * 系列 [series] を読み上げる文. 「train/loss: 最新 0.310 (エポック 10 / 20), 最初は 0.900 (エポック 1)」の形
 * ([totalEpochs] が分からなければ「(エポック 10)」). 点が 1 つなら「train/loss: エポック 1 の値は 0.900」.
 * 点が 1 つも無ければ null (グラフにも描かれないため).
 *
 * グラフの絵は読み上げでは見えないので, 系列ごとに最新の値を先に, 最初の値を後に文で伝える
 * (今どうなっているかを先に知りたいため).
 *
 * @param totalEpochs 学習全体のエポックの数. 分からなければ null
 */
fun curveSeriesMessage(series: CurveSeries, totalEpochs: Double? = null): Message? {
    val points = series.pairs
    val first = points.firstOrNull() ?: return null
    val last = points.last()
    // 点が 1 つなら, 最初と最後が同じ値なので 1 度だけ読む
    if (points.size == 1) {
        return Message(
            R.string.curve_series_single,
            listOf(series.name, formatEpoch(first.epoch), formatValue(first.value)),
        )
    }
    val args = listOf(
        series.name,
        formatEpoch(first.epoch), formatEpoch(last.epoch),
        formatValue(first.value), formatValue(last.value),
    )
    // 全体が 0 以下, 有限でない, 最後のエポックより小さいときは, 分からないときと同じ形にする
    if (totalEpochs == null || !totalEpochs.isFinite() || totalEpochs <= 0 || totalEpochs < last.epoch) {
        return Message(R.string.curve_series_description, args)
    }
    return Message(R.string.curve_series_description_of, args + formatEpoch(totalEpochs))
}
