package io.github.victor_von_pooh.mlmobile.ui.training

import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import android.content.res.Resources
import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EarlyStop
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.ItemCount
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.data.TRAIN_LOSS_SERIES
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.data.VALID_LOSS_SERIES
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.apiProblemMessage
import io.github.victor_von_pooh.mlmobile.ui.common.secondsBetween
import io.github.victor_von_pooh.mlmobile.ui.common.studioName
import java.time.ZoneId
import java.util.Locale

// ジョブの値から画面の文への振り分け. 文でなく strings.xml の番号 (Message) を返す
// (JVM の単体テストで振り分けを確認できるようにするため. ui/problems/ProblemLabels.kt と同じ考え).

/**
 * ジョブの状態の名前. 名前 [stateName] は ML-Studio が返すものを出し, アプリには写しを持たない
 * (ML-Studio の画面と同じ語にするため). 名前を返さない古い ML-Studio には状態の値 [state] をそのまま,
 * 状態も無ければ「-」を出す.
 */
fun jobStateName(stateName: String?, state: String?): Message = studioName(stateName, state, R.string.value_none)

/** ジョブ [job] の状態の名前 ([jobStateName]). */
fun jobStateName(job: TrainingJob): Message = jobStateName(job.stateName, job.state)

/**
 * エポックの進捗 [epoch] の文. 「3 / 20」の形. 今のエポックが分からなければ「-」,
 * 全体が分からなければ今のエポックだけの文にする.
 */
fun epochMessage(epoch: EpochProgress?): Message {
    val current = epoch?.current ?: return Message(R.string.value_none)
    val total = usableTotal(current, epoch.total)
        ?: return Message(R.string.training_epoch_current, listOf(current.toWhole()))
    return Message(R.string.training_epoch_of, listOf(current.toWhole(), total.toWhole()))
}

/**
 * 件数で数える学習の, 終えた件数 [count] の文. 「300 / 1,200 件」の形 (ML-Studio の画面と同じ). 件数が分からなければ「-」,
 * 全体が分からなければ終えた件数だけの文にする.
 */
fun itemsMessage(count: ItemCount?): Message {
    val current = count?.current?.takeIf { it.isFinite() } ?: return Message(R.string.value_none)
    val total = usableTotal(current, count.total)
        ?: return Message(R.string.training_items_current, listOf(formatCount(current)))
    return Message(R.string.training_items_of, listOf(formatCount(current), formatCount(total)))
}

/** 件数 [count] の文字. 整数に丸め, 3 桁ごとに「,」で区切る (`Locale.ROOT` の理由は [formatValue] と同じ). */
fun formatCount(count: Number): String = String.format(Locale.ROOT, "%,d", Math.round(count.toDouble()))

/**
 * 進み具合の欄. 学習のジョブのカードと, 実行中の学習のカードが使う.
 *
 * @property label 項目の名前 (「エポック」か「終えた件数」)
 * @property value 値. 分からなければ「-」
 */
data class ProgressRow(@StringRes val label: Int, val value: Message)

/**
 * ジョブ [job] の進み具合の欄. エポックで数える学習は「エポック」, 件数で数える学習は「終えた件数」にする.
 * 件数で数える学習は, 終わった後と終了処理中に件数が残らないので, 欄を出さない (null).
 */
fun progressRow(job: TrainingJob): ProgressRow? =
    when {
        !job.countsItems -> ProgressRow(R.string.training_epoch, epochMessage(job.epoch))
        job.itemCount == null && job.jobState != JobState.Running -> null
        else -> ProgressRow(R.string.training_items, itemsMessage(job.itemCount))
    }

/** 小数で来たエポックの数を整数に丸める (エポックは数えるので, 小数点以下は表示しない). */
private fun Double.toWhole(): Int = Math.round(this).toInt()

