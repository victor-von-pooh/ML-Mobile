package io.github.victor_von_pooh.mlmobile.data

import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 実行中の学習 1 件. どの問題のジョブかを一緒に持つ (学習のタブの上の「実行中の学習」の 1 件).
 *
 * @property problem 問題の識別子
 * @property problemName 画面に表示する問題の名前 ([Problem.displayName])
 * @property job ジョブ
 */
@Serializable
data class RunningJob(
    val problem: String,
    val problemName: String,
    val job: TrainingJob,
)

/**
 * 接続先の ML-Studio にある全ての問題で, 実行中の学習を読んだ結果.
 *
 * @property items 実行中の学習. 開始時刻の新しい順
 * @property failed ジョブの一覧を読めなかった問題の数. 0 でなければ, items は読めた問題の分だけ.
 *   古い読み方で問題ごとに集めたときだけ数える. 新しい経路は読めない問題を数えずに除く
 * @property truncated 新しい経路が 50 件で打ち切ったか. 真なら, items は新しい 50 件だけ
 */
data class RunningJobs(
    val items: List<RunningJob>,
    val failed: Int = 0,
    val truncated: Boolean = false,
)

/** 実行中の学習として表示するか. 実行中と終了処理中のジョブだけ. */
val TrainingJob.isRunningNow: Boolean
    get() = jobState == JobState.Running || jobState == JobState.Finishing

/** 同時に読む問題の数の上限. 問題が多くても, ML-Studio と端末への問い合わせを重ねすぎないため. */
const val RUNNING_JOBS_CONCURRENCY = 4

/**
 * 問題の並び [problems] の実行中の学習を集める.
 *
 * 新しい経路が無い古い ML-Studio のための読み方. 問題ごとのジョブの一覧 [fetch] を
 * 最大 [concurrency] 件まで同時に呼んでまとめる. 1 つの問題が失敗しても, ほかの問題の分は返し,
 * 失敗した数を [RunningJobs.failed] に入れる. 全ての問題が失敗したときだけ, 最初の問題の失敗を返す
 * (接続し直す必要がある失敗などを, 画面のカードで伝えるため).
 *
 * 並びは開始時刻の新しい順. 開始時刻が無いか読めないものは最後に置き, 同じ時刻のものは問題の名前, ジョブの識別子の順にする.
 *
 * @param fetch 問題の識別子からジョブの一覧を読む処理
 */
