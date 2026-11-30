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
import io.github.victor_von_pooh.mlmobile.data.StudioApi
import io.github.victor_von_pooh.mlmobile.data.StudioInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 殻との接続の今の様子. */
sealed interface ConnectStatus {
    /** 覚えたつなぐ先を読んでいる (アプリを開いた直後). */
    data object Loading : ConnectStatus

    /** つなぐ先が無い. QR コードを読むのを待つ. */
    data object NoConnection : ConnectStatus

    /** 殻に問い合わせている. */
    data object Checking : ConnectStatus

    /** つながった. [info] は殻の名前と版. */
    data class Connected(val info: StudioInfo) : ConnectStatus

    /** つながらなかった. [problem] は理由. */
    data class Failed(val problem: ConnectProblem) : ConnectStatus
}

/**
 * 殻との接続の画面に出す物の全て.
 *
 * @property status 今の様子
 * @property url 今つなぐ先 (試している物か覚えた物). 無ければ null
 * @property hasSaved つなぐ先を覚えているか (「つなぐ先を消す」を出すか)
 * @property scanning カメラで QR コードを読んでいる途中か
 * @property restored 今の様子が, アプリを開いたときに覚えたつなぐ先で問い合わせた物か
 *   (QR コードを読んだ後や「もう一度つなぐ」の後は偽)
 */
data class ConnectUiState(
    val status: ConnectStatus = ConnectStatus.Loading,
    val url: String? = null,
    val hasSaved: Boolean = false,
    val scanning: Boolean = false,
    val restored: Boolean = false,
)

/**
 * 殻との接続の画面から, つながった後の画面へそのまま進むか.
 *
 * アプリを開いたとき ([autoOpen] が真) に覚えたつなぐ先でつながったときだけ進む. QR コードを読んで
 * つながったときは進まず, 「つながりました」と殻の名前を見せてから「問題を見る」で進ませる
 * (読んだ殻が思った殻かを確かめられるようにするため).
 */
fun shouldOpenMain(state: ConnectUiState, autoOpen: Boolean): Boolean =
    autoOpen && state.restored && state.status is ConnectStatus.Connected

/**
 * 殻との接続の画面の動き.
 *
 * ViewModel は画面の回転で Activity が作り直されても残るので, 問い合わせの途中の結果や
 * 今の様子をここに持つ. 画面 (Compose) は [state] を読んで描くだけにする.
 *
 * @param store つなぐ先の保存
 * @param api 殻のスマホ用の API
 */
class ConnectViewModel(
    private val store: ConnectionStore,
    private val api: StudioApi,
) : ViewModel() {
    // 書けるのはこの型の中だけ (MutableStateFlow). 外には読むだけの形 (StateFlow) で見せる
    private val _state = MutableStateFlow(ConnectUiState())
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()

    /** 最後に試したつなぐ先. 「もう一度つなぐ」で使う. */
    private var tried: Connection? = null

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
                _state.update { it.copy(status = ConnectStatus.NoConnection) }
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
            // 中身が合わなければ殻に問い合わせず, 覚えたつなぐ先もそのままにする
            is LinkResult.Failed -> {
                checkJob?.cancel()
                _state.update { it.copy(status = ConnectStatus.Failed(result.problem)) }
            }
            is LinkResult.Ok -> connect(result.connection)
        }
    }

    /** 最後に試したつなぐ先に, もう一度つなぐ. */
    fun retry() {
        tried?.let { connect(it) }
    }

    /** 覚えたつなぐ先を消す. */
    fun forget() {
        checkJob?.cancel()
        tried = null
        _state.update { it.copy(status = ConnectStatus.NoConnection, url = null) }
        viewModelScope.launch { store.clear() }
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
     * [connection] の殻に問い合わせる. つながったら覚える.
     *
     * 名前を `check` にしないのは, Kotlin の標準の関数 `check` (条件を確かめる物) と紛れるため.
     *
     * つながったときだけ覚えるのは, 誤ったトークンや合わない版の殻を次の起動で使わないため.
     *
     * @param restored アプリを開いたときに覚えたつなぐ先で問い合わせるか
     */
    private fun connect(connection: Connection, restored: Boolean = false) {
        tried = connection
        checkJob?.cancel()
        _state.update { it.copy(status = ConnectStatus.Checking, url = connection.url, restored = restored) }
        checkJob = viewModelScope.launch {
            val status = when (val result = api.fetchInfo(connection)) {
                is InfoResult.Ok -> {
                    store.save(connection)
                    ConnectStatus.Connected(result.info)
                }
                is InfoResult.Failed -> ConnectStatus.Failed(result.problem)
            }
            _state.update { it.copy(status = status) }
        }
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
                initializer { ConnectViewModel(container.connectionStore, container.studioApi) }
            }
    }
}
