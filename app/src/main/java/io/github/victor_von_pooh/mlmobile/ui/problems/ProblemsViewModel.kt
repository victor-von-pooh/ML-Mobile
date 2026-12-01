package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.SnapshotSlot
import io.github.victor_von_pooh.mlmobile.data.SnapshotStore
import io.github.victor_von_pooh.mlmobile.data.fetchProblems
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.Loader
import kotlinx.coroutines.flow.StateFlow

/**
 * 問題の一覧と進みの画面の ViewModel. 読むのは画面が見えたとき (画面の側が呼ぶ) と, 引いたときと「もう一度読む」.
 *
 * 作ったときには読まない. 画面が見えるたびに読むので, 作ったときにも読むと初めの 1 回が重なるため.
 *
 * @param openSnapshot 最後に読めた一覧の控えの出し入れ口を作る処理 ([Loader] を見る). 既定は控えを使わない.
 *   `load` を最後の引数にしてあるのは, `ProblemsViewModel { ... }` と後ろの波括弧で渡せるようにするため
 * @param load 問題の一覧を 1 回読む処理. アプリでは覚えたつなぐ先の ML-Studio に問い合わせ,
 *   単体テストでは決めた答えを返す処理を渡す
 */
class ProblemsViewModel(
    openSnapshot: (suspend () -> SnapshotSlot<List<Problem>>?)? = null,
    load: suspend () -> ApiResult<List<Problem>>,
) : ViewModel() {
    private val loader = Loader(viewModelScope, openSnapshot, load = load)

    /** 読む様子. 読めた物は問題の並び. */
    val state: StateFlow<Loadable<List<Problem>>> = loader.state

    /** 読み直す. */
    fun refresh() = loader.refresh()

    companion object {
        /** この ViewModel の作り方. 箱から覚えたつなぐ先で問い合わせる層を取り出す. */
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory {
                // { container.studioClient.fetchProblems() } は「呼ばれたら一覧を読む」処理そのものを渡す書き方
                initializer {
                    ProblemsViewModel(
                        openSnapshot = container.snapshotAccess(SnapshotStore.PROBLEMS, Problem.serializer()),
                        load = { container.studioClient.fetchProblems() },
                    )
                }
            }
    }
}
