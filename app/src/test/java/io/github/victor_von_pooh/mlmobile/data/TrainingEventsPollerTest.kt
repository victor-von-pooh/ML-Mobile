package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.github.victor_von_pooh.mlmobile.widget.connectionKeyOf
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** 学習の終わりの確認 ([TrainingEventsPoller]) の, since の扱い, 重複しないこと, 問題の名前の引き方を確認する. */
class TrainingEventsPollerTest {
    private val connection = Connection("http://mac.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345")

    // 通知をタップしたときに今の接続先と合わせるタグ. 通知する件に付く
    private val key = connectionKeyOf(connection.url)

    private val infoJson = """{"name": "ML-Studio", "versions": [1], "now": "2026-12-01T10:00:00+09:00"}"""

    private val problemsJson = """
        {"items": [
          {"id": "p1", "name": "解約の引き止め", "progress": {}},
          {"id": "p2", "name": " ", "progress": {}}
        ]}
    """.trimIndent()

    private fun eventsJson(now: String, vararg items: String) =
        """{"now": "$now", "items": [${items.joinToString(",")}]}"""

    private fun item(job: String, problem: String?, state: String) =
        """{"job": "$job", "problem": ${problem?.let { "\"$it\"" }}, "state": "$state", "finished_at": "2026-12-01T10:05:00+09:00"}"""

