package io.github.victor_von_pooh.mlmobile.widget

import androidx.test.core.app.ApplicationProvider
import io.github.victor_von_pooh.mlmobile.notification.TrainingNotifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** ウィジェットをタップしたときの Intent が, 実行中の 1 件のジョブの識別子と接続先のタグを載せることを確認する. */
class WidgetOpenIntentTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun runningJobCarriesJobAndConnection() {
        val state = WidgetState.Job("p1", "解約", "running", 3, 10, jobId = "j9", others = 1, connection = 77)
        val intent = openTrainingIntent(context, state)

        assertEquals("p1", intent.getStringExtra(TrainingNotifier.EXTRA_PROBLEM_ID))
        assertEquals("解約", intent.getStringExtra(TrainingNotifier.EXTRA_PROBLEM_NAME))
        assertEquals("j9", intent.getStringExtra(TrainingNotifier.EXTRA_JOB))
        assertEquals(77, intent.getIntExtra(TrainingNotifier.EXTRA_CONNECTION, 0))
    }

    @Test
    fun selectedProblemJobCarriesNoJob() {
        val intent = openTrainingIntent(context, WidgetState.Job("p1", "解約", "running", 3, 10))

        assertFalse(intent.hasExtra(TrainingNotifier.EXTRA_JOB))
    }
}