/**
 * 秒 [seconds] を「1 分 5 秒」のような文にする. 分からなければ (null) 「-」.
 *
 * 1 分に満たなければ秒だけ, 1 時間に満たなければ分と秒, 以上は時間と分 (小さい単位は切り捨てる).
 * 負の値は 0 秒として扱う.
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
 * 残り時間の欄の値. 終了処理中は欄を出さないので null (学習の後の処理の長さは見積もれないため).
 * 件数で数える学習も欄を出さない (前に途中まで終えた分は一瞬で進むので, 割合からの見積もりが大きく外れるため).
 *
 * 学習中で残りがまだ無いとき (ML-Dashboard は最初の検証を含むエポックを終えるまで見積もらない) は, いつ出るかを
 * 書く (「-」だと, なぜ出ないのか, 待てば出るのかが分からないため). 終わるまで出ない学習は欄を出さない.
 * 見積もりなので, 秒まで書くと正確そうに見えすぎる. 分まで (四捨五入) にし, 1 分未満は「1 分ほど」.
 * 早期終了を使う学習は予定より早く終わることがあるので「長くて 8 分ほど」と上限として書く (「約」は付けない).
 * 言い方は PC の ML-Dashboard の残り時間にそろえる.
 */
fun remainingMessage(job: TrainingJob): Message? {
    if (job.jobState == JobState.Finishing || job.countsItems) return null
    val seconds = job.remainingSec?.takeIf { it.isFinite() }
    if (seconds == null) {
        // 状態が分からないジョブは最初のエポックの間とは限らないので「-」
        if (job.jobState != JobState.Running) return Message(R.string.value_none)
        return when (job.remainingAfter) {
            "epoch" -> Message(R.string.training_remaining_after_first_epoch)
            "valid" -> Message(R.string.training_remaining_after_first_valid)
            // 終わるまで出ない学習 (1 エポックだけなど) と, 返さない古い ML-Studio は欄を出さない
            else -> null
        }
    }
    val upper = job.mayStopEarly
    // 1 秒より短ければ, PC と同じく「まもなく終わります」
    if (seconds < 1) return Message(R.string.remaining_soon)
    if (seconds < 60) {
        return Message(if (upper) R.string.remaining_under_minute_upper else R.string.remaining_under_minute)
    }
    val minutes = Math.round(seconds / 60)
    return when {
        minutes < 60 -> Message(if (upper) R.string.remaining_minutes_upper else R.string.remaining_minutes, listOf(minutes))
        minutes % 60 == 0L -> Message(
            if (upper) R.string.remaining_hours_only_upper else R.string.remaining_hours_only,
            listOf(minutes / 60),
        )
        else -> Message(
            if (upper) R.string.remaining_hours_upper else R.string.remaining_hours,
            listOf(minutes / 60, minutes % 60),
        )
    }
}

/**
 * 動いているジョブの経過の秒を, 読み込んだ時刻 [loadedAtMs] から今 [nowMs] までの分だけ進める
 * (どちらも端末が起きてからのミリ秒. 時計の種類は [TrainingViewModel] の `clock` を見る).
 * 読み込んだ [elapsedSec] は読み込んだ時点の値なので, 次に読み込むまでの間をカードの側で加える.
 * 経過の秒が無いか有限でなければ null. 今が読み込んだ時刻より前なら進めない.
 */
fun liveElapsedSec(elapsedSec: Double?, loadedAtMs: Long, nowMs: Long): Double? {
    if (elapsedSec == null || !elapsedSec.isFinite()) return null
    return elapsedSec + (nowMs - loadedAtMs).coerceAtLeast(0L) / 1000.0
}

/**
 * 経過時間と所要時間 [seconds] の文. 分の単位で表示する (経過時間は 1 分ごとにしか更新しないため, 所要時間もそろえる).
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
 * 終わったジョブの所要時間 (秒). ML-Studio が実験に書いた時間 (`elapsed_sec`) を使い,
 * 無いか 0 以下なら, 開始時刻から終了時刻までを数える. どちらも求められなければ null (画面は「-」).
 */
