package io.github.victor_von_pooh.mlmobile.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import java.util.concurrent.TimeUnit

/**
 * ウィジェットの学習の状態を 15 分ごとに再読み込みする WorkManager の仕事.
 *
 * 学習の終わりの通知の仕事 (`TrainingEventsWorker`) とは別にしてある. 通知をオフにしても (その仕事が取り消されても)
 * ウィジェットは新しくなり, 逆にウィジェットが無ければこの仕事も無いので, 片方の設定がもう片方に響かない.
 * 再読み込みの失敗は [TrainingWidgetUpdater] が捨てるので, 常に成功で終える (定期の仕事は次の回が来る).
 */
class TrainingWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val updater = (applicationContext as MLMobileApplication).container.widgetUpdater
        if (!updater.hasWidget()) {
            // ウィジェットが無いのに動いている仕事 (消されたときに取り消しが届かなかったなど) は, 自分で取り消す
            TrainingWidgetScheduler.setEnabled(applicationContext, enabled = false)
            return Result.success()
        }
        updater.refresh()
        return Result.success()
    }
}

/** ウィジェットの再読み込みの仕事を, 登録するか取り消すかを決める 1 か所. */
object TrainingWidgetScheduler {
    private const val WORK_NAME = "widget-refresh"

    /** 再読み込みの間隔 (分). WorkManager の定期の仕事の最短が 15 分. */
    private const val INTERVAL_MINUTES = 15L

    /**
     * 仕事を [enabled] なら登録し, そうでなければ取り消す.
     * 登録は `KEEP` なので, 既にあれば今のものをそのまま使う (間隔が最初からにならないため).
     */
    fun setEnabled(context: Context, enabled: Boolean) {
        val manager = WorkManager.getInstance(context)
        if (!enabled) {
            manager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<TrainingWidgetWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            // ネットワークがあるときだけ動かす (無いときに動いても読めず, 電池を使うだけのため)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
