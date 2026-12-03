package io.github.victor_von_pooh.mlmobile.ui.photo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Connection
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 写真を縮小して送り, 推論の結果を読むまでの状態.
 *
 * `sealed interface` は, 取りうる状態を全てここに並べる型. `when` で書くと, 書き漏れをコンパイラが教えてくれる.
 */
sealed interface PhotoSend {
    /** 何もしていない. 写真を選べる. */
    data object Idle : PhotoSend

    /** 選んだ写真を縮小している. */
    data object Preparing : PhotoSend

    /** 縮小した写真を送り, ML-Studio の推論を待っている. */
    data object Sending : PhotoSend

    /**
     * 推論の結果が返った.
     *
     * @property finishedAtMillis 推論を終えた端末の時刻 (履歴に残す時刻と同じ値. 共有の文の時刻に使う). 無ければ null
     */
    data class Done(val prediction: PhotoPrediction, val finishedAtMillis: Long? = null) : PhotoSend

    /** 写真を送れる形にできなかった. 送っていない. */
    data class Rejected(val failure: PrepareFailure) : PhotoSend

    /** 送ったが失敗した. 送り直せる理由なら, 縮小した写真は ViewModel が保持している. */
    data class Failed(val problem: ApiProblem) : PhotoSend

    /** ギャラリーで複数枚を選び, 1 枚ずつ順に送っている最中か, 送り終えた (止めた) 後の一覧. */
    data class Batch(val batch: PhotoBatch) : PhotoSend
}

/** 縮小している最中か送っている最中か. この間は写真を選ぶ操作を受け付けない (二重に送らないため). */
val PhotoSend.busy: Boolean
    get() = this is PhotoSend.Preparing || this is PhotoSend.Sending || (this is PhotoSend.Batch && batch.running)

/** まとめて送った写真 1 枚の結果. */
sealed interface BatchOutcome {
    /** 推論の結果が返った. [finishedAtMillis] は推論を終えた端末の時刻 (履歴と共有の文と同じ値). */
    data class Done(val prediction: PhotoPrediction, val finishedAtMillis: Long?) : BatchOutcome

    /** 写真を送れる形にできなかった. 送っていない. */
    data class Rejected(val failure: PrepareFailure) : BatchOutcome

    /** 送ったが, この写真は推論できなかった. 次の写真は続けて送った. */
    data class Failed(val problem: ApiProblem) : BatchOutcome
}

/**
 * まとめて送った写真 1 枚. [number] は選んだ順の番号 (1 から). [thumbnail] は一覧に表示する縮小画像の JPEG
 * (縮小できなかったら null). 送った写真そのものは保持しない (一度に全部をメモリに置かないため).
 */
class BatchItem(val number: Int, val outcome: BatchOutcome, val thumbnail: ByteArray?)

/**
 * 複数枚を 1 枚ずつ送る流れの状態.
 *
 * @property total 選んだ枚数
 * @property items 結果が出た写真 (選んだ順. 失敗した写真も含む)
 * @property running 送っている最中か
 * @property cancelled 利用者がやめたか
 * @property waitingRetry 他の写真を処理中 (429) で, 少し待ってから送り直すところか
 * @property stoppedBy 続けられず止めたときの理由 (止めていなければ null). 止めた写真は [items] に入れない
 */
data class PhotoBatch(
    val total: Int,
    val items: List<BatchItem> = emptyList(),
    val running: Boolean = true,
    val cancelled: Boolean = false,
    val stoppedBy: ApiProblem? = null,
    val waitingRetry: Boolean = false,
) {
    /** 送っている最中の写真の番号 (1 から. 全て終えていれば [total]). */
    val currentNumber: Int get() = minOf(items.size + 1, total)

    /** 推論が成功した枚数. */
    val doneCount: Int get() = items.count { it.outcome is BatchOutcome.Done }

    /** 推論できなかった枚数 (縮小できなかった写真と, 送って失敗した写真). */
    val failedCount: Int get() = items.size - doneCount

    /** 送っていない枚数 (やめたか止めたときに伝える). */
    val remaining: Int get() = total - items.size
}

