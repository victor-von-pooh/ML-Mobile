package io.github.victor_von_pooh.mlmobile.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * 学習のジョブの状態. 値は ML-Studio の学習・評価の段階のジョブの状態 (`state`) と同じ 6 つと,
 * 未知の値の [Unknown].
 *
 * @property value 応答の JSON の中の値. [Unknown] は応答に含まれない
 */
enum class JobState(val value: String?) {
    /** 学習の途中. */
    Running("running"),

    /** 学習を終えて, 後の処理 (評価と推論パッケージの書き出し) の途中. */
    Finishing("finishing"),

    /** 完了. */
    Completed("completed"),

    /** 中断. */
    Stopped("stopped"),

    /** 失敗. */
    Failed("failed"),

    /** ML-Studio が状態を決められないまま, プロセスが動いている. またはこのアプリにとって未知の値. 画面では「未完了」. */
    Unknown(null),
    ;

    companion object {
        /** 応答の値 [value] に当たる状態. 未知の値は v1 の中で追加されることがあるので [Unknown] にする. */
        fun of(value: String?): JobState = entries.firstOrNull { it.value == value } ?: Unknown
    }
}

/**
 * 動いている学習の警告 (一覧の `warning`). loss がおかしいときに ML-Studio が付ける.
 *
 * @property value 応答の JSON の中の値
 */
enum class TrainingWarning(val value: String) {
    /** 警告なし. 判定しなかったときも. */
    None("none"),

    /** 最新のエポックで, 学習か検証の loss が NaN か無限大. */
    LossNotFinite("loss_not_finite"),

    /** 最良のエポックの後に検証を 10 回しても, 検証の loss が下がらない. */
    LossStalled("loss_stalled"),
    ;

    companion object {
        /** 応答の値 [value] に当たる警告. 無い値と未知の値 (v1 の中で追加されることがある) は [None]. */
        fun of(value: String?): TrainingWarning = entries.firstOrNull { it.value == value } ?: None
    }
}

/**
 * ジョブのエポックの進捗. 動いている間は進み, 終わった後は実験の値.
 *
 * 数は小数で受け取る (ML-Studio は数を小数で返すことがあるため). どちらも分からなければ null.
 */
@Serializable
data class EpochProgress(
    val current: Double? = null,
    val total: Double? = null,
)

/**
 * 件数で数える学習の, 終えた件数と全体の件数 (`item_count`).
 *
 * 数を小数で受け取る理由は [EpochProgress] と同じ. 全体が分からなければ [total] は null.
 */
@Serializable
data class ItemCount(
    val current: Double? = null,
    val total: Double? = null,
)

/** 進み具合の単位 (`progress_unit`) のうち, 件数で数えることを表す値. */
private const val ITEMS_UNIT = "items"

/** 指標の良い向き (早期終了の `mode`). */
enum class MonitorMode {
    /** 小さいほど良い (`min`). */
    Min,

    /** 大きいほど良い (`max`). */
    Max,
}

/**
 * 学習が早期終了で止まったこと (`early_stop`). 指標が良くならなくなったので, 予定のエポックより前に止めた.
 * 状態は「完了」のままなので, これが無いと, 途中で落ちたのか止めたのかが画面から分からない.
 *
 * @property epoch 止めたエポック (1 から数える)
 * @property bestEpoch 指標が最も良かったエポック. 分からなければ null
 * @property monitor 見ていた指標の名前 (`valid/loss` など). 分からなければ null
 * @property mode 指標の良い向き. 分からなければ null. 読むが, 画面の文には使わない ([io.github.victor_von_pooh.mlmobile.ui.training.earlyStopMessage])
 */
data class EarlyStop(
    val epoch: Int,
    val bestEpoch: Int? = null,
    val monitor: String? = null,
    val mode: MonitorMode? = null,
)

