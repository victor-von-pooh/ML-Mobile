package io.github.victor_von_pooh.mlmobile.data

import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.client.request.forms.formData
import io.ktor.http.content.PartData
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 写真 1 枚を受け付ける推論パッケージ (`GET /problems/{problem}/photo-bundles` の 1 件).
 *
 * @property id パッケージの識別子
 * @property name パッケージの名前. 無ければ null
 * @property kind パッケージの種類の符号 (`image`, `ready` など). 読むときに [bundleKind] で型にする
 * @property kindName パッケージの種類の名前 (ML-Studio が返す). 古い ML-Studio は返さないので null
 */
@Serializable
data class PhotoBundle(
    val id: String,
    val name: String? = null,
    val kind: String? = null,
    @SerialName("kind_name") val kindName: String? = null,
    val part: String? = null,
) {
    /** パッケージの種類を型にしたもの (結果のタブと同じ型と同じ名前を使う). */
    val bundleKind: BundleKind get() = BundleKind.of(kind)
}

/**
 * 推論の結果の 1 つの種類と, その確からしさ.
 *
 * @property name 種類の名前
 * @property probability 確からしさ. 0 から 1 の割合 (画面には百分率で表示する)
 */
@Serializable
data class PhotoClass(
    val name: String,
    val probability: Double,
)

/**
 * 写真の推論の結果 (`POST /bundles/{bundle}/photo` の応答).
 *
 * @property id 結果の識別子
 * @property bundle パッケージの名前
 * @property createdAt 結果の作成日時
 * @property classes 種類ごとの確からしさ. ML-Studio が大きい順に 5 つまでに並べて返す
 * @property conclusion 結論の文. 無ければ空か null
 * @property experimentVerdictJson 元の実験の判定 (`experiment_verdict`). ML-Studio は赤のときだけ付け, そのとき
 *   `classes` と `conclusion` を付けない (どちらも既定の値で読む). 型が違う値で応答全体を読み込めなくならないように, JSON のまま受け取る
 */
@Serializable
data class PhotoPrediction(
    val id: String,
    val bundle: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val classes: List<PhotoClass> = emptyList(),
    val conclusion: String? = null,
    @SerialName("experiment_verdict") val experimentVerdictJson: JsonElement? = null,
) {
    /** 赤の判定. 赤でなければ (`experiment_verdict` が無い応答を含む) null で, そのときは従来どおり種類と結論を表示する. */
    val heldVerdict: PhotoHeldVerdict? get() = parseHeldVerdict(experimentVerdictJson)
}

/**
 * 結論を出していない (赤の) 判定. 赤のときだけ ML-Studio が返し, 種類の確からしさと結論の代わりに表示する.
 *
 * @property reason 判定の見出しの文. 無ければ null (画面は既定の見出しを使う)
 * @property text 結果の数を入れた 1 文. 無ければ null (表示しない)
 */
@Serializable
data class PhotoHeldVerdict(
    val reason: String? = null,
    val text: String? = null,
)

/**
 * 判定の JSON [element] が赤 (`level` が `bad`) なら [PhotoHeldVerdict] にする. 赤以外, 項目が無い, オブジェクトでない場合は null.
 * `reason` と `text` は文字だけを読み, 空白だけなら null にする.
 */
fun parseHeldVerdict(element: JsonElement?): PhotoHeldVerdict? {
    val obj = element as? JsonObject ?: return null
    if (obj.text("level") != "bad") return null
    return PhotoHeldVerdict(reason = obj.text("reason"), text = obj.text("text"))
}

/** [name] の項目が空白でない文字ならその値, 他 (無い, null, 数, 空白だけなど) なら null. */
private fun JsonObject.text(name: String): String? =
    (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeUnless { it.isBlank() }

/** 写真を受け付けるパッケージの一覧の経路. [problem] は問題の識別子. 形が合わなければ null (送らない). */
fun photoBundlesPath(problem: String): String? = identifiedPath(problem) { "/problems/$problem/photo-bundles" }

/** 写真を送る経路. [bundle] はパッケージの識別子. 形が合わなければ null (送らない). */
fun photoPath(bundle: String): String? = identifiedPath(bundle) { "/bundles/$bundle/photo" }

/**
 * 写真の送信から応答までを待つ長さ (150 秒). ML-Studio は推論の呼び出しを 120 秒まで待つので, それに
 * 写真を送る時間などの余裕 30 秒を追加する (学習済みのモデルの初めての推論は, 重みを読むので時間がかかる). 他の経路は 10 秒.
 */
const val PHOTO_TIMEOUT_MILLIS = 150_000L

/**
 * 問題 [problem] の, 写真を受け付けるパッケージを読む. 拡張関数 (`StudioClient.` を付けた関数) の書き方は [fetchResults] と同じ.
 */
suspend fun StudioClient.fetchPhotoBundles(problem: String): ApiResult<List<PhotoBundle>> =
    when (val result = get(photoBundlesPath(problem) ?: return ApiResult.Failed(ApiProblem.NotFound), ItemList.serializer(PhotoBundle.serializer()))) {
        is ApiResult.Ok -> ApiResult.Ok(result.value.items)
        is ApiResult.Failed -> result
    }

/**
 * JPEG の写真 [jpeg] をパッケージ [bundle] に送り, 推論の結果を読む.
 * 共通の通信の層を通り, 待つ時間だけ [PHOTO_TIMEOUT_MILLIS] に伸ばす.
 */
suspend fun StudioClient.uploadPhoto(bundle: String, jpeg: ByteArray): ApiResult<PhotoPrediction> =
    postForm(photoPath(bundle) ?: return ApiResult.Failed(ApiProblem.NotFound), photoParts(jpeg), PhotoPrediction.serializer(), PHOTO_TIMEOUT_MILLIS)

/**
 * 写真を送る multipart の部分の並び. ML-Studio は部分 `photo` だけを読み, 他は無視する.
 *
 * ML-Studio は「ファイル名を持つ部分」だけをファイルとして受け取るので, 名前 `photo.jpg` を付ける
 * (名前自体は読まれない). 種類は ML-Studio が中身の先頭のバイト (JPEG なら FF D8 FF) で決めるので `Content-Type` は参考だが, 正しい値を付ける.
 *
 * `formData { }` は, 部分を `append` で追加して `List<PartData>` を作る Ktor の道具.
 */
fun photoParts(jpeg: ByteArray): List<PartData> =
    formData {
        append(
            "photo",
            jpeg,
            Headers.build {
                append(HttpHeaders.ContentType, "image/jpeg")
                append(HttpHeaders.ContentDisposition, "filename=\"photo.jpg\"")
            },
        )
    }

/**
 * JPEG の写真 [jpeg] を, 渡した接続 [connection] でパッケージ [bundle] に送る. 保存した接続先を再読み込みしない
 * (送り始めたときの接続のまま送り, 途中で接続先が替わっても別の ML-Studio へ届けないため).
 */
suspend fun StudioClient.uploadPhoto(connection: Connection, bundle: String, jpeg: ByteArray): ApiResult<PhotoPrediction> =
    postForm(connection, photoPath(bundle) ?: return ApiResult.Failed(ApiProblem.NotFound), photoParts(jpeg), PhotoPrediction.serializer(), PHOTO_TIMEOUT_MILLIS)
