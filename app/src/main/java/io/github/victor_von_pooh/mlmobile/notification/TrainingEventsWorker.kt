package io.github.victor_von_pooh.mlmobile.notification

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.PollResult
import io.github.victor_von_pooh.mlmobile.data.TrainingEventsPoller
import io.github.victor_von_pooh.mlmobile.data.shouldCheckSoon
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 学習の完了と学習の警告を確認する WorkManager の仕事. 2 つの登録の仕方で同じ確認を行う.
 *
 * - 定期の仕事: 設定した間隔 (既定は 15 分) ごとに 1 回動き, 全てを確認する
 * - 短い間隔の仕事 (入力の [KEY_SOON] が真): 一回きりの仕事で, 学習の終わりだけを確認する.
 *   アプリが前面にある間と, ML-Studio で学習が動いている間だけ, 約 1 分後の次の仕事を繋ぐ ([shouldCheckSoon])
 *
 * WorkManager は, アプリが閉じていても Android が決めた頃合いに仕事を動かす仕組み. 外のサーバーを通す通知を使わずに,
 * 端末から ML-Studio を見に行くために使う. 動く時刻は Android の省電力で数分ずれることがある.
 * 実際の確認は [TrainingEventsPoller] が行い, この仕事は部品 (通信の層, 保存, 通知) を組み合わせて呼ぶだけ.
 */
class TrainingEventsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // WorkManager は Application の中で仕事を作る. アプリのコンテナ (通信の層と保存) は Application が持つ
        val container = (applicationContext as MLMobileApplication).container
        val soon = inputData.getBoolean(KEY_SOON, false)
        // 通知をオフにした後に残った短い間隔の仕事は, 何もせずに終わる (取り消しと入れ違いになったときのため)
        if (soon && !container.settingsStore.notificationsEnabled.first()) return Result.success()
        // 通知の文に使う名前の表を, 通信せずに端末から読んでおく (アプリが止まった後に仕事だけが動くことがあるため)
        container.screenNames.cached()
        val poller = trainingEventsPollerOf(applicationContext, container)
        val result: PollResult? = try {
            // 定期の仕事と短い間隔の仕事が同時に動いても, 同じ since で 2 回読まないよう 1 つずつ確認する
            pollLock.withLock { poller.poll(full = !soon, results = inputData.getBoolean(KEY_RESULTS, false)) }
        } catch (e: CancellationException) {
            // 仕事が取り消されたとき (条件を外れたなど) は, そのまま取り消しを伝える
            throw e
        } catch (_: Exception) {
            // 予期しない失敗も投げ直さず, 次の回を待つ
            null
        }
        if (shouldCheckSoon(result, AppVisibility.visible)) {
            // 完了を見つけた回の次の回も, 新しい結果を読む (結果は完了の少し後に一覧に載ることがあるため)
            val completed = (result as? PollResult.Checked)?.completed == true
            WorkTrainingEventsScheduler(applicationContext).checkLater(fromChain = soon, results = completed)
        }
        // 失敗でも success を返す. retry を返すと間隔を空けて繰り返し呼ばれるが, 次の回が来るのでそれで足りる.
        // 短い間隔の仕事を繋いだときも success を返す (繋いだ次の仕事は, この仕事が成功してから動くため)
        return Result.success()
    }

    companion object {
        /** 入力の鍵. 真なら短い間隔の仕事. */
        const val KEY_SOON = "soon"

        /** 入力の鍵. 真なら, 短い間隔の仕事でも新しい結果を読む. */
        const val KEY_RESULTS = "results"

        /** 確認を 1 つずつ行うための鍵. 仕事は同じプロセスで動くので, プロセスで 1 つあればよい. */
        private val pollLock = Mutex()
    }
}

/**
 * 前面に来たときのすぐの確認 ([TrainingEventsScheduler.checkSoon]) の登録の仕方を決める.
 *
 * 短い間隔の仕事の列の状態 [states] に, 動いている最中の仕事 ([WorkInfo.State.RUNNING]) があれば null (登録しない).
 * 無ければ [ExistingWorkPolicy.REPLACE] (約 1 分後を待っている仕事をすぐに動く仕事に置き換える. 仕事が無ければ, そのまま登録する).
 */
internal fun checkSoonPolicy(states: List<WorkInfo.State>): ExistingWorkPolicy? =
    if (WorkInfo.State.RUNNING in states) null else ExistingWorkPolicy.REPLACE

/**
 * アプリが前面にあるか. [io.github.victor_von_pooh.mlmobile.MainActivity] の `onStart` と `onStop` が書き,
 * 短い間隔の仕事が, 次の仕事を繋ぐかを決めるときに読む.
 *
 * Activity は 1 つだけなので, その Activity が見えているかで足りる. プロセスが終われば false に戻る (前面に無いので正しい).
 */
object AppVisibility {
    // 書くのは画面のスレッド, 読むのは WorkManager のスレッドなので, 最新の値が見えるよう @Volatile を付ける
    @Volatile
    var visible: Boolean = false
}

