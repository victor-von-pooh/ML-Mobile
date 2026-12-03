package io.github.victor_von_pooh.mlmobile.ui.common

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.SnapshotSlot
import io.github.victor_von_pooh.mlmobile.data.canShowSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ML-Studio から読む画面の状態.
 *
 * 再読み込みの間も前に読めたデータ [value] を残す (スワイプして再読み込みする間に画面が空にならないようにするため).
 *
 * @property value 最後に読めたデータ. まだ 1 度も読めていなければ null
 * @property problem 最後の読み込みの失敗の理由. 最後に読めたら null
 * @property loading 読んでいる途中か
 * @property loadedAtMs 最後に読めたデータを読み込んだ時刻 ([Loader] の `clock` の値. 端末が起きてからのミリ秒). 時計を渡していなければ null.
 *   「読み込んでから何分たったか」を数える起点にする. 再読み込みに失敗しても前に読めたデータと一緒に残る
 * @property snapshot 読めなかったときに表示する, 前に保存した一覧のキャッシュ. 読めたデータ [value] が無く, 一覧のキャッシュを表示してよい理由
 *   ([canShowSnapshot]) で, キャッシュがあるときだけ入る. 読めたら null に戻る
 */
data class Loadable<out T>(
    val value: T? = null,
    val problem: ApiProblem? = null,
    val loading: Boolean = false,
    val snapshot: Snapshot<T>? = null,
    val loadedAtMs: Long? = null,
)

/**
 * ML-Studio から 1 つのデータを読み, その状態を [state] に流す. 画面の ViewModel が 1 つ持って使う.
 *
 * ```
 * class ProblemsViewModel(client: StudioClient) : ViewModel() {
 *     private val loader = Loader(viewModelScope) { client.get("/problems", ...) }
 *     val state = loader.state
 *     init { loader.refresh() }
 *     fun refresh() = loader.refresh()
 * }
 * ```
 *
 * @param scope 読む処理を動かすコルーチンの範囲. ViewModel の viewModelScope を渡す
 *   (画面を閉じて ViewModel が不要になると, 途中の読み込みも止まるため)
 * @param openSnapshot 1 回の読み込みの前に呼び, 一覧のキャッシュを読み書きする [SnapshotSlot] を作る. 読めたら保存し, ML-Studio に届かないなどで
 *   読めず, まだ 1 度も読めていなければ一覧のキャッシュを [Loadable.snapshot] に入れる. 既定はキャッシュを使わない.
 *   接続先が無いときは null を返す. `load` を最後の引数にしてあるのは, `Loader(scope) { ... }` と後ろの波括弧で渡せるようにするため
 * @param clock 読み込めた時刻を決める時計 (ミリ秒. 壁時計でなく, 端末が起きてからの時間を数えるものを渡す.
 *   時刻の設定が変わっても, 経過の差が狂わないため). 既定は時刻を保持しない
 * @param load 1 回の読み込み. ML-Studio への問い合わせの結果を返す
 */
class Loader<T>(
    private val scope: CoroutineScope,
    private val openSnapshot: (suspend () -> SnapshotSlot<T>?)? = null,
    private val clock: (() -> Long)? = null,
    private val load: suspend () -> ApiResult<T>,
) {
    private val _state = MutableStateFlow(Loadable<T>())
    val state: StateFlow<Loadable<T>> = _state.asStateFlow()

    /** 今の読み込み. 読んでいる間は次の読み込みを始めない. */
    private var job: Job? = null

    /** 今の読み込みが終わったら, もう一度読むか. [refreshAgain] が, 読んでいる途中に呼ばれたときに立つ. */
    private var pending = false

    /**
     * 再読み込みする. 読んでいる途中なら何もしない
     * (スワイプして再読み込みする操作と「再読み込み」のボタンが重なっても, 同じ問い合わせを重ねて送らないため).
     */
    fun refresh() {
        if (job?.isActive == true) return
        _state.update { it.copy(loading = true) }
        job = scope.launch {
            // try の後の finally は, 中が例外で抜けても止められても必ず動く.
            // 読み込み中のフラグを必ず下ろす (予期しない例外でインジケーターが表示されたままにならないようにするため)
            try {
                // 読んでいる途中に refreshAgain が呼ばれたら, 終わった後にもう一度読む
                do {
                    pending = false
                    loadOnce()
                } while (pending)
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    /**
     * 再読み込みする. [refresh] と違い, 読んでいる途中なら捨てずに, 今の読み込みが終わった後でもう一度読む.
     *
     * 学習を止めた後のように, 「今より新しい状態を必ず読みたい」ときに使う
     * (読んでいる途中の応答は, 止める前の状態かもしれないため). 何度呼んでも, 後でもう一度読むのは 1 回だけ.
     */
    fun refreshAgain() {
        if (job?.isActive == true) {
            pending = true
        } else {
            refresh()
        }
    }

    /** 1 回読み, 結果を状態に入れる. */
    private suspend fun loadOnce() {
        // 接続先は読む前に決める (読んでいる間に接続先を替えても, 別の ML-Studio のキャッシュに書かないため)
        val slot = openSlot()
        val result = try {
            load()
        } catch (e: CancellationException) {
            // 止められたことを伝える例外は飲み込まずに投げ直す (コルーチンを正しく止めるため)
            throw e
        } catch (_: Exception) {
            // 予期しない例外でもアプリを落とさず, ML-Studio に届かなかったとして「再読み込み」を表示する
            ApiResult.Failed(ApiProblem.Unreachable)
        }
        when (result) {
            is ApiResult.Ok -> {
                _state.value = Loadable(value = result.value, loadedAtMs = clock?.invoke())
                slot?.let { guarded { it.save(result.value) } }
            }
            // 失敗しても前に読めたデータは残し, 理由だけを追加する
            is ApiResult.Failed -> {
                // 読めたデータが無く, 一覧のキャッシュを表示してよい理由なら, キャッシュを読む (読めたデータがあるときは, それを残すので不要)
                val snapshot = if (_state.value.value == null && result.problem.canShowSnapshot) {
                    slot?.let { guarded { it.restore() } }
                } else {
                    null
                }
                _state.update { it.copy(problem = result.problem, snapshot = snapshot) }
            }
        }
    }

    /** 一覧のキャッシュを読み書きする [SnapshotSlot] を作る. 作れなくても読み込みは止めない. */
    private suspend fun openSlot(): SnapshotSlot<T>? = openSnapshot?.let { guarded { it() } }

    /** 一覧のキャッシュの読み書きの失敗 (保存場所の不具合など) で, 読み込みの流れを止めない. 止められたことを伝える例外は投げ直す. */
    private suspend fun <R> guarded(block: suspend () -> R): R? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
}