fun takenSec(job: TrainingJob, zone: ZoneId = ZoneId.systemDefault()): Double? =
    job.elapsedSec?.takeIf { it.isFinite() && it > 0.0 } ?: secondsBetween(job.startedAt, job.finishedAt, zone)

/**
 * 動いているジョブの経過時間の表示が次に変わるまでのミリ秒. カードごとの分の境目のうち一番近いもの (画面で 1 つの時計にまとめるため).
 * 動いているジョブが無いか, 経過の秒が無いときは null (時計を動かさない).
 * 境目の直前に起きて同じ表示を繰り返さないよう, 最低 1 秒は待つ.
 */
fun millisUntilNextMinute(jobs: List<TrainingJob>, loadedAtMs: Long, nowMs: Long): Long? =
    jobs.filter { !it.isFinished }
        .mapNotNull { job ->
            val elapsed = liveElapsedSec(job.elapsedSec, loadedAtMs, nowMs) ?: return@mapNotNull null
            val intoMinute = (elapsed * 1000).toLong() % 60_000L
            // 表示は秒を四捨五入してから分を数えるので, 分の 59.5 秒目が表示の変わる所
            var wait = 59_500L - intoMinute
            if (wait <= 0L) wait += 60_000L
            wait.coerceAtLeast(1_000L)
        }
        .minOrNull()

/**
 * 使える全体の数 (エポックか件数). 0 以下, 有限でない, 今の数 [current] より小さい値は分からないのと同じにする
 * (「3 / 0」を表示しないため).
 */
fun usableTotal(current: Double, total: Double?): Double? = total?.takeIf { it.isFinite() && it > 0 && it >= current }

/** [current] が全体 [total] に占める割合 (0 から 1). どちらかが分からなければ null. */
private fun fractionOf(current: Double?, total: Double?): Float? {
    val done = current?.takeIf { it.isFinite() } ?: return null
    val all = usableTotal(done, total) ?: return null
    return (done / all).toFloat().coerceIn(0f, 1f)
}

/** エポックの進捗の割合 (0 から 1). 今のエポックか全体が分からなければ null. */
fun epochFraction(epoch: EpochProgress?): Float? = fractionOf(epoch?.current, epoch?.total)

/** ジョブ [job] の進捗バーの割合 (0 から 1). 件数で数える学習は件数の割合. 分からなければ null (進捗バーを表示しない). */
fun progressFraction(job: TrainingJob): Float? =
    if (job.countsItems) fractionOf(job.itemCount?.current, job.itemCount?.total) else epochFraction(job.epoch)

/** 進捗バーの読み上げの文「60%」. 数の行が「12 / 20」と読むので, バーは割合 [fraction] だけを読む. バーを表示しないときは null. */
fun progressBarMessage(fraction: Float?): Message? =
    fraction?.let { Message(R.string.training_epoch_progress_description, listOf(Math.round(it * 100))) }

/**
 * 学習を止める操作が失敗した理由 [problem] の文. 読む操作とは言い方が違うもの (止められない 409, ジョブが無い 404)
 * だけを分け, 他は [apiProblemMessage] と同じ.
 *
 * 409 は 3 つの場合 (もう終わっている, 終了処理中, 段階が止められなかった) をまとめて 1 つの文にする
 * (ML-Studio の文を表示せず, アプリの言い方をそろえるため).
 */
fun stopProblemMessage(problem: ApiProblem): Message =
    when {
        problem is ApiProblem.UnexpectedStatus && problem.status == 409 -> Message(R.string.training_stop_conflict)
        problem == ApiProblem.NotFound -> Message(R.string.training_stop_not_found)
        else -> apiProblemMessage(problem)
    }

