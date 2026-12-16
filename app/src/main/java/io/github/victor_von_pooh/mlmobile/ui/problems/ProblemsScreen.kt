package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.PART_STAGES
import io.github.victor_von_pooh.mlmobile.data.ProgressState
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.Stage
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.ui.common.LocalScreenNames
import io.github.victor_von_pooh.mlmobile.ui.common.messageText
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.LoadableColumn
import io.github.victor_von_pooh.mlmobile.ui.common.StatusMark
import io.github.victor_von_pooh.mlmobile.ui.common.StatusMeaning
import io.github.victor_von_pooh.mlmobile.ui.common.statusColor
import io.github.victor_von_pooh.mlmobile.ui.common.statusMeaning
import io.github.victor_von_pooh.mlmobile.ui.common.statusRowBackground
import io.github.victor_von_pooh.mlmobile.ui.common.joinSentences
import io.github.victor_von_pooh.mlmobile.ui.common.partTitleMessage
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/**
 * 問題の一覧と進捗の画面 (下のタブ「問題」). ViewModel から状態を読み, 描画は [ProblemsContent] に任せる.
 *
 * 画面が見えるたび (初めて開いたとき, 他のタブから戻ったとき, アプリが前面に戻ったとき) に再読み込みする
 * (Mac で進めた段階を, スワイプしなくても見られるようにするため). 再読み込みの間も前に読めた一覧は残る.
 *
 * @param viewModel 一覧を読む ViewModel
 * @param selectedId 選んだ問題の識別子. 選んでいなければ null
 * @param onSelect 問題をタップしたとき
 * @param onLoaded 一覧を読めたとき (選んだ問題の名前を新しくするため)
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 */
@Composable
fun ProblemsScreen(
    viewModel: ProblemsViewModel,
    selectedId: String?,
    onSelect: (Problem) -> Unit,
    onLoaded: (List<Problem>) -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // LifecycleEventEffect は, 画面のライフサイクル (Lifecycle) のイベントが起きるたびに中の処理を動かす.
    // ON_RESUME は画面が前面に来て操作できるようになったとき. タブの画面は行き先ごとにライフサイクルを持つので,
    // 他のタブから戻ったときにも起きる
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnLoaded by rememberUpdatedState(onLoaded)
    // 読めた一覧が替わるたびに 1 度だけ onLoaded を呼ぶ. 描画の処理の中で直接呼ぶと再描画のたびに呼ぶので, LaunchedEffect に移す
    LaunchedEffect(state.value) {
        state.value?.let { currentOnLoaded(it) }
    }
    ProblemsContent(
        state = state,
        selectedId = selectedId,
        onRefresh = viewModel::refresh,
        onSelect = onSelect,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
    )
}

/** 問題のカードの内側の余白. テストがカードの上の余白をタップするためにも使う. */
internal val CARD_PADDING = 16.dp

