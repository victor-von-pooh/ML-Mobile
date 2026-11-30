package io.github.victor_von_pooh.mlmobile.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.StudioClient
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.data.fetchTraining
import io.github.victor_von_pooh.mlmobile.ui.main.SelectedProblem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * ウィジェットの学習の様子を読んで覚え, 描き直させる.
 *
 * 呼ぶのは 3 か所. 15 分ごとの確認の仕事 ([io.github.victor_von_pooh.mlmobile.notification.TrainingEventsWorker]) が
 * 確認の後に呼ぶ (ウィジェットのために新しい定期の仕事を足さず, 道を共用する), ウィジェットの更新のボタン,
 * アプリで問題を選んだとき ([onProblemSelected]).
 *
 * @param scope [onProblemSelected] の通信を走らせる範囲. アプリの寿命と同じ範囲を渡す
 * @param now 今の時刻 (エポックミリ秒). 単体テストで差し替える
 */
class TrainingWidgetUpdater(
    private val context: Context,
    private val client: StudioClient,
    private val connectionStore: ConnectionStore,
    private val store: WidgetStore,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /**
     * 学習の様子を読み直して覚え, ウィジェットを描き直す. ウィジェットがホーム画面に 1 つも無ければ何もしない
     * (使っていない人の端末で, 通信を増やさないため).
     */
    suspend fun refresh() {
        if (!isPlaced()) return
        load()
        TrainingWidget().updateAll(context)
    }

    /**
     * 学習の様子を読んで覚え, その様子を返す. 描き直しは呼ぶ側が行う.
     *
     * つなぐ先が無いときは, 覚えていた問題も忘れる (つなぎ直した先が別の ML-Studio でも, 古い問題の名前を出さないため).
     */
    suspend fun load(): WidgetSnapshot {
        val connected = connectionStore.connection.first() != null
        if (!connected) store.clear()
        val problem = if (connected) store.problem() else null
        val result: ApiResult<List<TrainingJob>>? = problem?.let { client.fetchTraining(it.id) }
        val snapshot = WidgetSnapshot(widgetStateOf(connected, problem, result), now())
        store.saveSnapshot(snapshot)
        return snapshot
    }

    /** アプリで問題を選んだとき, 覚えてウィジェットも読み直す. 選ぶ画面を待たせないよう, 別の範囲で走らせる. */
    fun onProblemSelected(problem: SelectedProblem) {
        scope.launch {
            store.saveProblem(WidgetProblem(problem.id, problem.name))
            refresh()
        }
    }

    private suspend fun isPlaced(): Boolean =
        GlanceAppWidgetManager(context).getGlanceIds(TrainingWidget::class.java).isNotEmpty()
}
