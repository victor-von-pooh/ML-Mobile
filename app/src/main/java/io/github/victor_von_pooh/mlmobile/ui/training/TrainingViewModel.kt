package io.github.victor_von_pooh.mlmobile.ui.training

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.RunningJobs
import io.github.victor_von_pooh.mlmobile.data.SnapshotSlot
import io.github.victor_von_pooh.mlmobile.data.SnapshotStore
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.data.fetchCurve
import io.github.victor_von_pooh.mlmobile.data.fetchRunningJobs
import io.github.victor_von_pooh.mlmobile.data.fetchTraining
import io.github.victor_von_pooh.mlmobile.data.isRunningNow
import io.github.victor_von_pooh.mlmobile.data.rerunJob
import io.github.victor_von_pooh.mlmobile.data.stopJob
import io.github.victor_von_pooh.mlmobile.ui.common.AutoRetry
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.Loader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 学習を止める操作の状態.
 *
 * @property stopping 止める要求を送っている途中のジョブの識別子. 無ければ null
 * @property requestedJob 止める要求が成功したジョブの識別子 (止まるのはエポックの区切りの後なので, その案内を表示する)
 * @property problem 止める要求が失敗した理由. 失敗していなければ null
 */
data class StopState(
    val stopping: String? = null,
    val requestedJob: String? = null,
    val problem: ApiProblem? = null,
)

/**
 * 同じ設定で学習をやり直す操作の状態.
 *
 * @property rerunning やり直しの要求を送っている途中の, 元のジョブの識別子. 無ければ null
 * @property startedFrom やり直しで新しい学習を開始できた, 元のジョブの識別子 (そのカードに, 開始したことを表示する)
 * @property problem やり直しが失敗した理由. 失敗していなければ null
 */
data class RerunState(
    val rerunning: String? = null,
    val startedFrom: String? = null,
    val problem: ApiProblem? = null,
)

/** 動いている学習がある間に, 学習のタブを自動で再読み込みする間隔 (ミリ秒). */
const val AUTO_REFRESH_MS = 30_000L

/**
 * 学習のタブを自動で再読み込みするか. 動いている学習 (実行中, 後の処理中) が, ジョブの一覧 [jobs] か実行中の学習の欄 [running] にあるときだけ真.
 *
 * どちらかの最後の読み込みが失敗していれば偽にする (届かない間に通信とバッテリーを使い続けないため. スワイプで読めたら, また真になる).
 * 最後に読めた一覧を表示している間も, 読み込みが失敗しているので偽になる.
 *
 * @param jobs 選んだ問題のジョブの一覧の状態. 問題を選んでいないときは null
 * @param running 実行中の学習の欄の状態. 欄を表示しないときは null
 */
fun needsAutoRefresh(jobs: Loadable<List<TrainingJob>>?, running: Loadable<List<RunningJob>>?): Boolean {
    if (jobs?.problem != null || running?.problem != null) return false
    return jobs?.value.orEmpty().any { it.isRunningNow } || running?.value.orEmpty().isNotEmpty()
}

/**
 * 学習の進捗の画面の ViewModel. 問題 1 つにつき 1 つ作り, その問題のジョブの一覧を読んで, 止める操作を受ける.
 *
 * 作ったときには読まない. 画面が見えるたびに読むので (画面の側が呼ぶ), 作ったときにも読むと初めの 1 回が重なるため.
 * loss の曲線は, ジョブごとに [CurveViewModel] が読む.
 *
 * @param loadJobs ジョブの一覧を 1 回読む処理. アプリでは保存した接続先の ML-Studio に問い合わせ,
 *   単体テストでは決めた応答を返す処理を渡す
 * @param stopJob ジョブ (識別子) に止める要求を送る処理
 * @param rerunJob 終わったジョブ (識別子) と同じ設定で新しい学習を開始する処理. 既定は送らずに 404 と同じ失敗を返す
 *   (やり直しを使わない画面のテストで, 渡さずに済むようにするため)
 * @param clock 読み込んだ時刻を決める時計 (ミリ秒). 経過の差を数えるので, 時刻の設定に影響されない `SystemClock.elapsedRealtime()` を使う.
 *   単体テストでは決めた値を返すものを渡す (Android の部品を呼ばないため)
 * @param openSnapshot 最後に読めたジョブの一覧を読み書きする SnapshotSlot を作る処理 ([Loader] を見る). 既定は一覧のキャッシュを使わない.
 *   曲線は保存しない (点が多く, キャッシュの上限 ([SnapshotStore.MAX_BYTES]) に収まらないため)
 * @param autoRetry ネットワークのエラーで読めなかったときの自動の再読み込み ([Loader] を見る). 既定では再読み込みしない
 */