/**
 * 問題の一覧と進捗の画面の中身. 見出し, 読めなかったときのカード, 問題ごとのカードの順に並べる.
 *
 * @param state 読む状態
 * @param selectedId 選んだ問題の識別子. その問題のカードにマークを付ける
 * @param onRefresh 再読み込みするとき
 * @param onSelect 問題のカードをタップしたとき
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 */
@Composable
fun ProblemsContent(
    state: Loadable<List<Problem>>,
    selectedId: String?,
    onRefresh: () -> Unit,
    onSelect: (Problem) -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 開いている段階の行. 「問題の識別子/段階のキー」の組の並び.
    // LoadableColumn の外に置く (最後に読めた一覧から再読み込みに成功して中身を描画する場所が替わっても, 開いた行を閉じないため).
    // rememberSaveable は画面の回転でも値を戻す. 一覧に無くなった問題の組も残る (一覧に戻ったとき開いたままにするため.
    // 組が増えるのは利用者が行をタップした数だけ)
    var opened by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    LoadableColumn(
        // 題は上の帯に出す (MainTopBar). タブの頭に題の行を置かず, 中身を上に寄せるため
        title = null,
        state = state,
        onRefresh = onRefresh,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
    ) { problems ->
        if (problems.isEmpty()) {
            Text(stringResource(R.string.problems_empty))
        } else if (problems.none { it.id == selectedId }) {
            // 説明は一覧の問題を選んでいないときだけ出す (選んだ後は読み終えているので, 段階の行に場所を譲る)
            Text(
                text = stringResource(R.string.problems_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (problems.isNotEmpty()) {
            // 問題の数は多くないので, LazyColumn でなく Column のまま全てを描画する
            // (外側のコンテナがスワイプして再読み込みするために縦にスクロールするので, 中に別のスクロールを入れ子にしないため)
            // 手を入れる段階がある問題を上に並べる (外出先で開いたとき, 今手を入れる問題を 1 画面目に見せるため).
            // remember で, 一覧が変わったときだけ並べ直す (描き直すたびに並べ替えないため)
            val ordered = remember(problems) { actionFirst(problems) }
            ordered.forEach { problem ->
                ProblemCard(
                    problem = problem,
                    selected = problem.id == selectedId,
                    onClick = { onSelect(problem) },
                    // 開く行の鍵は「問題の識別子/行の鍵」. 行の鍵は段階のキー, 段ごとの欄の「#parts」,
                    // 段ごとの段階の行の「#part/段の名前/段階のキー」 (段の名前は利用者が付けるので, 段階のキーと重ならない形にする)
                    isOpen = { row -> "${problem.id}/$row" in opened },
                    onToggle = { row ->
                        val key = "${problem.id}/$row"
                        opened = if (key in opened) ArrayList(opened - key) else ArrayList(opened + key)
                    },
                )
            }
        }
    }
}

/**
 * 問題 1 つのカード. 名前と 5 つの段階の状態を表示し, タップするとその問題を選ぶ.
 *
 * タップできるカード (`Card(onClick = ...)`) は中の文を 1 つにまとめて読み上げる. ただし段階の行は単独でタップできる
 * (詳細を開く) ので, カードとは別の読み上げの単位になる. 問題を選ぶには, 名前の行かカードの余白をタップする.
 */
@Composable
private fun ProblemCard(
    problem: Problem,
    selected: Boolean,
    onClick: () -> Unit,
    isOpen: (String) -> Boolean,
    onToggle: (String) -> Unit,
) {
    Card(
        onClick = onClick,
        // semantics の selected は, 読み上げで「選択済み」と伝え, 画面のテストで選んだカードを見分けるフラグ
        modifier = Modifier
            .fillMaxWidth()
            .semantics { this.selected = selected },
        // 選んだカードは枠を太くして見て分かるようにする (色だけに頼らず「選択中」の文も表示する)
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(
            modifier = Modifier.padding(CARD_PADDING),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = problem.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    // weight(1f) は, Row の残りの幅を全てこのコンポーネントに渡す (「選択中」を右の端に寄せるため)
                    modifier = Modifier.weight(1f),
                )
                // 選んだカードは「選択中」, 選んでいないカードは「選ぶ」を右に置く (カードをタップすると選べることを示すため)
                Text(
                    text = stringResource(if (selected) R.string.problems_selected else R.string.problems_select),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            StageStrip(problem)
            if (problem.hasParts) {
                // 段に分けた問題. 段の名前を並べる (段階の行は段を選ばない進捗で, 文の頭に段の名前が付く)
                Text(
                    text = stringResource(
                        R.string.problems_parts,
                        problem.parts.joinToString(stringResource(R.string.problems_parts_separator)),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 背景を付ける行. 「古い」か「前提が不足」の段階のうち, 先頭の 1 つだけ (次に手を入れる所を 1 つに絞るため)
            val actionStage = firstActionStage(problem)
            // 段階の行は間を空けずに並べる (行の高さは 48dp 以上あり, 2 件の問題を 1 画面に収めるため)
            Column {
                // Stage.entries は enum の値を書いた順に並べたリスト
                Stage.entries.forEach { stage ->
                    StageRow(
                        stage = stage,
                        progress = problem.progressOf(stage),
                        highlighted = stage == actionStage,
                        open = isOpen(stage.key),
                        onToggle = { onToggle(stage.key) },
                    )
                }
            }
            if (problem.partProgress.isNotEmpty()) {
                PartProgressSection(
                    problem = problem,
                    open = isOpen(PARTS_ROW),
                    onToggle = { onToggle(PARTS_ROW) },
                    isOpen = isOpen,
                    onToggleRow = onToggle,
                )
            }
        }
    }
}

/**
 * カードの頭に置く, 5 つの段階を並べた細い帯. 段階ごとに状態の印と灰の番号を出し, 間を短い線でつなぐ.
 * 1 枚のカードの進みを 1 行で読めるようにするため. 未着手, 前提が不足, 読めない段階は印を出さず灰の番号だけにする
 * (新しい問題で印が並ぶと, 手を入れる所が分からなくなるため. 前提が不足はまだ始めていない段階で, ML-Studio の段階の並びでも
 * 未着手と同じ灰の番号の丸にしている).
 *
 * 番号は段階の名前の代わりで, 画面では略した名前を作らない (ML-Studio と同じ語を使う決まりのため).
 * 読み上げは, カードの名前の次に, 段階の名前と状態を順に読む (印と番号は読ませない).
 */
@Composable
private fun StageStrip(problem: Problem) {
    val names = LocalScreenNames.current
    val items = Stage.entries.map { stage ->
        val progress = problem.progressOf(stage)
        val state = if (progress == null) stringResource(R.string.value_none_spoken) else messageText(progressValue(progress, names))
        stringResource(R.string.problems_strip_item, stageName(stage, names), state)
    }
    val spoken = stringResource(R.string.problems_strip_spoken, items.joinToString(stringResource(R.string.problems_parts_separator)))
    val gray = MaterialTheme.colorScheme.onSurfaceVariant
    val line = MaterialTheme.colorScheme.outlineVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            // 段階の名前と状態の文を, 読み上げの文 (text) として付ける. 帯は単独でなく, カードの読み上げに含め, 名前の次に読む.
            // contentDescription にしないのは, まとめたカードに contentDescription があると, TalkBack がカードの名前の文を読まなくなるため
            .semantics {
                text = AnnotatedString(spoken)
                testTag = STAGE_STRIP_TAG
            },
    ) {
        Stage.entries.forEachIndexed { index, stage ->
            if (index > 0) {
                // 段階の間をつなぐ短い線. 飾りなので色は薄くする
                Box(Modifier.padding(horizontal = 4.dp).size(width = 12.dp, height = 1.dp).background(line))
            }
            val progress = problem.progressOf(stage)
            // 未着手, 前提が不足, 読めない段階 (「-」) は印を出さず, 灰の番号だけにする
            if (progress != null && progress.progressState !in NUMBER_ONLY_STATES) {
                StatusMark(progress.progressState, modifier = Modifier.padding(end = 2.dp))
            }
            Text(
                text = (index + 1).toString(),
                style = MaterialTheme.typography.labelMedium,
                color = gray,
                // 番号は読ませない (帯の文が段階の名前で読むため)
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

/** 段階の帯で, 印を出さず灰の番号だけにする状態 (まだ始めていない段階). */
private val NUMBER_ONLY_STATES = setOf(ProgressState.None, ProgressState.Blocked)

/** 画面のテストが段階の帯を探すためのタグ. */
internal const val STAGE_STRIP_TAG = "stage_strip"

/** 画面のテストが段階の行を探すためのタグ. 段ごとの進捗の欄を開いたときは, 段ごとの行にも付く. */
internal const val STAGE_ROW_TAG = "stage_row"

/**
 * 手を入れる段階. 状態が「古い」か「前提が不足」の段階のうち, 段階の順で先頭のもの. 無ければ null.
 * 前提が不足は印が灰でも含める (前の段階を進めるまで先へ進めないので, 次に手を入れる所として見せるため).
 * 未着手と実行中は含めない (新しい問題で全ての行に背景が付き, 手を入れる所が分からなくなるため).
 */
internal fun firstActionStage(problem: Problem): Stage? =
    Stage.entries.firstOrNull { stage ->
        problem.progressOf(stage)?.progressState.let { it == ProgressState.Stale || it == ProgressState.Blocked }
    }

/**
 * 手を入れる段階 ([firstActionStage]) がある問題を先に, 無い問題を後に並べた一覧.
 * それぞれの中は ML-Studio が返した順のまま. `sortedBy` は元の順を保つ並べ替えなので, 状態が変わらなければ,
 * 一覧を読み込み直してもカードの並びが入れ替わらない.
 */
internal fun actionFirst(problems: List<Problem>): List<Problem> = problems.sortedBy { firstActionStage(it) == null }

/** 段ごとの進捗の欄を開く行の鍵. */
private const val PARTS_ROW = "#parts"

/**
 * 段に分けた問題の, 段ごとの進捗の欄. 既定は閉じておき, 「段ごとの進捗を見る」で開く
 * (カードが長くなりすぎないため. 段を選ばない進捗は上の段階の行にある).
 * 開くと, 段ごとに見出しと 4 つの段階 (問題の設定, データの分析, モデルの作成・選定, 学習・評価) の行を並べる.
 * 推論は段をつないで行うので, 段ごとには出さない.
 */
@Composable
private fun PartProgressSection(
    problem: Problem,
    open: Boolean,
    onToggle: () -> Unit,
    isOpen: (String) -> Boolean,
    onToggleRow: (String) -> Unit,
) {
    val openState = stringResource(if (open) R.string.stage_detail_opened else R.string.stage_detail_closed)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = openState },
    ) {
        Text(
            text = stringResource(if (open) R.string.problems_part_progress_close else R.string.problems_part_progress_open),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(if (open) R.string.stage_detail_mark_open else R.string.stage_detail_mark_closed),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp).clearAndSetSemantics {},
        )
    }
    if (!open) return
    problem.partProgress.forEach { part ->
        Text(
            text = partTitleMessage(problem.parts, part.part).resolve(LocalContext.current),
            style = MaterialTheme.typography.titleSmall,
            // 見出しにして, 読み上げの見出しの移動で段の間を飛べるようにする
            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
        )
        PART_STAGES.forEach { stage ->
            val row = "#part/${part.part}/${stage.key}"
            StageRow(
                stage = stage,
                progress = part.progressOf(stage),
                highlighted = false,
                open = isOpen(row),
                onToggle = { onToggleRow(row) },
            )
        }
    }
}

/**
 * 文字の倍率がこの値より大きいとき, 段階の行は状態の名前を段階名の下に表示する.
 * 幅 360dp の端末でも, 最長の組 (「モデルの作成・選定」と「前提が不足」) が横に並んで段階名が折り返されない倍率にしている.
 */
internal const val STAGE_ROW_STACK_MIN_FONT_SCALE = 1.15f

/** 段階の行の開閉の印 (▼ と ▲) の testTag. 文字が大きいときに段階名の行の右端にあることを画面のテストで確認するため. */
internal const val STAGE_TOGGLE_MARK_TAG = "stage_toggle_mark"

/** 段階の行の, 状態の短い文の testTag. */
internal const val STAGE_SUMMARY_TAG = "stage_summary"

/**
 * 1 つの段階の行. 左に状態の印, 段階の名前, 右に状態の名前を 1 行に並べ, 状態の短い文があればその下に 1 行だけ表示する.
 * 文字の倍率が [STAGE_ROW_STACK_MIN_FONT_SCALE] より大きいときは, 状態の短い文を 1 行に切らず全文で折り返す
 * (大きい文字では 1 行に数文字しか入らず, 切ると何の理由か読めないため).
 * 印と状態の名前は状態の色にする (手を入れる「古い」と, 手を入れなくてよい「済み」を見分けるため. 色だけに頼らず印の形も変える).
 * [highlighted] の行は, 薄い黄 (前提が不足なら薄い灰) の背景にする.
 * 文字の倍率が [STAGE_ROW_STACK_MIN_FONT_SCALE] より大きいときは, 状態の名前を段階名の下に表示する. 開閉の印は段階名の行の右端に置く
 * (行の縦の真ん中に置くと, 行が高くなったときに理由の文の横に来て, どの行の印か分かりにくいため).
 * タップすると詳細 ([StageDetailView]) を行の下に開き, もう一度タップすると閉じる.
 *
 * 行全体をタップできる範囲にし, 高さは 48dp 以上にする (タップし損ねないため).
 * 読み上げは `stateDescription` で「開いています」「閉じています」を伝える (色や形だけで開き閉じを伝えないため).
 * 段階の名前の直後に値を置く. 状態が無い段階は, 「-」の代わりに「データの分析 なし」と読み上げる. 画面の表示は「-」のまま.
 */
@Composable
private fun StageRow(stage: Stage, progress: StageProgress?, highlighted: Boolean, open: Boolean, onToggle: () -> Unit) {
    val onClickLabel = stringResource(if (open) R.string.stage_detail_close else R.string.stage_detail_open)
    val openState = stringResource(if (open) R.string.stage_detail_opened else R.string.stage_detail_closed)
    // 読めない段階 (「-」) は灰
    val meaning = progress?.progressState?.statusMeaning() ?: StatusMeaning.Neutral
    val names = LocalScreenNames.current
    val background = if (highlighted) statusRowBackground(meaning) else null
    // 印の形は段階の状態で決める (途中だけ半分の丸). 読めない段階は灰の横線
    val mark: @Composable (Modifier) -> Unit = { modifier ->
        val state = progress?.progressState
        if (state != null) StatusMark(state, modifier = modifier) else StatusMark(meaning, modifier = modifier)
    }
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (background != null) Modifier.background(background, shape) else Modifier)
            // 背景の端と文字の間を空ける. 背景の無い行も同じ余白にして, 印と文字の位置をそろえる
            .padding(horizontal = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(STAGE_ROW_TAG)
                .clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onToggle)
                .semantics { stateDescription = openState },
        ) {
            // 文字が大きいときは状態を段階名の下に表示する (横に並べると段階名が途中で折り返されるため)
            val stacked = LocalDensity.current.fontScale > STAGE_ROW_STACK_MIN_FONT_SCALE
            // 開閉の印. 装飾なので読み上げからは外す (開き閉じは stateDescription が伝える)
            val toggleMark: @Composable () -> Unit = {
                Text(
                    text = stringResource(if (open) R.string.stage_detail_mark_open else R.string.stage_detail_mark_closed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp).clearAndSetSemantics { testTag = STAGE_TOGGLE_MARK_TAG },
                )
            }
            // 印は読み上げない (状態の名前を文字で読むため). 文字が大きいときは, 段階名の幅を残すため状態の名前の左に置く
            if (!stacked) mark(Modifier.padding(end = 6.dp))
            Column(modifier = Modifier.weight(1f)) {
                val name: @Composable (Modifier) -> Unit = { modifier ->
                    Text(
                        text = stageName(stage, names),
                        style = MaterialTheme.typography.bodyMedium,
                        // 状態が無いときは, 名前を値の側の文に含めるので, ここでは読み上げない
                        modifier = if (progress == null) modifier.clearAndSetSemantics {} else modifier,
                    )
                }
                // 状態が無いときは, 「-」の代わりに「段階の名前 なし」と読み上げる (InfoRow と同じ). 「-」は記号のまま読み上げられるため
                // 値にだけ contentDescription を付けると段階の名前が読み上げられなくなるので, 名前を含めた文を値の側に付ける
                val noneSpoken = stringResource(R.string.value_spoken_none, stageName(stage, names))
                val value: @Composable () -> Unit = {
                    Text(
                        text = messageText(progressValue(progress, names)),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = statusColor(meaning),
                        modifier = Modifier.semantics { if (progress == null) contentDescription = noneSpoken },
                    )
                }
                if (stacked) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        name(Modifier.weight(1f))
                        toggleMark()
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        mark(Modifier.padding(end = 6.dp))
                        value()
                    }
                } else {
                    Row {
                        name(Modifier.weight(1f))
                        value()
                    }
                }
                val summary = progress?.summary.orEmpty()
                // 開いていない間は 1 行に切る. 全文は開いた詳細に表示する. 文字が大きいときは切らずに全文を折り返す
                if (summary.isNotBlank() && !open) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (stacked) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(STAGE_SUMMARY_TAG),
                    )
                }
            }
            if (!stacked) toggleMark()
        }
        if (open) {
            StageDetailView(stageDetail(progress, names))
        }
    }
}

