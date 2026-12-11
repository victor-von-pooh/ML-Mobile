package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.ui.common.SelectedChipIcon

/**
 * 結果の一覧の上に置く絞り込み. 判定のチップと種類のチップを並べる.
 * 判定のチップは一覧にある判定だけを出し, 判定が 2 種類以上あるとき (か, 判定を選んでいるとき) だけ組を表示する.
 * 種類のチップも, 一覧に種類が 2 つ以上あるとき (か, 種類を選んでいるとき) だけ表示する.
 * 結果が 1 件だけのときは, 判定と種類の両方を出さない. 全ての結果が同じ判定のときは判定を, 同じ種類のときは種類を出さない.
 * 絞り込んでいる間は「N 件のうち M 件を表示しています」を表示し, 0 件のときは案内と「絞り込みを外す」を表示する.
 *
 * 件数の文は常にある入れ物 (liveRegion) の中に, 1 まとまりの文として表示する. チップをタップして件数が変わったことを読み上げで伝えるため
 * (後から現れる部品に liveRegion を付けても読まれないことがある). 「絞り込みを外す」のボタンは入れ物の外に置く.
 * 組の名前は見出しとして読ませる. 種類のチップは, 読み上げでは「種類: 画像」のように読ませる.
 * チップの選んだ状態は, Material 3 の FilterChip が読み上げに渡す. タップできる大きさは 48dp 以上が保たれる.
 * 選択中のチップにはチェックのアイコンも表示する (背景色の差だけでは見分けにくいため). 種類のチップは先頭に, 判定のチップは末尾に表示する.
 * 判定のチップには色のマークに加えて文字を表示する (色だけに頼らないため).
 *
 * @param results 絞り込む前の一覧
 * @param shownCount 絞り込みに当たる結果の数
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ResultsFilterBar(
    results: List<InferenceResult>,
    shownCount: Int,
    filter: ResultsFilter,
    onFilterChange: (ResultsFilter) -> Unit,
) {
    val levels = filterLevels(results, filter)
    val showsLevels = levels.size >= 2 || filter.levels.isNotEmpty()
    val kinds = filterKinds(results, filter)
    val showsKinds = kinds.size >= 2 || filter.kinds.isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showsLevels) {
            FilterGroupLabel(R.string.results_training)
            LevelChips(levels, filter, onFilterChange)
        }
        if (showsKinds) {
            FilterGroupLabel(R.string.results_kind)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                kinds.forEach { kind ->
                    val name = bundleKindMessage(kind)
                    val kindName = stringResource(name.id, *name.args.toTypedArray())
                    // 読み上げでは「種類: 画像」とし, 何の絞り込みか分かるようにする (見た目は変えない)
                    val spoken = stringResource(R.string.photo_bundle_kind, kindName)
                    FilterChip(
                        selected = kind in filter.kinds,
                        onClick = { onFilterChange(filter.toggleKind(kind)) },
                        label = { Text(kindName) },
                        leadingIcon = if (kind in filter.kinds) { { SelectedChipIcon() } } else null,
                        modifier = Modifier.semantics { contentDescription = spoken },
                    )
                }
            }
        }
        // 件数の変化を伝える入れ物. 絞り込んでいないときは中身が空. 文だけを 1 まとまりで読ませる
        Column(modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            if (filter.isActive) {
                Text(
                    text = if (shownCount == 0) {
                        stringResource(R.string.results_filter_no_match)
                    } else {
                        stringResource(R.string.results_filter_count, shownCount, results.size)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (filter.isActive && shownCount == 0) {
            OutlinedButton(onClick = { onFilterChange(ResultsFilter()) }) {
                Text(stringResource(R.string.results_filter_clear))
            }
        }
    }
}

/** 判定のチップの並び ([levels] は表示する判定). 色のマークに加えて文字を表示する. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LevelChips(levels: List<VerdictLevel>, filter: ResultsFilter, onFilterChange: (ResultsFilter) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        levels.forEach { level ->
            FilterChip(
                selected = level in filter.levels,
                onClick = { onFilterChange(filter.toggleLevel(level)) },
                label = { Text(stringResource(filterLevelLabel(level))) },
                leadingIcon = {
                    // マークは文字の補い. 読み上げは文字で行うので読ませない
                    Icon(
                        painter = painterResource(filterLevelIcon(level)),
                        contentDescription = null,
                        tint = filterLevelColor(level),
                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                    )
                },
                // 先頭のアイコンが判定を表すので, そのまま残し, 選択中のときだけ末尾にチェックを表示する
                trailingIcon = if (level in filter.levels) { { SelectedChipIcon() } } else null,
            )
        }
    }
}

/** チップの組の名前. 読み上げでは見出しとして読ませる (チップだけでは何の組か分からないため). */
@Composable
internal fun FilterGroupLabel(@StringRes label: Int) {
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { heading() },
    )
}

/** 判定のチップの文字. チップの言葉は結果のカードの既定の見出し (「比べる相手を上回りました」など) に対応させる. */
@StringRes
fun filterLevelLabel(level: VerdictLevel): Int =
    when (level) {
        VerdictLevel.Good -> R.string.results_filter_level_good
        VerdictLevel.Unclear -> R.string.results_filter_level_unclear
        VerdictLevel.Bad -> R.string.results_filter_level_bad
        VerdictLevel.None -> R.string.results_filter_level_none
    }

private fun filterLevelIcon(level: VerdictLevel): Int =
    when (level) {
        VerdictLevel.Good -> R.drawable.ic_verdict_good
        VerdictLevel.Unclear -> R.drawable.ic_verdict_unclear
        VerdictLevel.Bad -> R.drawable.ic_verdict_bad
        VerdictLevel.None -> R.drawable.ic_verdict_none
    }

@Composable
private fun filterLevelColor(level: VerdictLevel) =
    when (level) {
        VerdictLevel.Good -> colorResource(R.color.verdict_good)
        VerdictLevel.Unclear -> colorResource(R.color.verdict_unclear)
        VerdictLevel.Bad -> colorResource(R.color.verdict_bad)
        VerdictLevel.None -> MaterialTheme.colorScheme.onSurfaceVariant
    }
