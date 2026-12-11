package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.widget.connectionKeyOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 終わった学習のジョブ 1 つ (`GET /events` の `items` の 1 件).
 *
 * 状態は文字のまま受け取り, 読むときに [jobState] で型にする ([TrainingJob] と同じ考え).
 * 問題の名前は応答に含まれない (ML-Studio の仕様) ので, 名前は `GET /problems` から取得する.
 *
 * @property job ジョブの識別子
 * @property problem 問題の識別子. ML-Studio が分からなければ null
 * @property state 終わったときの状態の値 (`completed`, `stopped`, `failed`)
 * @property finishedAt 終わった時刻 (時差付きの ISO 8601)
 */
@Serializable
data class TrainingEvent(
    val job: String,
    val problem: String? = null,
    val state: String? = null,
    @SerialName("finished_at") val finishedAt: String? = null,
) {
    /** 状態を型にしたもの. */
    val jobState: JobState get() = JobState.of(state)
}

/**
 * `GET /events` の応答.
 *
 * @property now ML-Studio が数えた「ここまでを読んだ」時刻. 次に問い合わせるときの `since` にする
 * @property items `since` より後に終わったジョブ. 終わった時刻の古い順
 * @property running 動いているジョブ (`running` と `finishing`) の数. この項目を返さない古い ML-Studio では null
 */
@Serializable
data class EventsResponse(
    val now: String? = null,
    val items: List<TrainingEvent> = emptyList(),
    val running: Int? = null,
)

/** 学習の終わりの経路. */
const val EVENTS_PATH = "/events"

/**
 * [since] より後に終わったジョブを読む. 拡張関数の書き方は [fetchProblems] と同じ.
 *
 * 時差の `+` は URL の中で空白と読まれるので `%2B` に符号化して送る必要があるが,
 * [StudioApi.get] が値を URL の形に符号化するので, ここでは気にしなくてよい.
 */
suspend fun StudioClient.fetchEvents(since: String): ApiResult<EventsResponse> =
    get(EVENTS_PATH, EventsResponse.serializer(), query = mapOf("since" to since))

/** ML-Studio の名前と今の時刻を読む (`GET /info`). 通知の最初の `since` に使う. */
suspend fun StudioClient.fetchInfo(): ApiResult<StudioInfo> =
    get("/info", StudioInfo.serializer())

/**
 * 通知する学習の終わり 1 件.
 *
 * @property job ジョブの識別子. 同じジョブの通知を重ねないためのキーに使う
 * @property problemId 問題の識別子. 通知をタップしたときに選ぶ問題. 分からなければ null
 * @property problemName 問題の名前. 分からなければ null (画面では「-」)
 * @property state 終わったときの状態. [Completed][JobState.Completed], [Stopped][JobState.Stopped], [Failed][JobState.Failed] のどれか
 * @property connection 通知したときの接続先のキー ([connectionKeyOf]). 通知をタップしたとき, 今の接続先と違えば開かないために載せる. 分からなければ null
 * @property loss 完了した学習の最終エポックの loss. 中断と失敗のとき, 曲線に loss が無いとき, 曲線を読めなかったときは null
 */
data class FinishedTraining(
    val job: String,
    val problemId: String?,
    val problemName: String?,
    val state: JobState,
    val connection: Int? = null,
    val loss: FinalLoss? = null,
)

/**
 * 曲線の最後の点にある loss. 通知の本文に付ける.
 *
 * @property validation 検証の loss (`valid/loss`) なら true, 学習の loss (`train/loss`) なら false
 * @property value loss の値
 * @property epoch その点のエポック
 */
data class FinalLoss(val validation: Boolean, val value: Double, val epoch: Double)

/** 検証の loss を表す系列の名前. */
const val VALID_LOSS_SERIES = "valid/loss"

/** 学習の loss を表す系列の名前. */
const val TRAIN_LOSS_SERIES = "train/loss"

/**
 * 曲線から最後の loss を選ぶ. 検証の loss の最後の点があればそれを, 無ければ学習の loss の最後の点を使う. どちらも無ければ null.
 */
