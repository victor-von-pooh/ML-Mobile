package io.github.victor_von_pooh.mlmobile.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.service.notification.StatusBarNotification
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.PollResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.net.ConnectException
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 学習終了の通知が端末に表示されることを確認する.
 *
 * ML-Studio は [MockEngine] のモックに替える.
 * [trainingEventsPollerOf] はワーカーと同じ作り方の Poller で, これをそのまま動かす.
 * 表示された通知は NotificationManager の `activeNotifications` から読む.
 * 通知を出さない時間帯の判定に使う時刻は, `now` として渡せる.
 * 通知の権限ダイアログ, ロック画面での見え方, WorkManager の実行間隔は実機で確認する (docs/DEVICE_CHECK.md).
 */
@RunWith(AndroidJUnit4::class)
class TrainingNotificationTest {
    /** 権限ダイアログを出さずに通知の権限を与える (API 33 以降のエミュレータは既定で未許可のため). */
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val connection = Connection("http://studio.example.ts.net:8760", "test-token")

    /** モックの ML-Studio がレスポンスで返す、終了した学習. */
    private var events = listOf<Event>()

    /** 偽なら、モックの ML-Studio は接続を拒否する (Tailscale が切れた状態). */
    private var reachable = true

    /** モックの ML-Studio が受け付けるトークン. これと違うトークンには 401 を返す (再起動でトークンが変わった状態). */
    private var acceptedToken = connection.token

    /** 接続を拒否したり 401 を返したりした回数. 失敗の原因がモックだと確かめるために数える. */
    private var refused = 0

    /** モックの ML-Studio が答えに入れる今の時刻 (次の確認の `since` になる). */
    private var studioNow = "2026-12-01T10:00:00+09:00"
    private lateinit var container: AppContainer

    private data class Event(val job: String, val state: String, val problem: String = "p1", val curve: String? = null, val finishedAt: String = FINISHED_AT)

    @Before
    fun setUp() {
        manager.cancelAll()
        val engine = MockEngine { request ->
            if (!reachable) {
                refused++
                throw ConnectException("Connection refused")
            }
            if (request.headers["x-studio-token"] != acceptedToken) {
                refused++
                return@MockEngine respond("{}", HttpStatusCode.Unauthorized, jsonHeaders)
            }
            val path = request.url.encodedPath.removePrefix("/api/mobile/v1")
            val body = when {
                path == "/events" -> {
                    // 本物の ML-Studio と同じに, since より後に終わった学習だけを返す (時刻は同じ +09:00 なので文字列で比べられる)
                    val since = request.url.parameters["since"].orEmpty()
                    val items = events.filter { it.finishedAt > since }
                    """{"now":"$studioNow","items":[${items.joinToString(",") { it.toJson() }}]}"""
                }
                path == "/info" -> """{"name":"mac","now":"$studioNow"}"""
                path == "/training/running" -> """{"items":[]}"""
                path.startsWith("/problems/") && path.endsWith("/results") -> """{"items":[]}"""
                path == "/problems" -> """{"items":[{"id":"p1","name":"解約の引き止め"},{"id":"p2","name":"図形の仕分け"}]}"""
                path.startsWith("/jobs/") && path.endsWith("/curve") -> {
                    val job = path.removePrefix("/jobs/").removeSuffix("/curve")
                    events.firstOrNull { it.job == job }?.curve ?: """{"series":[]}"""
                }
                else -> return@MockEngine respond("{}", HttpStatusCode.NotFound, jsonHeaders)
            }
            respond(body, HttpStatusCode.OK, jsonHeaders)
        }
        reachable = true
        acceptedToken = connection.token
        refused = 0
        studioNow = "2026-12-01T10:00:00+09:00"
        container = AppContainer(context, engine)
        runBlocking {
            container.connectionStore.clear()
            container.connectionStore.save(connection)
            // 最初の確認は基準時刻を保存するだけなので、保存済みの状態から始める
            container.connectionStore.saveEventsSince(connection, SINCE)
            resetSettings()
        }
    }

