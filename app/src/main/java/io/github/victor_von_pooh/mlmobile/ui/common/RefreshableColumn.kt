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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.isNetworkError

/**
 * 画面の見出し. 読み上げで見出しとして扱う (見出しの間を飛んで読めるようにするため).
 */
@Composable
fun ScreenHeading(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.headlineMedium) {
    Text(
        text = text,
        style = style,
        modifier = modifier.semantics { heading() },
    )
}

/**
 * スワイプして再読み込みできる (pull to refresh) 縦の並び. 接続した後の画面の中身を置く共通の入れ物.
 *
 * 上の端から下へスワイプすると [onRefresh] を呼び, [refreshing] の間は上に回転するインジケーターを表示する.
 * 中身は縦にスクロールできる (スワイプの操作は縦にスクロールできるものの上でしか効かないため.
 * 文字を大きくする設定でも全てを読めるようにもする).
 *
 * スワイプの操作は読み上げやキーボードでは行えないので, 同じ再読み込みを読み上げの操作「再読み込み」にも置く
 * (読めなかったときのボタンと同じ名前にするため).
 *
 * @param refreshing 再読み込みしている途中か
 * @param onRefresh スワイプして再読み込みしたとき
 * @param scrollState 縦のスクロール位置. 既定は画面ごとに保持するもの. 2 つの行き先で同じ一覧を表示し分けるとき (広い画面の結果) は,
 *   スクロール位置を引き継ぐために外から同じものを渡す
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
 * ML-Studio から読む画面の共通の形. 見出し, 読めなかったときのカード, 読めたデータの順に並べ, スワイプして再読み込みできる.
 *
 * - 初めて読んでいる間は「ML-Studio から読み込んでいます…」を表示する
 * - ML-Studio に接続できずに読めなかったら, 1 つの帯 ([OfflineBanner]) を表示する. 前に読めたデータがあれば, その下に残す
 * - ほかの理由 (401, 404, 5xx など) で読めなかったら [ProblemPanel] を表示する. 前に読めたデータがあれば, その下に残す
 * - 前に読めたデータがあるときの再読み込みは, 上の回転するインジケーターだけで伝える
 * - 読めたデータが無くても, 最後に読めた一覧を保存してあれば, その一覧のキャッシュを表示する. 接続できないときは帯の文に
 *   時刻と [snapshotNote] を入れる. 5xx のときはカードの下に「<時刻> の時点の一覧です」の帯 ([SnapshotBanner]) を置く.
 *   キャッシュを描く間は [LocalShowingSnapshot] が真で, 中身の部品は操作 (学習を止めるなど) を隠す
 *
 * @param title 画面の見出し. null なら見出しを置かない (接続した後の画面のタブは, 上の帯に画面の名前を出すため)
 * @param titleStyle 見出しの文字の形. 既定は [ScreenHeading] の大きな見出し
 * @param state ML-Studio から読む状態 (ViewModel の [Loader] の state)
 * @param onRefresh 再読み込みするとき (スワイプしたときと「再読み込み」)
 * @param onOpenConnect ML-Studio との接続の画面を開くとき (トークンが合わないときなど)
 * @param header 見出しの下に, 読めたかどうかに関わらず表示するもの (選んだ問題の名前など). 既定は何も表示しない
 * @param scrollState 縦のスクロール位置 ([RefreshableColumn] と同じ)
 * @param footer 読めたかどうかに関わらず, 一番下に表示するもの (端末の中にあるデータなど. 読み込み中や未接続でも見せる). 既定は何も表示しない
 * @param snapshotNote 最後に読めた一覧の帯に添える 1 文. 一覧のキャッシュの表示中に使えない操作を案内する. 既定は添えない
 * @param snapshotSubject 帯の文で, 最後に読めたものを何と呼ぶか. 学習のタブは [SnapshotSubject.Progress]
 * @param content 読めたデータ [T] を描く部品
 */
@Composable
fun <T> LoadableColumn(
    title: String?,
    state: Loadable<T>,
    titleStyle: TextStyle = MaterialTheme.typography.headlineMedium,
    onRefresh: () -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    header: @Composable ColumnScope.() -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
    snapshotNote: String? = null,
    snapshotSubject: SnapshotSubject = SnapshotSubject.List,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    RefreshableColumn(
        refreshing = state.loading && (state.value != null || state.snapshot != null),
        onRefresh = onRefresh,
        modifier = modifier,
        scrollState = scrollState,
    ) {
        if (title != null) ScreenHeading(title, style = titleStyle)
        header()
        val value = state.value
        val snapshot = state.snapshot
        // 最後に読めた一覧を表示するか. 読めたデータがあればそれを優先する
        val showingSnapshot = value == null && snapshot != null
        // ML-Studio に接続できないときは, エラーのカードと帯を 1 つの帯にまとめる
        val offline = state.problem?.isNetworkError == true
        if (offline) {
            OfflineBanner(
                onRetry = onRefresh,
                savedAt = snapshot?.savedAt?.takeIf { showingSnapshot },
                note = snapshotNote?.takeIf { showingSnapshot },
                subject = snapshotSubject,
            )
        } else {
            state.problem?.let { ProblemPanel(problem = it, onRetry = onRefresh, onOpenConnect = onOpenConnect) }
        }
        if (value != null) {
            content(value)
        } else if (snapshot != null) {
            if (!offline) SnapshotBanner(snapshot.savedAt, note = snapshotNote, subject = snapshotSubject)
            CompositionLocalProvider(LocalShowingSnapshot provides true) { content(snapshot.value) }
        } else {
            // 読み込み中を読み上げで伝える. 後から表示される行でなく, 常に在る入れ物に liveRegion を付ける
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
