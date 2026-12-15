package io.github.victor_von_pooh.mlmobile.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 5 つの段階. 並びはこの順に画面に表示される (ML-Studio の段階の並びと同じ順).
 *
 * @property key スマホ用の API の応答で段階を指すキー (`progress` の中の名前)
 */
enum class Stage(val key: String) {
    Problem("problem"),
    Data("data"),
    Model("model"),
    Train("train"),
    Infer("infer"),
}

/**
 * 段階の状態. 値は ML-Studio の段階の進捗の状態 (`state`) と同じ 7 つと, 未知の値の [Unknown].
 *
 * @property value 応答の JSON の中の値. [Unknown] は応答に含まれない
 */
enum class ProgressState(val value: String?) {
    Skip("skip"),
    Blocked("blocked"),
    Running("running"),
    Stale("stale"),

    /** 段階のものはあるが, 答えることが残っている (問題の設定で, 必須の問いを残して書き出したとき). */
    Partial("partial"),
    Done("done"),
    None("none"),

    /** このアプリにとって未知の値. 状態の種類は v1 の中で追加されることがあるので, 読み飛ばさずに「不明」と表示する. */
    Unknown(null),
    ;

    companion object {
        /** 応答の値 [value] に当たる状態. 未知の値なら [Unknown]. */
        fun of(value: String): ProgressState = entries.firstOrNull { it.value == value } ?: Unknown
    }
}

/**
 * 1 つの段階の進捗 (`GET /problems` の `progress` の 1 つ).
 *
 * 状態は文字のまま受け取り, 読むときに [progressState] で型にする
 * (未知の値でも JSON を読む所で落とさず, 1 つの段階だけを「不明」と表示するため).
 *
 * @property state 状態の値 (`skip`, `blocked` など)
 * @property summary 状態の短い文. 段階が返した文をそのまま写したもの. 無ければ null
 * @property back 戻る段階のキー. 前提が不足か古いときだけ入る. この画面では使わない
 */
@Serializable
data class StageProgress(
    val state: String,
    val summary: String? = null,
    val back: String? = null,
) {
    /** 状態を型にしたもの. */
    val progressState: ProgressState get() = ProgressState.of(state)
}

/**
 * 段に分けた問題の 1 つの段の進捗 (`GET /problems` の `part_progress` の 1 件).
 *
 * @property part 段の名前
 * @property progress 段階のキーごとの進捗. 段ごとに読むのは問題の設定, データの分析, モデルの作成・選定,
 *   学習・評価の 4 つ (推論は段をつないで行うので段ごとには無い). 読めない段階は値が null
 */
@Serializable
data class PartProgress(
    val part: String,
    val progress: Map<String, StageProgress?> = emptyMap(),
) {
    /** 段階 [stage] の進捗. 読めない段階と, 応答にキーが無い段階は null. */
    fun progressOf(stage: Stage): StageProgress? = progress[stage.key]
}

/** 段に分けた問題で, 段ごとに進捗を表示する段階 (推論は段をつないで行うので含めない). */
val PART_STAGES: List<Stage> = listOf(Stage.Problem, Stage.Data, Stage.Model, Stage.Train)

/**
 * 問題 1 つ (`GET /problems` の 1 件).
 *
 * @property id 問題の識別子. 学習の進捗などの経路に入れる
 * @property name 問題の名前. 無ければ null
 * @property progress 段階のキーごとの進捗. 段階の呼び出しが失敗した, 遅い, 形が違うときは値が null.
 *   `Map<String, StageProgress?>` の `?` は, 値に null を許す記号.
 *   段に分けた問題では, 段の順で最初に済んでいない段の進捗 (ML-Studio が文の頭に段の名前を付ける)
 * @property parts 段の名前の並び. 段に分けた問題のときだけ 2 つ以上で, 段が 1 つなら空.
 *   古い ML-Studio は項目を返さないので空になる
 * @property partProgress 段ごとの進捗 (段の順). 段が 1 つの問題と古い ML-Studio では空
 */
@Serializable
data class Problem(
    val id: String,
    val name: String? = null,
    val progress: Map<String, StageProgress?> = emptyMap(),
    val parts: List<String> = emptyList(),
    @SerialName("part_progress") val partProgress: List<PartProgress> = emptyList(),
) {
    /** 段階 [stage] の進捗. 読めない段階と, 応答にキーが無い段階は null. */
    fun progressOf(stage: Stage): StageProgress? = progress[stage.key]

    /** 段に分けた問題か (段が 2 つ以上). */
    val hasParts: Boolean get() = parts.size >= 2

    /**
     * 画面に表示する名前. 名前が空か null なら識別子を表示する (どの問題かを見分けられるようにするため).
     *
     * `?.` は null でなければ続きを呼ぶ書き方, `?:` は左が null なら右を使う書き方.
     * `takeUnless { it.isBlank() }` は空白だけの名前を null にする.
     */
    val displayName: String get() = name?.takeUnless { it.isBlank() } ?: id
}

/** 問題の一覧と進捗の経路. */
const val PROBLEMS_PATH = "/problems"

/**
 * 保存した接続先の ML-Studio から問題の一覧と進捗を読む.
 *
 * `StudioClient.fetchProblems` のように型の名前を前に付けた関数は「拡張関数」で, [StudioClient] を
 * 書き換えずに `client.fetchProblems()` と呼べる関数を追加する. 経路ごとの読み方を各経路の型の近くに置き,
 * [StudioClient] を全ての経路で太らせないため.
 */
suspend fun StudioClient.fetchProblems(): ApiResult<List<Problem>> =
    when (val result = get(PROBLEMS_PATH, ItemList.serializer(Problem.serializer()))) {
        // 一覧の包み `{"items": [...]}` を外して並びだけを返す
        is ApiResult.Ok -> ApiResult.Ok(result.value.items)
        is ApiResult.Failed -> result
    }
