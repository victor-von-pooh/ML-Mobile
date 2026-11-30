package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.fetchResults
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.Loader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * 結果の要約の画面の ViewModel. 問題 1 つにつき 1 つ作り, その問題の推論の結果の一覧を読む.
 *
 * 作ったときには読まない. 画面が見えるたびに読むので (画面の側が呼ぶ), 作ったときにも読むと初めの 1 回が重なるため.
 * 読む仕組み (読んでいる間の印, 失敗しても前の一覧を残すこと) は [Loader] が持つ.
 *
 * @param load 結果の一覧を 1 回読む処理. アプリでは覚えたつなぐ先の ML-Studio に問い合わせ,
 *   単体テストでは決めた答えを返す処理を渡す
 */
class ResultsViewModel(load: suspend () -> ApiResult<List<InferenceResult>>) : ViewModel() {
    private val loader = Loader(viewModelScope, load)

    /** 結果の一覧を読む様子. 読めた物は新しい順の結果の並び. */
    val state: StateFlow<Loadable<List<InferenceResult>>> = loader.state

    private val _acknowledged = MutableStateFlow<Set<String>>(emptySet())

    /**
     * 「承知の上で結論を見る」を押した結果の識別子の集まり.
     *
     * ViewModel に置くので画面の回転では保たれ, 結果のタブを離れると [clearAcknowledged] で空にして隠し直す
     * (ML-Provide が別の結果に移ると戻すのと合わせるため). 端末の保存には書かない.
     */
    val acknowledged: StateFlow<Set<String>> = _acknowledged

    /** 結果 [id] の「承知の上で結論を見る」を押したことを覚える. */
    fun acknowledge(id: String) {
        _acknowledged.update { it + id }
    }

    /** 「承知の上で結論を見る」の記憶を空にする (結果のタブを離れたとき). */
    fun clearAcknowledged() {
        _acknowledged.value = emptySet()
    }

    /** 読み直す. */
    fun refresh() = loader.refresh()

    companion object {
        /** この ViewModel の作り方. 箱から覚えたつなぐ先で問い合わせる層を取り出す. [problem] は問題の識別子. */
        fun factory(container: AppContainer, problem: String): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { ResultsViewModel { container.studioClient.fetchResults(problem) } }
            }
    }
}
