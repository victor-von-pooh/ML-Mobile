package io.github.victor_von_pooh.mlmobile.ui.common

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.SnapshotSlot
import io.github.victor_von_pooh.mlmobile.data.canShowSnapshot
import io.github.victor_von_pooh.mlmobile.data.isNetworkError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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
 * 読み込みがネットワークのエラーで失敗したときの, 自動の再読み込みの決まり.
 *
 * ML-Studio を起動し直した直後など, 少し待てば読めることがあるので, [delaysMs] の間隔で数回だけ再読み込みする.
 * 再読み込みするのは [isNetworkError] の理由だけ (接続コードが使えない, 404 などは待っても変わらないため).
 * 回数を限るのは, ML-Studio に届かないままのときに, 通信とバッテリーを使い続けないため.
 *
 * @property delaysMs 失敗してから次に再読み込みするまでの待ち時間 (ミリ秒). 要素の数が再読み込みの回数の上限
 */
class AutoRetry(val delaysMs: List<Long>) {
    companion object {
        /** 2 秒, 4 秒, 8 秒の間隔で 3 回. */
        val Default = AutoRetry(listOf(2_000L, 4_000L, 8_000L))
    }
}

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
 * @param autoRetry ネットワークのエラーで失敗したときの自動の再読み込み. 既定では再読み込みしない. 待っている間も [Loadable.loading] は
 *   true のまま (前の失敗の理由も残る) なので, 画面は失敗のカードと読み込み中の表示を一緒に出せる. 待っている間に [refresh] を呼ぶと,
 *   待ちをやめてすぐに読み, 再読み込みの回数を数え直す. ViewModel が消えて [scope] が止まれば, 自動の再読み込みも止まる
 * @param load 1 回の読み込み. ML-Studio への問い合わせの結果を返す
 */
class Loader<T>(
    private val scope: CoroutineScope,
    private val openSnapshot: (suspend () -> SnapshotSlot<T>?)? = null,
    private val clock: (() -> Long)? = null,
    private val autoRetry: AutoRetry? = null,
    private val load: suspend () -> ApiResult<T>,
) {
    private val _state = MutableStateFlow(Loadable<T>())
    val state: StateFlow<Loadable<T>> = _state.asStateFlow()

    /** 今の読み込み. 読んでいる間は次の読み込みを始めない. */
    private var job: Job? = null

    /** 1 回の読み込み (自動の再読み込みの 1 回も含む) が終わった数. [refreshAgainAndAwait] が数える. */
    private val completed = MutableStateFlow(0)

    /** 1 回の読み込みを動かしている最中か (待ち時間は含まない). */
    private var attemptInFlight = false

    /** 今の読み込みが終わったら, もう一度読むか. [refreshAgain] が, 読んでいる途中に呼ばれたときに立つ. */
    private var pending = false

    /** 自動の再読み込みの待ち時間をやめさせる合図. 待っていないときは null. */
    private var skipWait: CompletableDeferred<Unit>? = null

    /** 待ちをやめたので, 回数を数え直すかどうか. */
    private var restartCount = false

    /**
     * 再読み込みする. 読んでいる途中なら何もしない
     * (スワイプして再読み込みする操作と「再読み込み」のボタンが重なっても, 同じ問い合わせを重ねて送らないため).
     * ただし自動の再読み込みの待ち時間なら, 待ちをやめてすぐに読む (ユーザーが自分で再読み込みしたいときに待たせないため).
     */
    fun refresh() {
        if (job?.isActive == true) {
            skipWait?.let {
                restartCount = true
                it.complete(Unit)
            }
            return
        }
        _state.update { it.copy(loading = true) }
        job = scope.launch {
            // try の後の finally は, 中が例外で抜けても止められても必ず動く.
            // 読み込み中のフラグを必ず下ろす (予期しない例外でインジケーターが表示されたままにならないようにするため)
            try {
                // 読んでいる途中に refreshAgain が呼ばれたら, 終わった後にもう一度読む
                do {
                    pending = false
                    loadWithRetry()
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
            // 自動の再読み込みの待ち時間なら, 待ちをやめてすぐに読む. その読み込みが今より新しいので, もう一度は読まない
            val signal = skipWait
            if (signal != null) signal.complete(Unit) else pending = true
        } else {
            refresh()
        }
    }

    /**
     * [refreshAgain] と同じに再読み込みし, 今より新しい 1 回の読み込みが終わるまで待つ.
     * 失敗しても戻る. 失敗した後の自動の再読み込みは待たない (通知から結果を開くときなど, 呼んだ側を長く待たせないため).
     */
    suspend fun refreshAgainAndAwait() {
        // 読んでいる最中の 1 回は古いかもしれないので, その後の 1 回まで待つ
        val target = completed.value + if (attemptInFlight) 2 else 1
        refreshAgain()
        // scope が止まると読み込みも止まって数が進まないので, scope の終わりと競わせて戻る
        coroutineScope {
            val done = launch { completed.first { it >= target } }
            val handle = scope.coroutineContext[Job]?.invokeOnCompletion { done.cancel() }
            try {
                done.join()
            } finally {
                handle?.dispose()
            }
        }
    }

    /** 1 回読み, ネットワークのエラーで失敗したら [autoRetry] の回数まで間隔を置いて再読み込みする. */
    private suspend fun loadWithRetry() {
        var attempt = 0
        restartCount = false
        while (true) {
            val problem = loadOnce() ?: return
            val delays = autoRetry?.delaysMs ?: return
            if (!problem.isNetworkError || attempt >= delays.size) return
            waitBeforeRetry(delays[attempt])
            attempt = if (restartCount) 0 else attempt + 1
            restartCount = false
        }
    }

    /**
     * [ms] ミリ秒待つ. [refresh] か [refreshAgain] から合図があったら, 待ちをやめる.
     *
     * 読んでいる最中に [refreshAgain] が呼ばれて [pending] が立っているときは, 待たずに読む.
     * 待った後の 1 回は呼ばれた後に始まるので十分に新しく, [pending] は使い終わる (もう一度丸ごと読み直さないため).
     */
    private suspend fun waitBeforeRetry(ms: Long) {
        if (pending) {
            pending = false
            return
        }
        val signal = CompletableDeferred<Unit>()
        skipWait = signal
        try {
            withTimeoutOrNull(ms) { signal.await() }
        } finally {
            skipWait = null
        }
    }

    /** 1 回読み, 結果を状態に入れる. 失敗したときはその理由を返す (読めたら null). */
    private suspend fun loadOnce(): ApiProblem? {
        attemptInFlight = true
        try {
            return loadOnceInner()
        } finally {
            attemptInFlight = false
            completed.update { it + 1 }
        }
    }

    private suspend fun loadOnceInner(): ApiProblem? {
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
                return null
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
                return result.problem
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
