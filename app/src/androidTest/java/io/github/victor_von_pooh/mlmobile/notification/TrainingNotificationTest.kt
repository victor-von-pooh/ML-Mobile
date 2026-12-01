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
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.PollResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 学習の終わりの通知が, 端末の通知として出ることを確かめる.
 *
 * ML-Studio は [MockEngine] の偽物に替え, [trainingEventsPollerOf] (WorkManager の仕事と同じつなぎ方) を直に動かす.
 * 出た通知は NotificationManager の `activeNotifications` から読む. 時刻は `now` として渡す.
 * 通知の許可の窓とロック画面の見え方, WorkManager が動く間隔は端末で確認する (docs/DEVICE_CHECK.md).
 */
@RunWith(AndroidJUnit4::class)
class TrainingNotificationTest {
    /** 通知の許可の窓を出さずに許可する (エミュレータの API 33 以降は既定で未許可のため). */
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val connection = Connection("http://studio.example.ts.net:8760", "test-token")

    /** ML-Studio が答える終わった学習. [events] の job の順に並べる. */
    private var events = listOf<Event>()
    private lateinit var container: AppContainer

    private data class Event(val job: String, val state: String, val problem: String = "p1", val curve: String? = null)

    @Before
    fun setUp() {
        manager.cancelAll()
        val engine = MockEngine { request ->
            val path = request.url.encodedPath.removePrefix("/api/mobile/v1")
            val body = when {
                path == "/events" -> """{"now":"2026-12-01T10:00:00+09:00","items":[${events.joinToString(",") { it.toJson() }}]}"""
                path == "/problems" -> """{"items":[{"id":"p1","name":"解約の引き止め"},{"id":"p2","name":"図形の仕分け"}]}"""
                path.startsWith("/jobs/") && path.endsWith("/curve") -> {
                    val job = path.removePrefix("/jobs/").removeSuffix("/curve")
                    events.firstOrNull { it.job == job }?.curve ?: """{"series":[]}"""
                }
                else -> return@MockEngine respond("{}", HttpStatusCode.NotFound, jsonHeaders)
            }
            respond(body, HttpStatusCode.OK, jsonHeaders)
        }
        container = AppContainer(context, engine)
        runBlocking {
            container.connectionStore.clear()
            container.connectionStore.save(connection)
            // 最初の回は基準の時刻を覚えるだけなので, 覚えた状態から始める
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

    private fun shown(): List<StatusBarNotification> = manager.activeNotifications.toList()

    private fun StatusBarNotification.title(): String = notification.extras.getString(Notification.EXTRA_TITLE).orEmpty()

    private fun StatusBarNotification.text(): String = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

    private fun StatusBarNotification.bigText(): String =
        notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()

    @Test
    fun showsTitleAndProblemNameForEachFinishedKind() {
        events = listOf(Event("job-a", "completed"), Event("job-b", "stopped"), Event("job-c", "failed", problem = "p2"))

        assertEquals(PollResult.Checked(3), poll())

        val byJob = shown().associateBy { it.tag }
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
        // 同じ終わりをもう一度知らされても, 同じ印の通知が置き換わるだけ
        runBlocking { container.connectionStore.saveEventsSince(connection, SINCE) }
        poll()

        assertEquals(1, shown().size)
    }

    @Test
    fun completedShowsValidationLossLineAndExpandsToTwoLines() {
        events = listOf(Event("job-a", "completed", curve = VALID_CURVE))
        poll()

        val note = shown().single()
        assertEquals("問題: 解約の引き止め / 検証の損失 0.123 (10 エポック目)", note.text())
        assertEquals("問題: 解約の引き止め\n検証の損失 0.123 (10 エポック目)", note.bigText())
    }

    @Test
    fun completedWithoutValidationShowsTrainLossLine() {
        events = listOf(Event("job-a", "completed", curve = TRAIN_CURVE))
        poll()

        assertEquals("問題: 解約の引き止め / 学習の損失 0.310 (10 エポック目)", shown().single().text())
    }

    @Test
    fun stoppedAndFailedShowNoLossLine() {
        events = listOf(Event("job-b", "stopped", curve = VALID_CURVE), Event("job-c", "failed", curve = VALID_CURVE))
        poll()

        for (note in shown()) {
            assertEquals("問題: 解約の引き止め", note.text())
            assertEquals("", note.bigText())
        }
    }

    @Test
    fun offKindIsNotShownAndNotShownLaterEither() {
        runBlocking { container.settingsStore.setNotifyCompleted(false) }
        events = listOf(Event("job-a", "completed"), Event("job-b", "stopped"))

        assertEquals(PollResult.Checked(1), poll())
        assertEquals(listOf("学習を中断しました"), shown().map { it.title() })

        // オンに戻しても, オフの間に終わった完了の知らせは後から出ない
        runBlocking { container.settingsStore.setNotifyCompleted(true) }
        events = emptyList()
        poll()
        assertEquals(listOf("学習を中断しました"), shown().map { it.title() })
    }

    @Test
    fun allKindsOffShowsNothing() {
        runBlocking {
            container.settingsStore.setNotifyCompleted(false)
            container.settingsStore.setNotifyStopped(false)
            container.settingsStore.setNotifyFailed(false)
        }
        events = listOf(Event("job-a", "completed"), Event("job-b", "stopped"), Event("job-c", "failed"))

        assertEquals(PollResult.Checked(0), poll())
        assertTrue(shown().isEmpty())
    }

    @Test
    fun onlyFailedOnShowsOnlyFailed() {
        runBlocking {
            container.settingsStore.setNotifyCompleted(false)
            container.settingsStore.setNotifyStopped(false)
        }
        events = listOf(Event("job-a", "completed"), Event("job-c", "failed"))
        poll()

        assertEquals(listOf("学習が失敗しました"), shown().map { it.title() })
    }

    @Test
    fun kindSwitchesSurviveRebuildingTheStore() {
        runBlocking {
            container.settingsStore.setNotifyStopped(false)
            // 作り直した箱 (アプリを閉じて開き直したのと同じ) でも, 覚えた値が読める
            val kinds = AppContainer(context).settingsStore.notificationKinds.first()
            assertEquals(false, kinds.stopped)
            assertEquals(true, kinds.completed)
        }
    }

    @Test
    fun nothingIsShownDuringQuietHoursAndAllAfterwards() {
        runBlocking {
            container.settingsStore.setQuietEnabled(true)
            container.settingsStore.setQuietStart(23 * 60)
            container.settingsStore.setQuietEnd(7 * 60)
        }
        events = listOf(Event("job-a", "completed"), Event("job-b", "failed"))

        // 日をまたぐ時間帯の中 (夜と明け方) は問い合わせず, 何も出さない
        assertEquals(PollResult.Quiet, poll(LocalTime.of(23, 30)))
        assertEquals(PollResult.Quiet, poll(LocalTime.of(3, 0)))
        assertTrue(shown().isEmpty())

        // 終わりの時刻ちょうどから出る. 時間帯の間に終わった分が 1 回でそろう
        assertEquals(PollResult.Checked(2), poll(LocalTime.of(7, 0)))
        assertEquals(setOf("job-a", "job-b"), shown().map { it.tag }.toSet())
    }

    @Test
    fun showsAfterQuietHoursUsingPlainRange() {
        runBlocking {
            container.settingsStore.setQuietEnabled(true)
            container.settingsStore.setQuietStart(9 * 60)
            container.settingsStore.setQuietEnd(10 * 60)
        }
        events = listOf(Event("job-a", "completed"))

        assertEquals(PollResult.Quiet, poll(LocalTime.of(9, 59)))
        assertEquals(PollResult.Checked(1), poll(LocalTime.of(10, 0)))
        assertEquals(1, shown().size)
    }

    @Test
    fun quietHoursSwitchedOffShowsAtAnyTime() {
        events = listOf(Event("job-a", "completed"))

        assertEquals(PollResult.Checked(1), poll(LocalTime.of(3, 0)))
    }

    @Test
    fun sameStartAndEndMeansNoQuietHours() {
        runBlocking {
            container.settingsStore.setQuietEnabled(true)
            container.settingsStore.setQuietStart(8 * 60)
            container.settingsStore.setQuietEnd(8 * 60)
        }
        events = listOf(Event("job-a", "completed"))

        assertEquals(PollResult.Checked(1), poll(LocalTime.of(8, 0)))
    }

    @Test
    fun overTheLimitIsCollapsedIntoOneMoreNotification() {
        events = (1..12).map { Event("job-$it", "completed") }

        assertEquals(PollResult.Checked(12), poll())

        val notes = shown()
        // 新しい 10 件は 1 件ずつ, 超えた古い 2 件は 1 つにまとめる
        assertEquals(11, notes.size)
        val more = notes.single { it.title().startsWith("ほか") }
        assertEquals("ほか 2 件の学習が終わりました", more.title())
        assertNull(notes.firstOrNull { it.tag == "job-1" })
        assertTrue(notes.any { it.tag == "job-12" })
    }

    @Test
    fun tenAreShownOneByOneWithoutMoreNotification() {
        events = (1..10).map { Event("job-$it", "completed") }
        poll()

        assertEquals(10, shown().size)
        assertTrue(shown().none { it.title().startsWith("ほか") })
    }

    @Test
    fun pressingTheNotificationOpensTrainingOfThatProblemAndJob() {
        // 接続が無いと, 開く要求は接続の画面の後ろに預けたまま残る (消されるのは別の ML-Studio に替えるときだけ)
        events = listOf(Event("job-a", "completed", problem = "p2"))
        poll()
        val app = context.applicationContext as MLMobileApplication
        runBlocking { app.container.connectionStore.clear() }
        app.container.trainingOpenRequests.clear()

        val pending: PendingIntent = shown().single().notification.contentIntent
        pending.send()

        val deadline = System.currentTimeMillis() + 10_000
        while (app.container.trainingOpenRequests.request.value == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
        }
        val request = app.container.trainingOpenRequests.request.value
        assertEquals("p2", request?.problemId)
        assertEquals("図形の仕分け", request?.problemName)
        assertEquals("job-a", request?.jobId)
        app.container.trainingOpenRequests.clear()
    }

    private fun Event.toJson(): String =
        """{"job":"$job","problem":"$problem","state":"$state","finished_at":"2026-12-01T09:00:00+09:00"}"""

    private companion object {
        const val SINCE = "2026-12-01T08:00:00+09:00"
        val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
        const val VALID_CURVE =
            """{"series":[{"name":"train/loss","points":[[1,0.9],[10,0.31]]},{"name":"valid/loss","points":[[1,0.8],[10,0.123]]}]}"""
        const val TRAIN_CURVE = """{"series":[{"name":"train/loss","points":[[1,0.9],[10,0.31]]}]}"""
    }
}