fun Curve.finalLoss(): FinalLoss? {
    series.firstOrNull { it.name == VALID_LOSS_SERIES }?.pairs?.lastOrNull()
        ?.let { return FinalLoss(validation = true, value = it.value, epoch = it.epoch) }
    return series.firstOrNull { it.name == TRAIN_LOSS_SERIES }?.pairs?.lastOrNull()
        ?.let { FinalLoss(validation = false, value = it.value, epoch = it.epoch) }
}

/** 通知する状態か. 終わった 3 つだけ (動いている途中と, 未知の値は通知しない). */
val JobState.isFinished: Boolean
    get() = this == JobState.Completed || this == JobState.Stopped || this == JobState.Failed

/**
 * 確認の後に, 短い間隔 (約 1 分) の確認を続けるかを決める.
 *
 * アプリが前面にある間は続ける (開いている間に終わった学習をすぐ通知するため).
 * 前面に無いときは, ML-Studio で学習が動いている間だけ続ける (動いている学習が無ければ, 定期の確認で足りるため).
 * 完了したジョブを見つけた回の後も, 1 回だけ続ける (新しい結果を次の定期の確認まで待たせないため).
 * 通知しない時間帯の間と接続先が無いときは続けない (問い合わせないので, 短い間隔にしても意味が無いため).
 *
 * @param result 今の回の結果. 確認が例外で終わったときは null
 * @param foreground アプリが前面にあるか
 */
fun shouldCheckSoon(result: PollResult?, foreground: Boolean): Boolean =
    when (result) {
        PollResult.Quiet, PollResult.NoConnection -> false
        is PollResult.Checked -> foreground || (result.running ?: 0) > 0 || result.completed
        else -> foreground
    }

/** 1 回の確認の結果. 主にテストで何が起きたかを見るために返す. */
sealed interface PollResult {
    /** 接続先を保存していない. 何もしない. */
    data object NoConnection : PollResult

    /** 最初の回. 基準の時刻を保存しただけで, 通知は表示していない. */
    data object Started : PollResult

    /** 通知しない時間帯の間. 問い合わせず, `since` も進めない (時間帯が終わった後の最初の確認でまとめて通知する). */
    data object Quiet : PollResult

    /**
     * 確認できた. [shown] は, 通知する種類に絞った後の, 完了通知などを表示した件数 (オフにした種類は数えない).
     * [warned] は, 学習の警告を通知した件数. [results] は, 新しい結果を通知した件数.
     * [running] は, ML-Studio で動いている学習の数 (古い ML-Studio では null).
     * [completed] は, この回の応答に完了したジョブがあったか (通知する種類に絞る前に数える).
     * 真なら, 次の短い間隔の確認で新しい結果を読む (結果は完了の少し後に一覧に載ることがあるため).
     */
    data class Checked(
        val shown: Int,
        val warned: Int = 0,
        val results: Int = 0,
        val running: Int? = null,
        val completed: Boolean = false,
    ) : PollResult

    /** 確認できなかった. 次の回を待つ. */
    data class Failed(val problem: ApiProblem) : PollResult
}

