package io.github.victor_von_pooh.mlmobile.data

import kotlinx.serialization.Serializable

/**
 * 5 つの段階. 並びはこの順に画面に出る (ML-Studio の段階の並びと同じ順).
 *
 * @property key スマホ用の API の答えで段階を指す鍵 (`progress` の中の名前)
 */
enum class Stage(val key: String) {
    Problem("problem"),
    Data("data"),
    Model("model"),
    Train("train"),
    Infer("infer"),
}

/**
 * 段階の状態. 値は ML-Studio の段階の進みの状態 (`state`) と同じ 6 つと, 知らない値の [Unknown].
 *
 * @property value 答えの JSON の中の値. [Unknown] は答えに出ない
 */
enum class ProgressState(val value: String?) {
    Skip("skip"),
    Blocked("blocked"),
    Running("running"),
    Stale("stale"),
    Done("done"),
    None("none"),

    /** このアプリが知らない値. 状態の種類は v1 の中で足されることがあるので, 読み飛ばさずに「不明」と出す. */
    Unknown(null),
    ;

    companion object {
        /** 答えの値 [value] に当たる状態. 知らない値なら [Unknown]. */
        fun of(value: String): ProgressState = entries.firstOrNull { it.value == value } ?: Unknown
    }
}

/**
 * 1 つの段階の進み (`GET /problems` の `progress` の 1 つ).
 *
 * 状態は文字のまま受け取り, 読むときに [progressState] で型にする
 * (知らない値でも JSON を読む所で落とさず, 1 つの段階だけを「不明」と出すため).
 *
 * @property state 状態の値 (`skip`, `blocked` など)
 * @property summary 状態の短い文. 段階が返した文をそのまま写した物. 無ければ null
 * @property back 戻る段階の鍵. 前提が不足か古いときだけ入る. この画面では使わない
 */
@Serializable
data class StageProgress(
    val state: String,
    val summary: String? = null,
    val back: String? = null,
) {
    /** 状態を型にした物. */
    val progressState: ProgressState get() = ProgressState.of(state)
}

/**
 * 問題 1 つ (`GET /problems` の 1 件).
 *
 * @property id 問題の識別子. 学習の進み具合などの経路に入れる
 * @property name 問題の名前. 無ければ null
 * @property progress 段階の鍵ごとの進み. 段階の呼び出しが失敗した, 遅い, 形が違うときは値が null.
 *   `Map<String, StageProgress?>` の `?` は, 値に null を許す印
 */
@Serializable
data class Problem(
    val id: String,
    val name: String? = null,
    val progress: Map<String, StageProgress?> = emptyMap(),
) {
    /** 段階 [stage] の進み. 読めない段階と, 答えに鍵が無い段階は null. */
    fun progressOf(stage: Stage): StageProgress? = progress[stage.key]

    /**
     * 画面に出す名前. 名前が空か null なら識別子を出す (どの問題かを見分けられるようにするため).
     *
     * `?.` は null でなければ続きを呼ぶ書き方, `?:` は左が null なら右を使う書き方.
     * `takeUnless { it.isBlank() }` は空白だけの名前を null にする.
     */
    val displayName: String get() = name?.takeUnless { it.isBlank() } ?: id
}

/** 問題の一覧と進みの経路. */
const val PROBLEMS_PATH = "/problems"

/**
 * 覚えたつなぐ先の ML-Studio から問題の一覧と進みを読む.
 *
 * `StudioClient.fetchProblems` のように型の名前を前に付けた関数は「拡張関数」で, [StudioClient] を
 * 書き換えずに `client.fetchProblems()` と呼べる関数を足す. 経路ごとの読み方を各経路の型の近くに置き,
 * [StudioClient] を全ての経路で太らせないため.
 */
suspend fun StudioClient.fetchProblems(): ApiResult<List<Problem>> =
    when (val result = get(PROBLEMS_PATH, ItemList.serializer(Problem.serializer()))) {
        // 一覧の包み `{"items": [...]}` を外して並びだけを返す
        is ApiResult.Ok -> ApiResult.Ok(result.value.items)
        is ApiResult.Failed -> result
    }
