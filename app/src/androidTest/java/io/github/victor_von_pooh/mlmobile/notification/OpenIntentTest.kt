package io.github.victor_von_pooh.mlmobile.notification

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.data.FinishedTraining
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.widget.WidgetState
import io.github.victor_von_pooh.mlmobile.widget.openTrainingIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** 通知をタップしたときの Intent に, 問題とジョブの識別子と接続先のタグが載ることを確認する. */
@RunWith(AndroidJUnit4::class)
class OpenIntentTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun carriesProblemAndJobExtras() {
        val intent = openIntentOf(context, FinishedTraining("job-a", "p1", "解約の引き止め", JobState.Completed))

        assertEquals("p1", intent.getStringExtra(TrainingNotifier.EXTRA_PROBLEM_ID))
        assertEquals("解約の引き止め", intent.getStringExtra(TrainingNotifier.EXTRA_PROBLEM_NAME))
        assertEquals("job-a", intent.getStringExtra(TrainingNotifier.EXTRA_JOB))
    }

    @Test
    fun differentJobsAreNotFilterEqual() {
        val a = openIntentOf(context, FinishedTraining("job-a", "p1", null, JobState.Completed))
        val b = openIntentOf(context, FinishedTraining("job-b", "p1", null, JobState.Completed))
        val same = openIntentOf(context, FinishedTraining("job-a", "p1", null, JobState.Failed))

        // PendingIntent は filterEquals で同じものか決まる. ジョブが違えば別の PendingIntent になる
        assertFalse(a.filterEquals(b))
        assertEquals(true, a.filterEquals(same))
    }

    @Test
    fun overflowIntentHasNoExtras() {
        val intent = openIntentOf(context, null)

        assertNull(intent.getStringExtra(TrainingNotifier.EXTRA_PROBLEM_ID))
        assertNull(intent.getStringExtra(TrainingNotifier.EXTRA_JOB))
        assertFalse(intent.filterEquals(openIntentOf(context, FinishedTraining("job-a", "p1", null, JobState.Completed))))
    }

    @Test
    fun carriesConnectionExtraWhenKnown() {
        val intent = openIntentOf(context, FinishedTraining("job-a", "p1", null, JobState.Completed, connection = 111))

        assertEquals(true, intent.hasExtra(TrainingNotifier.EXTRA_CONNECTION))
        assertEquals(111, intent.getIntExtra(TrainingNotifier.EXTRA_CONNECTION, 0))
    }

    @Test
    fun omitsConnectionExtraWhenUnknown() {
        val intent = openIntentOf(context, FinishedTraining("job-a", "p1", null, JobState.Completed, connection = null))

        assertFalse(intent.hasExtra(TrainingNotifier.EXTRA_CONNECTION))
    }

    @Test
    fun widgetIntentCarriesConnectionExtraWhenKnown() {
        val state = WidgetState.NoTraining("p1", "解約の引き止め")

        val intent = openTrainingIntent(context, state, connection = 111)

        assertEquals(111, intent.getIntExtra(TrainingNotifier.EXTRA_CONNECTION, 0))
    }

    @Test
    fun widgetIntentOmitsConnectionExtraWhenUnknown() {
        val state = WidgetState.NoTraining("p1", "解約の引き止め")

        assertFalse(openTrainingIntent(context, state, connection = null).hasExtra(TrainingNotifier.EXTRA_CONNECTION))
    }
}