/**
 * 写真で推論の画面の ViewModel. 問題 1 つにつき 1 つ作り, その問題の写真を受け付けるパッケージの一覧と,
 * 写真を送って推論する流れを保持する.
 *
 * 画面を回しても, 他のタブへ移って戻っても, 送っている最中の処理と結果は残る (ViewModel は画面の回転で作り直されないため).
 * 一覧を読む仕組みは他のタブと同じ [Loader].
 *
 * @param loadBundles 写真を受け付けるパッケージの一覧を 1 回読む処理
 * @param currentConnection 今保存している接続先. 送り始めたときの接続先と比べ, 送っている間に接続先が替わったら
 *   送るのをやめる (別の ML-Studio の結果を, 前の問題の履歴に書かないため). 単体テストでは決めた値を返す処理を渡す
 * @param currentIdentity 今保存している接続先の識別値 (宛先と暗号化したままのトークンから作る. 復号しない). 接続先が替わったかは,
 *   この識別値で比べる. 履歴の書き込みの順番待ちの中で呼ぶので, 復号しない軽い読み方でなければならない
 *   (復号に失敗して捨てる流れは履歴を全て消そうとして, 同じ順番待ちで止まってしまうため)
 * @param busyRetryMillis 429 (他の写真を処理中) のとき, 送り直すまで待つ時間
 * @param upload 縮小した写真 (JPEG の中身) をパッケージ (識別子) に送って推論する処理. 送り始めたときにとった接続 [Connection] を
 *   そのまま渡す (送る時点で保存した接続を再読み込みしないので, 途中で接続が替わっても別の ML-Studio へ届かない).
 *   アプリでは保存した接続先の ML-Studio へ送り, 単体テストでは決めた応答を返す処理を渡す
 */