/**
 * 同じ設定でやり直す操作が失敗した理由 [problem] の文. やり直しに固有のエラー (409, 400, 404, 届いたか分からない失敗) を分け,
 * 他は [apiProblemMessage] と同じ (送る前の接続の失敗は読む操作と同じ接続の文).
 *
 * 409 は 3 つの場合 (ジョブがまだ終わっていない, 学習の環境の準備中, 同じジョブのやり直しの処理中) をまとめて 1 つの文にする.
 * ただし ML-Studio が同時に動かせる学習の上限の文 ([ApiProblem.UnexpectedStatus.detail]) を返したときは, その文を出す.
 * 5xx (ML-Studio は学習・評価の段階が応答しないと 502), 送った後の時間切れ, 送った後に接続が切れた場合, 読めない本文のときは,
 * Mac で学習が開始している場合がある. 開始したかを区別できないので, 一覧を再読み込みして, 新しい学習が無いときだけやり直すよう伝える
 * (学習を二重に開始しないため).
 */
fun rerunProblemMessage(problem: ApiProblem): Message =
    when {
        // 同時に動かせる学習の上限に達した理由は, ML-Studio の文をそのまま出す (待つ以外の対処が違うため)
        problem is ApiProblem.UnexpectedStatus && problem.status == 409 && problem.detail != null ->
            Message(R.string.training_rerun_limit, listOf(problem.detail))
        problem is ApiProblem.UnexpectedStatus && problem.status == 409 -> Message(R.string.training_rerun_conflict)
        problem is ApiProblem.UnexpectedStatus && problem.status == 400 -> Message(R.string.training_rerun_refused)
        problem == ApiProblem.NotFound -> Message(R.string.training_stop_not_found)
        problem is ApiProblem.ServerError -> Message(R.string.training_rerun_no_answer)
        problem == ApiProblem.TimedOut || problem == ApiProblem.LostAfterSending -> Message(R.string.training_rerun_no_answer)
        // 本文が読めないのは 2xx の応答が来たときだけなので, 学習は開始している
        problem == ApiProblem.UnreadableBody -> Message(R.string.training_rerun_no_answer)
        else -> apiProblemMessage(problem)
    }

/**
 * グラフの縦の値 [value] の文字. 値の大きさに合わせて桁を変える (loss は 0.3 のように小さいことも, 120 のように大きいこともあるため).
 *
 * 100 以上は整数, 1 以上は小数 2 桁, 0.01 以上は小数 3 桁, それより小さければ指数の形 (例: 1.50e-04).
 * `Locale.ROOT` は端末の言語に関わらず小数点を「.」にするための指定.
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

/**
 * 縦の目盛りの値 [values] の文字. 全ての目盛りを, 絶対値が一番大きい値に [formatValue] が選ぶ桁でそろえる
 * (「0.300」「0.650」「1.00」のように桁がばらばらだと, 目盛りを比べにくいため).
 * 0 に丸まった負の値 (「-0.000」) は「0.000」にする.
 */
fun formatTicks(values: List<Double>): List<String> {
    val size = values.maxOfOrNull { kotlin.math.abs(it) } ?: return emptyList()
    val pattern = when {
        size == 0.0 -> return values.map { "0" }
        size >= 100 -> "%.0f"
        size >= 1 -> "%.2f"
        size >= 0.01 -> "%.3f"
        else -> "%.2e"
    }
    return values.map { value ->
        val text = String.format(Locale.ROOT, pattern, value)
        if (text.startsWith("-") && text.drop(1).all { it == '0' || it == '.' }) text.drop(1) else text
    }
}

/** グラフの横のエポック [epoch] の文字. 整数なら整数で, 小数なら小数 1 桁にする. */
fun formatEpoch(epoch: Double): String =
    if (epoch == Math.rint(epoch)) epoch.toLong().toString() else String.format(Locale.ROOT, "%.1f", epoch)

