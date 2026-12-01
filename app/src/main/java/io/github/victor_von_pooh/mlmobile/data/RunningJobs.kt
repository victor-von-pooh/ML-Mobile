package io.github.victor_von_pooh.mlmobile.data

import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable

/**
 * 実行中の学習 1 件. どの問題のジョブかを一緒に持つ (学習のタブの上の「実行中の学習」の 1 件).
 *
 * @property problem 問題の識別子
 * @property problemName 画面に出す問題の名前 ([Problem.displayName])
 * @property job ジョブ
 */
@Serializable
data class RunningJob(
    val problem: String,
    val problemName: String,
    val job: TrainingJob,
)

/**
 * つなぎ先の ML-Studio にある全ての問題で, 実行中の学習を読んだ結果.
 *
 * @property items 実行中の学習. 開始時刻の新しい順
 * @property failed ジョブの一覧を読めなかった問題の数. 0 でなければ, items は読めた問題の分だけ
 */
data class RunningJobs(
    val items: List<RunningJob>,
    val failed: Int = 0,
)

/** 実行中の学習として出すか. 実行中と後の処理中のジョブだけ. */
val TrainingJob.isRunningNow: Boolean
    get() = jobState == JobState.Running || jobState == JobState.Finishing

/** 同時に読む問題の数の上限. 問題が多くても, ML-Studio と端末への問い合わせを重ねすぎないため. */
const val RUNNING_JOBS_CONCURRENCY = 4

/**
 * 問題の並び [problems] の実行中の学習を集める.
 *
 * ML-Studio のスマホ用の API には全ての問題のジョブを返す経路が無いので, 問題ごとのジョブの一覧 [fetch] を
 * 最大 [concurrency] 件まで同時に呼んで組み立てる. 1 つの問題が失敗しても, ほかの問題の分は返し,
 * 失敗した数を [RunningJobs.failed] に入れる. 全ての問題が失敗したときだけ, 最初の問題の失敗を返す
 * (つなぎ直しが要る失敗などを, 画面の札で伝えるため).
 *
 * 並びは開始時刻の新しい順. 開始時刻が無いか読めない物は最後に置き, 同じ時刻の物は問題の名前, ジョブの識別子の順にする.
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

/** 実行中の学習を並べる. 開始時刻の新しい順, 読めない物は最後, 同じ時刻は問題の名前とジョブの識別子の順. */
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

/**
 * つなぎ先の ML-Studio にある全ての問題で, 実行中の学習を読む.
 * 問題の一覧を読めなければ, その失敗を返す.
 */
suspend fun StudioClient.fetchRunningJobs(): ApiResult<RunningJobs> =
    when (val problems = fetchProblems()) {
        is ApiResult.Ok -> collectRunningJobs(problems.value) { fetchTraining(it) }
        is ApiResult.Failed -> problems
    }