/**
 * 学習の終わりを 1 回確認して, 終わったジョブを通知する.
 *
 * Android に頼らない作りにして JVM の単体テストで動かせるようにし, 通知を表示する部分 ([show]) は引数で受ける
 * (WorkManager の仕事 (`TrainingEventsWorker`) が通知を表示するものを渡す).
 * ML-Studio への問い合わせは [StudioClient] を通す (宛先の確認, 時間切れ, 本文の上限などを他の画面と同じにするため).
 *
 * 同じジョブを 2 度通知しない作り:
 * - ML-Studio は `since < finished_at <= now` のジョブだけを返し, 応答の `now` を次の `since` にすると重ならない
 * - 通知した後に `since` を書く. 書く前に止まっても, 同じジョブの通知は同じタグ (ジョブの識別子) で表示するので置き換わるだけで重ならない
 *
 * @param client 保存した接続先の ML-Studio に問い合わせる層
 * @param store 接続先と `since` の保存
 * @param kinds 通知する終わりの種類を読む処理. 確認のたびに呼ぶ (設定を変えたらすぐ効くため).
 *   オフにした種類の終わりは通知しないが, `since` は今までどおり進める (オンに戻したときに古い終わりをまとめて通知しないため)
 * @param quiet 今が通知しない時間帯か. 確認のたびに呼ぶ. 真の間は問い合わせず, `since` も進めない
 *   (時間帯の間に終わった学習は捨てず, 時間帯が終わった後の最初の確認で, 同じ「ほか N 件」のまとめ方で通知する)
 * @param showWarnings 学習の警告を通知する処理 (1 件 1 通知). 通知が許されていなければ何も表示しなくてよい.
 *   警告の確認は完了の確認と同じ回で行い, 判定は [decideWarnings] が行う
 * @param showResults 新しい結果を通知する処理 (1 件 1 通知). 通知が許されていなければ何も表示しなくてよい.
 *   結果の確認は完了の確認と同じ回で行い, 判定は [decideResults] が行う.
 *   結果の一覧は問題ごとに取得するので, ML-Studio に全ての問題の新しい結果を返すエンドポイントがあれば, 1 回のリクエストにできる
 * @param show 終わった学習を通知する処理. 1 つ目は 1 件ずつ通知する分, 2 つ目は上限を超えて個別には通知しない件数
 *   (「ほか N 件」の 1 つの通知にまとめる). 通知が許されていなければ何も表示しなくてよい
 */