    @After
    fun tearDown() {
        manager.cancelAll()
        runBlocking {
            resetSettings()
            container.connectionStore.clear()
        }
    }

    private suspend fun resetSettings() {
        val settings = container.settingsStore
        settings.setNotifyCompleted(true)
        settings.setNotifyStopped(true)
        settings.setNotifyFailed(true)
        settings.setQuietEnabled(false)
        settings.setQuietStart(23 * 60)
        settings.setQuietEnd(7 * 60)
    }

    private fun poll(now: LocalTime = LocalTime.of(12, 0)): PollResult = runBlocking {
        trainingEventsPollerOf(context, container) { now }.poll()
    }

    /** 通知が [count] 件になるまで最大 5 秒待ち、そのときの通知を返す (遅いエミュレータで読み出しが先になるのを避けるため). */
    private fun awaitShown(count: Int): List<StatusBarNotification> {
        val deadline = System.currentTimeMillis() + 5_000
        var notes = manager.activeNotifications.toList()
        while (notes.size != count && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
            notes = manager.activeNotifications.toList()
        }
        return notes
    }

    private fun StatusBarNotification.title(): String = notification.extras.getString(Notification.EXTRA_TITLE).orEmpty()

    private fun StatusBarNotification.bigText(): String =
        notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()

    private fun StatusBarNotification.text(): String = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

    @Test
    fun showsTitleAndProblemNameForEachFinishedKind() {
        events = listOf(Event("job-a", "completed"), Event("job-b", "stopped"), Event("job-c", "failed", problem = "p2"))

        assertEquals(PollResult.Checked(3), poll())

        val byJob = awaitShown(3).associateBy { it.tag }
        assertEquals(3, byJob.size)
        assertEquals("学習が終わりました", byJob.getValue("job-a").title())
        assertEquals("問題: 解約の引き止め", byJob.getValue("job-a").text())
        assertEquals("学習を中断しました", byJob.getValue("job-b").title())
        assertEquals("学習が失敗しました", byJob.getValue("job-c").title())
        assertEquals("問題: 図形の仕分け", byJob.getValue("job-c").text())
    }

    @Test
    fun samePollTwiceDoesNotStackNotifications() {
        events = listOf(Event("job-a", "completed"))
        poll()
        awaitShown(1)
        // 同じ終了イベントを再度受け取っても、同じタグの通知が上書きされるだけ
        runBlocking { container.connectionStore.saveEventsSince(connection, SINCE) }
        poll()

        assertEquals(1, awaitShown(1).size)
    }

    @Test
    fun firstCheckAfterTurningOnOnlyRemembersTimeAndLaterChecksShow() {
        // 全体のスイッチをオンに戻すと, 次の確認は最初の回になる (保存した基準の時刻を消す)
        runBlocking {
            container.connectionStore.clear()
            container.connectionStore.save(connection)
        }
        events = listOf(Event("job-old", "completed"))

        assertEquals(PollResult.Started, poll())
        assertEquals(0, awaitShown(0).size)

        // 最初の確認より前に終わった job-old は知らせず, 後に終わった job-a だけを知らせる
        events = listOf(Event("job-old", "completed"), Event("job-a", "completed", finishedAt = "2026-12-01T10:30:00+09:00"))
        assertEquals(PollResult.Checked(1), poll())
        assertEquals(1, awaitShown(1).size)
    }

    @Test
    fun offKindIsNotShownAndNotShownLaterEither() {
        runBlocking { container.settingsStore.setNotifyCompleted(false) }
        events = listOf(Event("job-a", "completed"), Event("job-b", "stopped"))

        assertEquals(PollResult.Checked(1), poll())
        assertEquals(listOf("学習を中断しました"), awaitShown(1).map { it.title() })

        // オンに戻しても, オフの間に終わった完了の通知は後から出ない.
        // モックは job-a を返し続けるが, 1 回目の確認で since が進んだので, since より後の分には含まれない
        runBlocking { container.settingsStore.setNotifyCompleted(true) }
        assertEquals(PollResult.Checked(0), poll())
        assertEquals(listOf("学習を中断しました"), awaitShown(1).map { it.title() })
    }