/** 段階の詳細. 状態の名前, 理由の全文, 戻る段階 (応答にあるときだけ) を表示する. 文は応答の文をそのまま写す. */
@Composable
private fun StageDetailView(detail: StageDetail) {
    val reasonText = detail.reason?.let { stringResource(R.string.stage_detail_reason, it) } ?: stringResource(detail.noReason)
    // 状態が無いときは戻る段階も無い
    val backText = detail.back?.let { stringResource(R.string.stage_detail_back, stageName(it, LocalScreenNames.current)) }
    // 状態が無いときは, 「-」でなく「なし」と読み上げる. まとめたコンポーネントに contentDescription があると,
    // 中の文は読み上げられなくなるので, 理由と戻る段階も含めた 1 つの文にして外側に付ける
    val noneSpoken = if (detail.state.id == R.string.value_none) {
        joinSentences(listOfNotNull(stringResource(R.string.value_none_spoken), reasonText, backText))
    } else {
        null
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .semantics(mergeDescendants = true) { if (noneSpoken != null) contentDescription = noneSpoken },
    ) {
        Text(
            text = messageText(detail.state),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(text = reasonText, style = MaterialTheme.typography.bodyMedium)
        backText?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
    }
}

/** Android Studio で見た目を確認するためのプレビュー. アプリには表示されない. */
@Preview(showBackground = true)
@Composable
private fun ProblemsContentPreview() {
    val problem = Problem(
        id = "a1b2c3d4e5f6",
        name = "解約の引き止め",
        progress = mapOf(
            "problem" to StageProgress("done", "学習のプロジェクトを書き出しました"),
            "data" to StageProgress("stale", "データセットを書き出した後に問題の答えが変わりました"),
            "model" to StageProgress("none"),
            "train" to null,
            "infer" to StageProgress("blocked", "学習したパッケージがありません"),
        ),
    )
    MLMobileTheme {
        ProblemsContent(
            state = Loadable(value = listOf(problem)),
            selectedId = problem.id,
            onRefresh = {},
            onSelect = {},
            onOpenConnect = {},
        )
    }
}
