package io.github.victor_von_pooh.mlmobile.ui.share

import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHeldVerdict
import io.github.victor_von_pooh.mlmobile.ui.photo.percentText

// 他のアプリへ共有する文を作る関数. Android に依存しない純粋な関数にして, JVM の単体テストで確認できるようにする.
// 文の要素は strings.xml から取得する関数 [Words] で受ける.
//
// 共有の文に入れない項目 (理由は docs/DESIGN.md の「結果の共有」):
// - トークン, 接続先の URL, 結果や履歴の識別子 (他のアプリや相手に渡る文に, 接続や内部の手がかりを混ぜないため)
// - 写真と縮小画像 (撮った写真は端末の外に持ち出さない決まりのため)
// - 判定が赤で隠している間の結論

/** 文の番号 (strings.xml) と入れる値から文を作る関数. 実機では `Context.getString`, 単体テストでは決めた文を返す. */
typealias Words = (id: Int, args: List<String>) -> String

/** 値が無いときの表し方. 画面と同じ「-」. */
private const val NONE = "-"

/**
 * 共有の文の長さの上限 (文字数). 長すぎる文は共有シートへ渡すときに失敗することがある (Binder の受け渡しの上限のため)
 * ので, 上限を超えたら切って「…」を付ける. 結果の文の項目は 1 つで数百字までなので, 通常は届かない.
 */
const val SHARE_MAX_CHARS = 4000

/** 共有の文 [text] が [SHARE_MAX_CHARS] を超えるときは切って「…」を付ける. */
fun limitShareText(text: String): String {
    if (text.length <= SHARE_MAX_CHARS) return text
    // 切る位置が絵文字などの 2 文字の組 (サロゲートペア) の途中にならないよう, 組の前半で終わるなら 1 文字戻す
    var end = SHARE_MAX_CHARS - 1
    if (Character.isHighSurrogate(text[end - 1])) end--
    return text.take(end) + "…"
}

/** 共有の文で, 写真の結果が載せる種類の数. 長くなりすぎないよう上位だけにする. */
const val SHARE_TOP_CLASSES = 3

/**
 * 共有の文に入れる問題の名前. 名前が無いか空白だけのとき, 名前が問題の識別子 [id] と同じとき (名前が無い問題は
 * 画面が識別子を名前の代わりに使うため) は null (「-」にする). 内部の識別子を共有の文に混ぜないため.
 */
fun shareProblemName(name: String?, id: String?): String? =
    name?.takeUnless { it.isBlank() || it == id }

/** [Words] で文 [id] を作る. */
private fun Words.text(@StringRes id: Int, vararg args: String): String = invoke(id, args.toList())

/**
 * 結果を共有するときのテキスト. 題 (画面と同じ「12/10 22:53 の結果」), 問題, 種類, 時刻の後に, 画面と同じ順で決めたこと, この結果, 学習の評価, 次にすることを 1 行ずつ並べる.
 *
 * 判定が赤で結論を隠している間 ([holdBrief] が true) は, 要約を入れず, 代わりに省いた項目と理由を明記して添える
 * (「要約 (決めたこと, この結果, 次にすること) は, 学習の評価が比べる相手を明らかに下回ったため省いています」).
 * 受け取った人には画面の「赤」や「結論」の隠しは見えないので, 色の語は使わず, 文に載っていない要約を名指しにする.
 * 学習の評価の行は隠さない. 学習の評価は, 要約を省く文や「要約: -」の前に置く.
 *
 * @param words 文の要素を取得する関数
 * @param title 結果の題 (画面と同じ. パッケージの名前は内部の場所を含み, 貼った先でも読んで分からないので使わない)
 * @param problemName 問題の名前 (貼った先で何の問題の結果か分かるように入れる). 無ければ null (「-」)
 * @param kind 種類の名前 (「画像」など)
 * @param time 時刻の文字. 無ければ null (「-」)
 * @param experimentHeadline 元の実験の判定の見出し. 判定が無ければ null (行を含めない)
 * @param decided 要約の「決めたこと」. 要約が無ければ null
 * @param verdictText 要約の「この結果」の文. 無ければ null
 * @param next 要約の「次にすること」. 無ければ null
 * @param hasBrief 要約があるか. 無ければ要約の行を「-」にする
 * @param holdBrief 判定が赤で結論を隠しているか
 */
