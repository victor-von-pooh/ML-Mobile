package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.fetchProblems
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.Loader
import kotlinx.coroutines.flow.StateFlow

/**
 * 問題の一覧と進みの画面の ViewModel. 開いたときに 1 度読み, 引いたときと「もう一度読む」で読み直す.
 *
 * @param load 問題の一覧を 1 回読む処理. アプリでは覚えたつなぐ先の ML-Studio に問い合わせ,
 *   単体テストでは決めた答えを返す処理を渡す
 */
class ProblemsViewModel(load: suspend () -> ApiResult<List<Problem>>) : ViewModel() {
    private val loader = Loader(viewModelScope, load)

    /** 読む様子. 読めた物は問題の並び. */
    val state: StateFlow<Loadable<List<Problem>>> = loader.state

    // init は ViewModel を作ったときに 1 度だけ動く. 画面の回転では ViewModel を作り直さないので, 読み直さない
    init {
        loader.refresh()
    }

    /** 読み直す. */
    fun refresh() = loader.refresh()

    companion object {
        /** この ViewModel の作り方. 箱から覚えたつなぐ先で問い合わせる層を取り出す. */
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory {
                // { container.studioClient.fetchProblems() } は「呼ばれたら一覧を読む」処理そのものを渡す書き方
                initializer { ProblemsViewModel { container.studioClient.fetchProblems() } }
            }
    }
}
