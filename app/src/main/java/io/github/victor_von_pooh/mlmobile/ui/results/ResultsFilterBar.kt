package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.data.BundleKind
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.ui.common.SelectedChipIcon
import io.github.victor_von_pooh.mlmobile.ui.common.StatusChip
import io.github.victor_von_pooh.mlmobile.ui.common.statusColor
import io.github.victor_von_pooh.mlmobile.ui.common.statusMarkIcon
import io.github.victor_von_pooh.mlmobile.ui.common.statusMeaning

/**
 * 結果の一覧の上に置く絞り込み. 1 行の帯に「絞り込み」のボタンと, 選んだ条件を並べる.
 * 「絞り込み」をタップすると, 下から出るシート (`ModalBottomSheet`) に判定のチップと種類のチップの 2 組を出す.
 * 帯に 1 行で収め, 最初の結果のカードを画面の上に保つため, 絞り込みはシートに出す.
 *
 * 判定のチップは一覧にある判定だけを出し, 判定が 2 種類以上あるとき (か, 判定を選んでいるとき) だけ組を表示する.
 * 種類のチップも, 一覧に種類が 2 つ以上あるとき (か, 種類を選んでいるとき) だけ表示する.
 * どちらの組も出さないとき (結果が 1 件だけのときなど) は, 帯も出さない.
 * 絞り込んでいる間は「N 件のうち M 件を表示しています」を表示し, 0 件のときは案内と「絞り込みを外す」を表示する.
 *
 * 件数の文は常にある入れ物 (liveRegion) の中に, 1 まとまりの文として表示する. チップをタップして件数が変わったことを読み上げで伝えるため
 * (後から現れる部品に liveRegion を付けても読まれないことがある). 「絞り込みを外す」のボタンは入れ物の外に置く.
 * シートを開いている間は, 件数の文をシートの中の入れ物に出し, 帯の入れ物は空にする. シートはモーダルで, 開いている間は後ろの画面が読まれないため.
 * 組の名前は見出しとして読ませる. 種類のチップは, 読み上げでは「推論パッケージの種類 画像」のように項目の名前を添える.
 * チップの選んだ状態は, Material 3 の FilterChip が読み上げに渡す. タップできる大きさは 48dp 以上が保たれる.
 * 選択中のチップにはチェックのアイコンも表示する (背景色の差だけでは見分けにくいため). 種類のチップは先頭に, 判定のチップは末尾に表示する.
 * 判定のチップには色のマークに加えて文字を表示する (色だけに頼らないため).
 *
 * @param results 絞り込む前の一覧
 * @param shownCount 絞り込みに当たる結果の数
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
    // 種類の名前は ML-Studio が結果ごとに返すので, その種類の最初の結果の名前を使う
    val kindNames = results.groupBy { it.bundleKind }.mapValues { (_, items) -> bundleKindMessage(items.first()) }
    val showsKinds = kinds.size >= 2 || filter.kinds.isNotEmpty()
    val hasChoices = showsLevels || showsKinds
    // シートを開いているか. rememberSaveable は画面を回しても値を保つ (回転でシートが閉じないように)
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    // 再読み込みで結果が減り, 選べるチップが無くなったらシートを閉じる (空のシートを残さないため)
    if (sheetOpen && !hasChoices) {
        LaunchedEffect(Unit) { sheetOpen = false }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag(FILTER_BAR_TAG)) {
        if (hasChoices) {
            // 帯は 1 行. 選んだ条件が多くて幅に収まらないときだけ次の行へ回す (文字を大きくしても横にはみ出さないため)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { sheetOpen = true }) {
                    Text(stringResource(R.string.results_filter_open))
                }
                FILTER_LEVELS.filter { it in filter.levels }.forEach { level ->
                    val label = stringResource(filterLevelLabel(level))
                    val spoken = stringResource(R.string.results_filter_active_level, label)
                    // 選んだ判定は状態のチップで出す. 読み上げは「絞り込み中」を添えた文にし, カードのバッジと区別する
                    StatusChip(
                        meaning = level.statusMeaning(),
                        text = label,
                        modifier = Modifier.clearAndSetSemantics { contentDescription = spoken },
                    )
                }
                BundleKind.entries.filter { it in filter.kinds }.forEach { kind ->
                    val kindName = kindMessage(kindNames, kind).let { stringResource(it.id, *it.args.toTypedArray()) }
                    KindTag(text = kindName, spoken = stringResource(R.string.results_filter_active_kind, kindName))
                }
            }
        }
        // 件数の変化を伝える入れ物. 絞り込んでいないときと, シートを開いている間は中身が空
        FilterCount(filter = filter, shownCount = shownCount, total = results.size, shows = !sheetOpen)
        if (filter.isActive && shownCount == 0) {
            OutlinedButton(onClick = { onFilterChange(ResultsFilter()) }) {
                Text(stringResource(R.string.results_filter_clear))
            }
        }
    }
    if (sheetOpen && hasChoices) {
        // skipPartiallyExpanded は, シートを半分の高さで止めずに中身の高さまで開く指定 (チップが下に隠れないように)
        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            FilterSheetContent(
                levels = if (showsLevels) levels else emptyList(),
                kinds = if (showsKinds) kinds else emptyList(),
                kindNames = kindNames,
                filter = filter,
                onFilterChange = onFilterChange,
                onClose = { sheetOpen = false },
                count = { FilterCount(filter = filter, shownCount = shownCount, total = results.size, shows = true) },
            )
        }
    }
}

/** シートの中身. 判定の組, 種類の組, 「閉じる」の順に並べる. 空の組は出さない. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSheetContent(
    levels: List<VerdictLevel>,
    kinds: List<BundleKind>,
    kindNames: Map<BundleKind, Message>,
    filter: ResultsFilter,
    onFilterChange: (ResultsFilter) -> Unit,
    onClose: () -> Unit,
    count: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 文字を大きくしたときや横向きでも, 最後の「閉じる」まで届くようにスクロールさせる
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
            .testTag(FILTER_SHEET_TAG),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (levels.isNotEmpty()) {
            FilterGroupLabel(R.string.results_training)
            LevelChips(levels, filter, onFilterChange)
        }
        if (kinds.isNotEmpty()) {
            FilterGroupLabel(R.string.results_kind)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                kinds.forEach { kind ->
                    val name = kindMessage(kindNames, kind)
                    val kindName = stringResource(name.id, *name.args.toTypedArray())
                    // 読み上げでは「推論パッケージの種類 画像」とし, 何の絞り込みか分かるようにする (見た目は変えない)
                    val spoken = stringResource(R.string.value_spoken, stringResource(R.string.results_kind), kindName)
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
        count()
        TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.results_filter_close))
        }
    }
}

/**
 * 件数の文 (「N 件のうち M 件を表示しています。」, 0 件なら「条件に合う結果はありません。」) を出す入れ物.
 * 入れ物は常に置き (liveRegion), 中身だけを変える. 後から現れる部品に liveRegion を付けても読まれないことがあるため.
 * [shows] が false か, 絞り込んでいないときは中身を空にする. 文だけを 1 まとまりで読ませる.
 */