/**
 * 通信、保存、通知の依存を組み合わせた [TrainingEventsPoller] を作る.
 * ワーカーとテストが同じ作り方を使う.
 *
 * @param now 現在時刻を返す関数. 通知を表示しない時間帯かどうかの判定に使う. 既定は端末の現在時刻で、テストでは決めた時刻を渡す
 */
internal fun trainingEventsPollerOf(
    context: Context,
    container: AppContainer,
    now: () -> LocalTime = { LocalTime.now() },
): TrainingEventsPoller {
    // 名前の表は, 仕事の始めに端末から読んだもの ([TrainingEventsWorker.doWork]) か, アプリが読んだものを使う
    val notifier = TrainingNotifier(context, names = { container.screenNames.names.value })
    return TrainingEventsPoller(
        client = container.studioClient,
        store = container.connectionStore,
        kinds = { container.settingsStore.notificationKinds.first() },
        quiet = { container.settingsStore.quietHours.first().isQuietAt(now()) },
        showWarnings = notifier::showWarnings,
        showResults = notifier::showResults,
        show = notifier::show,
    )
}

/**
 * 学習の終わりの確認の仕事を, 登録するか取り消すかを決める入口.
 *
 * 設定の画面の ViewModel はこの型だけを知り, 単体テストでは呼ばれ方を記録する偽物に替える
 * (WorkManager は Android の端末が無いと動かないため).
 */
interface TrainingEventsScheduler {
    /**
     * 確認を [interval] ごとに登録する.
     *
     * @param replace 真なら, 既に登録した仕事を [interval] のものに入れ替える (設定を変えたとき).
     *   偽なら, 既にあればそのまま使う (アプリを開くたびに次の確認までの時間が最初からにならないため)
     */
    fun schedule(interval: CheckInterval, replace: Boolean)

    /**
     * すぐに 1 回確認する (短い間隔の仕事を始める). アプリが前面に来たときに呼ぶ.
     * 約 1 分後を待っている仕事があれば, すぐに動く仕事に置き換える. 動いている最中の仕事があれば何もしない
     * (その仕事が前面にあることを見て次を繋ぐため. 置き換えると確認の途中で取り消してしまうため).
     */
    suspend fun checkSoon()

    /** 確認の仕事を取り消す. 定期の仕事と短い間隔の仕事の両方. */
    fun cancel()
}

/** [TrainingEventsScheduler] の本物. WorkManager の定期の仕事として登録する. */
class WorkTrainingEventsScheduler(context: Context) : TrainingEventsScheduler {
    // Activity の Context を持ち続けないよう, アプリ全体の Context だけを持つ
    private val appContext = context.applicationContext

    override fun schedule(interval: CheckInterval, replace: Boolean) {
        val request = PeriodicWorkRequestBuilder<TrainingEventsWorker>(interval.minutes, TimeUnit.MINUTES)
            // ネットワークがあるときだけ動かす (無いときに動いても必ず届かず, 電池を使うだけのため)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        // UPDATE は動いている最中の仕事を止めずに, 次の回から新しい間隔にする
        val policy = if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(WORK_NAME, policy, request)
    }

    override suspend fun checkSoon() {
        val states = WorkManager.getInstance(appContext).getWorkInfosForUniqueWorkFlow(SOON_WORK_NAME).first().map { it.state }
        val policy = checkSoonPolicy(states) ?: return
        enqueueSoon(delaySeconds = 0, policy = policy, results = false)
    }

    /**
     * 約 1 分後に短い間隔の仕事を 1 回登録する. 確認の仕事が, 次の仕事を繋ぐときに呼ぶ.
     *
     * @param fromChain 短い間隔の仕事から呼ぶなら真. 動いている自分の後に繋ぐ (`APPEND_OR_REPLACE`).
     *   定期の仕事から呼ぶなら偽で, 短い間隔の仕事が既にあれば何もしない (`KEEP`. 仕事の列を 2 本にしないため)
     * @param results 次の仕事でも新しい結果を読むか
     */
    fun checkLater(fromChain: Boolean, results: Boolean) {
        val policy = if (fromChain) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
        enqueueSoon(delaySeconds = SOON_DELAY_SECONDS, policy = policy, results = results)
    }

    override fun cancel() {
        val manager = WorkManager.getInstance(appContext)
        manager.cancelUniqueWork(WORK_NAME)
        manager.cancelUniqueWork(SOON_WORK_NAME)
    }

    private fun enqueueSoon(delaySeconds: Long, policy: ExistingWorkPolicy, results: Boolean) {
        val request = OneTimeWorkRequestBuilder<TrainingEventsWorker>()
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(TrainingEventsWorker.KEY_SOON to true, TrainingEventsWorker.KEY_RESULTS to results))
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(SOON_WORK_NAME, policy, request)
    }

    private companion object {
        /** 定期の仕事の名前. 同じ名前の仕事は 1 つしか持たない. */
        const val WORK_NAME = "training-events"

        /** 短い間隔の仕事の名前. 同じ名前の仕事の列は 1 本だけ持つ. */
        const val SOON_WORK_NAME = "training-events-soon"

        /** 短い間隔の仕事の間隔 (秒). 学習が終わってから約 1 分で通知するため. */
        const val SOON_DELAY_SECONDS = 60L
    }
}