    /** 経路ごとに決めた応答を返すネットワークの代わり. 応答の番号は経路ごとに替えられる. */
    private class Fixture(
        val bodies: MutableMap<String, String>,
        val statuses: MutableMap<String, HttpStatusCode> = mutableMapOf(),
    ) {
        val shown = mutableListOf<List<FinishedTraining>>()
        val overflows = mutableListOf<Int>()
        val warnings = mutableListOf<WarningAlert>()
        val resultAlerts = mutableListOf<ResultAlert>()

        /** 真の間は, 警告を通知する処理が例外を投げる (警告の処理の失敗を作るため). */
        var warningsThrow = false

        /** 真の間は, 結果を通知する処理が例外を投げる (結果の処理の失敗を作るため). */
        var resultsThrow = false
        val memory = MemoryDataStore()

        /** 真の間は, 保存した値の読み出しが失敗する (接続先の読み出しの失敗を作るため). */
        var failReads = false
        private val dataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                if (failReads) throw IOException("読めません")
                emitAll(memory.data)
            }

            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) = memory.updateData(transform)
        }
        val store = ConnectionStore(dataStore, FakeTokenCipher())
        var onRequest: suspend (String) -> Unit = {}
        val engine = MockEngine { request ->
            // 経路の頭 (/api/mobile/v1) を除いた所で振り分ける
            val path = request.url.encodedPath.removePrefix(StudioApi.BASE_PATH)
            onRequest(path)
            respond(
                bodies[path] ?: "{}",
                statuses[path] ?: HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        var kinds = NotificationKinds.All
        var quiet = false
        val poller = TrainingEventsPoller(
            StudioClient(store, StudioApi(engine)),
            store,
            { kinds },
            { quiet },
            {
                if (warningsThrow) error("通知に失敗しました")
                warnings += it
            },
            showResults = {
                if (resultsThrow) error("通知に失敗しました")
                resultAlerts += it
            },
        ) { items, overflow ->
            shown += items
            overflows += overflow
        }

        fun requested(path: String) =
            engine.requestHistory.filter { it.url.encodedPath.removePrefix(StudioApi.BASE_PATH) == path }
    }

    private suspend fun fixture(vararg bodies: Pair<String, String>): Fixture =
        Fixture(mutableMapOf(*bodies)).also { it.store.save(connection) }

    @Test
    fun doesNothingWithoutConnection() = runTest {
        val f = Fixture(mutableMapOf())

        assertEquals(PollResult.NoConnection, f.poller.poll())
        assertEquals(0, f.engine.requestHistory.size)
    }

    @Test
    fun firstRunSavesInfoNowAndDoesNotNotify() = runTest {
        val f = fixture("/info" to infoJson, "/events" to eventsJson("x", item("j1", "p1", "completed")))

        assertEquals(PollResult.Started, f.poller.poll())

        assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())
        assertEquals(emptyList<Any>(), f.shown)
        // 最初の回は /events を呼ばない
        assertEquals(0, f.requested("/events").size)
    }

    @Test
    fun firstRunWithoutNowKeepsSinceEmpty() = runTest {
        val f = fixture("/info" to """{"name": "ML-Studio", "versions": [1]}""")

        assertEquals(PollResult.Started, f.poller.poll())

        assertNull(f.store.eventsSince())
    }

    @Test
    fun sendsSinceEncodedAndSavesResponseNow() = runTest {
        val f = fixture("/events" to eventsJson("2026-12-01T10:15:00+09:00"))
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        // 結果の確認も問題の一覧を読むので, ここではオフにする (終わった学習が無い回に名前を取得しないことを確認するため)
        f.kinds = NotificationKinds(results = false)

        assertEquals(PollResult.Checked(0), f.poller.poll())

        // 時差の + は URL の中で空白に読まれるので %2B で送る
        assertEquals("since=2026-12-01T10%3A00%3A00%2B09%3A00", f.requested("/events").single().url.encodedQuery)
        assertEquals("2026-12-01T10:15:00+09:00", f.store.eventsSince())
        assertEquals(0, f.requested("/problems").size)
    }

    @Test
    fun notifiesFinishedJobsWithProblemNames() = runTest {
        val f = fixture(
            "/events" to eventsJson(
                "2026-12-01T10:15:00+09:00",
                item("j1", "p1", "completed"),
                item("j2", "p1", "stopped"),
                item("j3", "p2", "failed"),
                item("j4", null, "completed"),
                item("j5", "unknown-problem", "completed"),
            ),
            "/problems" to problemsJson,
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

        assertEquals(PollResult.Checked(5, completed = true), f.poller.poll())

        val shown = f.shown.single()
        assertEquals(listOf(0), f.overflows)
        assertEquals(
            listOf(
                FinishedTraining("j1", "p1", "解約の引き止め", JobState.Completed, key),
                FinishedTraining("j2", "p1", "解約の引き止め", JobState.Stopped, key),
                // 名前が空白だけの問題と, 問題の無いジョブと, 一覧に無い問題は名前が null (画面は「-」)
                FinishedTraining("j3", "p2", null, JobState.Failed, key),
                FinishedTraining("j4", null, null, JobState.Completed, key),
                FinishedTraining("j5", "unknown-problem", null, JobState.Completed, key),
            ),
            shown,
        )
    }

    @Test
    fun staysSilentAndKeepsSinceDuringQuietHours() = runTest {
        val f = fixture(
            "/events" to eventsJson("2026-12-01T23:30:00+09:00", item("j1", "p1", "completed")),
            "/problems" to problemsJson,
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        f.quiet = true

        assertEquals(PollResult.Quiet, f.poller.poll())

        // 問い合わせず, 通知せず, since も進めない
        assertEquals(0, f.requested("/events").size)
        assertEquals(emptyList<Any>(), f.shown)
        assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())
    }

    @Test
    fun notifiesEverythingFromQuietHoursTogetherAfterTheyEnd() = runTest {
        val f = fixture(
            "/events" to eventsJson("2026-12-02T07:15:00+09:00", item("j1", "p1", "completed"), item("j2", "p1", "failed")),
            "/problems" to problemsJson,
        )
        f.store.saveEventsSince(connection, "2026-12-01T22:00:00+09:00")
        f.quiet = true
        f.poller.poll()
        f.poller.poll()
        assertEquals(emptyList<Any>(), f.shown)

        f.quiet = false
        assertEquals(PollResult.Checked(2, completed = true), f.poller.poll())

        // 時間帯の前に保存した since で読むので, 間に終わった 2 件をまとめて 1 回で通知する
        assertEquals("since=2026-12-01T22%3A00%3A00%2B09%3A00", f.requested("/events").single().url.encodedQuery)
        assertEquals(listOf("j1", "j2"), f.shown.single().map { it.job })
        assertEquals("2026-12-02T07:15:00+09:00", f.store.eventsSince())
    }

    @Test
    fun overflowIsCountedAcrossQuietHours() = runTest {
        val jobs = (1..12).map { item("j$it", "p1", "stopped") }.toTypedArray()
        val f = fixture("/events" to eventsJson("2026-12-02T07:15:00+09:00", *jobs), "/problems" to problemsJson)
        f.store.saveEventsSince(connection, "2026-12-01T22:00:00+09:00")
        f.quiet = true
        f.poller.poll()
        f.quiet = false

        f.poller.poll()

        assertEquals(TrainingEventsPoller.MAX_NOTIFICATIONS, f.shown.single().size)
        assertEquals(listOf(2), f.overflows)
    }

    @Test
    fun firstRunStillSavesBaseDuringQuietHours() = runTest {
        val f = fixture("/info" to infoJson)
        f.quiet = true

        assertEquals(PollResult.Started, f.poller.poll())

        assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())
    }

    @Test
    fun usesNullNamesWhenProblemsCannotBeRead() = runTest {
        val f = fixture("/events" to eventsJson("2026-12-01T10:15:00+09:00", item("j1", "p1", "completed")))
        f.statuses["/problems"] = HttpStatusCode.InternalServerError
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

        assertEquals(PollResult.Checked(1, completed = true), f.poller.poll())

        assertEquals(listOf(FinishedTraining("j1", "p1", null, JobState.Completed, key)), f.shown.single())
    }

    @Test
    fun skipsStatesThatAreNotFinished() = runTest {
        val f = fixture(
            "/events" to eventsJson(
                "2026-12-01T10:15:00+09:00",
                item("j1", "p1", "running"),
                item("j2", "p1", "finishing"),
                item("j3", "p1", "something-new"),
                // 識別子の形に合わないジョブは経路や通知のタグに使えないので通知しない
                item("bad/job", "p1", "completed"),
            ),
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

        assertEquals(PollResult.Checked(0, completed = true), f.poller.poll())

        assertEquals(emptyList<Any>(), f.shown)
        assertEquals("2026-12-01T10:15:00+09:00", f.store.eventsSince())
    }

    private fun curveJson(vararg series: String) = """{"x": "epoch", "monitor": null, "series": [${series.joinToString(",")}]}"""

    private fun seriesJson(name: String, vararg points: Pair<Int, Double>) =
        """{"name": "$name", "points": [${points.joinToString(",") { "[${it.first}, ${it.second}]" }}]}"""

    private suspend fun completedFixture(curve: String?, vararg extra: Pair<String, String>): Fixture {
        val f = fixture("/events" to eventsJson("2026-12-01T10:15:00+09:00", item("j1", "p1", "completed")), "/problems" to problemsJson, *extra)
        curve?.let { f.bodies["/jobs/j1/curve"] = it }
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        return f
    }

    @Test
    fun addsLastValidationLossToCompletedJob() = runTest {
        val f = completedFixture(
            curveJson(
                seriesJson("train/loss", 1 to 0.9, 10 to 0.2),
                seriesJson("valid/loss", 1 to 0.8, 10 to 0.123),
            ),
        )

        f.poller.poll()

        assertEquals(FinalLoss(validation = true, value = 0.123, epoch = 10.0), f.shown.single().single().loss)
        assertEquals(1, f.requested("/jobs/j1/curve").size)
    }

    @Test
    fun usesTrainingLossWhenNoValidationLoss() = runTest {
        val f = completedFixture(curveJson(seriesJson("train/loss", 1 to 0.9, 5 to 0.25)))

        f.poller.poll()

        assertEquals(FinalLoss(validation = false, value = 0.25, epoch = 5.0), f.shown.single().single().loss)
    }

    @Test
    fun addsNoLossWhenCurveHasNeitherSeries() = runTest {
        val f = completedFixture(curveJson(seriesJson("valid/loss"), seriesJson("other", 1 to 1.0)))

        f.poller.poll()

        assertNull(f.shown.single().single().loss)
    }

    @Test
    fun fallsBackToTrainingLossWhenAllValidationPointsAreNaN() = runTest {
        val f = completedFixture(
            curveJson(
                """{"name": "valid/loss", "points": [[1, null], [2, null]]}""",
                seriesJson("train/loss", 1 to 0.9, 2 to 0.4),
            ),
        )

        f.poller.poll()

        assertEquals(FinalLoss(false, 0.4, 2.0), f.shown.single().single().loss)
    }

    @Test
    fun skipsNaNLastPointAndUsesPreviousOne() = runTest {
        val f = completedFixture(
            curveJson("""{"name": "valid/loss", "points": [[1, 0.8], [2, 0.6], [3, null]]}"""),
        )

        f.poller.poll()

        assertEquals(FinalLoss(true, 0.6, 2.0), f.shown.single().single().loss)
    }

    @Test
    fun fallsBackToTrainingLossWhenValidationSeriesIsEmpty() = runTest {
        val f = completedFixture(curveJson(seriesJson("valid/loss"), seriesJson("train/loss", 1 to 0.7)))

        f.poller.poll()

        assertEquals(FinalLoss(false, 0.7, 1.0), f.shown.single().single().loss)
    }

    @Test
    fun choosesPointWithLargestEpochWhenPointsAreUnordered() = runTest {
        val f = completedFixture(curveJson(seriesJson("valid/loss", 5 to 0.2, 1 to 0.9, 10 to 0.1, 3 to 0.5)))

        f.poller.poll()

        assertEquals(FinalLoss(true, 0.1, 10.0), f.shown.single().single().loss)
    }

    // since を残したまま宛先だけを書き替える (ConnectionStore.save は宛先が違うと since を自分で消すので, 保存の値を直接書く)
    private suspend fun replaceActiveUrl(f: Fixture, url: String?) {
        f.memory.edit { preferences ->
            if (url == null) preferences.remove(stringPreferencesKey("url")) else preferences[stringPreferencesKey("url")] = url
        }
    }

    private val sinceBefore = "2026-12-01T10:00:00+09:00"

    @Test
    fun doesNotNotifyOrAdvanceSinceWhenConnectionChangesWhileReadingCurve() = runTest {
        val f = completedFixture(curveJson(seriesJson("valid/loss", 1 to 0.5)))
        // 曲線を読んでいる最中に, 接続先の宛先だけが替わったことにする
        f.onRequest = { path -> if (path == "/jobs/j1/curve") replaceActiveUrl(f, "http://other.example.ts.net:8000") }

        assertEquals(PollResult.NoConnection, f.poller.poll())

        assertEquals(emptyList<Any>(), f.shown)
        // 実装が since を進めていれば, ここが 10:15 になる
        assertEquals(sinceBefore, f.store.eventsSince())
    }

    @Test
    fun doesNotNotifyWhenConnectionIsForgottenWhileReadingCurve() = runTest {
        val f = completedFixture(curveJson(seriesJson("valid/loss", 1 to 0.5)))
        // 曲線を読んでいる最中に, 接続先が消えた (activeUrl が null) ことにする
        f.onRequest = { path -> if (path == "/jobs/j1/curve") replaceActiveUrl(f, null) }

        assertEquals(PollResult.NoConnection, f.poller.poll())

        assertEquals(emptyList<Any>(), f.shown)
        assertEquals(sinceBefore, f.store.eventsSince())
    }

    @Test
    fun doesNotNotifyOrAdvanceSinceWhenReadingActiveUrlFails() = runTest {
        val f = completedFixture(curveJson(seriesJson("valid/loss", 1 to 0.5)))
        // 曲線を読んだ後の, 宛先の読み出しが失敗する
        f.onRequest = { path -> if (path == "/jobs/j1/curve") f.failReads = true }

        // 例外は仕事 (TrainingEventsWorker) が受けて次の回を待つ
        assertThrows(IOException::class.java) { runBlocking { f.poller.poll() } }

        f.failReads = false
        assertEquals(emptyList<Any>(), f.shown)
        assertEquals(sinceBefore, f.store.eventsSince())
    }

    @Test
    fun notifiesWithoutLossWhenCurveCannotBeRead() = runTest {
        val f = completedFixture(null)
        f.statuses["/jobs/j1/curve"] = HttpStatusCode.InternalServerError

        assertEquals(PollResult.Checked(1, completed = true), f.poller.poll())

        assertEquals(listOf(FinishedTraining("j1", "p1", "解約の引き止め", JobState.Completed, key)), f.shown.single())
        // 通知は表示し, since も進む
        assertEquals("2026-12-01T10:15:00+09:00", f.store.eventsSince())
    }

    @Test
    fun doesNotReadCurveForStoppedFailedOrOverflowJobs() = runTest {
        val items = (1..12).map { item("c$it", "p1", "completed") } + item("s1", "p1", "stopped") + item("f1", "p1", "failed")
        val f = fixture("/events" to eventsJson("2026-12-01T10:15:00+09:00", *items.toTypedArray()), "/problems" to problemsJson)
        f.bodies["/jobs/c12/curve"] = curveJson(seriesJson("valid/loss", 1 to 0.5))
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

        f.poller.poll()

        // 通知する 10 件のうち完了の分だけ読む. 「ほか N 件」に回る古い分と, 中断と失敗は読まない
        val read = f.engine.requestHistory.map { it.url.encodedPath.removePrefix(StudioApi.BASE_PATH) }.filter { it.endsWith("/curve") }
        assertEquals(8, read.size)
        for (job in listOf("s1", "f1", "c1", "c2", "c3", "c4")) assertFalse(job, "/jobs/$job/curve" in read)
        assertEquals(4, f.overflows.single())
        assertEquals(FinalLoss(true, 0.5, 1.0), f.shown.single().first { it.job == "c12" }.loss)
    }

    @Test
    fun doesNotNotifyTheSameJobTwice() = runTest {
        val f = fixture(
            "/events" to eventsJson(
                "2026-12-01T10:15:00+09:00",
                item("j1", "p1", "completed"),
                // 同じ応答の中の同じジョブは 1 度だけ
                item("j1", "p1", "completed"),
            ),
            "/problems" to problemsJson,
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

        f.poller.poll()
        assertEquals(listOf("j1"), f.shown.single().map { it.job })

        // 次の回は, 前の応答の now を since に送る. ML-Studio はそれより後のジョブだけを返す
        f.bodies["/events"] = eventsJson("2026-12-01T10:30:00+09:00")
        f.poller.poll()

        assertEquals("since=2026-12-01T10%3A15%3A00%2B09%3A00", f.requested("/events").last().url.encodedQuery)
        assertEquals(1, f.shown.size)
        assertEquals("2026-12-01T10:30:00+09:00", f.store.eventsSince())
    }

    @Test
    fun notifiesAtMostTenNewestAndCountsTheRest() = runTest {
        val jobs = (1..12).map { item("j$it", "p1", "completed") }.toTypedArray()
        val f = fixture("/events" to eventsJson("2026-12-01T10:15:00+09:00", *jobs), "/problems" to problemsJson)
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

        assertEquals(PollResult.Checked(12, completed = true), f.poller.poll())

        assertEquals((3..12).map { "j$it" }, f.shown.single().map { it.job })
        // 超えた古い 2 件は「ほか 2 件」にまとめる
        assertEquals(listOf(2), f.overflows)
        assertEquals("2026-12-01T10:15:00+09:00", f.store.eventsSince())
    }

    @Test
    fun keepsSinceAndDoesNotNotifyOnFailures() = runTest {
        val cases = mapOf(
            HttpStatusCode.Unauthorized to ApiProblem.Unauthorized,
            HttpStatusCode.TooManyRequests to ApiProblem.TooManyFailures,
            HttpStatusCode.BadGateway to ApiProblem.ServerError(502),
            HttpStatusCode.NotFound to ApiProblem.NotFound,
        )
        for ((status, problem) in cases) {
            // 本番と同じように /training/running も返す (返さないと警告の確認が途中で止まる)
            val f = fixture("/events" to "{}", "/training/running" to runningJson())
            f.statuses["/events"] = status
            f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

            assertEquals(PollResult.Failed(problem), f.poller.poll())

            assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())
            assertEquals(emptyList<Any>(), f.shown)
        }
    }

    @Test
    fun jobsFinishedWhileUnreachableAreNotifiedOnceWhenItReturns() = runTest {
        val f = fixture(
            "/events" to eventsJson("2026-12-01T11:00:00+09:00", item("j1", "p1", "completed"), item("j2", "p1", "failed")),
            "/problems" to problemsJson,
            "/training/running" to runningJson(),
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

        // 接続を拒否される間は、何回確認しても通知せず、since も進めない
        f.onRequest = { _ -> throw java.net.ConnectException("Connection refused") }
        assertEquals(PollResult.Failed(ApiProblem.Unreachable), f.poller.poll())
        assertEquals(PollResult.Failed(ApiProblem.Unreachable), f.poller.poll())
        assertEquals(emptyList<Any>(), f.shown)
        assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())

        // 戻ると、切れている間に終わった 2 件が表示される. その次の確認では、同じ通知は表示されない
        f.onRequest = {}
        assertEquals(PollResult.Checked(2, completed = true), f.poller.poll())
        assertEquals(listOf("j1", "j2"), f.shown.flatten().map { it.job })
        assertEquals("2026-12-01T11:00:00+09:00", f.store.eventsSince())
        f.bodies["/events"] = eventsJson("2026-12-01T11:15:00+09:00")
        assertEquals(PollResult.Checked(0), f.poller.poll())
        assertEquals(2, f.shown.flatten().size)
    }

    @Test
    fun timeoutKeepsSinceAndDoesNotNotify() = runTest {
        // Tailscale をオフにすると, 接続の拒否ではなく時間切れになることが多い
        val f = fixture("/events" to eventsJson("2026-12-01T11:00:00+09:00", item("j1", "p1", "completed")), "/problems" to problemsJson, "/training/running" to runningJson())
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        f.onRequest = { _ -> throw java.net.SocketTimeoutException("Read timed out") }

        assertEquals(PollResult.Failed(ApiProblem.TimedOut), f.poller.poll())

        assertEquals(emptyList<Any>(), f.shown)
        assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())
        // 戻ると通知が表示される
        f.onRequest = {}
        assertEquals(PollResult.Checked(1, completed = true), f.poller.poll())
        assertEquals(listOf("j1"), f.shown.flatten().map { it.job })
    }

    @Test
    fun unreachableKeepsSince() = runTest {
        val f = fixture()
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        val failing = TrainingEventsPoller(
            StudioClient(f.store, StudioApi(MockEngine { throw java.net.ConnectException("down") })),
            f.store,
        ) { items, _ -> f.shown += items }

        assertEquals(PollResult.Failed(ApiProblem.Unreachable), failing.poll())

        assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())
    }

    @Test
    fun badRequestResetsSinceSoNextRunStartsOver() = runTest {
        val f = fixture("/info" to infoJson)
        f.statuses["/events"] = HttpStatusCode.BadRequest
        f.store.saveEventsSince(connection, "broken")

        assertEquals(PollResult.Failed(ApiProblem.UnexpectedStatus(400)), f.poller.poll())
        assertNull(f.store.eventsSince())

        // 次の回は最初の回と同じに /info の now から始める
        assertEquals(PollResult.Started, f.poller.poll())
        assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())
    }

    @Test
    fun unreadableAnswerKeepsSince() = runTest {
        val f = fixture("/events" to "not json")
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

        assertEquals(PollResult.Failed(ApiProblem.UnreadableBody), f.poller.poll())

        assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())
    }

    @Test
    fun doesNotNotifyDisabledKindsButAdvancesSince() = runTest {
        val f = fixture(
            "/events" to eventsJson(
                "2026-12-01T10:15:00+09:00",
                item("j1", "p1", "completed"),
                item("j2", "p1", "stopped"),
                item("j3", "p1", "failed"),
            ),
            "/problems" to problemsJson,
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        f.kinds = NotificationKinds(completed = false, stopped = true, failed = true)

        assertEquals(PollResult.Checked(2, completed = true), f.poller.poll())

        assertEquals(listOf("j2", "j3"), f.shown.single().map { it.job })
        assertEquals("2026-12-01T10:15:00+09:00", f.store.eventsSince())
    }

    @Test
    fun allKindsOffNotifiesNothingButStillAdvancesSince() = runTest {
        val f = fixture(
            "/events" to eventsJson("2026-12-01T10:15:00+09:00", item("j1", "p1", "completed"), item("j2", "p1", "failed")),
            "/problems" to problemsJson,
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        f.kinds = NotificationKinds(false, false, false, results = false)

        assertEquals(PollResult.Checked(0, completed = true), f.poller.poll())

        assertEquals(emptyList<Any>(), f.shown)
        assertEquals(emptyList<Int>(), f.overflows)
        assertEquals("2026-12-01T10:15:00+09:00", f.store.eventsSince())
        // 通知しない回は問題の一覧も読まない
        assertEquals(0, f.requested("/problems").size)
    }

    @Test
    fun overflowCountsOnlyNotifiedKinds() = runTest {
        // 失敗 12 件の間に完了 3 件. 完了をオフにすると, 数えるのは失敗の 12 件だけ
        val jobs = (1..12).map { item("f$it", "p1", "failed") } + (1..3).map { item("c$it", "p1", "completed") }
        val f = fixture("/events" to eventsJson("2026-12-01T10:15:00+09:00", *jobs.toTypedArray()), "/problems" to problemsJson)
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        f.kinds = NotificationKinds(completed = false)

        assertEquals(PollResult.Checked(12, completed = true), f.poller.poll())

        assertEquals((3..12).map { "f$it" }, f.shown.single().map { it.job })
        assertEquals(listOf(2), f.overflows)
    }

    @Test
    fun allowsOnlyFinishedStatesOfEnabledKinds() {
        val kinds = NotificationKinds(completed = true, stopped = false, failed = true)
        assertEquals(true, kinds.allows(JobState.Completed))
        assertEquals(false, kinds.allows(JobState.Stopped))
        assertEquals(true, kinds.allows(JobState.Failed))
        assertEquals(false, kinds.allows(JobState.Running))
        assertEquals(false, kinds.allows(JobState.Unknown))
    }

    @Test
    fun duplicateJobKeepsTheKindThatIsNotified() = runTest {
        // 同じジョブが「中断」と「完了」で 2 件入った. 完了をオフにしていても, 通知する中断の方を落とさない
        val f = fixture(
            "/events" to eventsJson("2026-12-01T10:15:00+09:00", item("j1", "p1", "completed"), item("j1", "p1", "stopped")),
            "/problems" to problemsJson,
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        f.kinds = NotificationKinds(completed = false)

        assertEquals(PollResult.Checked(1, completed = true), f.poller.poll())

        assertEquals(listOf(JobState.Stopped), f.shown.single().map { it.state })
    }

    @Test
    fun failingToReadKindsKeepsSince() = runTest {
        val f = fixture(
            "/events" to eventsJson("2026-12-01T10:15:00+09:00", item("j1", "p1", "completed")),
            "/problems" to problemsJson,
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        val broken = TrainingEventsPoller(
            StudioClient(f.store, StudioApi(f.engine)),
            f.store,
            { throw java.io.IOException("settings unreadable") },
        ) { items, _ -> f.shown += items }

        try {
            broken.poll()
            org.junit.Assert.fail("例外が伝わるはず")
        } catch (_: java.io.IOException) {
            // 設定を読めない回は通知せず, 次の回に同じ範囲を再読み込みする
        }

        assertEquals(emptyList<Any>(), f.shown)
        assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())
    }

    private fun runningJson(vararg items: String) = """{"items": [${items.joinToString(",")}]}"""

    private fun running(job: String, warning: String?, problem: String = "p1") =
        """{"problem": "$problem", "problem_name": "解約の引き止め", "job": "$job", "state": "running", "started_at": "2026-12-01T09:00:00+09:00", "warning": ${warning?.let { "\"$it\"" }}}"""

    /** 警告の確認を試す下ごしらえ. 学習の終わりは無い回にする. */
    private suspend fun warningFixture(vararg items: String): Fixture {
        val f = fixture("/events" to eventsJson("2026-12-01T10:15:00+09:00"), "/training/running" to runningJson(*items))
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        return f
    }

    @Test
    fun notifiesWarningOnceAndNotAgainForTheSameWarning() = runTest {
        val f = warningFixture(running("j1", "loss_not_finite"))

        assertEquals(PollResult.Checked(0, 1), f.poller.poll())
        assertEquals(PollResult.Checked(0, 0), f.poller.poll())

        assertEquals(listOf(WarningAlert("j1", "p1", "解約の引き止め", TrainingWarning.LossNotFinite, key)), f.warnings)
        assertEquals(mapOf("j1" to "loss_not_finite"), f.store.warningsNotified())
    }

    @Test
    fun noneAndUnknownWarningsAreNotNotified() = runTest {
        val f = warningFixture(running("j1", "none"), running("j2", null), running("j3", "from_the_future"))

        assertEquals(PollResult.Checked(0, 0), f.poller.poll())

        assertEquals(emptyList<WarningAlert>(), f.warnings)
        assertEquals(emptyMap<String, String>(), f.store.warningsNotified())
    }

    @Test
    fun notifiesAgainWhenWarningReturnsAfterNoneOrChanges() = runTest {
        val f = warningFixture(running("j1", "loss_stalled"))
        f.poller.poll()

        f.bodies["/training/running"] = runningJson(running("j1", "none"))
        f.poller.poll()
        assertEquals(emptyMap<String, String>(), f.store.warningsNotified())

        f.bodies["/training/running"] = runningJson(running("j1", "loss_stalled"))
        f.poller.poll()
        f.bodies["/training/running"] = runningJson(running("j1", "loss_not_finite"))
        f.poller.poll()

        assertEquals(
            listOf(TrainingWarning.LossStalled, TrainingWarning.LossStalled, TrainingWarning.LossNotFinite),
            f.warnings.map { it.warning },
        )
    }

    @Test
    fun warningSwitchOffDoesNotReadTheListOrNotify() = runTest {
        val f = warningFixture(running("j1", "loss_stalled"))
        f.kinds = NotificationKinds(warning = false)

        assertEquals(PollResult.Checked(0, 0), f.poller.poll())

        assertEquals(0, f.requested("/training/running").size)
        assertEquals(emptyList<WarningAlert>(), f.warnings)
        // オフの間は保存した警告を変えず, オンに戻したら今の警告を通知する
        f.kinds = NotificationKinds()
        assertEquals(PollResult.Checked(0, 1), f.poller.poll())
    }

    @Test
    fun quietHoursSkipWarningsAndNotifyAfterwards() = runTest {
        val f = warningFixture(running("j1", "loss_stalled"))
        f.quiet = true

        assertEquals(PollResult.Quiet, f.poller.poll())
        assertEquals(0, f.requested("/training/running").size)
        assertEquals(emptyList<WarningAlert>(), f.warnings)

        f.quiet = false
        assertEquals(PollResult.Checked(0, 1), f.poller.poll())
        assertEquals(listOf("j1"), f.warnings.map { it.job })
    }

    @Test
    fun failedListKeepsNotifiedWarnings() = runTest {
        val f = warningFixture(running("j1", "loss_stalled"))
        f.poller.poll()

        f.statuses["/training/running"] = HttpStatusCode.BadGateway
        f.poller.poll()

        assertEquals(mapOf("j1" to "loss_stalled"), f.store.warningsNotified())
        assertEquals(1, f.warnings.size)
    }

    @Test
    fun oldStudioWithoutWarningShowsNothing() = runTest {
        // 古い ML-Studio: 新しい経路が 404 で, 問題ごとの一覧に warning が無い
        val f = fixture(
            "/events" to eventsJson("2026-12-01T10:15:00+09:00"),
            "/problems" to problemsJson,
            "/problems/p1/training" to """{"items": [{"job": "j1", "state": "running"}]}""",
            "/problems/p2/training" to """{"items": []}""",
        )
        f.statuses["/training/running"] = HttpStatusCode.NotFound
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

        assertEquals(PollResult.Checked(0, 0), f.poller.poll())

        assertEquals(emptyList<WarningAlert>(), f.warnings)
    }

    @Test
    fun noticeRemainsForWarningsBeyondTheLimit() = runTest {
        val jobs = (1..12).map { running("j$it", "loss_stalled") }
        val f = warningFixture(*jobs.toTypedArray())

        assertEquals(PollResult.Checked(0, 10), f.poller.poll())
        assertEquals(PollResult.Checked(0, 2), f.poller.poll())

        assertEquals((1..12).map { "j$it" }, f.warnings.map { it.job })
    }

    @Test
    fun truncatedListKeepsNotifiedWarningsOfJobsNotInTheList() = runTest {
        val f = warningFixture(running("j1", "loss_stalled"), running("j2", "loss_stalled"))
        f.poller.poll()

        // 50 件で切られた回: j1 は一覧に無い. j2 は警告が消え, j3 に新しい警告が付いた
        f.bodies["/training/running"] = """{"truncated": true, "items": [${running("j2", "none")},${running("j3", "loss_not_finite")}]}"""
        f.poller.poll()

        assertEquals(mapOf("j1" to "loss_stalled", "j3" to "loss_not_finite"), f.store.warningsNotified())

        // 次の回で j1 がまた一覧に現れても, もう一度は通知しない
        f.bodies["/training/running"] = runningJson(running("j1", "loss_stalled"))
        f.poller.poll()
        assertEquals(listOf("j1", "j2", "j3"), f.warnings.map { it.job })
    }

    @Test
    fun partialListWithFailedProblemsKeepsNotifiedWarnings() = runTest {
        // 古い ML-Studio: 問題ごとに読み, p2 の一覧を読めなかった (failed が 1)
        val f = fixture(
            "/events" to eventsJson("2026-12-01T10:15:00+09:00"),
            "/problems" to problemsJson,
            "/problems/p1/training" to """{"items": [{"job": "j1", "state": "running", "warning": "loss_stalled"}]}""",
            "/problems/p2/training" to """{"items": [{"job": "j2", "state": "running", "warning": "loss_stalled"}]}""",
        )
        f.statuses["/training/running"] = HttpStatusCode.NotFound
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        f.poller.poll()
        assertEquals(setOf("j1", "j2"), f.store.warningsNotified().keys)

        f.statuses["/problems/p2/training"] = HttpStatusCode.BadGateway
        f.poller.poll()

        assertEquals(setOf("j1", "j2"), f.store.warningsNotified().keys)
        assertEquals(2, f.warnings.size)
    }

    @Test
    fun warningFailureDoesNotStopFinishedCheck() = runTest {
        val f = fixture(
            "/events" to eventsJson("2026-12-01T10:15:00+09:00", item("j9", "p1", "completed")),
            "/problems" to problemsJson,
            "/training/running" to runningJson(running("j1", "loss_stalled")),
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        f.warningsThrow = true

        assertEquals(PollResult.Checked(1, 0, completed = true), f.poller.poll())

        assertEquals(listOf("j9"), f.shown.single().map { it.job })
        assertEquals("2026-12-01T10:15:00+09:00", f.store.eventsSince())
    }

    @Test
    fun switchingStudioForgetsNotifiedWarnings() = runTest {
        val f = warningFixture(running("j1", "loss_stalled"))
        f.poller.poll()

        f.store.save(Connection("http://other.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))

        assertEquals(emptyMap<String, String>(), f.store.warningsNotified())
    }

    // ---- 新しい結果の通知 ----

    private fun resultsJson(vararg ids: String) =
        """{"items": [${ids.joinToString(",") { """{"id": "$it", "bundle": "b1", "kind": "image", "created_at": "2026-12-01T09:00:00+09:00"}""" }}]}"""

    /** 結果の確認を試す準備. 学習の終わりは無い回にする. p1 と p2 の結果の一覧を決める. */
    private suspend fun resultFixture(p1: List<String>, p2: List<String> = emptyList()): Fixture {
        val f = fixture(
            "/events" to eventsJson("2026-12-01T10:15:00+09:00"),
            "/problems" to problemsJson,
            // 学習の警告 (既定でオン) の確認も同じ回に動くので, 空の一覧を返す
            "/training/running" to runningJson(),
            "/problems/p1/results" to resultsJson(*p1.toTypedArray()),
            "/problems/p2/results" to resultsJson(*p2.toTypedArray()),
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        // 古い ML-Studio (新しい結果をまとめて返す経路が無い) として, 問題ごとの取得を試す
        f.statuses["/results/recent"] = HttpStatusCode.NotFound
        f.store.saveResultsSince(connection, "2026-12-01T10:00:00+09:00")
        return f
    }

    @Test
    fun firstCheckOnlyRemembersExistingResults() = runTest {
        val f = resultFixture(listOf("r1", "r2"), listOf("r3"))
        // since が無い初回. 今ある結果は通知せず, 記録する
        f.store.saveEventsSince(connection, null)
        f.bodies["/info"] = infoJson

        assertEquals(PollResult.Started, f.poller.poll())

        assertEquals(emptyList<ResultAlert>(), f.resultAlerts)
        assertEquals(listOf("p1/r1", "p1/r2", "p2/r3"), f.store.resultsSeen())
    }

    @Test
    fun baselineIsSetOnTheFirstRegularCheckWhenNothingWasRemembered() = runTest {
        val f = resultFixture(listOf("r1"))

        assertEquals(PollResult.Checked(0, 0, 0), f.poller.poll())

        assertEquals(emptyList<ResultAlert>(), f.resultAlerts)
        assertEquals(listOf("p1/r1"), f.store.resultsSeen())
    }

    @Test
    fun notifiesOnlyTheNewResultAndNotAgain() = runTest {
        val f = resultFixture(listOf("r1"), listOf("r3"))
        f.poller.poll()

        f.bodies["/problems/p1/results"] = resultsJson("r2", "r1")
        assertEquals(PollResult.Checked(0, 0, 1), f.poller.poll())
        assertEquals(PollResult.Checked(0, 0, 0), f.poller.poll())

        assertEquals(listOf(ResultAlert("p1", "解約の引き止め", "r2", key)), f.resultAlerts)
        assertEquals(listOf("p1/r1", "p2/r3", "p1/r2"), f.store.resultsSeen())
    }

    @Test
    fun emptyRunningListDoesNotClearSeenResultsAndResultsAreNotified() = runTest {
        // 警告がオンで, 動いている学習が無い (通知済みの警告も無い) 普通の状態
        val f = resultFixture(listOf("r1"))
        f.poller.poll()
        assertEquals(listOf("p1/r1"), f.store.resultsSeen())

        f.bodies["/problems/p1/results"] = resultsJson("r2", "r1")
        f.poller.poll()

        assertEquals(listOf("r2"), f.resultAlerts.map { it.resultId })
        assertEquals(listOf("p1/r1", "p1/r2"), f.store.resultsSeen())
        assertEquals(true, f.requested("/training/running").isNotEmpty())
    }

    @Test
    fun notifiesNewResultOfAnotherProblemWithItsName() = runTest {
        val f = resultFixture(listOf("r1"), listOf("r3"))
        f.poller.poll()

        f.bodies["/problems/p2/results"] = resultsJson("r4", "r3")
        f.poller.poll()

        // 名前が空の問題は識別子を表示する
        assertEquals(listOf(ResultAlert("p2", "p2", "r4", key)), f.resultAlerts)
    }

    @Test
    fun sameResultIdInAnotherProblemIsANewResult() = runTest {
        val f = resultFixture(listOf("r1"), emptyList())
        f.poller.poll()

        f.bodies["/problems/p2/results"] = resultsJson("r1")
        f.poller.poll()

        assertEquals(listOf(ResultAlert("p2", "p2", "r1", key)), f.resultAlerts)
    }

    @Test
    fun partialReadAtFirstCheckDoesNotSetTheBaseline() = runTest {
        val f = resultFixture(listOf("r1"), listOf("r3"))
        f.statuses["/problems/p2/results"] = HttpStatusCode.BadGateway

        f.poller.poll()
        // 読めなかった問題の結果を後で全て新しい結果にしないため, 記録しない
        assertNull(f.store.resultsSeen())

        f.statuses.remove("/problems/p2/results")
        f.poller.poll()
        assertEquals(emptyList<ResultAlert>(), f.resultAlerts)
        assertEquals(listOf("p1/r1", "p2/r3"), f.store.resultsSeen())
    }

    @Test
    fun partialReadKeepsSeenResultsAndDoesNotRepeat() = runTest {
        val f = resultFixture(listOf("r1"), listOf("r3"))
        f.poller.poll()

        // p2 を読めない回に, p1 に新しい結果が増える
        f.statuses["/problems/p2/results"] = HttpStatusCode.BadGateway
        f.bodies["/problems/p1/results"] = resultsJson("r2", "r1")
        f.poller.poll()
        assertEquals(listOf("r2"), f.resultAlerts.map { it.resultId })

        // p2 が戻っても, 確認済みの r3 は通知しない
        f.statuses.remove("/problems/p2/results")
        f.poller.poll()
        assertEquals(listOf("r2"), f.resultAlerts.map { it.resultId })
    }

    @Test
    fun resultsMissingForOneRoundAreNotNotifiedWhenTheyReturn() = runTest {
        val f = resultFixture(listOf("r1", "r0"))
        f.poller.poll()

        // 一部の問題の結果を取得できなかった回は, 一覧から結果が消える
        f.bodies["/problems/p1/results"] = resultsJson("r1")
        f.poller.poll()
        f.bodies["/problems/p1/results"] = resultsJson("r1", "r0")
        f.poller.poll()

        assertEquals(emptyList<ResultAlert>(), f.resultAlerts)
    }

    @Test
    fun failingToReadAllProblemsKeepsTheSavedState() = runTest {
        val f = resultFixture(listOf("r1"))
        f.poller.poll()
        f.statuses["/problems/p1/results"] = HttpStatusCode.BadGateway
        f.statuses["/problems/p2/results"] = HttpStatusCode.BadGateway

        assertEquals(PollResult.Checked(0, 0, 0), f.poller.poll())

        assertEquals(listOf("p1/r1"), f.store.resultsSeen())
    }

    @Test
    fun resultsSwitchOffDoesNotReadResultsAndForgetsSeen() = runTest {
        val f = resultFixture(listOf("r1"))
        f.poller.poll()
        f.kinds = NotificationKinds(results = false)
        val before = f.requested("/problems/p1/results").size

        f.bodies["/problems/p1/results"] = resultsJson("r2", "r1")
        assertEquals(PollResult.Checked(0, 0, 0), f.poller.poll())

        assertEquals(before, f.requested("/problems/p1/results").size)
        assertEquals(emptyList<ResultAlert>(), f.resultAlerts)
        assertNull(f.store.resultsSeen())

        // オンに戻した後は記録するだけで, オフにしていた間の結果 (r2) は通知しない (最初の回は基準の時刻を決め, 次の回で記録する)
        f.kinds = NotificationKinds()
        f.bodies["/info"] = infoJson
        f.poller.poll()
        assertEquals("2026-12-01T09:59:55+09:00", f.store.resultsSince())
        f.poller.poll()
        assertEquals(emptyList<ResultAlert>(), f.resultAlerts)
        assertEquals(listOf("p1/r2", "p1/r1"), f.store.resultsSeen())
    }

    @Test
    fun quietHoursSkipResultsAndNotifyAfterwards() = runTest {
        val f = resultFixture(listOf("r1"))
        f.poller.poll()
        f.bodies["/problems/p1/results"] = resultsJson("r2", "r1")
        f.quiet = true

        assertEquals(PollResult.Quiet, f.poller.poll())
        assertEquals(emptyList<ResultAlert>(), f.resultAlerts)

        f.quiet = false
        assertEquals(PollResult.Checked(0, 0, 1), f.poller.poll())
        assertEquals(listOf("r2"), f.resultAlerts.map { it.resultId })
    }

    @Test
    fun resultsBeyondTheLimitAreNotifiedInTheNextCheck() = runTest {
        val f = resultFixture(listOf("r0"))
        f.poller.poll()
        val ids = (1..12).map { "n$it" }
        f.bodies["/problems/p1/results"] = resultsJson(*ids.toTypedArray(), "r0")

        f.poller.poll()
        assertEquals(ids.take(10), f.resultAlerts.map { it.resultId })

        f.poller.poll()
        assertEquals(ids, f.resultAlerts.map { it.resultId })
    }

    @Test
    fun resultFailureDoesNotStopFinishedCheck() = runTest {
        val f = fixture(
            "/events" to eventsJson("2026-12-01T10:15:00+09:00", item("j9", "p1", "completed")),
            "/problems" to problemsJson,
            "/problems/p1/results" to resultsJson("r1"),
            "/problems/p2/results" to resultsJson(),
        )
        f.store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        f.store.saveResultsSeen(connection, emptyList())
        f.resultsThrow = true

        // 結果の通知で例外が起きても, 完了の通知は表示され, since も進む
        assertEquals(PollResult.Checked(1, 0, 0, completed = true), f.poller.poll())

        assertEquals(listOf("j9"), f.shown.single().map { it.job })
        assertEquals("2026-12-01T10:15:00+09:00", f.store.eventsSince())
    }

    @Test
    fun switchingStudioForgetsSeenResults() = runTest {
        val f = resultFixture(listOf("r1"))
        f.poller.poll()

        f.store.save(Connection("http://other.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))

        assertNull(f.store.resultsSeen())
    }

    // ---- 新しい結果をまとめて返すエンドポイント (GET /results/recent) ----

    private fun recentJson(
        now: String,
        vararg items: Pair<String, String>,
        truncated: Boolean = false,
        incomplete: Boolean = false,
    ) = """{"now": "$now", "items": [${items.joinToString(",") { (p, id) -> """{"problem": "$p", "id": "$id", "bundle": "b1", "kind": "image", "created_at": "2026-12-01T10:05:00+09:00", "brief": null}""" }}], "truncated": $truncated, "incomplete": $incomplete}"""

    private val sinceStart = "2026-12-01T10:00:00+09:00"

    /** 新しい ML-Studio として, 基準の時刻まで決めた状態を用意する. 問題ごとの結果のエンドポイントには応答を設定しない (呼ばれると 404 になる). */
    private suspend fun recentFixture(): Fixture {
        val f = fixture(
            "/events" to eventsJson("2026-12-01T10:15:00+09:00"),
            "/problems" to problemsJson,
            "/training/running" to runningJson(),
            "/results/recent" to recentJson("2026-12-01T10:10:00+09:00"),
        )
        f.store.saveEventsSince(connection, sinceStart)
        f.store.saveResultsSince(connection, sinceStart)
        f.store.saveResultsSeen(connection, listOf("p1/r0"))
        return f
    }

    @Test
    fun recentResultsNeedTwoRequestsNoMatterHowManyProblems() = runTest {
        val f = recentFixture()
        f.bodies["/problems"] = """{"items": [${(1..30).joinToString(",") { """{"id": "q$it", "name": "q$it", "progress": {}}""" }}]}"""
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:10:00+09:00", "q7" to "r1")

        assertEquals(PollResult.Checked(0, 0, 1), f.poller.poll())

        assertEquals(1, f.requested("/problems").size)
        assertEquals(1, f.requested("/results/recent").size)
        assertEquals(0, f.engine.requestHistory.count { it.url.encodedPath.contains("/results") && it.url.encodedPath.startsWith("${StudioApi.BASE_PATH}/problems/") })
        assertEquals(listOf(ResultAlert("q7", "q7", "r1", key)), f.resultAlerts)
        assertEquals(sinceStart, f.requested("/results/recent").single().url.parameters["since"])
    }

    @Test
    fun recentResultsAdvanceSinceToNowAndSeparateFromEventsSince() = runTest {
        val f = recentFixture()
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:10:00+09:00", "p1" to "r1")

        f.poller.poll()

        assertEquals("2026-12-01T10:10:00+09:00", f.store.resultsSince())
        assertEquals("2026-12-01T10:15:00+09:00", f.store.eventsSince())
        assertEquals(listOf("p1/r0", "p1/r1"), f.store.resultsSeen())
        // 次の回は進んだ since で問い合わせ, 同じ結果は通知しない
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:20:00+09:00", "p1" to "r1")
        f.poller.poll()
        assertEquals("2026-12-01T10:10:00+09:00", f.requested("/results/recent").last().url.parameters["since"])
        assertEquals(listOf("r1"), f.resultAlerts.map { it.resultId })
    }

    @Test
    fun incompleteRoundDoesNotAdvanceSinceButStillNotifies() = runTest {
        val f = recentFixture()
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:10:00+09:00", "p1" to "r1", incomplete = true)

        f.poller.poll()

        assertEquals(sinceStart, f.store.resultsSince())
        assertEquals(listOf("r1"), f.resultAlerts.map { it.resultId })
        // 次の回に同じ結果が戻っても, 確認済みなので重ねて通知しない. 取得できた回で進む
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:12:00+09:00", "p1" to "r1", "p2" to "r2")
        f.poller.poll()
        assertEquals(listOf("r1", "r2"), f.resultAlerts.map { it.resultId })
        assertEquals("2026-12-01T10:12:00+09:00", f.store.resultsSince())
    }

    @Test
    fun truncatedAndIncompleteRoundStillAdvancesSince() = runTest {
        val f = recentFixture()
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:08:00+09:00", "p1" to "r1", truncated = true, incomplete = true)

        f.poller.poll()

        assertEquals("2026-12-01T10:08:00+09:00", f.store.resultsSince())
    }

    @Test
    fun resultsBeyondTheNotificationLimitKeepSinceUntilAllAreNotified() = runTest {
        val f = recentFixture()
        val items = (1..12).map { "p1" to "n$it" }.toTypedArray()
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:10:00+09:00", *items)

        f.poller.poll()
        assertEquals(10, f.resultAlerts.size)
        assertEquals(sinceStart, f.store.resultsSince())

        f.poller.poll()
        assertEquals((1..12).map { "n$it" }, f.resultAlerts.map { it.resultId })
        assertEquals("2026-12-01T10:10:00+09:00", f.store.resultsSince())
    }

    @Test
    fun oldStudioWithoutRecentRouteFallsBackToPerProblemReadsAndKeepsSince() = runTest {
        val f = resultFixture(listOf("r1"), listOf("r3"))
        f.poller.poll()
        f.bodies["/problems/p1/results"] = resultsJson("r2", "r1")

        f.poller.poll()

        assertEquals(listOf("r2"), f.resultAlerts.map { it.resultId })
        assertEquals("2026-12-01T10:00:00+09:00", f.store.resultsSince())
        assertEquals(2, f.requested("/problems/p1/results").size)
    }

    @Test
    fun updatingStudioAfterFallbackContinuesFromTheKeptSinceWithoutRepeating() = runTest {
        val f = resultFixture(listOf("r1"))
        f.poller.poll()
        f.bodies["/problems/p1/results"] = resultsJson("r2", "r1")
        f.poller.poll()

        // ML-Studio が更新され, エンドポイントが使えるようになる. 前の回に通知した r2 は重ねず, 新しい r4 だけを通知する
        f.statuses.remove("/results/recent")
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:30:00+09:00", "p1" to "r2", "p1" to "r4")
        f.poller.poll()

        assertEquals(listOf("r2", "r4"), f.resultAlerts.map { it.resultId })
        assertEquals("2026-12-01T10:30:00+09:00", f.store.resultsSince())
    }

    @Test
    fun firstCheckWithoutSinceDoesNotNotifyPastResultsAndSetsTheBaseline() = runTest {
        val f = recentFixture()
        f.store.saveResultsSeen(connection, null)
        f.bodies["/info"] = infoJson
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:10:00+09:00", "p1" to "old")

        f.poller.poll()

        assertEquals(emptyList<ResultAlert>(), f.resultAlerts)
        assertEquals("2026-12-01T09:59:55+09:00", f.store.resultsSince())
        assertEquals(0, f.requested("/results/recent").size)
    }

    @Test
    fun startSavesBothSinceValuesFromInfoNow() = runTest {
        val f = fixture(
            "/info" to infoJson,
            "/problems" to problemsJson,
            "/training/running" to runningJson(),
            // 基準の時刻より後の結果は無い (接続する前にあった結果は返らない)
            "/results/recent" to recentJson("2026-12-01T09:59:55+09:00"),
        )

        assertEquals(PollResult.Started, f.poller.poll())

        assertEquals("2026-12-01T10:00:00+09:00", f.store.eventsSince())
        // 結果の基準は, 直前に作られた結果を取りこぼさないよう 5 秒前にする
        assertEquals("2026-12-01T09:59:55+09:00", f.store.resultsSince())
        assertEquals(emptyList<ResultAlert>(), f.resultAlerts)
    }

    @Test
    fun badRequestResetsResultsSince() = runTest {
        val f = recentFixture()
        f.statuses["/results/recent"] = HttpStatusCode.BadRequest

        f.poller.poll()

        assertNull(f.store.resultsSince())
    }

    @Test
    fun badGatewayKeepsSinceAndSeen() = runTest {
        val f = recentFixture()
        f.statuses["/results/recent"] = HttpStatusCode.BadGateway

        assertEquals(PollResult.Checked(0, 0, 0), f.poller.poll())

        assertEquals(sinceStart, f.store.resultsSince())
        assertEquals(listOf("p1/r0"), f.store.resultsSeen())
    }

    @Test
    fun resultsSwitchOffForgetsResultsSince() = runTest {
        val f = recentFixture()
        f.kinds = NotificationKinds(results = false)

        f.poller.poll()

        assertNull(f.store.resultsSince())
        assertEquals(0, f.requested("/results/recent").size)
    }

    @Test
    fun switchingStudioForgetsResultsSince() = runTest {
        val f = recentFixture()

        f.store.save(Connection("http://other.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))

        assertNull(f.store.resultsSince())
    }

    @Test
    fun skipsResultsOfProblemsThatAreNotListed() = runTest {
        val f = recentFixture()
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:10:00+09:00", "gone" to "r1", "p1" to "r2")

        f.poller.poll()

        assertEquals(listOf("r2"), f.resultAlerts.map { it.resultId })
        // 名前が無く通知できなかった結果を取りこぼさないよう, since は進めない
        assertEquals(sinceStart, f.store.resultsSince())
    }

    @Test
    fun eventsSinceBadRequestDoesNotOverwriteResultsSinceOnTheNextStart() = runTest {
        val f = recentFixture()
        f.statuses["/events"] = HttpStatusCode.BadRequest
        assertEquals(PollResult.Failed(ApiProblem.UnexpectedStatus(400)), f.poller.poll())
        assertNull(f.store.eventsSince())
        assertEquals("2026-12-01T10:10:00+09:00", f.store.resultsSince())

        // 学習の終わりの基準を決め直す回でも, 結果の基準は残す
        f.statuses.remove("/events")
        f.bodies["/info"] = infoJson
        assertEquals(PollResult.Started, f.poller.poll())

        assertEquals("2026-12-01T10:10:00+09:00", f.store.resultsSince())
    }

    @Test
    fun updateRoundWithSeenResultsNotifiesPerProblemAndThenSetsTheBaseline() = runTest {
        val f = resultFixture(listOf("r1"))
        f.poller.poll()
        // 前のバージョンから更新した直後: 確認済みの記録はあるが, 結果の基準が無い
        f.store.saveResultsSince(connection, null)
        f.store.saveResultsSeen(connection, listOf("p1/r1"))
        f.store.saveResultsSince(connection, null)
        f.bodies["/info"] = infoJson
        f.bodies["/problems/p1/results"] = resultsJson("r2", "r1")

        f.poller.poll()

        assertEquals(listOf("r2"), f.resultAlerts.map { it.resultId })
        assertEquals("2026-12-01T09:59:55+09:00", f.store.resultsSince())
    }

    @Test
    fun updateRoundKeepsSinceEmptyWhenAllPerProblemReadsFail() = runTest {
        val f = resultFixture(listOf("r1"))
        f.store.saveResultsSince(connection, null)
        f.store.saveResultsSeen(connection, listOf("p1/r1"))
        f.store.saveResultsSince(connection, null)
        f.bodies["/info"] = infoJson
        f.statuses["/problems/p1/results"] = HttpStatusCode.BadGateway
        f.statuses["/problems/p2/results"] = HttpStatusCode.BadGateway

        f.poller.poll()

        assertNull(f.store.resultsSince())
        assertEquals(listOf("p1/r1"), f.store.resultsSeen())
    }

    @Test
    fun sinceAdvancesOnlyAfterTheLastHeldBackRound() = runTest {
        val f = recentFixture()
        val items = (1..25).map { "p1" to "n$it" }.toTypedArray()
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:10:00+09:00", *items)

        f.poller.poll()
        f.poller.poll()
        assertEquals(sinceStart, f.store.resultsSince())
        f.poller.poll()

        assertEquals((1..25).map { "n$it" }, f.resultAlerts.map { it.resultId })
        assertEquals("2026-12-01T10:10:00+09:00", f.store.resultsSince())
    }

    // ---- 短い間隔の確認 (poll(full = false)) と, 続けるかの判断 ----

    private fun eventsWithRunning(now: String, running: Int, vararg items: String) =
        """{"now": "$now", "items": [${items.joinToString(",")}], "running": $running}"""

    @Test
    fun fullPollReturnsRunningCount() = runTest {
        val f = recentFixture()
        f.bodies["/events"] = eventsWithRunning("2026-12-01T10:15:00+09:00", 2)

        assertEquals(PollResult.Checked(0, running = 2), f.poller.poll())
    }

    @Test
    fun runningIsNullWhenStudioDoesNotReturnIt() = runTest {
        val f = recentFixture()

        assertEquals(PollResult.Checked(0), f.poller.poll())
    }

    @Test
    fun fastPollReadsOnlyEventsWhenNothingCompleted() = runTest {
        val f = recentFixture()
        f.bodies["/events"] = eventsWithRunning("2026-12-01T10:15:00+09:00", 1, item("j1", "p1", "failed"))

        assertEquals(PollResult.Checked(1, running = 1), f.poller.poll(full = false))

        // 警告と結果は読まない. 名前のための問題の一覧だけを読む
        assertEquals(0, f.requested("/training/running").size)
        assertEquals(0, f.requested("/results/recent").size)
        assertEquals(1, f.requested("/problems").size)
        assertEquals("j1", f.shown.single().single().job)
        assertEquals("2026-12-01T10:15:00+09:00", f.store.eventsSince())
    }

    @Test
    fun fastPollReadsResultsAfterCompletion() = runTest {
        val f = recentFixture()
        f.bodies["/events"] = eventsWithRunning("2026-12-01T10:15:00+09:00", 0, item("j1", "p1", "completed"))
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:10:00+09:00", "p1" to "r1")

        assertEquals(PollResult.Checked(1, results = 1, running = 0, completed = true), f.poller.poll(full = false))

        assertEquals(0, f.requested("/training/running").size)
        assertEquals(1, f.requested("/results/recent").size)
        assertEquals(listOf("r1"), f.resultAlerts.map { it.resultId })
    }

    @Test
    fun fastPollReadsResultsWhenAsked() = runTest {
        val f = recentFixture()
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:10:00+09:00", "p1" to "r1")

        assertEquals(PollResult.Checked(0, results = 1), f.poller.poll(full = false, results = true))

        assertEquals(1, f.requested("/results/recent").size)
    }

    @Test
    fun fastPollReadsNothingDuringQuietHours() = runTest {
        val f = recentFixture()
        f.quiet = true

        assertEquals(PollResult.Quiet, f.poller.poll(full = false))

        assertEquals(0, f.engine.requestHistory.size)
    }

    @Test
    fun checksSoonWhileForegroundOrTrainingRuns() {
        val failed = PollResult.Failed(ApiProblem.NotFound)
        // 前面にある間は, 接続先が無いときと時間帯の間を除いて続ける
        assertEquals(true, shouldCheckSoon(PollResult.Checked(0), foreground = true))
        assertEquals(true, shouldCheckSoon(PollResult.Started, foreground = true))
        assertEquals(true, shouldCheckSoon(failed, foreground = true))
        assertEquals(true, shouldCheckSoon(null, foreground = true))
        assertFalse(shouldCheckSoon(PollResult.Quiet, foreground = true))
        assertFalse(shouldCheckSoon(PollResult.NoConnection, foreground = true))
        // 前面に無いときは, 学習が動いている間だけ続ける
        assertEquals(true, shouldCheckSoon(PollResult.Checked(0, running = 1), foreground = false))
        assertFalse(shouldCheckSoon(PollResult.Checked(0, running = 0), foreground = false))
        assertFalse(shouldCheckSoon(PollResult.Checked(0), foreground = false))
        assertFalse(shouldCheckSoon(PollResult.Started, foreground = false))
        assertFalse(shouldCheckSoon(failed, foreground = false))
        assertFalse(shouldCheckSoon(null, foreground = false))
        // 完了を見つけた回の後は, 前面に無く動いている学習が無くても 1 回続ける (次の回で新しい結果を読むため)
        assertEquals(true, shouldCheckSoon(PollResult.Checked(1, running = 0, completed = true), foreground = false))
    }

    @Test
    fun fullPollMarksCompletionSoTheNextFastPollReadsResults() = runTest {
        val f = recentFixture()
        f.bodies["/events"] = eventsWithRunning("2026-12-01T10:15:00+09:00", 0, item("j1", "p1", "completed"))

        // 定期の確認は結果を先に読む. 完了を見つけたので, 次の短い間隔の確認でも結果を読むよう印を付ける
        assertEquals(PollResult.Checked(1, running = 0, completed = true), f.poller.poll())
        assertEquals(1, f.requested("/results/recent").size)

        // 完了の後に一覧に載った結果を, 次の短い間隔の確認で通知する
        f.bodies["/events"] = eventsWithRunning("2026-12-01T10:16:00+09:00", 0)
        f.bodies["/results/recent"] = recentJson("2026-12-01T10:11:00+09:00", "p1" to "r1")
        assertEquals(PollResult.Checked(0, results = 1, running = 0), f.poller.poll(full = false, results = true))
        assertEquals(listOf("r1"), f.resultAlerts.map { it.resultId })
    }

    @Test
    fun fullPollWithoutCompletionDoesNotMarkCompletion() = runTest {
        val f = recentFixture()
        f.bodies["/events"] = eventsWithRunning("2026-12-01T10:15:00+09:00", 0, item("j1", "p1", "failed"))

        assertEquals(PollResult.Checked(1, running = 0), f.poller.poll())
    }
}
