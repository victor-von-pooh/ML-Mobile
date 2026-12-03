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
import io.github.victor_von_pooh.mlmobile.ui.common.AutoRetry
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.Loader
import kotlinx.coroutines.flow.StateFlow

/**
 * 問題の一覧と進捗の画面の ViewModel. 読むのは画面が見えたとき (画面の側が呼ぶ) と, スワイプしたときと「再読み込み」.
 *
 * 作ったときには読まない. 画面が見えるたびに読むので, 作ったときにも読むと初めの 1 回が重なるため.
 *
 * @param openSnapshot 最後に読めた一覧のキャッシュを読み書きする処理を作る ([Loader] を見る). 既定はキャッシュを使わない.
 *   `load` を最後の引数にしてあるのは, `ProblemsViewModel { ... }` と後ろの波括弧で渡せるようにするため
 * @param autoRetry ネットワークのエラーで読めなかったときの自動の再読み込み ([Loader] を見る). 既定では再読み込みしない
 * @param load 問題の一覧を 1 回読む処理. アプリでは保存した接続先の ML-Studio に問い合わせ,
 *   単体テストでは決めた応答を返す処理を渡す
 */
class ProblemsViewModel(
    openSnapshot: (suspend () -> SnapshotSlot<List<Problem>>?)? = null,
    autoRetry: AutoRetry? = null,
    load: suspend () -> ApiResult<List<Problem>>,
) : ViewModel() {
    private val loader = Loader(viewModelScope, openSnapshot, autoRetry = autoRetry, load = load)

    /** 読む状態. 読めたデータは問題のリスト. */
    val state: StateFlow<Loadable<List<Problem>>> = loader.state

    /** 再読み込みする. */
    fun refresh() = loader.refresh()

    companion object {
        /** この ViewModel の作り方. コンテナから, 保存した接続先に問い合わせる層を取り出す. */
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory {
                // { container.studioClient.fetchProblems() } は「呼ばれたら一覧を読む」処理そのものを渡す書き方
                initializer {
                    ProblemsViewModel(
                        openSnapshot = container.snapshotAccess(SnapshotStore.PROBLEMS, Problem.serializer()),
                        autoRetry = AutoRetry.Default,
                        load = { container.studioClient.fetchProblems() },
                    )
                }
            }
    }
}
