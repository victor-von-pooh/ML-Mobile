package io.github.victor_von_pooh.mlmobile.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 結果の要約の「確かさ」. 値は ML-Studio の要約 (`brief`) の `verdict` と同じ 3 つと, 知らない値の [Unrecognized].
 *
 * @property value 答えの JSON の中の値. [Unrecognized] は答えに出ない
 */
enum class Verdict(val value: String?) {
    /** 当てになる. */
    Reliable("reliable"),

    /** 当てにならない. */
    Unreliable("unreliable"),

    /** 確認できない. */
    Unknown("unknown"),

    /** このアプリが知らない値. 値の種類は v1 の中で足されることがあるので, 読み飛ばさずに [Unknown] と同じ言葉で出す. */
    Unrecognized(null),
    ;

    companion object {
        /** 答えの値 [value] に当たる確かさ. 値が無いか知らない値なら [Unrecognized]. */
        fun of(value: String?): Verdict = entries.firstOrNull { it.value == value } ?: Unrecognized
    }
}

/**
 * 推論の結果の 3 行の要約 (`brief`).
 *
 * ML-Studio は 4 つの項目がそろわない要約を `null` にして返すが, 形が崩れた 1 件で一覧の全体を
 * 読めなくしないように, ここでは全ての項目に null を許す (無い項目は画面が「-」を出す).
 *
 * @property decided 決めたこと
 * @property verdict 確かさの値 (`reliable`, `unreliable`, `unknown`). 読むときに [verdictType] で型にする
 * @property reason 確かさの理由の文. 確かさの言葉から始まる
 * @property next 次の手
 */
@Serializable
data class Brief(
    val decided: String? = null,
    val verdict: String? = null,
    val reason: String? = null,
    val next: String? = null,
) {
    /** 確かさを型にした物. */
    val verdictType: Verdict get() = Verdict.of(verdict)
}

/**
 * 一式の種類. 値は ML-Studio の結果の `kind` と同じ 2 つと, 無いか知らない値の [Unrecognized].
 *
 * @property value 答えの JSON の中の値. [Unrecognized] は答えに出ない
 */
enum class BundleKind(val value: String?) {
    /** 学習した画像の一式. */
    Image("image"),

    /** 既製のモデルの一式. */
    Ready("ready"),

    /** 種類が無いか, このアプリが知らない値. 画面は「不明」を出す. */
    Unrecognized(null),
    ;

    companion object {
        /** 答えの値 [value] に当たる種類. 無いか知らない値なら [Unrecognized]. */
        fun of(value: String?): BundleKind = entries.firstOrNull { it.value == value } ?: Unrecognized
    }
}

/**
 * 推論の結果 1 件 (`GET /problems/{problem}/results` の 1 件).
 *
 * @property id 結果の識別子
 * @property bundle 一式の名前
 * @property kind 一式の種類の符号 (`image`, `ready` など). 読むときに [bundleKind] で型にする. 無ければ null
 * @property createdAt 結果を作った時刻. 無ければ null
 * @property brief 3 行の要約. 要約を持たない結果は null
 */
@Serializable
data class InferenceResult(
    val id: String,
    val bundle: String? = null,
    val kind: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val brief: Brief? = null,
) {
    /** 一式の種類を型にした物. */
    val bundleKind: BundleKind get() = BundleKind.of(kind)
}

/** 問題の推論の結果の一覧の経路. [problem] は問題の識別子. */
fun resultsPath(problem: String): String = "/problems/$problem/results"

/**
 * 問題 [problem] の推論の結果を読む (新しい順. 並べるのは ML-Studio). 拡張関数の書き方は [fetchProblems] と同じ.
 */
suspend fun StudioClient.fetchResults(problem: String): ApiResult<List<InferenceResult>> =
    when (val result = get(resultsPath(problem), ItemList.serializer(InferenceResult.serializer()))) {
        is ApiResult.Ok -> ApiResult.Ok(result.value.items)
        is ApiResult.Failed -> result
    }
