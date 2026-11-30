package io.github.victor_von_pooh.mlmobile.notification

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.data.TrainingEventsPoller
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * 学習の終わりを確認する WorkManager の仕事. 15 分ごとに 1 回動く.
 *
 * WorkManager は, アプリが閉じていても Android が決めた頃合いに仕事を動かす道具. 外のサーバーを通す通知を使わずに,
 * 端末から ML-Studio を見に行くために使う. 動く時刻は Android の省電力で数分ずれることがある.
 * 実際の確認は [TrainingEventsPoller] が行い, この仕事は道具 (通信の層, 保存, 通知) をつないで呼ぶだけ.
 */
class TrainingEventsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // WorkManager は Application の中で仕事を作る. アプリの箱 (通信の層と保存) は Application が持つ
        val container = (applicationContext as MLMobileApplication).container
        val poller = TrainingEventsPoller(
            client = container.studioClient,
            store = container.connectionStore,
            show = TrainingNotifier(applicationContext)::show,
        )
        try {
            poller.poll()
            // 学習の様子を読んだこの機会に, ホーム画面のウィジェットも更新する (ウィジェットのために定期の仕事を増やさない)
            container.widgetUpdater.refresh()
        } catch (e: CancellationException) {
            // 仕事が取り消されたとき (条件を外れたなど) は, そのまま取り消しを伝える
            throw e
        } catch (_: Exception) {
            // 予期しない失敗も知らせず次の回を待つ
        }
        // 失敗でも success を返す. retry を返すと間隔を空けて繰り返し呼ばれるが, 定期の仕事は次の回が来るのでそれで足りる
        return Result.success()
    }
}

/**
 * 学習の終わりの確認の仕事を, 登録するか取り消すかを決める 1 か所.
 *
 * 知らせを止める設定 (設定の画面) は, この関数を呼ぶだけで済むようにしてある.
 */
object TrainingEventsScheduler {
    /** 仕事の名前. 同じ名前の仕事は 1 つしか持たない. */
    private const val WORK_NAME = "training-events"

    /** 確認の間隔 (分). WorkManager の定期の仕事の最短が 15 分. */
    private const val INTERVAL_MINUTES = 15L

    /**
     * 確認を [enabled] なら登録し, そうでなければ取り消す.
     *
     * 登録は `KEEP` なので, 呼ぶたびに登録し直さず, 既にあれば今の物をそのまま使う (アプリを開くたびに間隔が最初からにならないため).
     */
    fun setEnabled(context: Context, enabled: Boolean) {
        val manager = WorkManager.getInstance(context)
        if (!enabled) {
            manager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<TrainingEventsWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            // ネットワークがあるときだけ動かす (無いときに動いても必ず届かず, 電池を使うだけのため)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
