package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.SnapshotSlot
import io.github.victor_von_pooh.mlmobile.data.SnapshotStore
import io.github.victor_von_pooh.mlmobile.data.fetchResultDetail
import io.github.victor_von_pooh.mlmobile.data.fetchResults
import io.github.victor_von_pooh.mlmobile.ui.common.AutoRetry
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.Loader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 結果の要約の画面の ViewModel. 問題 1 つにつき 1 つ作り, その問題の推論の結果の一覧を読む.
 *
 * 作ったときには読まない. 画面が見えるたびに読むので (画面の側が呼ぶ), 作ったときにも読むと初めの 1 回が重なるため.
 * 読む仕組み (読んでいる間のフラグ, 失敗しても前の一覧を残すこと) は [Loader] が持つ.
 *
 * @param openSnapshot 最後に読めた一覧を読み書きする SnapshotSlot を作る処理 ([Loader] を見る). 既定は一覧のキャッシュを使わない.
 *   `load` を最後の引数にしてあるのは, `ResultsViewModel { ... }` と後ろの波括弧で渡せるようにするため
 * @param autoRetry ネットワークのエラーで読めなかったときの自動の再読み込み ([Loader] を見る). 既定では再読み込みしない
 * @param loadDetail 結果 1 件の詳細を読む処理 (結果の識別子を受け取る). 既定は読まない (詳細の画面は一覧の値だけで出す)
 * @param load 結果の一覧を 1 回読む処理. アプリでは保存した接続先の ML-Studio に問い合わせ,
 *   単体テストでは決めた応答を返す処理を渡す
 */
class ResultsViewModel(
    openSnapshot: (suspend () -> SnapshotSlot<List<InferenceResult>>?)? = null,
    autoRetry: AutoRetry? = null,
    private val loadDetail: (suspend (String) -> ApiResult<InferenceResult>)? = null,
    load: suspend () -> ApiResult<List<InferenceResult>>,
) : ViewModel() {
    private val loader = Loader(viewModelScope, openSnapshot, autoRetry = autoRetry, load = load)

    /** 結果の一覧を読む状態. 読めたデータは新しい順の結果の並び. */
    val state: StateFlow<Loadable<List<InferenceResult>>> = loader.state

    /** 再読み込みする. */
    fun refresh() = loader.refresh()

    private val detailsFlow = MutableStateFlow<Map<String, InferenceResult>>(emptyMap())

    /**
     * 読めた結果の詳細. 結果の識別子ごとに, 最後に読めた詳細を持つ. 読めていない結果は無い
     * (詳細の画面は, 無ければ一覧の値で出す).
     */
    val details: StateFlow<Map<String, InferenceResult>> = detailsFlow.asStateFlow()

    /**
     * 結果 [result] の詳細を読み, 読めたら [details] に入れる. 読めなかったとき (古い ML-Studio の 404, 届かないなど) は何もしない
     * (前に読めた詳細か一覧の値で出すため). 詳細の画面を開くたびに呼ぶ.
     */
    fun loadDetail(result: String) {
        val read = loadDetail ?: return
        viewModelScope.launch {
            val loaded = read(result)
            if (loaded is ApiResult.Ok && loaded.value.id == result) {
                detailsFlow.update { it + (result to loaded.value) }
            }
        }
    }

    /**
     * 一覧を取得し直し, 1 回の取得が終わるまで待つ. 取得中のときは, 終わった後にもう一度取得する (今の取得が古い一覧のことがあるため).
     * 取得できなかったときも戻る (前の一覧が残る). 失敗した後の自動の再読み込みは待たない (詳細を開くのを遅らせないため).
     */
    suspend fun reloadAndWait() = loader.refreshAgainAndAwait()

    companion object {
        /** この ViewModel の作り方. コンテナから, 保存した接続先に問い合わせる層を取り出す. [problem] は問題の識別子. */
        fun factory(container: AppContainer, problem: String): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    ResultsViewModel(
                        openSnapshot = SnapshotStore.results(problem)
                            ?.let { container.snapshotAccess(it, InferenceResult.serializer()) },
                        autoRetry = AutoRetry.Default,
                        loadDetail = { result -> container.studioClient.fetchResultDetail(problem, result) },
                        load = { container.studioClient.fetchResults(problem) },
                    )
                }
            }
    }
}