/**
 * 早期終了の JSON [element] を [EarlyStop] にする. 崩れた値でも例外にしない.
 *
 * - 項目が無い, `null`, オブジェクトでない, `epoch` が 1 以上の整数でないときは null (早期終了を表示しない)
 * - `best_epoch` は 1 以上の整数だけを読み, 他は null
 * - `monitor` は文字だけを読み, 前後の空白を取る. 空になれば null
 * - `mode` は `min` と `max` だけを読み, 他は null
 *
 * 型の合わない値で例外にすると学習の一覧の全体が読めなくなるので, JSON の木のまま受けてここで取り出す.
 */
fun parseEarlyStop(element: JsonElement?): EarlyStop? {
    val obj = element as? JsonObject ?: return null
    val epoch = obj.positiveInt("epoch") ?: return null
    val monitor = (obj["monitor"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeUnless { it.isEmpty() }
    val mode = when ((obj["mode"] as? JsonPrimitive)?.takeIf { it.isString }?.content) {
        "min" -> MonitorMode.Min
        "max" -> MonitorMode.Max
        else -> null
    }
    return EarlyStop(epoch = epoch, bestEpoch = obj.positiveInt("best_epoch"), monitor = monitor, mode = mode)
}

/** [name] の項目が 1 以上の整数 (`25` や `25.0`) ならその値, 他 (文字, 真偽, 小数, 0 以下など) なら null. */
private fun JsonObject.positiveInt(name: String): Int? {
    val primitive = (get(name) as? JsonPrimitive)?.takeUnless { it.isString } ?: return null
    val value = primitive.doubleOrNull ?: return null
    if (value != Math.rint(value) || value < 1 || value > Int.MAX_VALUE) return null
    return value.toInt()
}

/**
 * 学習のジョブ 1 つ (`GET /problems/{problem}/training` の 1 件).
 *
 * 状態は文字のまま受け取り, 読むときに [jobState] で型にする
 * (未知の値でも JSON を読む所で落とさず, 1 つのジョブだけを「不明」と表示するため).
 *
 * @property job ジョブの識別子. 曲線と止める操作の経路に入れる
 * @property state 状態の値 (`running`, `completed` など). 無ければ null (「未完了」と同じに扱う)
 * @property stateName 状態の名前 (「終了処理中」など. ML-Studio が返す). 古い ML-Studio は返さないので null
 * @property startedAt 起動した時刻. 無ければ null
 * @property finishedAt 終わった時刻. 動いている間は null
 * @property epoch エポックの進捗. 無ければ null. 件数で数える学習では 1 エポックの学習と同じ値が入るので, 画面には出さない
 * @property progressUnit 進み具合を数える単位の値 (`epochs`, `items`). 読むときに [countsItems] で見分ける. 単位を返さない古い ML-Studio では null
 * @property itemCount 件数で数える学習の件数. 数え始める前と終わった後, エポックで数える学習では null
 * @property elapsedSec 経過の秒. 無ければ null
 * @property remainingSec 残りの秒の目安. 最初のエポックを終えるまでと, 求められなければ null
 * @property mayStopEarlyJson 学習の設定で早期終了を使うかの JSON のまま. 読むときに [mayStopEarly] で型にする
 *   (崩れた値で一覧の全体を読めなくしないため)
 * @property remainingAfterJson 残りの秒がいつ出るかの JSON のまま. 読むときに [remainingAfter] で型にする (同じ理由)
 * @property warning 警告の値 (`none`, `loss_not_finite`, `loss_stalled`). 無ければ null (警告が無い古い ML-Studio. `none` と同じに扱う)
 * @property part 段に分けた問題の段の名前. 段が 1 つの問題では null
 * @property earlyStopJson 早期終了の JSON のまま. 読むときに [earlyStop] で型にする (崩れた値で一覧の全体を読めなくしないため)
 */
/** 残りの秒がいつ出るかの, 知っている値. */
private val REMAINING_AFTER_VALUES = setOf("epoch", "valid")

@Serializable
data class TrainingJob(
    val job: String,
    val state: String? = null,
    @SerialName("state_name") val stateName: String? = null,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("finished_at") val finishedAt: String? = null,
    val epoch: EpochProgress? = null,
    @SerialName("progress_unit") val progressUnit: String? = null,
    @SerialName("item_count") val itemCount: ItemCount? = null,
    @SerialName("elapsed_sec") val elapsedSec: Double? = null,
    @SerialName("remaining_sec") val remainingSec: Double? = null,
    @SerialName("may_stop_early") val mayStopEarlyJson: JsonElement? = null,
    @SerialName("remaining_after") val remainingAfterJson: JsonElement? = null,
    val warning: String? = null,
    val part: String? = null,
    @SerialName("early_stop") val earlyStopJson: JsonElement? = null,
) {
    /**
     * 進み具合をエポックでなく, 終えた件数で数える学習か (グループ分けなど, 1 件ずつ処理する学習). この学習には loss の曲線が無い.
     * 単位を返さない古い ML-Studio と, 知らない単位は, エポックで数える学習として扱う.
     */
    val countsItems: Boolean get() = progressUnit == ITEMS_UNIT

    /** 学習の設定で早期終了を使うか. 真なら残りの秒は上限. 真偽値の true のときだけ真 (無い, 崩れた値, 古い ML-Studio は偽). */
    val mayStopEarly: Boolean get() = (mayStopEarlyJson as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true

    /**
     * 残りの秒がまだ無いときに, いつ出るか (`epoch` は最初のエポックの後, `valid` は最初の検証の後).
     * 残りが出ているとき, 終わるまで出ない学習 (1 エポックだけなど), 知らない値, 崩れた値は null.
     */
    val remainingAfter: String? get() = (remainingAfterJson as? JsonPrimitive)
        ?.takeIf { it.isString }?.content?.takeIf { it in REMAINING_AFTER_VALUES }

    /** 早期終了で止まったこと. 止まっていない学習と, 項目を返さない古い ML-Studio では null. */
    val earlyStop: EarlyStop? get() = parseEarlyStop(earlyStopJson)

    /** 状態を型にしたもの. */
    val jobState: JobState get() = JobState.of(state)

    /** 警告を型にしたもの. 未知の値は [TrainingWarning.None]. */
    val trainingWarning: TrainingWarning get() = TrainingWarning.of(warning)

    /**
     * 止める操作を表示するジョブか. 実行中と状態が分からないジョブ (ML-Studio は `unknown` にも止める要求を受け付ける).
     * 終了処理中は保存の途中なので止めない.
     */
    val canStop: Boolean get() = jobState == JobState.Running || jobState == JobState.Unknown

    /**
     * 同じ設定でやり直す操作を表示するジョブか. 完了, 中断, 失敗のジョブだけ.
     * 状態が分からないジョブには, 終わった時刻があっても表示しない (ML-Studio が動いているジョブとして断るため).
     */
    val canRerun: Boolean
        get() = jobState == JobState.Completed || jobState == JobState.Stopped || jobState == JobState.Failed

    /**
     * 終わったジョブか (完了, 中断, 失敗). 状態が分からなくても終わった時刻があれば終わったとみなす.
     * カードは終わったジョブには「所要時間」と終わった時刻を, 動いているジョブには「経過時間」を表示する.
     */
    val isFinished: Boolean
        get() = when (jobState) {
            JobState.Completed, JobState.Stopped, JobState.Failed -> true
            JobState.Unknown -> finishedAt != null
            JobState.Running, JobState.Finishing -> false
        }
}

/** 曲線の 1 つの点. 横はエポック, 縦は値. */
data class CurvePoint(val epoch: Double, val value: Double)

/**
 * 曲線の 1 本の系列 (`train/loss` など).
 *
 * ML-Studio は点を `[エポック, 値]` の組で返す. 組の長さが合わないものと, 数でない値 (NaN, 無限大) のものは読み飛ばす
 * (形の崩れた 1 点で曲線の全体を読めなくしないため).
 *
 * @property name 系列の名前 (実験の指標の列の名前)
 * @property points `[エポック, 値]` の並び. 値の無い点は ML-Studio が除いている
 */
@Serializable
data class CurveSeries(
    val name: String,
    val points: List<List<Double?>> = emptyList(),
) {
    /** 点を型にした並び. エポックの小さい順. */
    val pairs: List<CurvePoint>
        get() =
            points.mapNotNull { point ->
                val epoch = point.getOrNull(0)
                val value = point.getOrNull(1)
                // NaN と無限大は描けないので点ごと読み飛ばす (1 点の崩れで曲線の全体を消さないため)
                if (epoch != null && value != null && epoch.isFinite() && value.isFinite()) {
                    CurvePoint(epoch, value)
                } else {
                    null
                }
            }.sortedBy { it.epoch }
}

/**
 * ジョブの loss の曲線 (`GET /jobs/{job}/curve`).
 *
 * @property x 横の軸の名前 (今は `epoch` だけ)
 * @property monitor 実験が監視する指標の名前. 無ければ null
 * @property series 系列の並び. 実験がまだ無いジョブは空
 */
@Serializable
data class Curve(
    val x: String? = null,
    val monitor: String? = null,
    val series: List<CurveSeries> = emptyList(),
)

/** 問題のジョブの一覧の経路. [problem] は問題の識別子. 識別子の形が合わなければ null (送らない). */
fun trainingPath(problem: String): String? = identifiedPath(problem) { "/problems/$problem/training" }

/** ジョブの曲線の経路. [job] はジョブの識別子. 形が合わなければ null. */
fun curvePath(job: String): String? = identifiedPath(job) { "/jobs/$job/curve" }

/** ジョブを止める経路. [job] はジョブの識別子. 形が合わなければ null. */
fun stopPath(job: String): String? = identifiedPath(job) { "/jobs/$job/stop" }

/** ジョブを同じ設定でやり直す経路. [job] は元のジョブの識別子. 形が合わなければ null. */
fun rerunPath(job: String): String? = identifiedPath(job) { "/jobs/$job/rerun" }

/**
 * やり直しの応答を待つ時間 (150 秒). ML-Studio は学習・評価の段階の応答を 120 秒まで待つ
 * (開始の前に config を確認するため). それに余裕の 30 秒を加える. 写真の推論と同じ長さで, 他の経路は 10 秒.
 */
const val RERUN_TIMEOUT_MILLIS = 150_000L

/**
 * 問題 [problem] のジョブの一覧を読む (新しい順). 拡張関数の書き方は [fetchProblems] と同じ.
 */
suspend fun StudioClient.fetchTraining(problem: String): ApiResult<List<TrainingJob>> =
    when (val result = get(trainingPath(problem) ?: return ApiResult.Failed(ApiProblem.NotFound), ItemList.serializer(TrainingJob.serializer()))) {
        is ApiResult.Ok -> ApiResult.Ok(result.value.items)
        is ApiResult.Failed -> result
    }

/** ジョブ [job] の loss の曲線を読む. */
suspend fun StudioClient.fetchCurve(job: String): ApiResult<Curve> =
    get(curvePath(job) ?: return ApiResult.Failed(ApiProblem.NotFound), Curve.serializer())

/**
 * ジョブ [job] に, 区切りの良い所で止めるよう要求する. 返るのは要求した後のジョブ 1 件.
 *
 * 要求した直後は状態がまだ `running` のことがある (止まるのは, エポックの区切りか, 今処理している分を終えた後). 止まったかは
 * 呼んだ側が一覧を再読み込みして確認する.
 */
suspend fun StudioClient.stopJob(job: String): ApiResult<TrainingJob> =
    post(stopPath(job) ?: return ApiResult.Failed(ApiProblem.NotFound), TrainingJob.serializer())

/**
 * 終わったジョブ [job] と同じ設定で, 新しい学習を 1 つ開始する. 返るのは開始した新しいジョブ 1 件.
 *
 * 新しいジョブが一覧に表示されるかは呼び出し側が再読み込みして確認する. 応答を [RERUN_TIMEOUT_MILLIS] まで待つ.
 */
suspend fun StudioClient.rerunJob(job: String): ApiResult<TrainingJob> =
    post(rerunPath(job) ?: return ApiResult.Failed(ApiProblem.NotFound), TrainingJob.serializer(), RERUN_TIMEOUT_MILLIS)
