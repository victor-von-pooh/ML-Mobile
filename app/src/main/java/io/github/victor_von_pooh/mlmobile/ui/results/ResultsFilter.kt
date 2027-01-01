package io.github.victor_von_pooh.mlmobile.ui.results

import io.github.victor_von_pooh.mlmobile.data.BundleKind
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel

/**
 * 結果の一覧の絞り込み. 判定と種類のそれぞれで, 選んだもののどれかに当たる結果だけを表示する.
 * 判定と種類の両方を選んだときは, 両方に当たる結果だけを表示する. 何も選ばなければ全ての結果を表示する.
 *
 * 判定は元の実験の判定の段階. 判定の項目が無い結果は [VerdictLevel.None] (判定なし) として数える.
 *
 * @property levels 選んだ判定の段階
 * @property kinds 選んだパッケージの種類
 */
data class ResultsFilter(
    val levels: Set<VerdictLevel> = emptySet(),
    val kinds: Set<BundleKind> = emptySet(),
) {
    /** 何か選んでいるか. */
    val isActive: Boolean get() = levels.isNotEmpty() || kinds.isNotEmpty()

    /** 判定 [level] の選びを入れ替える (選んでいれば外し, 選んでいなければ追加する). */
    fun toggleLevel(level: VerdictLevel): ResultsFilter =
        copy(levels = if (level in levels) levels - level else levels + level)

    /** 種類 [kind] の選びを入れ替える. */
    fun toggleKind(kind: BundleKind): ResultsFilter =
        copy(kinds = if (kind in kinds) kinds - kind else kinds + kind)

    /** [result] が絞り込みに当たるか. */
    fun matches(result: InferenceResult): Boolean {
        val level = result.experimentVerdict?.levelType ?: VerdictLevel.None
        return (levels.isEmpty() || level in levels) && (kinds.isEmpty() || result.bundleKind in kinds)
    }
}

/** [results] のうち [filter] に当たる結果を, 並びを変えずに返す. */
fun filterResults(results: List<InferenceResult>, filter: ResultsFilter): List<InferenceResult> =
    if (filter.isActive) results.filter(filter::matches) else results

/** 判定のチップの並び. 良い, 注意, 悪い, 判定なしの順 (画面の判定の並びと同じ). */
val FILTER_LEVELS: List<VerdictLevel> =
    listOf(VerdictLevel.Good, VerdictLevel.Unclear, VerdictLevel.Bad, VerdictLevel.None)

/**
 * 判定のチップに表示する判定. [results] にある判定と, 今選んでいる判定を, [FILTER_LEVELS] の順に並べる.
 * 一覧に無い判定のチップは押しても 0 件になるだけなので出さない. 選んでいる判定を残すのは, 種類と同じく外す操作を見失わないため.
 */
fun filterLevels(results: List<InferenceResult>, filter: ResultsFilter): List<VerdictLevel> {
    val present = results.mapTo(mutableSetOf()) { it.experimentVerdict?.levelType ?: VerdictLevel.None } + filter.levels
    return FILTER_LEVELS.filter { it in present }
}

/**
 * 種類のチップに表示する種類. [results] にある種類と, 今選んでいる種類を, 画像, 学習済みのモデル, 不明の順に並べる.
 * 選んでいる種類を残すのは, 再読み込みで一覧から消えても, 外す操作を見失わないため.
 */
fun filterKinds(results: List<InferenceResult>, filter: ResultsFilter): List<BundleKind> {
    val present = results.mapTo(mutableSetOf()) { it.bundleKind } + filter.kinds
    return BundleKind.entries.filter { it in present }
}
