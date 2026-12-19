package io.github.victor_von_pooh.mlmobile.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 結果の要約の「この結果の判定」のキー. 値は ML-Studio の要約 (`brief`) の `verdict` と同じ 3 つと, 未知の値の [Unrecognized].
 * 黄と灰はどちらも [Unknown] なので, 画面の語と色はこの値でなく [BriefLevel] から決める.
 *
 * @property value 応答の JSON の中の値. [Unrecognized] は応答に含まれない
 */
enum class Verdict(val value: String?) {
    /** 当てになる (緑). */
    Reliable("reliable"),

    /** 当てにならない (赤). */
    Unreliable("unreliable"),

    /** 差がはっきりしない (黄) か, 判定できない (灰). */
    Unknown("unknown"),

    /** このアプリにとって未知の値. 値の種類は v1 の中で追加されることがあるので, 読み飛ばさずに灰 (判定できない) で表示する. */
    Unrecognized(null),
    ;

    companion object {
        /** 応答の値 [value] に当たるこの結果の判定. 値が無いか未知の値なら [Unrecognized]. */
        fun of(value: String?): Verdict = entries.firstOrNull { it.value == value } ?: Unrecognized
    }
}

/**
 * 結果の要約の「この結果の判定」の色. 値は ML-Studio の要約 (`brief`) の `level` と同じ 4 つ
 * (ML-Studio の docs/DESIGN.md の R33 の「判定の定義」). 画面の語 (バッジ, 理由の文の頭, 理由の見出し) と色はこの値から決める.
 *
 * @property value 応答の JSON の中の値
 */
enum class BriefLevel(val value: String) {
    /** 緑. 最も手強い相手を, 偶然とは言いにくい差で上回った. */
    Good("good"),

    /** 黄. 数がそろって比べたが, 差が偶然の範囲. */
    Unclear("unclear"),

    /** 赤. 最も手強い相手を, 偶然とは言いにくい差で下回った. */
    Bad("bad"),

    /** 灰. 判定に使う数がそろっていない. 値が無いときと未知の値も灰にする. */
    Unknown("unknown"),
    ;

    companion object {
        /**
         * 応答の色 [level] に当たる値. 色を返さない古い ML-Studio では, 判定のキー [verdict] から決める
         * (当てになるは緑, 当てにならないは赤, unknown は黄). unknown を黄にするのは, 古い ML-Studio の名前の表
         * ([ScreenNames.VERDICTS]) が unknown を「この結果: 注意」と呼ぶので, 語と色を合わせるため.
         * 値が無いときと未知の値は灰.
         */
        fun of(level: String?, verdict: Verdict): BriefLevel =
            entries.firstOrNull { it.value == level } ?: when (verdict) {
                Verdict.Reliable -> Good
                Verdict.Unreliable -> Bad
                Verdict.Unknown -> Unclear
                Verdict.Unrecognized -> Unknown
            }
    }
}

/**
 * 推論の結果の 3 行の要約 (`brief`).
 *
 * ML-Studio は 4 つの項目がそろわない要約を `null` にして返すが, 形が崩れた 1 件で一覧の全体を
 * 読めなくしないように, ここでは全ての項目に null を許す (無い項目は画面が「-」を表示する).
 *
 * @property decided 決めたこと
 * @property verdict この結果の判定の値 (`reliable`, `unreliable`, `unknown`). 読むときに [verdictType] で型にする
 * @property level この結果の判定の色 (`good`, `unclear`, `bad`, `unknown`). 読むときに [levelType] で型にする. 古い ML-Studio では null
 * @property reason この結果の判定の理由の文. 緑, 黄, 赤は判定の言葉から始まる. 灰は頭の言葉を持たない
 * @property next 次の手
 * @property headline 結論の 1 文 (常体で件を数える). 結果の詳細の経路だけが返す. 一覧と古い ML-Studio では null
 * @property headlineNote 結論の補足の 1 文. 無ければ null
 * @property points 理由の箇条. 結果の詳細の経路だけが返す. 一覧と古い ML-Studio では空
 */
