package io.github.victor_von_pooh.mlmobile.ui.connect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ConnectLink
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.InfoResult
import io.github.victor_von_pooh.mlmobile.data.LinkResult
import io.github.victor_von_pooh.mlmobile.data.PairResult
import io.github.victor_von_pooh.mlmobile.data.PairingLink
import io.github.victor_von_pooh.mlmobile.data.StudioApi
import io.github.victor_von_pooh.mlmobile.data.StudioInfo
import io.github.victor_von_pooh.mlmobile.data.RemoveResult
import io.github.victor_von_pooh.mlmobile.data.TokenCipherException
import io.github.victor_von_pooh.mlmobile.data.TooManyStudiosException
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** ML-Studio との接続の今の状態. */
sealed interface ConnectStatus {
    /** 保存した接続先を読んでいる (アプリを開いた直後). */
    data object Loading : ConnectStatus

    /** 接続先が無い. QR コードを読み取るのを待つ. */
    data object NoConnection : ConnectStatus

    /** ML-Studio に問い合わせている (接続コードの交換と, 名前とバージョンの読み出し). */
    data object Checking : ConnectStatus

    /** 接続できた. [info] は ML-Studio の名前とバージョン. */
    data class Connected(val info: StudioInfo) : ConnectStatus

    /** 接続できなかった. [problem] は理由. */
    data class Failed(val problem: ConnectProblem) : ConnectStatus
}

/**
 * ML-Studio との接続の画面に表示する項目の全て.
 *
 * @property status 今の状態
 * @property url 今の接続先 (試しているものか保存したもの). 無ければ null
 * @property hasSaved 接続先を保存しているか (「接続先を削除」を表示するか)
 * @property scanning カメラで QR コードを読み取っている途中か
 * @property forgetNotice 「接続先を削除」で別の ML-Studio に替わったときの案内. 無ければ null
 * @property restored 今の状態が, アプリを開いたときに保存した接続先で問い合わせた結果か
 *   (QR コードを読み取った後や「もう一度接続する」の後は偽)
 */
data class ConnectUiState(
    val status: ConnectStatus = ConnectStatus.Loading,
    val url: String? = null,
    val hasSaved: Boolean = false,
    val scanning: Boolean = false,
    val restored: Boolean = false,
    val forgetNotice: ForgetNotice? = null,
)

/**
 * 「接続先を削除」で, 削除した ML-Studio の代わりに別の ML-Studio に接続したことの案内.
 * 名前が分からないときは宛先を使う.
 */
data class ForgetNotice(val removed: String, val next: String)

/**
 * ML-Studio との接続の画面から, 接続した後の画面へそのまま進むか.
 *
 * アプリを開いたとき ([autoOpen] が真) に保存した接続先で接続できたときだけ進む. QR コードを読み取って
 * 接続できたときは進まず, 「接続しました」と ML-Studio の名前を表示してから「問題を見る」で進ませる
 * (接続した先が目的の ML-Studio かを確認できるようにするため).
 */
fun shouldOpenMain(state: ConnectUiState, autoOpen: Boolean): Boolean =
    autoOpen && state.restored && state.status is ConnectStatus.Connected

/**
 * ML-Studio との接続の画面の動き.
 *
 * ViewModel は画面の回転で Activity が作り直されても残るので, 問い合わせの途中の結果や
 * 今の状態をここに保持する. 画面 (Compose) は [state] を読んで描くだけにする.
 *
 * @param store 接続先の保存
 * @param api ML-Studio のスマホ用の API
 * @param ioDispatcher 名前の読み出しを実行するディスパッチャー (単体テストでは, テストの時間に従うものに替える)
 * @param deviceName 接続コードの交換で伝えるスマホの名前を読む関数 (読めなければ null. 名前は任意)
 */
