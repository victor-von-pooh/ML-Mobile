package io.github.victor_von_pooh.mlmobile.ui.photo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryStore
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.data.fetchPhotoBundles
import io.github.victor_von_pooh.mlmobile.data.uploadPhoto
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.Loader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 写真を縮めて送り, 推論の結果を読むまでの様子.
 *
 * `sealed interface` は, 取りうる様子を全てここに並べる型. `when` で書くと, 書き漏れをコンパイラが教えてくれる.
 */
sealed interface PhotoSend {
    /** 何もしていない. 写真を選べる. */
    data object Idle : PhotoSend

    /** 選んだ写真を縮めている. */
    data object Preparing : PhotoSend

    /** 縮めた写真を送り, ML-Studio の推論を待っている. */
    data object Sending : PhotoSend

    /**
     * 推論の結果が返った.
     *
     * @property finishedAtMillis 推論を終えた端末の時刻 (履歴に残す時刻と同じ値. 共有の文の時刻に使う). 無ければ null
     */
    data class Done(val prediction: PhotoPrediction, val finishedAtMillis: Long? = null) : PhotoSend

    /** 写真を送れる形にできなかった. 送っていない. */
    data class Rejected(val failure: PrepareFailure) : PhotoSend

    /** 送ったが失敗した. 送り直せる理由なら, 縮めた写真は ViewModel が持っている. */
    data class Failed(val problem: ApiProblem) : PhotoSend
}

/** 縮めている最中か送っている最中か. この間は写真を選ぶ操作を受け付けない (二重に送らないため). */
val PhotoSend.busy: Boolean get() = this is PhotoSend.Preparing || this is PhotoSend.Sending

/**
 * 写真で推論の画面の ViewModel. 問題 1 つにつき 1 つ作り, その問題の写真を受け付ける一式の一覧と,
 * 写真を送って推論する流れを持つ.
 *
 * 画面を回しても, 他のタブへ移って戻っても, 送っている最中の処理と結果は残る (ViewModel は画面の回転で作り直されないため).
 * 一覧を読む仕組みは他のタブと同じ [Loader].
 *
 * @param loadBundles 写真を受け付ける一式の一覧を 1 回読む処理
 * @param upload 縮めた写真 (JPEG の中身) を一式 (識別子) に送って推論する処理.
 *   アプリでは覚えたつなぐ先の ML-Studio へ送り, 単体テストでは決めた答えを返す処理を渡す
 */