class PhotoViewModel(
    loadBundles: suspend () -> ApiResult<List<PhotoBundle>>,
    private val upload: suspend (connection: Connection?, bundle: String, jpeg: ByteArray) -> ApiResult<PhotoPrediction>,
    private val problemId: String = "",
    private val history: PhotoHistoryStore? = null,
    private val makeThumbnail: (ByteArray) -> ByteArray? = PhotoThumbnail::make,
    private val now: () -> Long = System::currentTimeMillis,
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val currentConnection: suspend () -> Connection? = { null },
    private val currentIdentity: suspend () -> String? = { null },
    private val busyRetryMillis: Long = BUSY_RETRY_MILLIS,
) : ViewModel() {
    private val loader = Loader(viewModelScope, load = loadBundles)

    /** 写真を受け付けるパッケージの一覧を読む状態. */
    val bundles: StateFlow<Loadable<List<PhotoBundle>>> = loader.state

    private val _selectedBundle = MutableStateFlow<String?>(null)

    /** 利用者が選んだパッケージの識別子. まだ選んでいなければ null (使うパッケージは [effectiveBundle] で決める). */
    val selectedBundle: StateFlow<String?> = _selectedBundle.asStateFlow()

    private val _send = MutableStateFlow<PhotoSend>(PhotoSend.Idle)

    /** 写真を送る流れの状態. */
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

    /** 送り直すための, 縮小した写真とパッケージ. 送り終えたら捨てる (大きな値を保持し続けないため). */
    private var pending: Pending? = null

    private class Pending(val bundle: String, val jpeg: ByteArray, val identity: String?)

    /**
     * 送り始めたときの接続先. [connection] で送り, [identity] が替わったかの比べの元になる.
     * [connection] は復号したトークンを保持するので, 送り直す写真には持たせず ([Pending]), 送り直すときにもう一度読んで [identity] が同じか比べる.
     */
    private class Start(val connection: Connection?, val identity: String?)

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

    /** 履歴の読み書きで失敗しても, アプリをクラッシュさせず推論の結果の表示を妨げない (履歴は付加的な機能のため). */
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
    private suspend fun record(
        bundle: String,
        thumbnailOf: suspend () -> ByteArray?,
        prediction: PhotoPrediction,
        savedAtMillis: Long,
        start: Start,
    ) {
        val store = history ?: return
        withContext(NonCancellable) {
            runHistory {
                val thumbnail = thumbnailOf()
                val held = prediction.heldVerdict
                val bundleName = prediction.bundle?.takeUnless { it.isBlank() }
                    ?: bundles.value.value?.firstOrNull { it.id == bundle }?.name
                // 書く直前 (履歴の書き込みの順番待ちの中) に, 接続先が替わっていないかを比べる.
                // 替わると履歴は全て消されるので, その後に前の ML-Studio の結果を書かない
                it.addIf(
                    PhotoHistoryEntry(
                        id = "",
                        problemId = problemId,
                        problemName = problemName,
                        bundleId = bundle,
                        bundleName = bundleName,
                        savedAtMillis = savedAtMillis,
                        // 赤のときは種類と結論を残さない (画面に出さないものを履歴にも残さないため)
                        classes = if (held != null) emptyList() else prediction.classes.take(HISTORY_CLASSES),
                        conclusion = if (held != null) null else prediction.conclusion?.takeUnless { c -> c.isBlank() },
                        heldVerdict = held,
                    ),
                    thumbnail,
                    allow = { !changedSince(start) },
                )
            }
        }
    }

    /**
     * 今の接続先が, 送り始めたときの [start] から替わったか. 識別値 ([currentIdentity]) で比べる.
     * 読み込みの例外 (入出力の失敗など) は替わったとは見なさない. 保存しているのに一時的な失敗で今は読めないときも,
     * 保存した暗号文は変わらないので替わったとは見なされない (一時的な失敗で送っている最中の写真を止めないため).
     */
    private suspend fun changedSince(start: Start): Boolean {
        val now = try {
            currentIdentity()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        return now != start.identity
    }

    /**
     * [jpeg] の縮小画像を作る. 作れなければ null. 画像の復号と出力は重いので, メインスレッドから外す.
     * 止められたことは飲み込まず投げ直す (コルーチンを正しく止めるため).
     */
    private suspend fun thumbnailOf(jpeg: ByteArray): ByteArray? =
        try {
            withContext(workDispatcher) { makeThumbnail(jpeg) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }

    /** パッケージの一覧を再読み込みする. */
    fun refresh() = loader.refresh()

    /** パッケージ [id] を選ぶ. 送っている最中は変えない. */
    fun selectBundle(id: String) {
        if (!_send.value.busy) _selectedBundle.value = id
    }

    /**
     * 写真を縮小して送る. 縮小の処理 [prepare] は呼んだ画面が渡す (写真を開くには Android の ContentResolver が必要で,
     * ViewModel にそれを持たせないため). 縮小の間と送る間は次を受け付けない.
     *
     * 使うパッケージは [effectiveBundle] で決める. 一覧が読めていないなど, パッケージが無ければ何もしない.
     * 画面の操作から呼ぶ (メインスレッドで呼ぶ前提. 確認と書き換えの間に他の呼び出しが割り込まない).
     *
     * @return 受け付けて [prepare] を動かすなら真. 受け付けなかったら偽で, [prepare] は動かない
     *   (呼んだ側が, 渡すはずだった一時ファイルの写真を自分で消せるように)
     */
    fun submit(prepare: suspend () -> PrepareResult): Boolean {
        val bundle = effectiveBundle(bundles.value.value, _selectedBundle.value) ?: return false
        if (!begin(PhotoSend.Preparing)) return false
        viewModelScope.launch {
            val start = readStart()
            val prepared = try {
                prepare()
            } catch (e: CancellationException) {
                // 止められたことを伝える例外は飲み込まずに投げ直す (コルーチンを正しく止めるため)
                throw e
            } catch (_: Exception) {
                PrepareResult.Failed(PrepareFailure.Unreadable)
            }
            when (prepared) {
                is PrepareResult.Failed -> _send.value = PhotoSend.Rejected(prepared.failure)
                is PrepareResult.Ready -> sendNow(bundle, prepared.jpeg, start)
            }
        }
        return true
    }

    /**
     * 複数枚の写真を, 選んだ順に 1 枚ずつ送る. 同時には送らない (ML-Studio が同時に受け付ける数と,
     * 他の写真を処理中の 429 に当たらないため). 1 枚を縮小して送り, 結果を受けてから次を縮小する
     * (一度に全部をメモリに読み込まないため). 成功した写真は 1 枚ずつ履歴に残す.
     *
     * 1 枚の失敗では止めず, 次の写真を続ける. 続けても成功しない理由 ([BatchFailureKind.Stop]. 429 は 1 回だけ送り直してから) と,
     * ML-Studio の不調が [TROUBLE_LIMIT] 回続いたとき, 送っている間に接続先が替わったときは止める (残りを送っても同じ失敗を重ねるだけのため).
     * 枚数は [MAX_PHOTOS] までに切る. パッケージが無いなど受け付けない状況では偽を返し, [prepares] は動かない.
     *
     * @param prepares 写真ごとに縮小する処理 (写真を開く Android の ContentResolver は, 呼んだ画面が持つため)
     */
    fun submitBatch(prepares: List<suspend () -> PrepareResult>): Boolean {
        val list = prepares.take(MAX_PHOTOS)
        if (list.isEmpty()) return false
        val bundle = effectiveBundle(bundles.value.value, _selectedBundle.value) ?: return false
        if (!begin(PhotoSend.Batch(PhotoBatch(total = list.size)))) return false
        pending = null
        batchJob = viewModelScope.launch { runBatch(bundle, list) }
        return true
    }

    /** まとめて送っている途中でやめる. 結果が出た写真はそのまま残る. 送っていなければ何もしない. */
    fun cancelBatch() {
        val current = _send.value
        if (current !is PhotoSend.Batch || !current.batch.running) return
        batchJob?.cancel()
        batchJob = null
        _send.value = PhotoSend.Batch(current.batch.copy(running = false, cancelled = true))
    }

    private var batchJob: Job? = null

    private fun updateBatch(change: (PhotoBatch) -> PhotoBatch) {
        _send.update { if (it is PhotoSend.Batch) PhotoSend.Batch(change(it.batch)) else it }
    }

    private fun addItem(item: BatchItem) = updateBatch { it.copy(items = it.items + item) }

    private suspend fun runBatch(bundle: String, prepares: List<suspend () -> PrepareResult>) {
        var trouble = 0
        val start = readStart()
        for ((index, prepare) in prepares.withIndex()) {
            val number = index + 1
            // 送っている間に接続先が替わったら止める (別の ML-Studio に送り続けず, 結果を履歴にも残さないため)
            if (changedSince(start)) {
                stopBatch(ApiProblem.NoConnection)
                return
            }
            val prepared = try {
                prepare()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PrepareResult.Failed(PrepareFailure.Unreadable)
            }
            if (prepared is PrepareResult.Failed) {
                trouble = 0
                addItem(BatchItem(number, BatchOutcome.Rejected(prepared.failure), null))
                continue
            }
            val jpeg = (prepared as PrepareResult.Ready).jpeg
            if (changedSince(start)) {
                stopBatch(ApiProblem.NoConnection)
                return
            }
            var result = uploadSafely(start.connection, bundle, jpeg)
            // 429 は他の写真を処理中のこと. 少し待って 1 回だけ送り直し, それでも 429 なら止める
            // (送り直しも, 始めたときの接続のまま送る. 待っている間に替わっていたら送り直さずに止める)
            if (result is ApiResult.Failed && result.problem == ApiProblem.TooManyFailures) {
                updateBatch { it.copy(waitingRetry = true) }
                delay(busyRetryMillis)
                updateBatch { it.copy(waitingRetry = false) }
                if (changedSince(start)) {
                    stopBatch(ApiProblem.NoConnection)
                    return
                }
                result = uploadSafely(start.connection, bundle, jpeg)
            }
            if (changedSince(start)) {
                stopBatch(ApiProblem.NoConnection)
                return
            }
            when (result) {
                is ApiResult.Ok -> {
                    trouble = 0
                    val finishedAt = now()
                    val thumbnail = thumbnailOf(jpeg)
                    addItem(BatchItem(number, BatchOutcome.Done(result.value, finishedAt), thumbnail))
                    record(bundle, { thumbnail }, result.value, finishedAt, start)
                }
                is ApiResult.Failed -> {
                    val kind = batchFailureKind(result.problem)
                    if (kind == BatchFailureKind.Trouble) trouble++ else trouble = 0
                    val item = BatchItem(number, BatchOutcome.Failed(result.problem), thumbnailOf(jpeg))
                    if (kind == BatchFailureKind.Stop || trouble >= TROUBLE_LIMIT) {
                        // 止めた写真も, 理由つきで一覧に残す (送っていない写真との境目が分かるように)
                        updateBatch { it.copy(items = it.items + item, running = false, stoppedBy = result.problem) }
                        return
                    }
                    addItem(item)
                }
            }
        }
        updateBatch { it.copy(running = false) }
    }

    /**
     * 送り始めるときの接続先. 識別値を先に読み, 次に接続を読む (間に替わると, 識別値と接続がずれ,
     * 後の比べで替わったと分かって送らないため). 読めなければ接続は null (送れないので, そのまま失敗として扱われる).
     */
    private suspend fun readStart(identity: String? = null, useIdentity: Boolean = false): Start {
        val id = if (useIdentity) {
            identity
        } else {
            try {
                currentIdentity()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        val connection = try {
            currentConnection()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return Start(connection, id)
    }

    private suspend fun uploadSafely(start: Connection?, bundle: String, jpeg: ByteArray): ApiResult<PhotoPrediction> =
        try {
            upload(start, bundle, jpeg)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ApiResult.Failed(ApiProblem.Unreachable)
        }

    /** 写真を 1 枚も送らずに, または結果を捨てて止める. [problem] は止めた理由. */
    private fun stopBatch(problem: ApiProblem) = updateBatch { it.copy(running = false, stoppedBy = problem) }

    /** 前に送って失敗した写真を, 同じパッケージにもう一度送る. 送り直す写真が無いか, 送っている最中なら何もしない. */
    fun resend() {
        val target = pending ?: return
        if (!begin(PhotoSend.Sending)) return
        viewModelScope.launch { sendNow(target.bundle, target.jpeg, readStart(target.identity, useIdentity = true)) }
    }

    /** 写真を送れる形にできなかったことを伝える (カメラのアプリが無いときなど, 画面の側で分かった失敗). */
    fun reject(failure: PrepareFailure) {
        if (begin(PhotoSend.Rejected(failure))) pending = null
    }

    /** 状態を [next] に替える. 縮小している最中か送っている最中なら替えずに偽を返す. */
    private fun begin(next: PhotoSend): Boolean {
        if (_send.value.busy) return false
        _send.value = next
        return true
    }

    /** [jpeg] をパッケージ [bundle] に送り, 結果を状態に入れる. */
    private suspend fun sendNow(bundle: String, jpeg: ByteArray, start: Start) {
        pending = Pending(bundle, jpeg, start.identity)
        _send.value = PhotoSend.Sending
        if (changedSince(start)) {
            // 縮小している間などに接続先が替わった. 前の ML-Studio へも新しい方へも送らない
            pending = null
            _send.value = PhotoSend.Failed(ApiProblem.NoConnection)
            return
        }
        val result = try {
            upload(start.connection, bundle, jpeg)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 想定外の例外でもアプリをクラッシュさせず, ML-Studio に届かなかったとして表示する
            ApiResult.Failed(ApiProblem.Unreachable)
        }
        if (changedSince(start)) {
            // 送っている間に接続先が替わった. 結果は別の ML-Studio のものかもしれないので, 表示せず履歴にも残さない
            pending = null
            _send.value = PhotoSend.Failed(ApiProblem.NoConnection)
            return
        }
        when (result) {
            is ApiResult.Ok -> {
                pending = null
                // 画面に表示する時刻と履歴に残す時刻を同じ値にする
                val finishedAt = now()
                _send.value = PhotoSend.Done(result.value, finishedAt)
                record(bundle, { thumbnailOf(jpeg) }, result.value, finishedAt, start)
            }
            is ApiResult.Failed -> {
                // 送り直せない理由なら, 保持していても使えないので捨てる
                if (!canResend(result.problem)) pending = null
                _send.value = PhotoSend.Failed(result.problem)
            }
        }
    }

    companion object {
        /** ギャラリーで一度に選べる枚数の上限. 1 枚ずつ送って待つので, 終わりまでの時間が長くなりすぎない枚数にする. */
        const val MAX_PHOTOS = 10

        /** 429 (他の写真を処理中) のとき, 1 回だけ送り直すまで待つ時間. 数秒で空くことが多いため. */
        const val BUSY_RETRY_MILLIS = 5_000L

        /** ML-Studio の不調 (接続できない, タイムアウト, 内部の不具合) がこの回数続いたら, まとめて送るのを止める. */
        const val TROUBLE_LIMIT = 2

        /** 履歴に残す種類の数. ML-Studio が返す上位の数 (5) と同じ. */
        const val HISTORY_CLASSES = 5

        /** この ViewModel の作り方. コンテナから, 保存した接続先に問い合わせる層を取り出す. [problem] は問題の識別子. */
        fun factory(container: AppContainer, problem: String): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    PhotoViewModel(
                        loadBundles = { container.studioClient.fetchPhotoBundles(problem) },
                        upload = { connection, bundle, jpeg ->
                            if (connection == null) {
                                ApiResult.Failed(ApiProblem.NoConnection)
                            } else {
                                container.studioClient.uploadPhoto(connection, bundle, jpeg)
                            }
                        },
                        problemId = problem,
                        history = container.photoHistory,
                        currentConnection = { container.connectionStore.connection.first() },
                        currentIdentity = { container.connectionStore.identity() },
                    )
                }
            }
    }
}