    @Test
    fun allKindsOffShowsNothing() {
        runBlocking {
            container.settingsStore.setNotifyCompleted(false)
            container.settingsStore.setNotifyStopped(false)
            container.settingsStore.setNotifyFailed(false)
            container.settingsStore.setNotifyWarning(false)
        }
        events = listOf(Event("job-a", "completed"), Event("job-b", "stopped"), Event("job-c", "failed"))

        assertEquals(PollResult.Checked(0), poll())
        assertEquals(0, awaitShown(0).size)
    }

    @Test
    fun onlyFailedOnShowsOnlyFailed() {
        runBlocking {
            container.settingsStore.setNotifyCompleted(false)
            container.settingsStore.setNotifyStopped(false)
        }
        events = listOf(Event("job-a", "completed"), Event("job-b", "stopped"), Event("job-c", "failed"))

        assertEquals(PollResult.Checked(1), poll())
        assertEquals(listOf("学習が失敗しました"), awaitShown(1).map { it.title() })
    }

    @Test
    fun kindSwitchesCanBeReadBackFromStorage() {
        runBlocking {
            container.settingsStore.setNotifyStopped(false)
            // AppContainer を作り直しても, 保存した値が読める (同じプロセスなので, アプリを開き直したことまでは確認しない)
            val kinds = AppContainer(context).settingsStore.notificationKinds.first()
            assertEquals(false, kinds.stopped)
            assertEquals(true, kinds.completed)
        }
    }

    @Test
    fun completedShowsValidationLossLineAndExpandsToTwoLines() {
        events = listOf(Event("job-a", "completed", curve = VALID_CURVE))
        poll()

        val note = awaitShown(1).single()
        assertEquals("問題: 解約の引き止め / 検証の損失 0.123 (10 エポック目)", note.text())
        assertEquals("問題: 解約の引き止め\n検証の損失 0.123 (10 エポック目)", note.bigText())
    }

    @Test
    fun completedWithoutValidationShowsTrainLossLine() {
        events = listOf(Event("job-a", "completed", curve = TRAIN_CURVE))
        poll()

        assertEquals("問題: 解約の引き止め / 学習の損失 0.310 (10 エポック目)", awaitShown(1).single().text())
    }

    @Test
    fun stoppedShowsNoLossLine() {
        events = listOf(Event("job-b", "stopped", curve = VALID_CURVE))
        poll()

        val note = awaitShown(1).single()
        assertEquals("問題: 解約の引き止め", note.text())
        assertEquals("", note.bigText())
    }

    private fun useQuietHours(startMinute: Int, endMinute: Int) = runBlocking {
        container.settingsStore.setQuietStart(startMinute)
        container.settingsStore.setQuietEnd(endMinute)
        container.settingsStore.setQuietEnabled(true)
    }

    @Test
    fun quietHoursShowNothingAndNotifyTogetherAfterTheyEnd() {
        useQuietHours(23 * 60, 7 * 60)
        events = listOf(Event("job-a", "completed"), Event("job-b", "failed", problem = "p2"))

        // 23:00 から 7:00 の間は何回確認しても通知しない
        assertEquals(PollResult.Quiet, poll(LocalTime.of(23, 30)))
        assertEquals(PollResult.Quiet, poll(LocalTime.of(3, 0)))
        assertEquals(PollResult.Quiet, poll(LocalTime.of(6, 59)))
        assertEquals(0, manager.activeNotifications.size)

        // 7:00 ちょうどで時間帯が終わり, 間に終わった 2 件がまとめて出る
        assertEquals(PollResult.Checked(2), poll(LocalTime.of(7, 0)))
        val byJob = awaitShown(2).associateBy { it.tag }
        assertEquals("学習が終わりました", byJob.getValue("job-a").title())
        assertEquals("学習が失敗しました", byJob.getValue("job-b").title())
    }