/**
 * 系列 [series] を読み上げる文. 「学習用の loss: 最新 0.310 (エポック 10 / 20), 最初は 0.900 (エポック 1)」の形
 * ([totalEpochs] が分からなければ「(エポック 10)」). 点が 1 つなら「学習用の loss: エポック 1 の値は 0.900」.
 * 点が 1 つも無ければ null (グラフにも描かれないため).
 *
 * グラフの絵は読み上げでは見えないので, 系列ごとに最新の値を先に, 最初の値を後に文で伝える
 * (今どうなっているかを先に知りたいため).
 *
 * @param totalEpochs 学習全体のエポックの数. 分からなければ null
 * @param label 読み上げる系列の名前. 省略すると系列の名前をそのまま読む
 */
fun curveSeriesMessage(series: CurveSeries, totalEpochs: Double? = null, label: String = series.name): Message? {
    val points = series.pairs
    val first = points.firstOrNull() ?: return null
    val last = points.last()
    // 点が 1 つなら, 最初と最後が同じ値なので 1 度だけ読む
    if (points.size == 1) {
        return Message(
            R.string.curve_series_single,
            listOf(label, formatEpoch(first.epoch), formatValue(first.value)),
        )
    }
    val args = listOf(
        label,
        formatEpoch(first.epoch), formatEpoch(last.epoch),
        formatValue(first.value), formatValue(last.value),
    )
    // 全体が 0 以下, 有限でない, 最後のエポックより小さいときは, 分からないときと同じ形にする
    if (totalEpochs == null || !totalEpochs.isFinite() || totalEpochs <= 0 || totalEpochs < last.epoch) {
        return Message(R.string.curve_series_description, args)
    }
    return Message(R.string.curve_series_description_of, args + formatEpoch(totalEpochs))
}

/**
 * 系列の名前 [name] を画面に表示する名前にする. ML-Studio が返す `train/loss` と `valid/loss` は,
 * ML-Studio が返す名前の表 ([ScreenNames.SERIES] の `train` と `valid`) から出す.
 * 表に無いときと未知の系列は値のまま返す (系列が増えても名前が空にならないようにするため).
 */
fun curveSeriesLabel(names: ScreenNames, name: String): String =
    when (name) {
        TRAIN_LOSS_SERIES -> names.name(ScreenNames.SERIES, SERIES_TRAIN, fallback = name)
        VALID_LOSS_SERIES -> names.name(ScreenNames.SERIES, SERIES_VALID, fallback = name)
        else -> name
    }

/** 学習用の loss の系列の, 名前の表のキー. */
private const val SERIES_TRAIN = "train"

/** 検証用の loss の系列の, 名前の表のキー. */
private const val SERIES_VALID = "valid"

/**
 * 早期終了 [stop] を伝える文. 3 通りに分ける (ML-Studio と同じ).
 *
 * - 最良のエポックと指標があるとき: 「「検証用の loss」の最良は 15 エポック目でした。その後良くならなかったので、25 エポックで止めました。」
 * - 指標だけがあるとき: 「「検証用の loss」が良くならなかったので、25 エポックで止めました。」
 * - 指標が無いとき: 「指標が良くならなかったので、25 エポックで止めました。」
 *
 * 指標の良い向き ([EarlyStop.mode]) は添えない. 「」の中に「(小さいほど良い)」を入れると括弧が重なり, 電車の中などで読みにくいため.
 *
 * @param monitorLabel 指標を画面に表示する名前 ([curveSeriesLabel]). 指標が無ければ null
 */
fun earlyStopMessage(stop: EarlyStop, monitorLabel: String?): Message =
    when {
        monitorLabel != null && stop.bestEpoch != null ->
            Message(R.string.training_early_stop_best, listOf(monitorLabel, stop.bestEpoch, stop.epoch))
        monitorLabel != null -> Message(R.string.training_early_stop_monitor, listOf(monitorLabel, stop.epoch))
        else -> Message(R.string.training_early_stop_plain, listOf(stop.epoch))
    }