@Serializable
data class Brief(
    val decided: String? = null,
    val verdict: String? = null,
    val level: String? = null,
    val reason: String? = null,
    val next: String? = null,
    val headline: String? = null,
    @SerialName("headline_note") val headlineNote: String? = null,
    val points: List<String> = emptyList(),
) {
    /** この結果の判定を型にした値. */
    val verdictType: Verdict get() = Verdict.of(verdict)

    /** この結果の判定の色. 画面の語と色はこの値から決める ([BriefLevel.of]). */
    val levelType: BriefLevel get() = BriefLevel.of(level, verdictType)
}

/**
 * パッケージの種類. 値は ML-Studio の結果の `kind` の値と, 無いか未知の値を表す [Unrecognized].
 * 並びは ML-Provide の種類の一覧と同じ. 結果のタブの絞り込みのチップもこの並びで表示する.
 *
 * @property value 応答の JSON の中の値. [Unrecognized] は応答に含まれない
 */
enum class BundleKind(val value: String?) {
    /** 表. */
    Table("table"),

    /** 時系列. */
    Timeseries("timeseries"),

    /** 画像. */
    Image("image"),

    /** 文. */
    Text("text"),

    /** 点群. */
    PointCloud("pointcloud"),

    /** 音声. */
    Audio("audio"),

    /** ファイルの組. */
    Items("items"),

    /** ノイズだけ. */
    Noise("noise"),

    /** 既製のモデル. */
    Ready("ready"),

    /** 並べる (利用者とアイテム). */
    Rank("rank"),

    /** グループ分け. */
    Group("group"),

    /** 異常スコア. */
    Anomaly("anomaly"),

    /** 効果の見積もり. */
    Uplift("uplift"),

    /** 価格の最適化. */
    Price("price"),

    /** 需要の予測と発注. */
    Demand("demand"),

    /** 種類が無いか, このアプリにとって未知の値. 画面は「不明」を表示する. */
    Unrecognized(null),
    ;

    companion object {
        /** 応答の値 [value] に当たる種類. 無いか未知の値なら [Unrecognized]. */
        fun of(value: String?): BundleKind = entries.firstOrNull { it.value == value } ?: Unrecognized
    }
}

/**
 * 結果の元の実験の判定の段階. 値は ML-Studio の `experiment_verdict.level` と同じ 3 つと, 判定が無い [None].
 *
 * @property value 応答の JSON の中の値. [None] は応答に含まれない (`null`)
 */
enum class VerdictLevel(val value: String?) {
    /** 緑. 比べる相手を上回った. */
    Good("good"),

    /** 黄. 比べる相手と差があるとは言えない. */
    Unclear("unclear"),

    /** 赤. 比べる相手を明らかに下回った. */
    Bad("bad"),

    /** 灰. 判定が無いか, 判定できないか, このアプリにとって未知の値 (未知の値は v1 の中で追加されることがあるため灰と同じに扱う). */
    None(null),
    ;

    companion object {
        /** 応答の値 [value] に当たる段階. 無いか未知の値なら [None]. */
        fun of(value: String?): VerdictLevel = entries.firstOrNull { it.value == value } ?: None
    }
}

/**
 * 結果の元の実験の判定 (`experiment_verdict`).
 *
 * @property level 段階の値 (`good`, `unclear`, `bad`, `null`). 読むときに [levelType] で型にする
 * @property reason 判定の見出しの文. `level` が無いときは判定できない理由の文. 無ければ null
 * @property text 数を入れた 1 文. 結果の詳細の経路だけが返す. 無ければ null
 */
data class ExperimentVerdict(
    val level: String? = null,
    val reason: String? = null,
    val text: String? = null,
) {
    /** 段階を型にしたもの. */
    val levelType: VerdictLevel get() = VerdictLevel.of(level)
}

