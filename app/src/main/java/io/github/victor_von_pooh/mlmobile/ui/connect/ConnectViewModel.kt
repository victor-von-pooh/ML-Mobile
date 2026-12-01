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

/** ML-Studio との接続の今の様子. */
sealed interface ConnectStatus {
    /** 覚えたつなぐ先を読んでいる (アプリを開いた直後). */
    data object Loading : ConnectStatus

    /** つなぐ先が無い. QR コードを読むのを待つ. */
    data object NoConnection : ConnectStatus

    /** ML-Studio に問い合わせている (接続コードの交換と, 名前と版の読み出し). */
    data object Checking : ConnectStatus

    /** つながった. [info] は ML-Studio の名前と版. */
    data class Connected(val info: StudioInfo) : ConnectStatus

    /** つながらなかった. [problem] は理由. */
    data class Failed(val problem: ConnectProblem) : ConnectStatus
}

/**
 * ML-Studio との接続の画面に出す物の全て.
 *
 * @property status 今の様子
 * @property url 今つなぐ先 (試している物か覚えた物). 無ければ null
 * @property hasSaved つなぐ先を覚えているか (「つなぐ先を削除」を出すか)
 * @property scanning カメラで QR コードを読んでいる途中か
 * @property forgetNotice 「つなぐ先を削除」で別の ML-Studio に替わったときの案内. 無ければ null
 * @property restored 今の様子が, アプリを開いたときに覚えたつなぐ先で問い合わせた物か
 *   (QR コードを読んだ後や「もう一度つなぐ」の後は偽)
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
 * 「つなぐ先を削除」で, 消した ML-Studio の代わりに別の ML-Studio につないだことの案内.
 * 名前が分からないときは宛先を入れる.
 */
data class ForgetNotice(val removed: String, val next: String)

/**
 * ML-Studio との接続の画面から, つながった後の画面へそのまま進むか.
 *
 * アプリを開いたとき ([autoOpen] が真) に覚えたつなぐ先でつながったときだけ進む. QR コードを読んで
 * つながったときは進まず, 「つながりました」と ML-Studio の名前を見せてから「問題を見る」で進ませる
 * (読んだ ML-Studio が思った ML-Studio かを確かめられるようにするため).
 */
fun shouldOpenMain(state: ConnectUiState, autoOpen: Boolean): Boolean =
    autoOpen && state.restored && state.status is ConnectStatus.Connected

/**
 * ML-Studio との接続の画面の動き.
 *
 * ViewModel は画面の回転で Activity が作り直されても残るので, 問い合わせの途中の結果や
 * 今の様子をここに持つ. 画面 (Compose) は [state] を読んで描くだけにする.
 *
 * @param store つなぐ先の保存
 * @param api ML-Studio のスマホ用の API
 * @param ioDispatcher 名前の読み出しを動かす糸 (単体テストでは, テストの時間に従う物に替える)
 * @param deviceName 接続コードの交換で伝えるスマホの名前を読む関数 (読めなければ null. 名前は任意)
 */