    @Test
    fun manyFinishedDuringQuietHoursAreSummarizedAsOthers() {
        useQuietHours(23 * 60, 7 * 60)
        events = (1..12).map { Event("job-$it", "stopped") }

        assertEquals(PollResult.Quiet, poll(LocalTime.of(2, 0)))
        assertEquals(0, manager.activeNotifications.size)

        assertEquals(PollResult.Checked(12), poll(LocalTime.of(8, 0)))
        // 10 件は 1 件ずつ, 残りの 2 件は「ほか 2 件」の 1 つにまとまる
        val notes = awaitShown(11)
        assertEquals(11, notes.size)
        assertEquals(1, notes.count { it.title() == "ほか 2 件の学習が終わりました" })
        assertEquals(10, notes.count { it.title() == "学習を中断しました" })
    }

    @Test
    fun sameStartAndEndMeansQuietHoursAreNotUsed() {
        useQuietHours(23 * 60, 23 * 60)
        events = listOf(Event("job-a", "completed"))

        // 始まりの 23:00 でも, 深夜の 3:00 でも通知が出る
        assertEquals(PollResult.Checked(1), poll(LocalTime.of(23, 0)))
        assertEquals(1, awaitShown(1).size)
        manager.cancelAll()
        events = listOf(Event("job-b", "completed", finishedAt = "2026-12-01T10:30:00+09:00"))
        assertEquals(PollResult.Checked(1), poll(LocalTime.of(3, 0)))
        assertEquals("job-b", awaitShown(1).single().tag)
    }

    @Test
    fun noNotificationWhileUnreachableAndShownAfterItReturns() {
        events = listOf(Event("job-a", "completed"))
        reachable = false

        // 接続できない間は、何回確認しても通知が出ない
        assertEquals(PollResult.Failed(ApiProblem.Unreachable), poll())
        assertEquals(PollResult.Failed(ApiProblem.Unreachable), poll())
        assertTrue(refused >= 2)
        assertEquals(0, manager.activeNotifications.size)

        // 接続が戻ると、同じ学習の通知が 1 件だけ出る (出ないのが接続のせいだと確かめるため)
        reachable = true
        assertEquals(PollResult.Checked(1), poll())
        val note = awaitShown(1).single()
        assertEquals("job-a", note.tag)
        assertEquals("学習が終わりました", note.title())
    }

    @Test
    fun jobsFinishedWhileUnreachableAreAllShownOnceWhenItReturns() {
        // 接続が切れる前に終わった学習は、先に通知される
        events = listOf(Event("job-before", "completed"))
        assertEquals(PollResult.Checked(1), poll())
        assertEquals(listOf("job-before"), awaitShown(1).map { it.tag })
        manager.cancelAll()

        // 切れている間に 3 件が終わる (完了、中断、失敗)
        reachable = false
        events = listOf(
            Event("job-before", "completed"),
            Event("job-a", "completed", finishedAt = "2026-12-01T10:10:00+09:00"),
            Event("job-b", "stopped", finishedAt = "2026-12-01T10:20:00+09:00"),
            Event("job-c", "failed", problem = "p2", finishedAt = "2026-12-01T10:30:00+09:00"),
        )
        assertEquals(PollResult.Failed(ApiProblem.Unreachable), poll())
        assertEquals(0, manager.activeNotifications.size)

        // 戻ると 3 件がそろって出る (ML-Studio の今の時刻は進んでいる). 前に通知した job-before は、もう一度出ない
        reachable = true
        studioNow = "2026-12-01T11:00:00+09:00"
        assertEquals(PollResult.Checked(3), poll())
        val byJob = awaitShown(3).associateBy { it.tag }
        assertEquals(setOf("job-a", "job-b", "job-c"), byJob.keys)
        assertEquals("学習が終わりました", byJob.getValue("job-a").title())
        assertEquals("学習を中断しました", byJob.getValue("job-b").title())
        assertEquals("学習が失敗しました", byJob.getValue("job-c").title())

        // その後の確認では、同じ通知が増えない
        assertEquals(PollResult.Checked(0), poll())
        assertEquals(3, awaitShown(3).size)
    }

