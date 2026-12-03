package io.github.victor_von_pooh.mlmobile.widget

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.RunningJobs
import io.github.victor_von_pooh.mlmobile.data.StudioClient
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.data.fetchRunningList
import io.github.victor_von_pooh.mlmobile.data.fetchTraining
import io.github.victor_von_pooh.mlmobile.ui.main.SelectedProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * ウィジェットの学習の状態を読んで保存し, 描き直させる.
 *
 * 呼ぶのは 5 か所. ウィジェット専用の定期の仕事 ([TrainingWidgetWorker]), 更新のボタン, クイック設定のタイル ([reloadForTile]),
 * アプリで問題を選んだとき ([onProblemSelected]), 接続先が変わったとき ([watchConnection]).
 * どの呼び出しも例外でアプリを落とさない (キャンセル以外の失敗は捨てて, 次の機会を待つ).
 *
 * @param scope アプリの寿命と同じ範囲. 画面から呼ばれる処理と, 接続先の監視を走らせる
 * @param isPlaced ウィジェットがホーム画面に置かれているか
 * @param redraw ウィジェットを描き直す
 * @param now 今の時刻 (エポックミリ秒). 単体テストで差し替える
 */
class TrainingWidgetUpdater(
    private val client: StudioClient,
    private val connectionStore: ConnectionStore,
    private val store: WidgetStore,
    private val scope: CoroutineScope,
    private val isPlaced: suspend () -> Boolean,
    private val redraw: suspend () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** 読むのを 1 つずつにするロック (更新ボタンの連打や, 続けて選び替えたときに通信を重ねないため). */
    private val loading = Mutex()

    /** ウィジェットがホーム画面に置かれているか. 調べられなければ false. */
    suspend fun hasWidget(): Boolean =
        try {
            isPlaced()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }

    /**
     * 学習の状態を再読み込みして保存し, ウィジェットを描き直す.
     * ウィジェットが 1 つも置かれていなければ何もしない (使っていない端末で通信を増やさないため).
     */
    suspend fun refresh() {
        safely {
            if (!isPlaced()) {
                // 置かれていない間も, 接続先が変わっていれば古い問題と状態を忘れる (後で置いたときに表示しないため)
                forgetStale()
                return@safely
            }
            load()
            redraw()
        }
    }

    /**
     * 学習の状態を読んで保存し, その状態を返す. 描き直しは呼ぶ側が行う.
     *
     * 接続先が無いか, 問題を選んだときと別のものに替わっていれば, 保存した問題を忘れる.
     * 読めなかったときは, 同じ問題の前の状態を残す ([mergeSnapshot]).
     * 読んでいる間に問題が選び替わったときは, 前の問題の状態を保存しない ([WidgetStore.saveSnapshot]).
     *
     * @return 保存した状態. 失敗したときは保存してある状態 (まだ無ければ null)
     */
    suspend fun load(): WidgetSnapshot? =
        try {
            loading.withLock { loadLocked() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            store.snapshot()
        }

    /**
     * クイック設定のタイルから要求された再読み込み. 学習の状態を読んで保存し, ウィジェットが置かれていれば描き直す
     * (タイルとウィジェットで違う状態を表示しないため). ウィジェットが無くても読む点が [refresh] と違う.
     *
     * 再読み込みは, アプリが動いている間続く処理 (アプリ全体の CoroutineScope である [scope]) として走らせ, 呼ぶ側は待つだけにする.
     * クイック設定をすぐ閉じて待つ側が取り消されても, 読んだ状態は最後まで保存するため (次に開いたときに使える).
     *
     * 前の再読み込みがまだ走っていれば, 新しく始めずにそれを返す. ML-Studio が止まっているときに,
     * クイック設定を開き直すたびに待ちの長い通信が溜まらないようにするため.
     *
     * @return 保存した状態. 失敗したときは保存してある状態 (まだ無ければ null)
     */
    @Synchronized
    fun reloadForTile(): Deferred<WidgetSnapshot?> {
        tileReload?.takeIf { it.isActive }?.let { return it }
        return scope.async {
            // load はキャンセル以外の例外を捨てる. 描き直しの失敗も捨て, scope に例外を残さない
            val snapshot = load()
            safely { if (isPlaced()) redraw() }
            snapshot
        }.also { tileReload = it }
    }

    /** 走っているタイルの再読み込み. [reloadForTile] の中だけで読み書きする. */
    private var tileReload: Deferred<WidgetSnapshot?>? = null

    /**
     * 接続先が本当に無いか, 問題を選んだときと別の宛先に替わっていれば, 保存した問題と状態を忘れる. 通信はしない.
     *
     * 接続先を読めないだけ (Keystore の一時の失敗) のときは忘れない. [ConnectionStore.connection] はそのときも
     * null を流すので, [ConnectionStore.hasUnreadableSaved] で「無い」と区別する (接続が戻ったときに問題を選び直させないため).
     */
    private suspend fun forgetStale() {
        val connection = connectionStore.connection.first()
        if (connection == null) {
            if (!connectionStore.hasUnreadableSaved()) store.clear()
            return
        }
        val key = connectionKeyOf(connection.url)
        val problem = store.problem()
        if (problem != null) {
            if (problem.connection != key) store.clear()
            return
        }
        // 問題を選んでいないときの実行中の 1 件は, 読んだときと別の接続先なら忘れる (前の ML-Studio の問題を表示しないため)
        val job = store.snapshot()?.state as? WidgetState.Job
        if (job?.jobId != null && job.connection != key) store.clearSnapshot()
    }

    private suspend fun loadLocked(): WidgetSnapshot? {
        val connection = connectionStore.connection.first()
        // 今は読めないだけの接続先 (一時の失敗) は, 通信も保存もせず, 保存してある状態をそのまま返す
        if (connection == null && connectionStore.hasUnreadableSaved()) return store.snapshot()
        forgetStale()
        val problem = store.problem()
        val result: ApiResult<List<TrainingJob>>? = problem?.let { client.fetchTraining(it.id) }
        // 問題を選んでいないときだけ, 全ての問題の実行中の学習を読む (選んでいれば不要な通信は増やさない)
        val key = connection?.let { connectionKeyOf(it.url) }
        val running = if (connection != null && problem == null) readRunning() else null
        val fresh = widgetStateOf(connection != null, problem, result, running, key)
        val previous = store.snapshot()
        val snapshot = if (problem == null) {
            mergeRunningSnapshot(previous, fresh, running, key, now())
        } else {
            mergeSnapshot(previous, fresh, now())
        }
        // 問題が選び替わるか, 読んでいる間に接続先が替わっていたら書かれない.
        // そのときは新しい再読み込みが走っているので, 保存してある状態を返す
        val stillCurrent: suspend () -> Boolean = {
            connectionStore.connection.first()?.let { connectionKeyOf(it.url) } == key
        }
        return if (store.saveSnapshot(snapshot, problem, stillCurrent)) snapshot else store.snapshot()
    }

    /**
     * 全ての問題の実行中の学習を, 新しい経路 1 回だけで読む.
     * 経路が無い ML-Studio (404) では, 問題の数だけ読む古い読み方に戻らず, 実行中が 0 件の扱いにする
     * (ウィジェットとタイルは間をおいて何度も読むので, 通信を増やさないため).
     */
    private suspend fun readRunning(): ApiResult<RunningJobs> {
        val result = client.fetchRunningList()
        return if (result is ApiResult.Failed && result.problem == ApiProblem.NotFound) ApiResult.Ok(RunningJobs(emptyList())) else result
    }

    /**
     * アプリで問題を選んだとき, 保存してウィジェットも再読み込みする. 選ぶ画面を待たせないよう, 別の範囲で走らせる.
     * 同じ問題 (名前も同じ) を選び直したときは何もしない.
     */
    fun onProblemSelected(problem: SelectedProblem) {
        scope.launch {
            safely {
                val connection = connectionStore.connection.first() ?: return@safely
                val remembered = WidgetProblem(problem.id, problem.name, connectionKeyOf(connection.url))
                if (store.problem() == remembered) return@safely
                store.saveProblem(remembered)
                refresh()
            }
        }
    }

    /**
     * 接続先の変わり (消した, 別の ML-Studio に替えた, トークンだけ替わった, 最初に読んだ) を監視し, 変わるたびに再読み込みして描き直す.
     * 監視に使うキーは宛先とトークンの両方から作る (値そのものは保存しない). 同じ宛先で QR コードをもう一度読み取っただけでも,
     * すぐ再読み込みできるため. 保存した問題を忘れる判断は宛先だけで行う ([forgetStale]).
     * 「接続先を削除」も設定の削除も切り替えも今使う件の宛先かトークンを変えるので, この監視が 1 か所で受ける.
     * 呼び出しはアプリの始まりに 1 度だけ.
     */
    fun watchConnection() {
        scope.launch {
            connectionStore.connection
                .map { it?.let { connection -> "${connection.url}\n${connection.token}".hashCode() } }
                .distinctUntilChanged()
                // DataStore の読み出しの失敗 (IOException, CorruptionException) でアプリを落とさない. 監視は止まるが, 他の経路は残る
                .catch { }
                .collect { refresh() }
        }
    }

    /** [block] を実行し, キャンセル以外の例外は捨てる (DataStore の読み書きや Glance の失敗でアプリを落とさないため). */
    private suspend fun safely(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 次の更新の機会に再読み込みする
        }
    }
}
