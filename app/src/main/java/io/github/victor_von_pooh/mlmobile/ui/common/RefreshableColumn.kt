package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R

/**
 * 画面の見出し. 読み上げで見出しとして扱う (見出しの間を飛んで読めるようにするため).
 */
@Composable
fun ScreenHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        modifier = modifier.semantics { heading() },
    )
}

/**
 * 引いて読み直せる (pull to refresh) 縦の並び. つながった後の画面の中身を置く共通の入れ物.
 *
 * 上の端から下へ引くと [onRefresh] を呼び, [refreshing] の間は上に回る印を出す.
 * 中身は縦にスクロールできる (引く操作は縦にスクロールできる物の上でしか効かないため.
 * 文字を大きくする設定でも全てを読めるようにもする).
 *
 * 引く操作は読み上げやキーボードでは行えないので, 同じ読み直しを読み上げの操作「もう一度読む」にも置く
 * (読めなかったときのボタンと同じ名前にするため).
 *
 * @param refreshing 読み直している途中か
 * @param onRefresh 引いて読み直したとき
 * @param scrollState 縦の流れの位置. 既定は画面ごとに覚える物. 2 つの行き先で同じ一覧を出し分けるとき (広い画面の結果) は,
 *   流した位置を引き継ぐために外から同じ物を渡す
 * @param content 中身. `ColumnScope.() -> Unit` は, 中で Column の中だけの書き方 (weight など) を使える部品の型
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshableColumn(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val refreshLabel = stringResource(R.string.common_retry)
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier
            .fillMaxSize()
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(refreshLabel) {
                        onRefresh()
                        true
                    },
                )
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

/**
 * ML-Studio から読む画面の共通の形. 見出し, 読めなかったときの札, 読めた物の順に並べ, 引いて読み直せる.
 *
 * - 初めて読んでいる間は「読んでいます…」を出す
 * - 読めなかったら [ProblemPanel] を出す. 前に読めた物があれば, その下に残す
 * - 前に読めた物があるときの読み直しは, 上の回る印だけで知らせる
 * - 読めた物が無くても, ML-Studio に届かないなどで読めず, 最後に読めた一覧の控えがあれば, 札の下に
 *   「<時刻> の時点の一覧です」の帯 ([SnapshotBanner]) と控えの中身を出す. 控えの中身を描く間は
 *   [LocalShowingSnapshot] が真で, 中身の部品は操作 (学習を止めるなど) を隠す
 *
 * @param title 画面の見出し
 * @param state ML-Studio から読む様子 (ViewModel の [Loader] の state)
 * @param onRefresh 読み直すとき (引いたときと「もう一度読む」)
 * @param onOpenConnect ML-Studio との接続の画面を開くとき (トークンが合わないときなど)
 * @param header 見出しの下に, 読めたかどうかに関わらず出す物 (選んだ問題の名前など). 既定は何も出さない
 * @param scrollState 縦の流れの位置 ([RefreshableColumn] と同じ)
 * @param footer 読めたかどうかに関わらず, 一番下に出す物 (端末の中にある物など. 読み込み中や未接続でも見せる). 既定は何も出さない
 * @param snapshotNote 最後に読めた一覧の帯に添える 1 文. 控えの中で使えない操作を案内する. 既定は添えない
 * @param content 読めた物 [T] を描く部品
 */
@Composable
fun <T> LoadableColumn(
    title: String,
    state: Loadable<T>,
    onRefresh: () -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    header: @Composable ColumnScope.() -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
    snapshotNote: String? = null,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    RefreshableColumn(
        refreshing = state.loading && (state.value != null || state.snapshot != null),
        onRefresh = onRefresh,
        modifier = modifier,
        scrollState = scrollState,
    ) {
        ScreenHeading(title)
        header()
        state.problem?.let { ProblemPanel(problem = it, onRetry = onRefresh, onOpenConnect = onOpenConnect) }
        val value = state.value
        val snapshot = state.snapshot
        if (value != null) {
            content(value)
        } else if (snapshot != null) {
            SnapshotBanner(snapshot.savedAt, note = snapshotNote)
            CompositionLocalProvider(LocalShowingSnapshot provides true) { content(snapshot.value) }
        } else {
            // 読み込み中を読み上げで知らせる. 後から出る行でなく, 常に在る入れ物に liveRegion を付ける
            Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                if (state.loading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Text(stringResource(R.string.common_loading))
                    }
                }
            }
        }
        footer()
    }
}
