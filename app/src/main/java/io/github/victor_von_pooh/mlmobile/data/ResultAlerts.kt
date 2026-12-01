package io.github.victor_von_pooh.mlmobile.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 結果の一覧に載っていた結果 1 件.
 *
 * @property problemId 問題の ID
 * @property problemName 問題の名前. 通知の本文に出す
 * @property resultId 結果の ID
 */
data class ListedResult(
    val problemId: String,
    val problemName: String,
    val resultId: String,
) {
    /** 「もう見た結果」に入れるときの印. 問題が違えば結果の ID が同じでも別の結果として扱う. */
    val key: String get() = resultKey(problemId, resultId)
}

/** 「もう見た結果」に入れる印. */
fun resultKey(problemId: String, resultId: String): String = "$problemId/$resultId"

/**
 * 通知する新しい結果 1 件.
 *
 * @property problemId 問題の ID. 通知をタップしたときに選ぶ問題
 * @property problemName 問題の名前. 通知の本文に出す
 * @property resultId 結果の ID. 通知をタップしたときに開く詳細
 * @property connection 通知を出したときの接続先の印. タップしたとき, 今の接続先と違えば開かないために載せる
 */
data class ResultAlert(
    val problemId: String,
    val problemName: String,
    val resultId: String,
    val connection: Int? = null,
)

/**
 * 結果の判定の答え.
 *
 * @property alerts 今回通知する結果. 一覧の順
 * @property seen 判定の後に保存する「もう見た結果」. null なら保存しない (基準をまだ決めない)
 */
data class ResultDecision(
    val alerts: List<ResultAlert>,
    val seen: List<String>?,
)

/**
 * 今の結果の一覧 [listed] と, 前に見た結果 [seen] から, 今回通知する結果を決める.
 *
 * - [seen] が null のときは最初の回. 何も通知せず, 今ある結果を全て「見た」にする.
 *   ただし [complete] が偽 (一部の問題を読めなかった) ときは基準を決めない. 読めなかった問題の結果が, 次の回で全て新しい結果になるため
 * - 前に見ていない結果が新しい結果. 一覧の順に通知する
 * - 1 回に通知するのは [limit] 件まで. 超えた分は「見た」にせず, 次の確認で通知する
 * - 前に見た結果は, 一覧に無くても残す. 一部の一式を読めなかった回に消えた結果が, 次の回で戻ったとき, もう一度通知しないため.
 *   残すのは [problems] (今ある問題の ID) の結果だけ. 消えた問題の分は捨てる
 * - 残す件数は [MAX_RESULTS_SEEN] まで. 超えたら古い方から捨てる
 *
 * @param problems 今の ML-Studio にある問題の ID
 * @param connection 通知に載せる接続先の印
 * @param complete 全ての問題の結果を読めたか
 */
fun decideResults(
    listed: List<ListedResult>,
    seen: List<String>?,
    problems: Set<String>,
    connection: Int? = null,
    limit: Int = MAX_RESULT_NOTIFICATIONS,
    complete: Boolean = true,
): ResultDecision {
    if (seen == null) {
        return ResultDecision(emptyList(), if (complete) listed.map { it.key }.distinct() else null)
    }
    val known = seen.toHashSet()
    val alerts = mutableListOf<ResultAlert>()
    val added = linkedSetOf<String>()
    for (item in listed) {
        if (item.key in known || item.key in added) continue
        if (alerts.size >= limit) break
        alerts += ResultAlert(item.problemId, item.problemName, item.resultId, connection)
        added += item.key
    }
    val kept = seen.filter { it.substringBefore('/') in problems }
    return ResultDecision(alerts, (kept + added).takeLast(MAX_RESULTS_SEEN))
}

/** 1 回に通知する結果の件数の上限. 通知が画面を埋めないため. */
const val MAX_RESULT_NOTIFICATIONS = 10

/** 「もう見た結果」として覚える件数の上限. */
const val MAX_RESULTS_SEEN = 5000

/** 同時に読む問題の数の上限. */
const val RESULTS_CONCURRENCY = 4

/**
 * 全ての問題の結果を読んだ答え.
 *
 * @property items 読めた結果. 問題の順に, 問題の中は新しい順
 * @property failed 結果を読めなかった問題の数
 * @property total 読もうとした問題の数
 */
data class ListedResults(
    val items: List<ListedResult>,
    val failed: Int,
    val total: Int,
) {
    /** 全ての問題を読めたか. */
    val complete: Boolean get() = failed == 0

    /** 1 つも読めなかったか (問題が 0 件のときは false). */
    val allFailed: Boolean get() = total > 0 && failed == total
}

/**
 * [problems] の結果を [concurrency] 件まで同時に読んで集める. 読めなかった問題があっても, 他の問題の分は返す.
 *
 * @param fetch 問題の ID から結果の一覧を読む処理
 */
suspend fun collectListedResults(
    problems: List<Problem>,
    concurrency: Int = RESULTS_CONCURRENCY,
    fetch: suspend (String) -> ApiResult<List<InferenceResult>>,
): ListedResults {
    val permits = Semaphore(concurrency.coerceAtLeast(1))
    val results = coroutineScope {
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
    val items = problems.zip(results).flatMap { (problem, result) ->
        if (result !is ApiResult.Ok) {
            emptyList()
        } else {
            result.value.filter { isIdentifier(it.id) }.map { ListedResult(problem.id, problem.displayName, it.id) }
        }
    }
    return ListedResults(items, results.count { it is ApiResult.Failed }, problems.size)
}