@Composable
private fun FilterCount(filter: ResultsFilter, shownCount: Int, total: Int, shows: Boolean) {
    Column(modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        if (shows && filter.isActive) {
            Text(
                text = if (shownCount == 0) {
                    stringResource(R.string.results_filter_no_match)
                } else {
                    stringResource(R.string.results_filter_count, shownCount, total)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** 絞り込みの帯 (件数の文と「絞り込みを外す」を含む) の目印. 上の帯の高さを画面のテストで測るため. */
internal const val FILTER_BAR_TAG = "results_filter_bar"

/** 画面のテストがシートの中身を見つけるための目印. */
internal const val FILTER_SHEET_TAG = "results_filter_sheet"

/**
 * 推論パッケージの種類を表す小さなカード. 結果のカードの 1 行目と, 絞り込みの帯の選んだ条件に使う.
 * 状態ではないので, 状態の色は付けず灰の枠にする. 読み上げは [spoken] だけにする (何の種類かを添えるため).
 * 幅は最大 [KIND_TAG_MAX_WIDTH] にし, 長い種類と大きな文字では折り返す (結果のカードの題を押し出さないため).
 */
/** 種類の小さなカードの幅の上限. 結果のカードの題が, 文字を大きくしても 1 行目の半分以上を使えるようにする. */
internal val KIND_TAG_MAX_WIDTH = 120.dp

@Composable
internal fun KindTag(text: String, spoken: String, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = color,
        modifier = modifier
            .clearAndSetSemantics { contentDescription = spoken }
            .widthIn(max = KIND_TAG_MAX_WIDTH)
            .border(width = 1.dp, color = MaterialTheme.colorScheme.outline, shape = RoundedCornerShape(8.dp))
            // 高さは固定せず, 最小の高さだけ決める (状態のチップと同じ). 文字を大きくしても切れないため
            .heightIn(min = 28.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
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
                        painter = painterResource(statusMarkIcon(level.statusMeaning())),
                        contentDescription = null,
                        tint = statusColor(level.statusMeaning()),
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

/**
 * 種類 [kind] のチップの名前. 一覧の結果から作った名前 [kindNames] を使う. 選んだ種類の結果が
 * 再読み込みで一覧から消えたときは名前が無いので「不明」にする.
 */
private fun kindMessage(kindNames: Map<BundleKind, Message>, kind: BundleKind): Message =
    kindNames[kind] ?: Message(R.string.kind_unknown)
