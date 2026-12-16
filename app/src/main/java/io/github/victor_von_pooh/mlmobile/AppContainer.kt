package io.github.victor_von_pooh.mlmobile

import android.app.Application
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.ScreenNamesStore
import io.github.victor_von_pooh.mlmobile.data.fetchScreenNames
import io.github.victor_von_pooh.mlmobile.data.KeystoreTokenCipher
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryStore
import io.github.victor_von_pooh.mlmobile.data.SettingsStore
import io.github.victor_von_pooh.mlmobile.data.SnapshotSlot
import io.github.victor_von_pooh.mlmobile.data.SnapshotStore
import io.github.victor_von_pooh.mlmobile.data.onlyWhile
import io.github.victor_von_pooh.mlmobile.data.StudioApi
import io.github.victor_von_pooh.mlmobile.data.StudioClient
import io.github.victor_von_pooh.mlmobile.data.StudioStatus
import io.github.victor_von_pooh.mlmobile.data.connectionDataStore
import io.github.victor_von_pooh.mlmobile.data.settingsDataStore
import io.github.victor_von_pooh.mlmobile.notification.TrainingEventsScheduler
import io.github.victor_von_pooh.mlmobile.notification.WorkTrainingEventsScheduler
import io.github.victor_von_pooh.mlmobile.notification.TrainingNotifier
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests
import io.github.victor_von_pooh.mlmobile.shortcut.ShortcutRequests
import io.github.victor_von_pooh.mlmobile.ui.connect.DeviceNameReader
import io.github.victor_von_pooh.mlmobile.ui.connect.ForgetNotices
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoCapture
import io.github.victor_von_pooh.mlmobile.widget.TrainingWidget
import io.github.victor_von_pooh.mlmobile.widget.TrainingWidgetScheduler
import io.github.victor_von_pooh.mlmobile.widget.TrainingWidgetUpdater
import io.github.victor_von_pooh.mlmobile.widget.WidgetStore
import io.github.victor_von_pooh.mlmobile.widget.widgetDataStore
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CancellationException
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer

/**
 * アプリ全体で 1 つずつ使うもの (通信の層と保存) をまとめるコンテナ.
 *
 * DI のライブラリの代わりに, このコンテナを手で作り, 画面には引数で渡す.
 * 画面の ViewModel の作り方 (factory) はこのコンテナを 1 つ受け取り, 必要なものを中から取り出す
 * (使うものが増えても, factory と呼ぶ側の引数を増やさずに済むようにするため).
 * コンテナは [MLMobileApplication] が持つので, 画面の回転で Activity が作り直されても作り直されない.
 *
 * @param engine 通信の下の層. 既定は [defaultEngine]. 本物の ML-Studio に接続する E2E のテスト (androidTest の
 *   `StudioE2ETest`) だけが, 名前解決の仕方を替えたものを渡す
 */
class AppContainer(context: Context, engine: HttpClientEngine = defaultEngine()) {
    /** ML-Studio のスマホ用の API. 下の層は [engine] (既定は OkHttp). */
    val studioApi = StudioApi(engine)

    /**
     * 写真の推論の履歴 (結果と縮小画像). アプリの内部の保存場所 (`filesDir`) に置き, 他のアプリからは読めない.
     * 接続先を消したときと替えたときは [connectionStore] が消す.
     */
    val photoHistory = PhotoHistoryStore(File(context.filesDir, "photo-history"))

    /**
     * 最後に読めた一覧 (問題, ジョブ, 結果) のキャッシュ. アプリの内部の保存場所 (`filesDir`) に置き, バックアップの規則で
     * クラウドにも新しい端末にも写らない. 接続先を消したときと替えたときは [connectionStore] が消す.
     */
    val snapshotStore = SnapshotStore(File(context.filesDir, "snapshots"))