class TrainingViewModel(
    loadJobs: suspend () -> ApiResult<List<TrainingJob>>,
    private val stopJob: suspend (String) -> ApiResult<TrainingJob>,
    clock: () -> Long,
    openSnapshot: (suspend () -> SnapshotSlot<List<TrainingJob>>?)? = null,
    private val rerunJob: suspend (String) -> ApiResult<TrainingJob> = { ApiResult.Failed(ApiProblem.NotFound) },
    autoRetry: AutoRetry? = null,
) : ViewModel() {
    // 読み込んだ時刻を ViewModel の側で保持する (カードの側で保持すると, 画面の回転や他のタブから戻ったときに経過時間が巻き戻るため)
    private val loader = Loader(viewModelScope, openSnapshot, clock, autoRetry, loadJobs)

    /** ジョブの一覧を読む状態. 読めたデータは新しい順のジョブの並び. */
    val state: StateFlow<Loadable<List<TrainingJob>>> = loader.state

    private val _selectedJob = MutableStateFlow<String?>(null)

    /** 曲線を見せているジョブの識別子. 選んでいなければ null. */
    val selectedJob: StateFlow<String?> = _selectedJob.asStateFlow()

    private val _stop = MutableStateFlow(StopState())

    /** 止める操作の状態. */
    val stop: StateFlow<StopState> = _stop.asStateFlow()

    private val _resultJob = MutableStateFlow<String?>(null)

    /**
     * 結果の詳細から開いたジョブの識別子. 無ければ null. 画面は, 読み込んだ一覧にこのジョブが無いときに理由を表示する.
     * 別のジョブを選ぶと空にする.
     */
    val resultJob: StateFlow<String?> = _resultJob.asStateFlow()

    /** 再読み込みする. */
    fun refresh() = loader.refresh()

    /** ジョブ [job] を選んで曲線を見せる. 選んでいるジョブをもう一度タップしたら選びを外す. */
    fun toggleSelect(job: String) {
        _resultJob.value = null
        _selectedJob.update { if (it == job) null else job }
    }

    /**
     * ジョブ [job] を選んで曲線を見せる. [toggleSelect] と違い, 選んでいても外さない (他のタブから開くとき).
     * [fromResult] は結果の詳細から開くときに true にする ([resultJob]).
     */
    fun select(job: String, fromResult: Boolean = false) {
        _resultJob.value = if (fromResult) job else null
        _selectedJob.value = job
    }

    /**
     * ジョブ [job] に止める要求を送り, 終わったら一覧を再読み込みする.
     *
     * 失敗しても (止められない 409 など) 一覧を再読み込みする. 読んでいる途中なら, それが終わってからもう一度読む (状態が変わっていることが多いため).
     * 要求を送っている間は次の要求を受けない (ボタンを何度タップしても 1 度しか送らないため).
     */
    fun stop(job: String) {
        if (_stop.value.stopping != null) return
        _stop.value = StopState(stopping = job)
        viewModelScope.launch {
            val result = try {
                stopJob(job)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ApiResult.Failed(ApiProblem.Unreachable)
            }
            _stop.value = when (result) {
                is ApiResult.Ok -> StopState(requestedJob = job)
                is ApiResult.Failed -> StopState(problem = result.problem)
            }
            // 読んでいる途中でも, 止めた後の状態を必ず読む
            loader.refreshAgain()
        }
    }

    /** 止める操作の失敗の表示を閉じる. */
    fun dismissStopProblem() {
        _stop.update { it.copy(problem = null) }
    }

    private val _rerun = MutableStateFlow(RerunState())

    /** 同じ設定でやり直す操作の状態. */
    val rerun: StateFlow<RerunState> = _rerun.asStateFlow()

    /**
     * 終わったジョブ [job] と同じ設定で新しい学習を開始し, 応答を受け取ったら一覧を再読み込みする.
     *
     * 失敗しても (ジョブが終わっていない, 学習の環境の準備中, やり直しの処理中の 409 など) 一覧を再読み込みする.
     * 時間切れでも Mac では学習が開始していることがあるため.
     * 要求を送っている間は, どのジョブの次の要求も受けない (学習を二重に開始しないため. 応答は 150 秒まで待つ).
     * 送っている状態は ViewModel の中だけに持つ. プロセスが終了して復元されると消えるので, そのときは 2 本目を開始できてしまう.
     */
    fun rerun(job: String) {
        if (_rerun.value.rerunning != null) return
        _rerun.value = RerunState(rerunning = job)
        viewModelScope.launch {
            val result = try {
                rerunJob(job)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 想定外の例外は, 送ったかどうかが分からないので, 送った後に切れたときと同じに扱う
                ApiResult.Failed(ApiProblem.LostAfterSending)
            }
            _rerun.value = when (result) {
                is ApiResult.Ok -> RerunState(startedFrom = job)
                is ApiResult.Failed -> RerunState(problem = result.problem)
            }
            // 読んでいる途中でも, 開始した後の状態を必ず読む (新しいジョブを一覧に表示するため)
            loader.refreshAgain()
        }
    }

    /** やり直しの失敗の表示を閉じる. */
    fun dismissRerunProblem() {
        _rerun.update { it.copy(problem = null) }
    }

    companion object {
        /** この ViewModel の作り方. コンテナから, 保存した接続先に問い合わせる層を取り出す. [problem] は問題の識別子. */
        fun factory(container: AppContainer, problem: String): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    TrainingViewModel(
                        loadJobs = { container.studioClient.fetchTraining(problem) },
                        clock = SystemClock::elapsedRealtime,
                        stopJob = { container.studioClient.stopJob(it) },
                        rerunJob = { container.studioClient.rerunJob(it) },
                        openSnapshot = SnapshotStore.training(problem)
                            ?.let { container.snapshotAccess(it, TrainingJob.serializer()) },
                        autoRetry = AutoRetry.Default,
                    )
                }
            }
    }
}