class TrainingEventsPoller(
    private val client: StudioClient,
    private val store: ConnectionStore,
    private val kinds: suspend () -> NotificationKinds = { NotificationKinds.All },
    private val quiet: suspend () -> Boolean = { false },
    private val showWarnings: (alerts: List<WarningAlert>) -> Unit = {},
    private val showResults: (alerts: List<ResultAlert>) -> Unit = {},
    private val show: (items: List<FinishedTraining>, overflow: Int) -> Unit,
) {
    /**
     * 確認を 1 回行う. 接続できない, 401 などの失敗は通知せずに [PollResult.Failed] で返す (次の回を待つ).
     *
     * @param full 真なら全てを確認する (定期の確認). 偽なら短い間隔の確認で, 学習の終わりだけを読む.
     *   学習の警告は読まない (ML-Studio の警告の判定は軽くないため. 次の定期の確認で読む).
     *   新しい結果は, この回に完了したジョブがあったときと [results] が真のときだけ読む
     * @param results 短い間隔の確認で, 完了したジョブが無くても新しい結果を読むか.
     *   前の回で完了を見つけたときに真にする (結果は完了の少し後に一覧に載ることがあるため)
     */
    suspend fun poll(full: Boolean = true, results: Boolean = false): PollResult {
        // first は Flow の最初の値を 1 つだけ読む
        val connection = store.connection.first() ?: return PollResult.NoConnection

        // since が無いのは最初の回 (接続した直後と, 接続先を替えた後). 基準を決めるだけで通知しない
        // (接続する前に終わった学習をまとめて通知しないため)
        val since = store.eventsSince() ?: return start(connection)

        // 通知しない時間帯の間は何もしない. since を残すので, 間に終わった学習は時間帯の後の確認で読める
        if (quiet()) return PollResult.Quiet

        // 警告は完了の確認の失敗に引きずられないよう, 先に別に確認する.
        // 警告の処理で例外が出ても, 完了の確認は続ける (取り消しだけはそのまま伝える)
        val warned = if (full) guarded { checkWarnings(connection) } else 0

        // 結果も警告と同じように, 完了の確認の失敗の影響を受けないよう別に確認する
        var newResults = if (full) guarded { checkResults(connection) } else 0

        val response = when (val result = client.fetchEvents(since)) {
            is ApiResult.Ok -> result.value
            is ApiResult.Failed -> {
                // 400 は since を読めなかったとき. 同じ値で送り続けても直らないので, 基準を決め直す
                if (result.problem == ApiProblem.UnexpectedStatus(400)) store.saveEventsSince(connection, null)
                return PollResult.Failed(result.problem)
            }
        }

        // 読んでいる間に別の ML-Studio へ切り替わっていたら, 応答は前の ML-Studio の since で読んだものなので捨てる
        // (別の ML-Studio の学習として通知しないため)
        if (store.connection.first() != connection) return PollResult.NoConnection

        // 通知する種類だけに絞る. 「ほか N 件」も, 通知する分だけで数える
        val allowed = kinds()
        val all = finishedOf(response.items, allowed)
        // 新しい MAX_NOTIFICATIONS 件だけを 1 件ずつ通知し, 超えた古い分は件数だけ数えて 1 つにまとめる (取りこぼしを見えるように)
        val finished = all.takeLast(MAX_NOTIFICATIONS)
        val overflow = all.size - finished.size
        if (all.isNotEmpty()) {
            val named = finished.withNames(connectionKeyOf(connection.url))
            // 曲線を読んでいる間に接続先が替わったら, 前の ML-Studio の学習なので通知せず, since も進めない.
            // 宛先だけを読んで比べる (トークンを復号せず, 読めなくても何も消さないため)
            if (store.activeUrl() != connection.url) return PollResult.NoConnection
            show(named, overflow)
        }

        // now が無い応答は次の since にできない. 同じ since のまま次の回に再読み込みする
        response.now?.let { store.saveEventsSince(connection, it) }

        // 短い間隔の確認では, 完了の後にだけ新しい結果を読む (完了で推論パッケージができるため)
        val completed = response.items.any { it.jobState == JobState.Completed }
        if (!full && (completed || results)) newResults = guarded { checkResults(connection) }
        return PollResult.Checked(all.size, warned, newResults, response.running, completed)
    }

    /** [block] を動かし, 例外が出たら 0 を返す. 取り消しだけはそのまま伝える. */
    private suspend fun guarded(block: suspend () -> Int): Int =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            0
        }

    /**
     * 新しい結果を 1 回確認して通知し, 通知した件数を返す.
     *
     * 「新しい結果」のスイッチがオフの間は, 結果を取得しない. 保存した確認済みの結果と `since` は消す.
     * オンに戻したときに, オフにしていた間の結果をまとめて通知しないため (次の確認が初回になる).
     * 問題の一覧 (通知に載せる名前) を取得できないときは, 何も通知せず, 保存も変えない.
     * 取得している間に接続先が切り替わったときは, 前の ML-Studio の結果なので通知せず, 保存もしない.
     *
     * 結果は `GET /results/recent?since=` の 1 回のリクエストで取得する (問題の数によらず, 問題の一覧と合わせて 2 回).
     * 古い ML-Studio にはこのエンドポイントが無い (404) ので, 問題ごとの取得に戻す ([checkResultsPerProblem]).
     * `since` は学習の終わりの `since` とは別に保存し, 進め方は [shouldAdvanceResultsSince] が決める.
     */
    private suspend fun checkResults(connection: Connection): Int {
        if (!kinds().results) {
            if (store.resultsSeen() != null || store.resultsSince() != null) store.saveResultsSeen(connection, null)
            return 0
        }
        val problems = when (val result = client.fetchProblems()) {
            is ApiResult.Ok -> result.value.filter { isIdentifier(it.id) }
            is ApiResult.Failed -> return 0
        }
        val since = store.resultsSince()
        if (since == null) {
            // 基準が無いのは, 接続した直後, オンに戻した後, 前のバージョンから更新した後. 全件を返す手段が無いので,
            // 今の時刻を基準にして, 今ある結果は通知しない. 前のバージョンの確認済みの記録が残っていれば, この回だけ問題ごとの取得で通知する.
            // 問題ごとの取得に失敗した回は基準を保存しない (更新前の最後の確認から今までの結果を取りこぼさないため)
            val now = when (val info = client.fetchInfo()) {
                is ApiResult.Ok -> info.value.now ?: return 0
                is ApiResult.Failed -> return 0
            }
            if (store.activeUrl() != connection.url) return 0
            if (store.resultsSeen() == null) {
                store.saveResultsSince(connection, initialResultsSince(now))
                return 0
            }
            val notified = checkResultsPerProblem(connection, problems) ?: return 0
            store.saveResultsSince(connection, initialResultsSince(now))
            return notified
        }
        val response = when (val result = client.fetchRecentResults(since)) {
            is ApiResult.Ok -> result.value
            is ApiResult.Failed -> {
                when (result.problem) {
                    // 古い ML-Studio. since は進めず, 問題ごとの取得に戻す (ML-Studio を更新したら, この since から続ける)
                    ApiProblem.NotFound -> return checkResultsPerProblem(connection, problems) ?: 0
                    // ML-Studio が since を受け付けなかったとき (400). 同じ値で送り続けても直らないので, 基準を決め直す
                    ApiProblem.UnexpectedStatus(400) -> store.saveResultsSince(connection, null)
                    else -> {}
                }
                return 0
            }
        }
        // 接続先の URL だけを読んで比べる (トークンを復号せず, 読めなくても何も消さないため)
        if (store.activeUrl() != connection.url) return 0
        val names = problems.associate { it.id to it.displayName }
        val listed = response.items
            .filter { isIdentifier(it.id) && it.problem in names }
            .map { ListedResult(it.problem, names.getValue(it.problem), it.id) }
        val seen = store.resultsSeen()
        // 応答の結果は since より後なので, 記録が無くても新しい結果として扱う (空の記録から始める)
        val decision = decideResults(
            listed = listed,
            seen = seen ?: emptyList(),
            problems = problems.mapTo(hashSetOf()) { it.id },
            connection = connectionKeyOf(connection.url),
        )
        // 通知の上限で次の確認に持ち越した結果があるか. あれば since を進めず, 次の確認で同じ範囲から続ける.
        // 問題の一覧に無い問題の結果 (一覧を取得した後に作られた問題) があるときも進めない (名前が無く通知できないため)
        val known = seen.orEmpty().toHashSet()
        val deferred = listed.map { it.key }.distinct().count { it !in known } > decision.alerts.size ||
            response.items.any { isIdentifier(it.id) && it.problem !in names }
        // 通知した後に保存する. 保存する前に止まったときは, 次の確認で同じ通知を表示する (tag が同じなので置き換わる)
        if (decision.alerts.isNotEmpty()) showResults(decision.alerts)
        decision.seen?.takeIf { it != seen }?.let { store.saveResultsSeen(connection, it) }
        if (shouldAdvanceResultsSince(response, deferred)) store.saveResultsSince(connection, response.now)
        return decision.alerts.size
    }

    /**
     * 問題ごとの `GET /problems/{problem}/results` で新しい結果を確認して通知する (古い ML-Studio の取得).
     * 全ての問題の結果を取得できなかったときと, 取得する間に接続先が切り替わったときは, 何も通知せず, 保存も変えず, null を返す.
     */
    private suspend fun checkResultsPerProblem(connection: Connection, problems: List<Problem>): Int? {
        val read = collectListedResults(problems) { client.fetchResults(it) }
        if (read.allFailed) return null
        if (store.activeUrl() != connection.url) return null
        val decision = decideResults(
            listed = read.items,
            seen = store.resultsSeen(),
            problems = problems.mapTo(hashSetOf()) { it.id },
            connection = connectionKeyOf(connection.url),
            complete = read.complete,
        )
        if (decision.alerts.isNotEmpty()) showResults(decision.alerts)
        decision.seen?.let { store.saveResultsSeen(connection, it) }
        return decision.alerts.size
    }

    /**
     * 学習の警告を 1 回確認して通知し, 通知した件数を返す.
     *
     * 「学習の警告」のスイッチがオフの間は, 動いている学習の一覧を読まない (ML-Studio の警告の判定は軽くないため).
     * 一覧を読めなかったときは, 何も通知せず, 保存した警告も変えない.
     * 読んでいる間に接続先が切り替わったときは, 前の ML-Studio の学習なので通知せず, 保存もしない.
     */
    private suspend fun checkWarnings(connection: Connection): Int {
        if (!kinds().warning) return 0
        val list = when (val result = client.fetchRunningJobs()) {
            is ApiResult.Ok -> result.value
            is ApiResult.Failed -> return 0
        }
        val running = list.items
        // 接続先の URL だけを読んで比べる (トークンを復号せず, 読めなくても何も消さないため)
        if (store.activeUrl() != connection.url) return 0
        val decision = decideWarnings(
            running = running.filter { isIdentifier(it.job.job) && isIdentifier(it.problem) },
            notified = store.warningsNotified(),
            connection = connectionKeyOf(connection.url),
            // 一部しか読めなかった回は, 一覧に無いジョブの保存を消さない
            partial = list.truncated || list.failed > 0,
        )
        // 通知した後に保存する. 保存する前に止まったときは, 次の回で同じ通知を表示する (tag が同じなので置き換わる)
        if (decision.alerts.isNotEmpty()) showWarnings(decision.alerts)
        store.saveWarningsNotified(connection, decision.notified)
        return decision.alerts.size
    }

    /** 最初の回. `GET /info` の `now` を基準の `since` にして保存する. */
    private suspend fun start(connection: Connection): PollResult =
        when (val result = client.fetchInfo()) {
            is ApiResult.Ok -> {
                result.value.now?.let {
                    store.saveEventsSince(connection, it)
                    // 結果の基準も決める (接続する前にあった結果は通知しない). 既にあれば上書きしない
                    // (学習の終わりの since だけが 400 で消えた回に, 通知前の結果を取りこぼさないため).
                    // 古い ML-Studio では, 次の確認で今ある結果を記録する
                    if (kinds().results && store.resultsSince() == null) store.saveResultsSince(connection, initialResultsSince(it))
                }
                // 失敗しても, 次の確認で基準を決める
                try {
                    checkResults(connection)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                PollResult.Started
            }
            is ApiResult.Failed -> PollResult.Failed(result.problem)
        }

    /**
     * 応答の中の, 通知する終わり. 終わった 3 つの状態のうち [allowed] の種類だけを, 同じジョブは 1 度だけ.
     * 種類で絞ってから重ねを除く (同じジョブが 2 件あっても, 通知する方を落とさないため).
     */
    private fun finishedOf(items: List<TrainingEvent>, allowed: NotificationKinds): List<TrainingEvent> =
        items
            .filter { it.jobState.isFinished && isIdentifier(it.job) && allowed.allows(it.jobState) }
            .distinctBy { it.job }

    /** 問題の名前を `GET /problems` から取得して付ける. 読めなければ, または問題が見つからなければ名前は null. */
    private suspend fun List<TrainingEvent>.withNames(connection: Int): List<FinishedTraining> {
        val names: Map<String, String?> = when (val result = client.fetchProblems()) {
            // 名前が空の問題は null にする (画面は「-」を表示する)
            is ApiResult.Ok -> result.value.associate { it.id to it.name?.takeUnless { name -> name.isBlank() } }
            is ApiResult.Failed -> emptyMap()
        }
        return map { event ->
            // 問題の識別子は通知の中の行き先に入れるので, 形が合わなければ捨てる
            val problem = event.problem?.takeIf { isIdentifier(it) }
            FinishedTraining(event.job, problem, problem?.let { names[it] }, event.jobState, connection, finalLossOf(event))
        }
    }

    /**
     * 完了したジョブの曲線を 1 回読み, 最後の loss を返す. loss は通知に必須ではないので, 完了以外のジョブと, 曲線を読めないとき
     * (通信の失敗, 形が合わない) は null にして, 通知は今までどおり表示する.
     */
    private suspend fun finalLossOf(event: TrainingEvent): FinalLoss? {
        if (event.jobState != JobState.Completed) return null
        return when (val result = client.fetchCurve(event.job)) {
            is ApiResult.Ok -> result.value.finalLoss()
            is ApiResult.Failed -> null
        }
    }

    companion object {
        /** 1 回に 1 件ずつ通知する件数の上限. 超えた分は「ほか N 件」の 1 つにまとめる. */
        const val MAX_NOTIFICATIONS = 10
    }
}
