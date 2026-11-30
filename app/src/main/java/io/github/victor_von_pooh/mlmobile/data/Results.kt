package io.github.victor_von_pooh.mlmobile.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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
    /** 画像. */
    Image("image"),

    /** 既製のモデル. */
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
 * 結果の元の実験の判定の段階. 値は ML-Studio の `experiment_verdict.level` と同じ 3 つと, 判定が無い [None].
 *
 * @property value 答えの JSON の中の値. [None] は答えに出ない (`null`)
 */
enum class VerdictLevel(val value: String?) {
    /** 緑. 比べる相手を上回った. */
    Good("good"),

    /** 黄. 比べる相手と差があるとは言えない. */
    Unclear("unclear"),

    /** 赤. 比べる相手を明らかに下回った. */
    Bad("bad"),

    /** 灰. 判定が無いか, 判定できないか, このアプリが知らない値 (知らない値は v1 の中で足されることがあるため灰と同じに扱う). */
    None(null),
    ;

    companion object {
        /** 答えの値 [value] に当たる段階. 無いか知らない値なら [None]. */
        fun of(value: String?): VerdictLevel = entries.firstOrNull { it.value == value } ?: None
    }
}

/**
 * 結果の元の実験の判定 (`experiment_verdict`).
 *
 * @property level 段階の値 (`good`, `unclear`, `bad`, `null`). 読むときに [levelType] で型にする
 * @property reason 判定の見出しの文. `level` が無いときは判定できない理由の文. 無ければ null
 */
data class ExperimentVerdict(
    val level: String? = null,
    val reason: String? = null,
) {
    /** 段階を型にした物. */
    val levelType: VerdictLevel get() = VerdictLevel.of(level)
}

/**
 * [ExperimentVerdict] の読み方. 崩れた値 (オブジェクトでない, 項目が文字でない) でも例外にせず,
 * 読めない項目を null にして読む.
 *
 * なぜ自分で書くか: kotlinx.serialization は既定では型が合わない値を例外にし, 例外になると結果の一覧の
 * 全体が読めなくなる. 判定が 1 件崩れても他の結果は出したいので, JSON の木 ([JsonElement]) として受けてから
 * 取り出す. 書き出しは使わない (このアプリは送らない).
 */
object ExperimentVerdictSerializer : KSerializer<ExperimentVerdict> {
    override val descriptor: SerialDescriptor = JsonElement.serializer().descriptor

    override fun deserialize(decoder: Decoder): ExperimentVerdict {
        // JsonDecoder は JSON を読むときの Decoder. 木のまま取り出せる
        val element = (decoder as JsonDecoder).decodeJsonElement()
        val obj = element as? JsonObject ?: return ExperimentVerdict()
        return ExperimentVerdict(level = obj.text("level"), reason = obj.text("reason")?.takeUnless { it.isBlank() })
    }

    override fun serialize(encoder: Encoder, value: ExperimentVerdict) =
        throw UnsupportedOperationException("判定は読むだけで, 書き出さない")

    /** [name] の項目が文字ならその値, 他 (無い, null, 数, 配列など) なら null. */
    private fun JsonObject.text(name: String): String? =
        (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/**
 * 推論の結果 1 件 (`GET /problems/{problem}/results` の 1 件).
 *
 * @property id 結果の識別子
 * @property bundle 一式の名前
 * @property kind 一式の種類の符号 (`image`, `ready` など). 読むときに [bundleKind] で型にする. 無ければ null
 * @property createdAt 結果を作った時刻. 無ければ null
 * @property brief 3 行の要約. 要約を持たない結果は null
 * @property experimentVerdict 元の実験の判定. 古い ML-Studio など, 項目が無ければ null (画面は判定を出さない)
 */
@Serializable
data class InferenceResult(
    val id: String,
    val bundle: String? = null,
    val kind: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val brief: Brief? = null,
    @SerialName("experiment_verdict")
    @Serializable(with = ExperimentVerdictSerializer::class)
    val experimentVerdict: ExperimentVerdict? = null,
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