/**
 * loss の曲線の ViewModel. ジョブ 1 つにつき 1 つ作り, そのジョブの曲線を読む.
 *
 * @param load 曲線を 1 回読む処理
 */
class CurveViewModel(load: suspend () -> ApiResult<Curve>) : ViewModel() {
    private val loader = Loader(viewModelScope, load = load)

    /** 曲線を読む状態. */
    val state: StateFlow<Loadable<Curve>> = loader.state

    /** 再読み込みする. */
    fun refresh() = loader.refresh()

    /** 再読み込みする. 読んでいる途中なら, それが終わってからもう一度読む (学習が終わった後の曲線を必ず読むため). */
    fun refreshAgain() = loader.refreshAgain()

    companion object {
        /** この ViewModel の作り方. [job] はジョブの識別子. */
        fun factory(container: AppContainer, job: String): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { CurveViewModel { container.studioClient.fetchCurve(job) } }
            }
    }
}

/**
 * 全ての問題の実行中の学習の ViewModel. 学習のタブの上の「実行中の学習」の欄が使う. 学習のタブに 1 つだけ作る.
 *
 * 作ったときには読まない ([TrainingViewModel] と同じ理由). 最後に読めた一覧の保存と, 読み込んだ時刻の扱いも
 * [TrainingViewModel] と同じ.
 *
 * @param loadRunning 実行中の学習を 1 回集める処理. 単体テストでは決めた応答を返す処理を渡す
 * @param clock 読み込んだ時刻を決める時計 ([TrainingViewModel] と同じ)
 * @param openSnapshot 最後に読めた一覧を読み書きする SnapshotSlot を作る処理. 既定は一覧のキャッシュを使わない
 * @param autoRetry ネットワークのエラーで読めなかったときの自動の再読み込み ([Loader] を見る). 既定では再読み込みしない
 */
class RunningJobsViewModel(
    loadRunning: suspend () -> ApiResult<RunningJobs>,
    clock: () -> Long,
    openSnapshot: (suspend () -> SnapshotSlot<List<RunningJob>>?)? = null,
    autoRetry: AutoRetry? = null,
) : ViewModel() {
    private val _failed = MutableStateFlow(0)

    /** 前の読み込みでジョブの一覧を読めなかった問題の数. 全て読めたら 0. */
    val failed: StateFlow<Int> = _failed.asStateFlow()

    private val _truncated = MutableStateFlow(false)

    /** 前の読み込みで, 新しい経路が 50 件で切ったか. */
    val truncated: StateFlow<Boolean> = _truncated.asStateFlow()

    private val loader = Loader(viewModelScope, openSnapshot, clock, autoRetry) {
        when (val result = loadRunning()) {
            is ApiResult.Ok -> {
                _failed.value = result.value.failed
                _truncated.value = result.value.truncated
                ApiResult.Ok(result.value.items)
            }
            is ApiResult.Failed -> {
                // 前の読み込みの件数を残さない (読めなかった今の状態とずれるため)
                _failed.value = 0
                _truncated.value = false
                result
            }
        }
    }

    /** 実行中の学習を読む状態. 読めたデータは開始時刻の新しい順. */
    val state: StateFlow<Loadable<List<RunningJob>>> = loader.state

    /** 再読み込みする. */
    fun refresh() = loader.refresh()

    companion object {
        /** この ViewModel の作り方. */
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    RunningJobsViewModel(
                        loadRunning = { container.studioClient.fetchRunningJobs() },
                        clock = SystemClock::elapsedRealtime,
                        openSnapshot = container.snapshotAccess(SnapshotStore.RUNNING_JOBS, RunningJob.serializer()),
                        autoRetry = AutoRetry.Default,
                    )
                }
            }
    }
}
