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
 * @property problemName 問題の名前. 通知の本文に表示する
 * @property resultId 結果の ID
 */
data class ListedResult(
    val problemId: String,
    val problemName: String,
    val resultId: String,
) {
    /** 確認済みの結果に入れるキー. 問題が違えば, 結果の ID が同じでも別の結果として扱う. */
    val key: String get() = resultKey(problemId, resultId)
}

/** 確認済みの結果に入れるキー. */
fun resultKey(problemId: String, resultId: String): String = "$problemId/$resultId"

/**
 * 通知する新しい結果 1 件.
 *
 * @property problemId 問題の ID. 通知をタップしたときに選ぶ問題
 * @property problemName 問題の名前. 通知の本文に表示する
 * @property resultId 結果の ID. 通知をタップしたときに開く詳細
 * @property connection 通知を表示したときの接続先のキー. タップしたとき, 今の接続先と違えば開かないために載せる
 */
data class ResultAlert(
    val problemId: String,
    val problemName: String,
    val resultId: String,
    val connection: Int? = null,
)

/**
 * 新しい結果の判定の結果.
 *
 * @property alerts 今回通知する結果. 一覧の順
 * @property seen 判定の後に保存する確認済みの結果. null なら保存しない (記録しない)
 */
data class ResultDecision(
    val alerts: List<ResultAlert>,
    val seen: List<String>?,
)

/**
 * 今の結果の一覧 [listed] と, 確認済みの結果 [seen] から, 今回通知する結果を決める.
 *
 * - [seen] が null のときは初回. 何も通知せず, 今ある結果を全て確認済みにする.
 *   ただし [complete] が偽 (一部の問題の結果を取得できなかった) ときは記録しない.
 *   記録すると, 取得できなかった問題の結果が, 次の確認で全て新しい結果になるため
 * - 確認済みでない結果が新しい結果. 一覧の順に通知する
 * - 1 回に通知するのは [limit] 件まで. 超えた分は確認済みにせず, 次の確認で通知する
 * - 確認済みの結果は, 一覧に無くても残す. 一部の問題の結果を取得できなかった回に消えた結果が, 次の確認で戻ったとき, もう一度通知しないため.
 *   残すのは [problems] (今ある問題の ID) の結果だけ. 消えた問題の分は捨てる
 * - 残す件数は [MAX_RESULTS_SEEN] まで. 超えたら, 一覧に無いキーを古い方から捨てる. 一覧に載っている結果は捨てない
 *
 * @param problems 今の ML-Studio にある問題の ID
 * @param connection 通知に載せる接続先のキー
 * @param complete 全ての問題の結果を取得できたか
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
    return ResultDecision(alerts, trimSeen(kept + added, listed.mapTo(hashSetOf()) { it.key }))
}

/**
 * 確認済みの結果 [keys] が [MAX_RESULTS_SEEN] 件を超えるとき, 古い方から捨てる.
 * ただし, 一覧に載っている結果 ([listed] のキー) は捨てない. 捨てると, 次の確認で新しい結果として通知され続けるため.
 * 一覧に無いキーだけで足りないときは, 超えたまま全て残す.
 */
private fun trimSeen(keys: List<String>, listed: Set<String>): List<String> {
    var excess = keys.size - MAX_RESULTS_SEEN
    if (excess <= 0) return keys
    return keys.filter { key ->
        if (excess > 0 && key !in listed) {
            excess--
            false
        } else {
            true
        }
    }
}

/** 1 回に通知する結果の件数の上限. 通知が画面を埋めないため. */
const val MAX_RESULT_NOTIFICATIONS = 10

/** 確認済みの結果として記録する件数の上限. */
const val MAX_RESULTS_SEEN = 5000

/** 同時に取得する問題の数の上限. */
const val RESULTS_CONCURRENCY = 4

/**
 * 全ての問題の結果を取得した結果.
 *
 * @property items 取得できた結果. 問題の順で, 問題の中は新しい順
 * @property failed 結果を取得できなかった問題の数
 * @property total 取得しようとした問題の数
 */
data class ListedResults(
    val items: List<ListedResult>,
    val failed: Int,
    val total: Int,
) {
    /** 全ての問題を取得できたか. */
    val complete: Boolean get() = failed == 0

    /** 1 つも取得できなかったか (問題が 0 件のときは false). */
    val allFailed: Boolean get() = total > 0 && failed == total
}

/**
 * [problems] の結果を [concurrency] 件まで同時に取得して集める. 取得できなかった問題があっても, 他の問題の分は返す.
 *
 * @param fetch 問題の ID から結果の一覧を取得する処理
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

/**
 * `GET /results/recent` の応答 [response] を受けた後に, `since` を [response] の `now` に進めてよいか.
 *
 * - `now` が無い応答は進めない (次の `since` にできないため)
 * - [deferred] (通知の上限を超えて, 次の確認に持ち越した結果がある) 回は進めない. 進めると, 持ち越した結果を二度と取得できないため
 * - `incomplete` で `truncated` でない回は進めない. 進めると, 一時的な失敗で取得できなかった推論パッケージの新しい結果を取りこぼすため
 * - `truncated` の回は `incomplete` でも進める. 進めないと, 同じ 50 件だけを受け取り続けるため
 */
fun shouldAdvanceResultsSince(response: RecentResultsResponse, deferred: Boolean): Boolean =
    response.now != null && !deferred && (!response.incomplete || response.truncated)

/** 最初の `since` を `GET /info` の `now` から決めるときに引く秒数. `GET /results/recent` の `now` と同じ 5 秒. */
const val RESULTS_SINCE_SETTLE_SEC = 5L

/**
 * 最初の `since` を, `GET /info` の [now] より [RESULTS_SINCE_SETTLE_SEC] 秒前にする.
 * `created_at` は推論の段階が結果を作った時点の時刻で, 一覧に載るのはその後なので,
 * `now` のままだと直前に作られた結果を取りこぼす. 引いた分だけ重なる結果は, 確認済みの記録 (キー) があれば二重に通知しない.
 * [now] を時刻として読めなければそのまま返す.
 */
fun initialResultsSince(now: String): String =
    try {
        java.time.OffsetDateTime.parse(now).minusSeconds(RESULTS_SINCE_SETTLE_SEC)
            .format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    } catch (_: java.time.format.DateTimeParseException) {
        now
    }
