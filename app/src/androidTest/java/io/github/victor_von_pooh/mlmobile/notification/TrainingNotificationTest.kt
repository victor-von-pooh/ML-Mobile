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
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.PollResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
    private lateinit var container: AppContainer

    private data class Event(val job: String, val state: String, val problem: String = "p1")

    @Before
    fun setUp() {
        manager.cancelAll()
        val engine = MockEngine { request ->
            val path = request.url.encodedPath.removePrefix("/api/mobile/v1")
            val body = when {
                path == "/events" -> """{"now":"2026-12-01T10:00:00+09:00","items":[${events.joinToString(",") { it.toJson() }}]}"""
                path == "/problems" -> """{"items":[{"id":"p1","name":"解約の引き止め"},{"id":"p2","name":"図形の仕分け"}]}"""
                path.startsWith("/jobs/") && path.endsWith("/curve") -> """{"series":[]}"""
                else -> return@MockEngine respond("{}", HttpStatusCode.NotFound, jsonHeaders)
            }
            respond(body, HttpStatusCode.OK, jsonHeaders)
        }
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
        """{"job":"$job","problem":"$problem","state":"$state","finished_at":"2026-12-01T09:00:00+09:00"}"""

    private companion object {
        const val SINCE = "2026-12-01T08:00:00+09:00"
        val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
    }
}
