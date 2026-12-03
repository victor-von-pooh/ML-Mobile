package io.github.victor_von_pooh.mlmobile.notification

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.TrainingEventsPoller
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * 学習の完了と学習の警告を確認する WorkManager の定期処理. 設定した間隔 (既定は 15 分) ごとに 1 回動く.
 *
 * WorkManager は, アプリが閉じていても Android が決めた頃合いに仕事を動かす仕組み. 外のサーバーを通す通知を使わずに,
 * 端末から ML-Studio を見に行くために使う. 動く時刻は Android の省電力で数分ずれることがある.
 * 実際の確認は [TrainingEventsPoller] が行い, この仕事は部品 (通信の層, 保存, 通知) を組み合わせて呼ぶだけ.
 */
class TrainingEventsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // WorkManager は Application の中で仕事を作る. アプリのコンテナ (通信の層と保存) は Application が持つ
        val container = (applicationContext as MLMobileApplication).container
        val poller = trainingEventsPollerOf(applicationContext, container)
        try {
            poller.poll()
        } catch (e: CancellationException) {
            // 仕事が取り消されたとき (条件を外れたなど) は, そのまま取り消しを伝える
            throw e
        } catch (_: Exception) {
            // 予期しない失敗も投げ直さず, 次の回を待つ
        }
        // 失敗でも success を返す. retry を返すと間隔を空けて繰り返し呼ばれるが, 定期の仕事は次の回が来るのでそれで足りる
        return Result.success()
    }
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
    val notifier = TrainingNotifier(context)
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

    /** 確認の仕事を取り消す. */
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

    override fun cancel() {
        WorkManager.getInstance(appContext).cancelUniqueWork(WORK_NAME)
    }

    private companion object {
        /** 仕事の名前. 同じ名前の仕事は 1 つしか持たない. */
        const val WORK_NAME = "training-events"
    }
}