fun resultShareText(
    words: Words,
    title: String,
    problemName: String?,
    kind: String,
    time: String?,
    experimentHeadline: String?,
    hasBrief: Boolean,
    decided: String?,
    verdictText: String?,
    next: String?,
    holdBrief: Boolean,
): String = buildList {
    add(words.text(R.string.share_result_title, title))
    add(words.text(R.string.share_problem, problemName.orNone()))
    add(words.text(R.string.share_kind, kind))
    add(words.text(R.string.share_created, time.orNone()))
    val training = experimentHeadline?.let { words.text(R.string.share_experiment, it.orNone()) }
    // 要約の 3 項目が全て無いときは, 要約が無いのと同じに扱う (隠す項目も無いので注記も不要)
    val hasContent = hasBrief && listOf(decided, verdictText, next).any { !it.isNullOrBlank() }
    when {
        !hasContent -> {
            training?.let { add(it) }
            add(words.text(R.string.share_brief_none))
        }
        holdBrief -> {
            training?.let { add(it) }
            add(words.text(R.string.share_held))
        }
        else -> {
            add(words.text(R.string.share_decided, decided.orNone()))
            add(words.text(R.string.share_verdict, verdictText.orNone()))
            training?.let { add(it) }
            add(words.text(R.string.share_next, next.orNone()))
        }
    }
}.joinToString("\n")

/**
 * 写真の推論の結果の共有の文. パッケージの名前, 時刻, 確からしさの高い種類 (上位 [SHARE_TOP_CLASSES] まで, 百分率), 結論の順.
 * 結論が無いか空なら結論の行を含めない. 写真と縮小画像は含めない.
 *
 * @param bundleName パッケージの名前. 無ければ null (「-」)
 * @param problemName 問題の名前. 無ければ null (「-」)
 * @param time 推論した時刻の文字. 無ければ null (「-」)
 * @param classes 種類と確からしさ (大きい順)
 * @param conclusion 結論. 無いか空白だけなら含めない
 * @param heldVerdict 赤の判定. あれば種類と結論を含めず, 「結論はまだ出していません」と判定の見出しと 1 文を含める
 */
fun photoShareText(
    words: Words,
    bundleName: String?,
    problemName: String?,
    time: String?,
    classes: List<PhotoClass>,
    conclusion: String?,
    heldVerdict: PhotoHeldVerdict? = null,
): String = buildList {
    add(words.text(R.string.share_photo_title, bundleName.orNone()))
    add(words.text(R.string.share_problem, problemName.orNone()))
    add(words.text(R.string.share_photo_time, time.orNone()))
    if (heldVerdict != null) {
        // 赤のときは画面と同じく種類と結論を入れない (応答が約束と違って持っていても, 結論を共有しないため)
        add(words.text(R.string.results_held_title))
        heldVerdict.reason?.let { add(it) }
        heldVerdict.text?.let { add(it) }
        return@buildList
    }
    if (classes.isNotEmpty()) {
        add(words.text(R.string.share_photo_classes))
        classes.take(SHARE_TOP_CLASSES).forEach { add(words.text(R.string.share_photo_class, it.name, percentText(it.probability))) }
    }
    conclusion?.takeUnless { it.isBlank() }?.let { add(words.text(R.string.share_photo_conclusion, it)) }
}.joinToString("\n")

/** 空か空白だけなら「-」, でなければそのまま. */
private fun String?.orNone(): String = this?.takeUnless { it.isBlank() } ?: NONE