class PhotoViewModel(
    loadBundles: suspend () -> ApiResult<List<PhotoBundle>>,
    private val upload: suspend (bundle: String, jpeg: ByteArray) -> ApiResult<PhotoPrediction>,
    private val problemId: String = "",
    private val history: PhotoHistoryStore? = null,
    private val makeThumbnail: (ByteArray) -> ByteArray? = PhotoThumbnail::make,
    private val now: () -> Long = System::currentTimeMillis,
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val loader = Loader(viewModelScope, load = loadBundles)

    /** 写真を受け付ける一式の一覧を読む様子. */
    val bundles: StateFlow<Loadable<List<PhotoBundle>>> = loader.state

    private val _selectedBundle = MutableStateFlow<String?>(null)

    /** 利用者が選んだ一式の識別子. まだ選んでいなければ null (使う一式は [effectiveBundle] で決める). */
    val selectedBundle: StateFlow<String?> = _selectedBundle.asStateFlow()

    private val _send = MutableStateFlow<PhotoSend>(PhotoSend.Idle)

    /** 写真を送る流れの様子. */
    val send: StateFlow<PhotoSend> = _send.asStateFlow()

    /**
     * この問題の履歴. 新しい順. 履歴の保存先を渡していなければ常に空.
     * 画面が見えなくなって 5 秒たつと読むのをやめる (見ていない間は保存場所の変更を追わないため).
     */
    val historyEntries: StateFlow<List<PhotoHistoryEntry>> =
        (history?.observe(problemId) ?: emptyFlow())
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 履歴に残す問題の名前. 画面が問題の名前を知っているので, 画面から [updateProblemName] で受け取る. */
    private var problemName: String = ""

    /** 送り直すための, 縮めた写真と一式. 送り終えたら捨てる (大きな値を持ち続けないため). */
    private var pending: Pending? = null

    private class Pending(val bundle: String, val jpeg: ByteArray)

    /** 履歴に残す問題の名前を替える. */
    fun updateProblemName(name: String) {
        problemName = name
    }

    /** 履歴の縮小画像の中身. 無ければ null. */
    suspend fun thumbnail(id: String): ByteArray? = history?.thumbnail(id)

    /** 履歴 [id] を 1 件消す. */
    fun deleteHistory(id: String) {
        viewModelScope.launch { runHistory { it.remove(id) } }
    }

    /** この問題の履歴を全て消す. */
    fun clearHistory() {
        viewModelScope.launch { runHistory { it.clearProblem(problemId) } }
    }

    /** 履歴の読み書きで失敗しても, アプリを落とさず推論の結果の表示を妨げない (履歴は付け足しの機能のため). */
    private suspend fun runHistory(action: suspend (PhotoHistoryStore) -> Unit) {
        val store = history ?: return
        try {
            action(store)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 残せなかった, または消せなかった. 画面の一覧は保存場所の実際の中身のまま
        }
    }

    /**
     * 推論に成功した結果と縮小画像を履歴に残す. 画面を離れて ViewModel が捨てられても書き終えるよう,
     * 途中で止められない形で動かす (縮小画像だけ残って索引に載らない中途半端を避けるため).
     */
    private suspend fun record(bundle: String, jpeg: ByteArray, prediction: PhotoPrediction, savedAtMillis: Long) {
        val store = history ?: return
        withContext(NonCancellable) {
            runHistory {
                val thumbnail = try {
                    // 画像の復号と書き出しは重いので, メインスレッドから外す
                    withContext(workDispatcher) { makeThumbnail(jpeg) }
                } catch (_: Exception) {
                    null
                } catch (_: OutOfMemoryError) {
                    null
                }
                val bundleName = prediction.bundle?.takeUnless { it.isBlank() }
                    ?: bundles.value.value?.firstOrNull { it.id == bundle }?.name
                it.add(
                    PhotoHistoryEntry(
                        id = "",
                        problemId = problemId,
                        problemName = problemName,
                        bundleId = bundle,
                        bundleName = bundleName,
                        savedAtMillis = savedAtMillis,
                        classes = prediction.classes.take(HISTORY_CLASSES),
                        conclusion = prediction.conclusion?.takeUnless { c -> c.isBlank() },
                    ),
                    thumbnail,
                )
            }
        }
    }

    /** 一式の一覧を読み直す. */
    fun refresh() = loader.refresh()

    /** 一式 [id] を選ぶ. 送っている最中は変えない. */
    fun selectBundle(id: String) {
        if (!_send.value.busy) _selectedBundle.value = id
    }

    /**
     * 写真を縮めて送る. 縮める処理 [prepare] は呼んだ画面が渡す (写真を開くには Android の窓口が要り,
     * ViewModel にそれを持たせないため). 縮める間と送る間は次を受け付けない.
     *
     * 使う一式は [effectiveBundle] で決める. 一覧が読めていないなど, 一式が無ければ何もしない.
     * 画面の操作から呼ぶ (メインの糸で呼ぶ前提. 確認と書き換えの間に他の呼び出しが割り込まない).
     *
     * @return 受け付けて [prepare] を動かすなら真. 受け付けなかったら偽で, [prepare] は動かない
     *   (呼んだ側が, 渡すはずだった一時の写真を自分で消せるように)
     */
    fun submit(prepare: suspend () -> PrepareResult): Boolean {
        val bundle = effectiveBundle(bundles.value.value, _selectedBundle.value) ?: return false
        if (!begin(PhotoSend.Preparing)) return false
        viewModelScope.launch {
            val prepared = try {
                prepare()
            } catch (e: CancellationException) {
                // 止められたことを知らせる例外は飲み込まずに投げ直す (コルーチンを正しく止めるため)
                throw e
            } catch (_: Exception) {
                PrepareResult.Failed(PrepareFailure.Unreadable)
            }
            when (prepared) {
                is PrepareResult.Failed -> _send.value = PhotoSend.Rejected(prepared.failure)
                is PrepareResult.Ready -> sendNow(bundle, prepared.jpeg)
            }
        }
        return true
    }

    /** 前に送って失敗した写真を, 同じ一式にもう一度送る. 送り直す写真が無いか, 送っている最中なら何もしない. */
    fun resend() {
        val target = pending ?: return
        if (!begin(PhotoSend.Sending)) return
        viewModelScope.launch { sendNow(target.bundle, target.jpeg) }
    }

    /** 写真を送れる形にできなかったことを知らせる (カメラのアプリが無いときなど, 画面の側で分かった失敗). */
    fun reject(failure: PrepareFailure) {
        if (begin(PhotoSend.Rejected(failure))) pending = null
    }

    /** 様子を [next] に替える. 縮めている最中か送っている最中なら替えずに偽を返す. */
    private fun begin(next: PhotoSend): Boolean {
        if (_send.value.busy) return false
        _send.value = next
        return true
    }

    /** [jpeg] を一式 [bundle] に送り, 結果を様子に入れる. */
    private suspend fun sendNow(bundle: String, jpeg: ByteArray) {
        pending = Pending(bundle, jpeg)
        _send.value = PhotoSend.Sending
        val result = try {
            upload(bundle, jpeg)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 思わない例外でもアプリを落とさず, 殻に届かなかったとして出す
            ApiResult.Failed(ApiProblem.Unreachable)
        }
        when (result) {
            is ApiResult.Ok -> {
                pending = null
                // 画面に出す時刻と履歴に残す時刻を同じ値にする
                val finishedAt = now()
                _send.value = PhotoSend.Done(result.value, finishedAt)
                record(bundle, jpeg, result.value, finishedAt)
            }
            is ApiResult.Failed -> {
                // 送り直せない理由なら, 持っていても使えないので捨てる
                if (!canResend(result.problem)) pending = null
                _send.value = PhotoSend.Failed(result.problem)
            }
        }
    }

    companion object {
        /** 履歴に残す種類の数. ML-Studio が返す上位の数 (5) と同じ. */
        const val HISTORY_CLASSES = 5

        /** この ViewModel の作り方. 箱から覚えたつなぐ先で問い合わせる層を取り出す. [problem] は問題の識別子. */
        fun factory(container: AppContainer, problem: String): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    PhotoViewModel(
                        loadBundles = { container.studioClient.fetchPhotoBundles(problem) },
                        upload = { bundle, jpeg -> container.studioClient.uploadPhoto(bundle, jpeg) },
                        problemId = problem,
                        history = container.photoHistory,
                    )
                }
            }
    }
}
