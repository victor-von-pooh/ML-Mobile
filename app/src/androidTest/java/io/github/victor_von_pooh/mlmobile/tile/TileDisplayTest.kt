package io.github.victor_von_pooh.mlmobile.tile

import io.github.victor_von_pooh.mlmobile.SAMPLE_SCREEN_NAMES
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.widget.WidgetFailure
import io.github.victor_von_pooh.mlmobile.widget.WidgetSnapshot
import io.github.victor_von_pooh.mlmobile.widget.WidgetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import io.github.victor_von_pooh.mlmobile.stateNameOf

/**
 * タイルに表示する文字列を, 本物の strings.xml で確認する.
 * TileService はシステムがバインドするまで動かせないので, タイルに表示する値を作る [tileDisplayOf] を見る.
 */
@RunWith(AndroidJUnit4::class)
class TileDisplayTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val id = "a1b2c3d4e5f6"
    private val name = "解約の引き止め"

    private fun display(state: WidgetState, failure: WidgetFailure? = null) =
        tileDisplayOf(context, WidgetSnapshot(state, updatedAtMillis = 1_000L, failure = failure), SAMPLE_SCREEN_NAMES)

    private fun job(state: String?, epoch: Int? = null, total: Int? = null, others: Int = 0) =
        WidgetState.Job(id, name, state, epoch, total, jobId = "j1", others = others, stateName = stateNameOf(state))

    @Test
    fun runningShowsEpochAndIsActive() {
        val shown = display(job("running", 3, 10))
        assertEquals("学習の進捗", shown.label)
        assertEquals("実行中 3 / 10", shown.subtitle)
        assertTrue(shown.active)
    }

    @Test
    fun runningShowsItemCount() {
        val shown = display(job("running").copy(items = 300, itemsTotal = 1200))
        assertEquals("実行中 300 / 1,200 件", shown.subtitle)
        assertEquals("実行中 1,200 件中 300 件", shown.spoken)
    }

    @Test
    fun noteIsPlacedBeforeThePeriodOfASentence() {
        val stale = display(WidgetState.NoProblem, WidgetFailure.Unreadable)
        assertEquals("問題を選んでいません (古い)。", stale.subtitle)
    }

    @Test
    fun runningIsSpokenWithoutSlash() {
        val shown = display(job("running", 3, 10))
        assertEquals("実行中 10 エポック中 3", shown.spoken)
        assertEquals("学習の進捗。実行中 10 エポック中 3", shown.combinedDescription)
        // 「スラッシュ」や「オン」「オフ」とは読まれない
        for (word in listOf("/", "スラッシュ", "オン", "オフ")) assertFalse(word, shown.spoken.contains(word))
    }

    @Test
    fun endedJobsAreSpokenAsStateWords() {
        assertEquals("完了", display(job("completed", 10, 10)).spoken)
        assertEquals("失敗", display(job("failed", 4, 10)).spoken)
        assertFalse(display(job("completed", 10, 10)).active)
        assertFalse(display(job("failed", 4, 10)).active)
    }

    @Test
    fun staleSnapshotAddsOldMarkAndNoErrorNumber() {
        val shown = display(job("running", 3, 10), WidgetFailure.Unreadable)
        assertEquals("実行中 3 / 10 (古い)", shown.subtitle)
        assertEquals("実行中 10 エポック中 3。最新の状態は読み込めませんでした。", shown.spoken)
        assertTrue(shown.active)
    }

    @Test
    fun staleAfterReconnectIsAsked() {
        val shown = display(job("running", 3, 10), WidgetFailure.Reconnect)
        assertEquals("実行中 3 / 10 (古い)", shown.subtitle)
        assertEquals("実行中 10 エポック中 3。ML-Studio に接続し直してください。", shown.spoken)
    }

    @Test
    fun statesWithoutJob() {
        assertEquals("未接続", display(WidgetState.NotConnected).subtitle)
        assertEquals("問題を選んでいません。", display(WidgetState.NoProblem).subtitle)
        assertEquals("学習はまだありません。", display(WidgetState.NoTraining(id, name)).subtitle)
        assertEquals("読み込めませんでした。", display(WidgetState.Unreadable(id, name, needsReconnect = false)).subtitle)
        assertEquals("接続し直してください。", display(WidgetState.Unreadable(id, name, needsReconnect = true)).subtitle)
        assertEquals("まだ更新していません。", tileDisplayOf(context, null, SAMPLE_SCREEN_NAMES).subtitle)
    }

    @Test
    fun othersAreCountedWithoutName() {
        val shown = display(job("running", 3, 10, others = 1))
        assertEquals("実行中 3 / 10 (ほか 1 件)", shown.subtitle)
        assertEquals("実行中 10 エポック中 3 (ほか 1 件)", shown.spoken)
    }

    @Test
    fun noTextOfAnyStateCarriesProblemNameOrId() {
        // クイック設定はロック画面からも開けるので, 2 行目の文にも読み上げにも問題名と ID を含めない
        val states = listOf(
            job("running", 3, 10),
            job("running", 3, 10, others = 2),
            job("completed", 10, 10),
            job("failed", 4, 10),
            WidgetState.NoTraining(id, name),
            WidgetState.Unreadable(id, name, needsReconnect = false),
            WidgetState.Unreadable(id, name, needsReconnect = true),
        )
        for (state in states) {
            for (failure in listOf(null, WidgetFailure.Unreadable, WidgetFailure.Reconnect)) {
                val shown = display(state, failure)
                val all = listOf(shown.label, shown.subtitle, shown.spoken, shown.combinedDescription).joinToString("\n")
                assertFalse("$state $failure", all.contains(name))
                assertFalse("$state $failure", all.contains(id))
            }
        }
    }
}