    /**
     * ML-Studio の今の様子 (接続の状態). 接続した後の画面の上の帯が全てのタブで読む.
     * 接続先を消したとき, 替えたとき, 保存し直したときに [connectionStore] が戻すので, それより前に作る.
     */
    val studioStatus = StudioStatus()

    /**
     * 画面に出す名前の表 (ML-Studio の `GET /names`). 接続した後に 1 回読み, 接続し直したときに読み直す.
     * 接続先を消したとき, 替えたときは [connectionStore] が消す. 最後に読めた表はアプリの内部の保存場所に書く
     * (ウィジェット, タイル, 通知が通信せずに使うため).
     */
    val screenNames = ScreenNamesStore(File(context.filesDir, "screen-names.json"))

    /**
     * 接続先 (宛先とトークン) の保存. トークンは Android Keystore の鍵で暗号にして書く.
     * 接続先が消えるか替わるときは, 別の ML-Studio の問題の履歴が残らないよう, 写真の履歴と一覧のキャッシュも消す.
     */
    val connectionStore = ConnectionStore(
        context.connectionDataStore,
        KeystoreTokenCipher(),
        onForget = {
            // 前の ML-Studio の接続の状態は, 切り替えた先で表示しない
            studioStatus.reset()
            // 前の ML-Studio のために保持した要求は, 切り替えた先で効かせない
            trainingOpenRequests.clear()
            shortcutRequests.clear()
            try {
                screenNames.clear()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 名前の表を消せなくても, 接続先を消す流れは止めない (次の接続先で読み直す)
            }
            try {
                photoHistory.clearAll()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 履歴を消せなくても, 接続先を消す流れは止めない
            }
            try {
                snapshotStore.clearAll()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // キャッシュを消せなくても, 接続先を消す流れは止めない (キャッシュは接続先ごとに分けてあるので, 別の ML-Studio には表示されない)
            }
        },
        // 同じ ML-Studio に QR コードを読み取り直したとき (トークンだけ替わる) も, 前のトークンの接続の状態を表示しない
        onSaved = { studioStatus.reset() },
    )

    /** 接続コードの交換で伝えるスマホの名前を読むもの. */
    val deviceNameReader = DeviceNameReader.create(context.contentResolver)

    /** 保存した接続先の ML-Studio に問い合わせる層. 接続した後の画面が使う. 問い合わせの結果は [studioStatus] に記録する. */
    val studioClient = StudioClient(connectionStore, studioApi, studioStatus)

    /**
     * 一覧のキャッシュのスロットを作る処理を返す. 画面の ViewModel が [io.github.victor_von_pooh.mlmobile.ui.common.Loader] に渡す.
     * 呼ぶと, そのときに保存している接続先のキャッシュのスロットを作る (接続先が無ければ null). スロットは, 接続先が替わった後は書かず読まない.
     *
     * @param name キャッシュの名前 ([SnapshotStore] の名前)
     * @param item 一覧の 1 件の型の serializer
     */
    fun <T> snapshotAccess(name: String, item: KSerializer<T>): suspend () -> SnapshotSlot<List<T>>? {
        val serializer = ListSerializer(item)
        return {
            connectionStore.connection.first()?.let { connection ->
                // 読み込みの本体 (StudioClient) は接続を別に読むので, 間に接続を切り替えると新しい ML-Studio の応答が
                // 古い置き場に入りうる. 書く前と読む前に, 接続先がまだ同じかを見て, 替わっていたら何もしない
                snapshotStore.slot(connection.url, name, serializer)
                    .onlyWhile { connectionStore.connection.first()?.url == connection.url }
            }
        }
    }

    /** 設定 (学習の終わりの通知の有無と確認の間隔) の保存. */
    val settingsStore = SettingsStore(context.settingsDataStore)

    /** 学習の終わりの確認の仕事の登録の入口. */
    val eventsScheduler: TrainingEventsScheduler = WorkTrainingEventsScheduler(context)

    /** 設定の画面に表示するアプリのバージョン (`versionName`). 読めなければ null. */
    val versionName: String? = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull()