suspend fun collectRunningJobs(
    problems: List<Problem>,
    concurrency: Int = RUNNING_JOBS_CONCURRENCY,
    fetch: suspend (String) -> ApiResult<List<TrainingJob>>,
): ApiResult<RunningJobs> {
    if (problems.isEmpty()) return ApiResult.Ok(RunningJobs(emptyList()))
    val permits = Semaphore(concurrency.coerceAtLeast(1))
    val results: List<ApiResult<List<TrainingJob>>> = coroutineScope {
        problems.map { problem ->
            async {
                permits.withPermit {
                    try {
                        fetch(problem.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        ApiResult.Failed(ApiProblem.Unreachable)
                    }
                }
            }
        }.awaitAll()
    }
    val failures = results.filterIsInstance<ApiResult.Failed>()
    if (failures.size == results.size) return failures.first()
    val found = problems.zip(results).flatMap { (problem, result) ->
        if (result !is ApiResult.Ok) {
            emptyList()
        } else {
            result.value.filter { it.isRunningNow }.map { RunningJob(problem.id, problem.displayName, it) }
        }
    }
    return ApiResult.Ok(RunningJobs(sortRunning(found), failures.size))
}

/** 実行中の学習を並べる. 開始時刻の新しい順, 読めないものは最後, 同じ時刻は問題の名前とジョブの識別子の順. */
fun sortRunning(items: List<RunningJob>): List<RunningJob> =
    items.sortedWith(
        compareByDescending<RunningJob> { startMillis(it.job.startedAt) ?: Long.MIN_VALUE }
            .thenBy { it.problemName }
            .thenBy { it.job.job },
    )

private fun startMillis(iso: String?): Long? =
    try {
        iso?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
    } catch (_: DateTimeParseException) {
        null
    }

/** 新しい経路 (`GET /training/running`). 全ての問題の実行中と終了処理中のジョブを, 新しい順に 50 件まで 1 回で返す. */
const val RUNNING_PATH = "/training/running"

/**
 * 新しい経路 (`GET /training/running`) の応答の 1 件.
 * 経過の秒, 終わった時刻, 残りの秒は持たない. 経過の秒は [toRunningJob] が開始時刻から数える.
 */
@Serializable
data class RunningItem(
    val problem: String,
    @SerialName("problem_name") val problemName: String? = null,
    val job: String,
    val state: String? = null,
    @SerialName("state_name") val stateName: String? = null,
    @SerialName("started_at") val startedAt: String? = null,
    val epoch: EpochProgress? = null,
    @SerialName("progress_unit") val progressUnit: String? = null,
    @SerialName("item_count") val itemCount: ItemCount? = null,
    val warning: String? = null,
    val part: String? = null,
) {
    /** カードに表示する 1 件にする. 経過の秒は [now] までの開始時刻からの時間 (読めなければ null). 問題の名前が無ければ識別子を表示する. */
    fun toRunningJob(now: Instant): RunningJob {
        val elapsed = startedAt?.let {
            try {
                Duration.between(OffsetDateTime.parse(it).toInstant(), now).toMillis() / 1000.0
            } catch (_: DateTimeParseException) {
                null
            }
        }
        return RunningJob(
            problem = problem,
            problemName = problemName?.takeIf { it.isNotBlank() } ?: problem,
            job = TrainingJob(
                job = job, state = state, stateName = stateName, startedAt = startedAt, epoch = epoch, progressUnit = progressUnit,
                itemCount = itemCount, warning = warning, part = part, elapsedSec = elapsed?.coerceAtLeast(0.0),
            ),
        )
    }
}

/** 新しい経路 (`GET /training/running`) の応答. [truncated] は 50 件で打ち切ったとき真で, 無ければ偽として読む. */
@Serializable
data class RunningList(
    val items: List<RunningItem>,
    val truncated: Boolean = false,
)

/**
 * 全ての問題で実行中の学習を, 新しい経路 (`GET /training/running`) の 1 回で読む.
 * 経路が無い ML-Studio では 404 の [ApiResult.Failed] を返す. 呼ぶ側の [fetchRunningJobs] は, これを受けて古い読み方に戻る.
 * 並びは ML-Studio が決めた順 (開始時刻の新しい順) のまま使う. 実行中と終了処理中でないものは念のため除く.
 */
suspend fun StudioClient.fetchRunningList(now: () -> Instant = Instant::now): ApiResult<RunningJobs> =
    when (val result = get(RUNNING_PATH, RunningList.serializer())) {
        is ApiResult.Ok -> {
            val at = now()
            val items = result.value.items.map { it.toRunningJob(at) }.filter { it.job.isRunningNow }
            ApiResult.Ok(RunningJobs(items, truncated = result.value.truncated))
        }
        is ApiResult.Failed -> result
    }

/**
 * 接続先の ML-Studio にある全ての問題で, 実行中の学習を読む.
 *
 * 先に新しい経路を 1 回呼ぶ ([fetchRunningList]). 404 のときだけ, 問題の一覧と問題ごとのジョブの一覧から作る古い読み方 ([collectRunningJobs]) に戻る.
 * 401 や 502 などほかの失敗は戻らずにそのまま返す.
 * 戻っても同じ原因で失敗するか, 呼ぶ数が増えるだけのためである.
 * 古い読み方で問題の一覧を読めなければ, その失敗を返す.
 *
 * 読んだ結果から, 実行中の学習の有無を [StudioClient.status] に書く (タブの帯の「学習」の点. 学習のタブの欄と,
 * 学習の終わりの確認のどちらが読んでも同じ値になるように, ここ 1 か所で書く).
 */
suspend fun StudioClient.fetchRunningJobs(): ApiResult<RunningJobs> {
    val ticket = status.begin()
    return readRunningJobs().also { status.recordRunning(ticket, it) }
}

/** [fetchRunningJobs] の読み方. 新しい経路を先に呼び, 404 のときだけ古い読み方に戻る. */
private suspend fun StudioClient.readRunningJobs(): ApiResult<RunningJobs> {
    val direct = fetchRunningList()
    if (direct !is ApiResult.Failed || direct.problem != ApiProblem.NotFound) return direct
    return when (val problems = fetchProblems()) {
        is ApiResult.Ok -> collectRunningJobs(problems.value) { fetchTraining(it) }
        is ApiResult.Failed -> problems
    }
}