/**
 * 判定の JSON [element] を [ExperimentVerdict] にする. 崩れた値でも例外にせず, 読めない項目を null にして読む.
 *
 * - 項目が無いか `null` なら null (判定を表示しない. 古い ML-Studio)
 * - オブジェクトでなければ, 何も読めない判定 (灰)
 * - `level` と `reason` は文字だけを読み, 数や配列などは null. 空白だけの `reason` も null
 *
 * 型の合わない値で例外にすると結果の一覧の全体が読めなくなるので, 判定は JSON の木 ([JsonElement]) のまま受けて,
 * ここで取り出す (判定 1 件の崩れで他の結果まで消さないため).
 */
fun parseExperimentVerdict(element: JsonElement?): ExperimentVerdict? {
    if (element == null || element is JsonNull) return null
    val obj = element as? JsonObject ?: return ExperimentVerdict()
    return ExperimentVerdict(
        level = obj.text("level"),
        reason = obj.text("reason")?.takeUnless { it.isBlank() },
        text = obj.text("text")?.takeUnless { it.isBlank() },
    )
}

/** [name] の項目が文字ならその値, 他 (無い, null, 数, 配列など) なら null. */
private fun JsonObject.text(name: String): String? =
    (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content

/**
 * 段をつないだ結果の記録 (`chain`).
 *
 * @property final 最終の答えを決める段の名前
 * @property parts 段の名前の並び (段の順)
 */
data class ResultChain(
    val final: String,
    val parts: List<String>,
)

/**
 * 段をつないだ結果の記録の JSON [element] を [ResultChain] にする. 無いか形が崩れていれば null
 * (段をつないだ結果でないものとして表示する. 判定と同じく, 1 件の崩れで一覧の全体を読めなくしないため).
 */
fun parseResultChain(element: JsonElement?): ResultChain? {
    val obj = element as? JsonObject ?: return null
    val final = obj.text("final")?.takeUnless { it.isBlank() } ?: return null
    val parts = (obj["parts"] as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return null }
    if (parts.isNullOrEmpty()) return null
    return ResultChain(final = final, parts = parts)
}

/**
 * 推論の結果 1 件 (`GET /problems/{problem}/results` の 1 件).
 *
 * @property id 結果の識別子
 * @property bundle パッケージの名前
 * @property kind パッケージの種類の符号 (`image`, `ready` など). 読むときに [bundleKind] で型にする. 無ければ null
 * @property kindName パッケージの種類の名前 (ML-Studio が返す). 古い ML-Studio は返さないので null
 * @property createdAt 結果の作成日時. 無ければ null
 * @property brief 3 行の要約. 要約を持たない結果は null
 * @property experimentVerdictJson 元の実験の判定の JSON のまま. 読むときに [experimentVerdict] で型にする
 *   (崩れた値で一覧の全体を読めなくしないため. [parseExperimentVerdict])
 * @property jobJson 元の実験を作ったジョブの識別子 (JSON のまま). 読むときは [job] で取り出す.
 *   JSON のまま受けるのは, 型の合わない値で一覧の全体を読めなくしないため. 古い ML-Studio は項目を返さない
 * @property partJson 推論パッケージを作った段の名前 (JSON のまま). 読むときは [part] で取り出す. 段が 1 つの問題と古い ML-Studio では無い
 * @property chainJson 段をつないだ結果の記録 (JSON のまま). 読むときは [chain] で型にする
 */
@Serializable
data class InferenceResult(
    val id: String,
    val bundle: String? = null,
    val kind: String? = null,
    @SerialName("kind_name") val kindName: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val brief: Brief? = null,
    @SerialName("experiment_verdict") val experimentVerdictJson: JsonElement? = null,
    @SerialName("job") val jobJson: JsonElement? = null,
    @SerialName("part") val partJson: JsonElement? = null,
    @SerialName("chain") val chainJson: JsonElement? = null,
) {
    /** 推論パッケージを作った段の名前. 文字で空でないときだけ返す. */
    val part: String? get() = (partJson as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeUnless { it.isBlank() }

    /** 段をつないだ結果の記録. 段をつないだ結果でなければ null. */
    val chain: ResultChain? get() = parseResultChain(chainJson)

    /** 元の実験の判定を型にしたもの. 項目が無いか null なら null (画面は判定を表示しない). */
    val experimentVerdict: ExperimentVerdict? get() = parseExperimentVerdict(experimentVerdictJson)

    /** パッケージの種類を型にしたもの. */
    val bundleKind: BundleKind get() = BundleKind.of(kind)

    /**
     * 元の実験を作ったジョブの識別子. 文字列で, 12 桁の 16 進数 (`0`〜`9` と `a`〜`f`) のときだけ返す.
     * 無い, `null`, 文字列でない, 形に合わない場合は null (画面は「元の学習の loss 曲線」を表示しない).
     */
    val job: String?
        get() = (jobJson as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(JOB_FORM::matches)
}

/** 問題の推論の結果の一覧の経路. [problem] は問題の識別子. 形が合わなければ null (送らない). */
fun resultsPath(problem: String): String? = identifiedPath(problem) { "/problems/$problem/results" }

/**
 * 問題 [problem] の推論の結果を読む (新しい順. 並べるのは ML-Studio). 拡張関数の書き方は [fetchProblems] と同じ.
 */
suspend fun StudioClient.fetchResults(problem: String): ApiResult<List<InferenceResult>> =
    when (val result = get(resultsPath(problem) ?: return ApiResult.Failed(ApiProblem.NotFound), ItemList.serializer(InferenceResult.serializer()))) {
        is ApiResult.Ok -> ApiResult.Ok(result.value.items)
        is ApiResult.Failed -> result
    }

/** 問題の推論の結果 1 件の詳細の経路. [problem] は問題の識別子, [result] は結果の識別子. どちらかの形が合わなければ null (送らない). */
fun resultPath(problem: String, result: String): String? =
    if (isIdentifier(problem) && isIdentifier(result)) "/problems/$problem/results/$result" else null

/**
 * 問題 [problem] の推論の結果 [result] の詳細を読む (結論の 1 文, 補足, 理由の箇条, 学習の評価の数を入れた 1 文を含む).
 * 古い ML-Studio にはこの経路が無く, [ApiProblem.NotFound] で失敗する.
 */
suspend fun StudioClient.fetchResultDetail(problem: String, result: String): ApiResult<InferenceResult> =
    get(resultPath(problem, result) ?: return ApiResult.Failed(ApiProblem.NotFound), InferenceResult.serializer())

/**
 * 新しい結果 1 件 (`GET /results/recent` の `items` の 1 件). [InferenceResult] の項目に問題の ID を加えた形.
 * 問題の名前は応答に含まれない (ML-Studio の仕様) ので, 名前は `GET /problems` から取得する.
 */
@Serializable
data class RecentResult(
    val problem: String,
    val id: String,
)

/**
 * `GET /results/recent` の応答.
 *
 * 通知に要るのは問題と結果の ID だけなので, 他の項目 (`bundle`, `brief` など) は無視する.
 *
 * @property now ML-Studio が「ここまで返した」とする時刻. 次の `since` の候補
 * @property items `since` より後の結果. 作成時刻の古い順
 * @property truncated 50 件で打ち切ったか. true のときは `now` が最後の項目の時刻まで進み, 続きを次の回に返す
 * @property incomplete 一部の推論パッケージの結果を取得できなかったか
 */
@Serializable
data class RecentResultsResponse(
    val now: String? = null,
    val items: List<RecentResult> = emptyList(),
    val truncated: Boolean = false,
    val incomplete: Boolean = false,
)

/** 新しい結果をまとめて返すエンドポイント. */
const val RECENT_RESULTS_PATH = "/results/recent"

/**
 * [since] より後の結果を, 全ての問題からまとめて読む. 拡張関数の書き方は [fetchProblems] と同じ.
 * 古い ML-Studio にはこのエンドポイントが無く, [ApiProblem.NotFound] で失敗する.
 */
suspend fun StudioClient.fetchRecentResults(since: String): ApiResult<RecentResultsResponse> =
    get(RECENT_RESULTS_PATH, RecentResultsResponse.serializer(), query = mapOf("since" to since))

/** ML-Studio の API が返す学習のジョブの識別子の形 (12 桁の 16 進数). [InferenceResult.job] の検査に使う. */
private val JOB_FORM = Regex("^[0-9a-f]{12}$")