    /** 通知をタップして開いたときの「この問題の学習を見せる」要求の置き場. [MainActivity] が渡し, 接続した後の画面が受ける. */
    val trainingOpenRequests = TrainingOpenRequests()

    /** 今使う接続先を削除して別の ML-Studio に替わったときの案内の置き場. 接続の画面と設定が置き, 接続した後の画面が読む. */
    val forgetNotices = ForgetNotices()

    /** アプリのアイコンを長押ししたショートカットの「このタブを開く」要求の置き場. 流れは [trainingOpenRequests] と同じ. */
    val shortcutRequests = ShortcutRequests()

    /** ホーム画面のウィジェットが描く値 (選んだ問題と最後に読んだ学習の状態) の保存. */
    val widgetStore = WidgetStore(context.widgetDataStore)

    /**
     * ウィジェットの学習の状態を再読み込みして描き直すもの. ウィジェット専用の定期の仕事, ウィジェットの更新のボタン,
     * アプリで問題を選んだとき, 接続先が変わったときが呼ぶ. 範囲 (scope) はアプリの寿命と同じで, 1 つの失敗が他に響かないよう SupervisorJob にする.
     */
    val widgetUpdater = TrainingWidgetUpdater(
        client = studioClient,
        connectionStore = connectionStore,
        store = widgetStore,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        isPlaced = { GlanceAppWidgetManager(context).getGlanceIds(TrainingWidget::class.java).isNotEmpty() },
        redraw = { TrainingWidget().updateAll(context) },
    ).also { it.watchConnection() }

    init {
        // 接続先が替わるたびに名前の表を読む. 範囲はアプリの寿命と同じ
        screenNames.watch(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            keys = connectionStore.connection.map { it?.let { connection -> "${connection.url}\n${connection.token}".hashCode() } },
            state = studioStatus.connection,
            fetch = { studioClient.fetchScreenNames() },
        )
    }
}

/**
 * 通信の下の層の既定. OkHttp を使う.
 *
 * Ktor の側に加えて OkHttp の側でも転送 (3xx) に付いて行かないようにする
 * (トークンを付けたまま ts.net の外へ送らないため. 片方の設定が変わっても止まるように両方でオフにする).
 */
fun defaultEngine(): HttpClientEngine =
    OkHttp.create {
        config {
            followRedirects(false)
            followSslRedirects(false)
        }
    }

/**
 * アプリの始まりに 1 度だけ作られるもの. AndroidManifest.xml の `android:name` で指す.
 *
 * Activity は画面の回転などで作り直されるが, Application はアプリの間ずっと 1 つなので,
 * 使い回すもの ([AppContainer]) をここに持たせる.
 */
class MLMobileApplication : Application() {
    // by lazy は最初に使うときに 1 度だけ作る書き方
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        // 前の起動で縮小する前に終わって残った, 撮った写真を消す
        PhotoCapture.clear(this)
        // 通知のチャネルを作る (作ってあれば何も起きない). 通知の許可を求める前に作ると, 端末の設定に項目が表示される
        TrainingNotifier.createChannel(this)
        // 学習の終わりの確認を, 保存した設定で登録する. DataStore の読み出しはスレッドを止めない書き方 (suspend) なので,
        // 画面を描くスレッドの外で動かす. 既にある仕事はそのまま使う (開くたびに次の確認までの時間が最初からにならないため)
        val container = container
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            val settings = container.settingsStore.snapshot()
            if (settings.notificationsEnabled) {
                container.eventsScheduler.schedule(settings.checkInterval, replace = false)
            } else {
                container.eventsScheduler.cancel()
            }
            // ウィジェットが置かれていれば, 再読み込みの仕事を登録する (既にあればそのまま). 前のバージョンで置いたウィジェットは
            // onEnabled が呼ばれないので, その備え
            if (container.widgetUpdater.hasWidget()) TrainingWidgetScheduler.setEnabled(this@MLMobileApplication, enabled = true)
        }
    }
}
