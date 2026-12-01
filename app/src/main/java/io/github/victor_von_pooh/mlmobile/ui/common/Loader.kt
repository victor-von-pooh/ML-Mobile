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
 * ML-Studio から読む画面の様子.
 *
 * 読み直しの間も前に読めた物 [value] を残す (引いて読み直す間に画面が空にならないようにするため).
 *
 * @property value 最後に読めた物. まだ 1 度も読めていなければ null
 * @property problem 最後の読み込みの失敗の理由. 最後に読めたら null
 * @property loading 読んでいる途中か
 * @property loadedAtMs 最後に読めた物を読み込んだ時刻 ([Loader] の `clock` の値. 端末が起きてからのミリ秒). 時計を渡していなければ null.
 *   「読み込んでから何分たったか」を数える起点にする. 読み直しに失敗しても前に読めた物と一緒に残る
 * @property snapshot 読めなかったときに出す, 前に読めた物の控え. 読めた物 [value] が無く, 理由が控えを出してよい物
 *   ([canShowSnapshot]) で, 控えがあるときだけ入る. 読めたら null に戻る
 */
data class Loadable<out T>(
    val value: T? = null,
    val problem: ApiProblem? = null,
    val loading: Boolean = false,
    val snapshot: Snapshot<T>? = null,
    val loadedAtMs: Long? = null,
)

/**
 * ML-Studio から 1 つの物を読み, その様子を [state] に流す. 画面の ViewModel が 1 つ持って使う.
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
 *   (画面を閉じて ViewModel が要らなくなると, 途中の読み込みも止まるため)
 * @param openSnapshot 1 回の読み込みの前に呼び, 控えの出し入れ口を作る. 読めたら控え, ML-Studio に届かないなどで
 *   読めず, まだ 1 度も読めていなければ控えを [Loadable.snapshot] に入れる. 既定は控えを使わない.
 *   つなぐ先が無いときは null を返す. `load` を最後の引数にしてあるのは, `Loader(scope) { ... }` と後ろの波括弧で渡せるようにするため
 * @param clock 読み込めた時刻を決める時計 (ミリ秒. 壁時計でなく, 端末が起きてからの時間を数える物を渡す.
 *   時刻の設定が変わっても, 経過の差が狂わないため). 既定は時刻を覚えない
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
     * 読み直す. 読んでいる途中なら何もしない
     * (引いて読み直す操作と「もう一度読む」のボタンが重なっても, 同じ問い合わせを重ねて送らないため).
     */
    fun refresh() {
        if (job?.isActive == true) return
        _state.update { it.copy(loading = true) }
        job = scope.launch {
            // try の後の finally は, 中が例外で抜けても止められても必ず動く.
            // 読み込み中の印を必ず消す (思わない例外で回る印が出たままにならないようにするため)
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
     * 読み直す. [refresh] と違い, 読んでいる途中なら捨てずに, 今の読み込みが終わった後でもう一度読む.
     *
     * 学習を止めた後のように, 「今より新しい様子を必ず読みたい」ときに使う
     * (読んでいる途中の答えは, 止める前の様子かもしれないため). 何度呼んでも, 後でもう一度読むのは 1 回だけ.
     */
    fun refreshAgain() {
        if (job?.isActive == true) {
            pending = true
        } else {
            refresh()
        }
    }

    /** 1 回読み, 結果を様子に入れる. */
    private suspend fun loadOnce() {
        // つなぐ先は読む前に決める (読んでいる間につなぎ替えても, 別の ML-Studio の控えに書かないため)
        val slot = openSlot()
        val result = try {
            load()
        } catch (e: CancellationException) {
            // 止められたことを知らせる例外は飲み込まずに投げ直す (コルーチンを正しく止めるため)
            throw e
        } catch (_: Exception) {
            // 思わない例外でもアプリを落とさず, ML-Studio に届かなかったとして「もう一度読む」を出す
            ApiResult.Failed(ApiProblem.Unreachable)
        }
        when (result) {
            is ApiResult.Ok -> {
                _state.value = Loadable(value = result.value, loadedAtMs = clock?.invoke())
                slot?.let { guarded { it.save(result.value) } }
            }
            // 失敗しても前に読めた物は残し, 理由だけを足す
            is ApiResult.Failed -> {
                // 読めた物が無く, 控えを出してよい理由なら, 控えを読む (読めた物があるときは, それを残すので要らない)
                val snapshot = if (_state.value.value == null && result.problem.canShowSnapshot) {
                    slot?.let { guarded { it.restore() } }
                } else {
                    null
                }
                _state.update { it.copy(problem = result.problem, snapshot = snapshot) }
            }
        }
    }

    /** 控えの出し入れ口を作る. 作れなくても読み込みは止めない. */
    private suspend fun openSlot(): SnapshotSlot<T>? = openSnapshot?.let { guarded { it() } }

    /** 控えの出し入れの失敗 (保存場所の不具合など) で, 読み込みの流れを止めない. 止められた知らせは投げ直す. */
    private suspend fun <R> guarded(block: suspend () -> R): R? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
}