    @Test
    fun afterStudioRestartTokenChangesAndReconnectingShowsNotifications() {
        events = listOf(Event("job-a", "completed"))

        // ML-Studio を再起動するとトークンが変わり、古いトークンは 401 になる. 通知は出ない
        acceptedToken = "new-token"
        assertEquals(PollResult.Failed(ApiProblem.Unauthorized), poll())
        assertTrue(refused >= 1)
        assertEquals(0, manager.activeNotifications.size)

        // QR コードを読み直して新しいトークンを保存する. 宛先が同じなら基準の時刻は残るので、
        // 401 の間に終わった job-a の通知が、読み直した後の確認で出る
        runBlocking { container.connectionStore.save(Connection(connection.url, "new-token")) }
        assertEquals(PollResult.Checked(1), poll())
        assertEquals(listOf("job-a"), awaitShown(1).map { it.tag })

        // その後に終わった学習も通知される (job-a は繰り返し出ない)
        events = listOf(Event("job-a", "completed"), Event("job-new", "completed", finishedAt = "2026-12-01T10:30:00+09:00"))
        assertEquals(PollResult.Checked(1), poll())
        val byJob = awaitShown(2).associateBy { it.tag }
        assertEquals(setOf("job-a", "job-new"), byJob.keys)
        assertEquals("学習が終わりました", byJob.getValue("job-new").title())
    }

    @Test
    fun pressingTheNotificationOpensTrainingOfThatProblemAndJob() {
        // 接続が無いと、開くリクエストは接続画面の裏に残る (消えるのは別の ML-Studio に切り替えるときだけ)
        events = listOf(Event("job-a", "completed", problem = "p2"))
        poll()
        val app = context.applicationContext as MLMobileApplication
        runBlocking { app.container.connectionStore.clear() }
        app.container.trainingOpenRequests.clear()

        val pending: PendingIntent = awaitShown(1).single().notification.contentIntent
        try {
            pending.send()

            val deadline = System.currentTimeMillis() + 10_000
            while (app.container.trainingOpenRequests.request.value == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(100)
            }
            val request = app.container.trainingOpenRequests.request.value
            assertEquals("p2", request?.problemId)
            assertEquals("図形の仕分け", request?.problemName)
            assertEquals("job-a", request?.jobId)
        } finally {
            app.container.trainingOpenRequests.clear()
            finishOpenedActivities()
        }
    }

    /** 通知のタップで開いた MainActivity が次のテストに残らないよう、開いている Activity を閉じる. */
    private fun finishOpenedActivities() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            for (stage in Stage.values()) {
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage).forEach { it.finish() }
            }
        }
    }

    private fun Event.toJson(): String =
        """{"job":"$job","problem":"$problem","state":"$state","finished_at":"$finishedAt"}"""

    private companion object {
        const val SINCE = "2026-12-01T08:00:00+09:00"
        const val FINISHED_AT = "2026-12-01T09:00:00+09:00"
        val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
        const val VALID_CURVE =
            """{"series":[{"name":"train/loss","points":[[1,0.9],[10,0.31]]},{"name":"valid/loss","points":[[1,0.8],[10,0.123]]}]}"""
        const val TRAIN_CURVE = """{"series":[{"name":"train/loss","points":[[1,0.9],[10,0.31]]}]}"""
    }
}