class ConnectViewModel(
    private val store: ConnectionStore,
    private val api: StudioApi,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val deviceName: () -> String? = { null },
) : ViewModel() {
    // 書けるのはこの型の中だけ (MutableStateFlow). 外には読むだけの形 (StateFlow) で見せる
    private val _state = MutableStateFlow(ConnectUiState())
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()

    /**
     * 最後に試した, トークンを持つつなぐ先. 「もう一度つなぐ」で使う.
     * 接続コードを交換できた後に `GET /info` で失敗したときも, ここに受け取ったトークンが入る.
     */
    private var tried: Connection? = null

    /**
     * まだ使っていない接続コード. 交換の要求を送る前に失敗したとき (つながらないなど), 「もう一度つなぐ」で
     * 同じ接続コードの交換からやり直すのに使う. 交換できたら消す (接続コードは 1 回で使えなくなるため).
     * 送った後に切れたときは [ConnectProblem.PairInterrupted] になり, 「もう一度つなぐ」を出さない.
     */
    private var triedLink: PairingLink? = null

    /** 今の問い合わせ. 新しく問い合わせるときに古い方を止める. */
    private var checkJob: Job? = null

    init {
        // viewModelScope のコルーチンは ViewModel が要らなくなると (画面を閉じると) 自動で止まる
        viewModelScope.launch {
            // 覚えているかは保存が変わるたびに流れてくるので, 読み続けて画面に写す
            store.connection.collect { saved ->
                _state.update { it.copy(hasSaved = saved != null) }
            }
        }
        viewModelScope.launch {
            // アプリを開いたら, 覚えたつなぐ先に 1 度だけつなぐ
            val saved = store.connection.first()
            if (saved == null) {
                // 覚えたトークンを読めなくて消したなら, 何も無いと出さず, QR コードを読み直す案内を出す
                val status = if (store.wasDiscarded()) {
                    ConnectStatus.Failed(ConnectProblem.SavedTokenUnreadable)
                } else if (store.hasUnreadableSaved()) {
                    // 覚えたままだが一時の不具合で今は読めない. 何も覚えていないのとは別の案内を出す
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

    /** カメラで QR コードを読み始める. */
    fun startScan() {
        _state.update { it.copy(scanning = true) }
    }

    /** QR コードを読むのをやめる. */
    fun cancelScan() {
        _state.update { it.copy(scanning = false) }
    }

    /** カメラが QR コードを読んだ. [text] は中身の文字. */
    fun onScanned(text: String) {
        _state.update { it.copy(scanning = false) }
        when (val result = ConnectLink.parse(text)) {
            // 中身が合わなければ ML-Studio に問い合わせず, 覚えたつなぐ先もそのままにする
            is LinkResult.Failed -> {
                checkJob?.cancel()
                _state.update { it.copy(status = ConnectStatus.Failed(result.problem)) }
            }
            is LinkResult.Ok -> pair(result.link)
        }
    }

    /** 最後に試したつなぐ先に, もう一度つなぐ. トークンを持っていればそれで, まだなら接続コードの交換から. */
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
     * 今のつなぐ先を消す. ほかに覚えた ML-Studio があれば, 読める先頭の 1 件に替えてつなぎ,
     * 替えたことを [ConnectUiState.forgetNotice] に出す (覚えた物が使えないまま残らないようにするため).
     * 替える間は「覚えた接続を読んでいます」を出し, 一瞬だけ何も無いように見せない.
     */
    fun forget() {
        checkJob?.cancel()
        tried = null
        triedLink = null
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
                        _state.update {
                            it.copy(forgetNotice = ForgetNotice(result.removed.name ?: result.removed.url, result.next.name ?: result.next.url))
                        }
                        connectSaved(saved)
                    }
                }
                else -> _state.update { it.copy(status = ConnectStatus.NoConnection) }
            }
        }
    }

    /**
     * 覚えたつなぐ先 [saved] につなぐ. 形が合わなければ, つながずに覚えた物を消す
     * (覚えた値がどこかで書き換わっていても, ts.net の外にトークンを送らないため).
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
     * QR コードから読んだ [link] の接続コードをトークンと交換し, 交換できたらそのトークンでつなぐ.
     *
     * 交換に失敗したときは何も覚えない (覚えるのは [fetchAndSave] でつながったときだけ).
     */
    private fun pair(link: PairingLink) {
        tried = null
        triedLink = link
        checkJob?.cancel()
        _state.update { it.copy(status = ConnectStatus.Checking, url = link.url, restored = false, forgetNotice = null) }
        checkJob = viewModelScope.launch {
            // 覚えられる件数に届いているときは, 使い捨ての接続コードを交換する前に断る
            if (!store.canSave(link.url)) {
                triedLink = null
                _state.update { it.copy(status = ConnectStatus.Failed(ConnectProblem.StudioLimit)) }
                return@launch
            }
            // 名前の読み出しは端末の設定を引くので, 画面を動かす main のスレッドから外す
            val name = withContext(ioDispatcher) { deviceName() }
            when (val result = api.pair(link, name)) {
                is PairResult.Ok -> {
                    // 接続コードはもう使えないので, この後の「もう一度つなぐ」は受け取ったトークンで試す
                    triedLink = null
                    tried = result.connection
                    fetchAndSave(result.connection)
                }
                is PairResult.Failed -> {
                    // 試し直しても変わらない失敗 (送った後に切れた, 接続コードが使えないなど) では,
                    // 接続コードを手放す (「もう一度つなぐ」で使い済みかもしれない接続コードを送り直さないため)
                    if (!canRetry(result.problem)) triedLink = null
                    _state.update { it.copy(status = ConnectStatus.Failed(result.problem)) }
                }
            }
        }
    }

    /**
     * トークンを持つ [connection] の ML-Studio に問い合わせる. つながったら覚える.
     *
     * 名前を `check` にしないのは, Kotlin の標準の関数 `check` (条件を確かめる物) と紛れるため.
     *
     * @param restored アプリを開いたときに覚えたつなぐ先で問い合わせるか
     */
    private fun connect(connection: Connection, restored: Boolean = false) {
        tried = connection
        triedLink = null
        checkJob?.cancel()
        _state.update { it.copy(status = ConnectStatus.Checking, url = connection.url, restored = restored) }
        checkJob = viewModelScope.launch { fetchAndSave(connection) }
    }

    /**
     * [connection] で `GET /info` を読み, つながったら覚えて様子を「つながった」にする.
     *
     * つながったときだけ覚えるのは, 誤ったトークンや合わない版の ML-Studio を次の起動で使わないため.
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
                // 暗号にできなければ覚えられない. 覚えないままつながったことにはしない (次の起動で切れるため)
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
         * (作った物を回転の後も渡し直してもらうため). 引数のある ViewModel は作り方をこの形で渡す.
         *
         * 作り方は [AppContainer] を 1 つ受け取り, 要る物を中から取り出す. ViewModel そのものは
         * 要る物だけを引数に取る (単体テストで箱を作らずに, 記憶の中だけの保存などを渡せるようにするため).
         */
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    ConnectViewModel(
                        container.connectionStore,
                        container.studioApi,
                        deviceName = container.deviceNameReader::read,
                    )
                }
            }
    }
}