class ConnectViewModel(
    private val store: ConnectionStore,
    private val api: StudioApi,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val notices: ForgetNotices = ForgetNotices(),
    private val deviceName: () -> String? = { null },
) : ViewModel() {
    // 書けるのはこの型の中だけ (MutableStateFlow). 外には読むだけの形 (StateFlow) で見せる
    private val _state = MutableStateFlow(ConnectUiState())
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()

    /**
     * 最後に試した, トークンを持つ接続先. 「もう一度接続する」で使う.
     * 接続コードを交換できた後に `GET /info` で失敗したときも, ここに受け取ったトークンが入る.
     */
    private var tried: Connection? = null

    /**
     * まだ使っていない接続コード. 交換の要求を送る前に失敗したとき (接続できないなど), 「もう一度接続する」で
     * 同じ接続コードの交換からやり直すのに使う. 交換できたら消す (接続コードは 1 回で使えなくなるため).
     * 送った後に接続が切れたときは [ConnectProblem.PairInterrupted] になり, 「もう一度接続する」を表示しない.
     */
    private var triedLink: PairingLink? = null

    /** 今の問い合わせ. 新しく問い合わせるときに古い方を止める. */
    private var checkJob: Job? = null

    init {
        // viewModelScope のコルーチンは ViewModel が不要になると (画面を閉じると) 自動で止まる
        viewModelScope.launch {
            // 保存しているかは保存が変わるたびに流れてくるので, 読み続けて画面に反映する
            store.connection.collect { saved ->
                _state.update { it.copy(hasSaved = saved != null) }
            }
        }
        viewModelScope.launch {
            // アプリを開いたら, 保存した接続先に 1 度だけ接続する
            val saved = store.connection.first()
            if (saved == null) {
                // 保存したトークンを読めなくて消したなら, 何も無いと表示せず, QR コードをもう一度読み取る案内を表示する
                val status = if (store.wasDiscarded()) {
                    ConnectStatus.Failed(ConnectProblem.SavedTokenUnreadable)
                } else if (store.hasUnreadableSaved()) {
                    // 保存したままだが一時的な不具合で今は読めない. 何も保存していないのとは別の案内を表示する
                    ConnectStatus.Failed(ConnectProblem.SavedTokenTemporarilyUnreadable)
                } else {
                    ConnectStatus.NoConnection
                }
                _state.update { it.copy(status = status) }
            } else {
                connectSaved(saved)
            }
        }
    }

    /** カメラで QR コードを読み取り始める. */
    fun startScan() {
        _state.update { it.copy(scanning = true) }
    }

    /** QR コードを読み取るのをやめる. */
    fun cancelScan() {
        _state.update { it.copy(scanning = false) }
    }

    /** カメラが QR コードを読み取った. [text] は中身の文字. */
    fun onScanned(text: String) {
        _state.update { it.copy(scanning = false) }
        when (val result = ConnectLink.parse(text)) {
            // 中身が合わなければ ML-Studio に問い合わせず, 保存した接続先もそのままにする
            is LinkResult.Failed -> {
                checkJob?.cancel()
                _state.update { it.copy(status = ConnectStatus.Failed(result.problem)) }
            }
            is LinkResult.Ok -> pair(result.link)
        }
    }

    /** 最後に試した接続先に, もう一度接続する. トークンを持っていればそれで, まだなら接続コードの交換から. */
    fun retry() {
        // tried と triedLink は var なので, 読んだ値をいったん val に入れてから使う
        // (val に入れると, null でないと調べた後に別の値に変わらないとコンパイラが分かるため)
        val connection = tried
        val link = triedLink
        if (connection != null) {
            connect(connection)
        } else if (link != null) {
            pair(link)
        }
    }

    /**
     * 今の接続先を削除する. ほかに保存した ML-Studio があれば, 読める先頭の 1 件に替えて接続し,
     * 替えたことを [ConnectUiState.forgetNotice] に入れる (保存したデータが使えないまま残らないようにするため).
     * 替える間は「保存した接続先を読み込んでいます…」を表示し, 一瞬だけ何も無いように見せない.
     */
    fun forget() {
        checkJob?.cancel()
        tried = null
        triedLink = null
        notices.clear()
        _state.update { it.copy(status = ConnectStatus.Loading, url = null, forgetNotice = null) }
        checkJob = viewModelScope.launch {
            val active = store.studios.first().firstOrNull { it.active }
            val result = if (active == null) {
                store.clear()
                RemoveResult.Removed
            } else {
                store.remove(active.url)
            }
            when (result) {
                is RemoveResult.SwitchedToOther -> {
                    val saved = store.connection.first()
                    if (saved == null) {
                        _state.update { it.copy(status = ConnectStatus.NoConnection) }
                    } else {
                        val notice = ForgetNotice(result.removed.name ?: result.removed.url, result.next.name ?: result.next.url)
                        // 接続できて画面が移った後も読めるよう, 置き場にも置く
                        notices.post(notice)
                        _state.update { it.copy(forgetNotice = notice) }
                        connectSaved(saved)
                    }
                }
                else -> _state.update { it.copy(status = ConnectStatus.NoConnection) }
            }
        }
    }

    /**
     * 保存した接続先 [saved] に接続する. 形式が合わなければ, 接続せずに保存したデータを消す
     * (保存した値がどこかで書き換わっていても, ts.net の外にトークンを送らないため).
     */
    private suspend fun connectSaved(saved: Connection) {
        val problem = ConnectLink.problemOf(saved)
        if (problem == null) {
            connect(saved, restored = true)
        } else {
            store.clear()
            _state.update { it.copy(status = ConnectStatus.Failed(problem)) }
        }
    }

    /**
     * QR コードから読んだ [link] の接続コードをトークンと交換し, 交換できたらそのトークンで接続する.
     *
     * 交換に失敗したときは何も保存しない (保存するのは [fetchAndSave] で接続できたときだけ).
     */
    private fun pair(link: PairingLink) {
        tried = null
        triedLink = link
        checkJob?.cancel()
        notices.clear()
        _state.update { it.copy(status = ConnectStatus.Checking, url = link.url, restored = false, forgetNotice = null) }
        checkJob = viewModelScope.launch {
            // 保存できる件数に届いているときは, 使い捨ての接続コードを交換する前に断る
            if (!store.canSave(link.url)) {
                triedLink = null
                _state.update { it.copy(status = ConnectStatus.Failed(ConnectProblem.StudioLimit)) }
                return@launch
            }
            // 名前の読み出しは端末の設定を取得するので, 画面を動かす main のスレッドから外す
            val name = withContext(ioDispatcher) { deviceName() }
            when (val result = api.pair(link, name)) {
                is PairResult.Ok -> {
                    // 接続コードはもう使えないので, この後の「もう一度接続する」は受け取ったトークンで試す
                    triedLink = null
                    tried = result.connection
                    fetchAndSave(result.connection)
                }
                is PairResult.Failed -> {
                    // 試し直しても変わらない失敗 (送った後に接続が切れた, 接続コードが使えないなど) では,
                    // 接続コードを手放す (「もう一度接続する」で使い済みかもしれない接続コードを送り直さないため)
                    if (!canRetry(result.problem)) triedLink = null
                    _state.update { it.copy(status = ConnectStatus.Failed(result.problem)) }
                }
            }
        }
    }

    /**
     * トークンを持つ [connection] の ML-Studio に問い合わせる. 接続できたら保存する.
     *
     * 名前を `check` にしないのは, Kotlin の標準の関数 `check` (条件を確認する関数) と紛れるため.
     *
     * @param restored アプリを開いたときに保存した接続先で問い合わせるか
     */
    private fun connect(connection: Connection, restored: Boolean = false) {
        tried = connection
        triedLink = null
        checkJob?.cancel()
        _state.update { it.copy(status = ConnectStatus.Checking, url = connection.url, restored = restored) }
        checkJob = viewModelScope.launch { fetchAndSave(connection) }
    }

    /**
     * [connection] で `GET /info` を読み, 接続できたら保存して状態を「接続できた」にする.
     *
     * 接続できたときだけ保存するのは, 誤ったトークンや合わないバージョンの ML-Studio を次の起動で使わないため.
     * `suspend` なので, [pair] と [connect] が始めたコルーチンの中から呼ぶ.
     */
    private suspend fun fetchAndSave(connection: Connection) {
        val status = when (val result = api.fetchInfo(connection)) {
            is InfoResult.Ok -> try {
                store.save(connection, result.info.name)
                ConnectStatus.Connected(result.info)
            } catch (_: TooManyStudiosException) {
                ConnectStatus.Failed(ConnectProblem.StudioLimit)
            } catch (_: TokenCipherException) {
                // 暗号化できなければ保存できない. 保存しないまま接続できたことにはしない (次の起動で接続が切れるため)
                ConnectStatus.Failed(ConnectProblem.CannotSaveToken)
            }
            is InfoResult.Failed -> ConnectStatus.Failed(result.problem)
        }
        _state.update { it.copy(status = status) }
    }

    companion object {
        /**
         * この ViewModel の作り方.
         *
         * ViewModel は画面が自分で `ConnectViewModel(...)` と作らず, Android に作らせる
         * (作ったインスタンスを回転の後も渡し直してもらうため). 引数のある ViewModel は作り方をこの形で渡す.
         *
         * 作り方は [AppContainer] を 1 つ受け取り, 必要な依存を中から取り出す. ViewModel そのものは
         * 必要な依存だけを引数に取る (単体テストでコンテナを作らずに, メモリ上だけの保存などを渡せるようにするため).
         */
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    ConnectViewModel(
                        container.connectionStore,
                        container.studioApi,
                        deviceName = container.deviceNameReader::read,
                        notices = container.forgetNotices,
                    )
                }
            }
    }
}
