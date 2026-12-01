package io.github.victor_von_pooh.mlmobile.data

import java.time.Instant
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/** 警告の読み取り ([TrainingWarning], `warning` の項目) と, 知らせるかの判定 ([decideWarnings]) を確かめる. */
class TrainingWarningTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun running(job: String, warning: String?, problem: String = "p1") =
        RunningJob(problem, "問題 $problem", TrainingJob(job = job, state = "running", warning = warning))

    @Test
    fun readsKnownValues() {
        assertEquals(TrainingWarning.None, TrainingWarning.of("none"))
        assertEquals(TrainingWarning.LossNotFinite, TrainingWarning.of("loss_not_finite"))
        assertEquals(TrainingWarning.LossStalled, TrainingWarning.of("loss_stalled"))
    }

    @Test
    fun missingAndUnknownValuesAreNone() {
        assertEquals(TrainingWarning.None, TrainingWarning.of(null))
        assertEquals(TrainingWarning.None, TrainingWarning.of(""))
        assertEquals(TrainingWarning.None, TrainingWarning.of("loss_exploded"))
    }

    @Test
    fun jobWithoutWarningFieldIsNone() {
        val job = json.decodeFromString(TrainingJob.serializer(), """{"job": "j1", "state": "running"}""")

        assertEquals(TrainingWarning.None, job.trainingWarning)
    }

    @Test
    fun jobReadsWarningField() {
        val job = json.decodeFromString(TrainingJob.serializer(), """{"job": "j1", "state": "running", "warning": "loss_stalled"}""")

        assertEquals(TrainingWarning.LossStalled, job.trainingWarning)
    }

    @Test
    fun runningItemCarriesWarningToTheJob() {
        val item = json.decodeFromString(
            RunningItem.serializer(),
            """{"problem": "p1", "job": "j1", "state": "running", "warning": "loss_not_finite"}""",
        )

        assertEquals(TrainingWarning.LossNotFinite, item.toRunningJob(Instant.EPOCH).job.trainingWarning)
    }

    @Test
    fun notifiesNewWarningsOnly() {
        val decision = decideWarnings(
            running = listOf(running("j1", "loss_stalled"), running("j2", "none"), running("j3", "loss_not_finite")),
            notified = mapOf("j1" to "loss_stalled"),
        )

        assertEquals(listOf("j3"), decision.alerts.map { it.job })
        assertEquals(mapOf("j1" to "loss_stalled", "j3" to "loss_not_finite"), decision.notified)
    }

    @Test
    fun changedWarningIsNotifiedAgain() {
        val decision = decideWarnings(listOf(running("j1", "loss_not_finite")), mapOf("j1" to "loss_stalled"))

        assertEquals(listOf(TrainingWarning.LossNotFinite), decision.alerts.map { it.warning })
    }

    @Test
    fun forgetsJobsThatLeftTheListOrReturnedToNone() {
        val decision = decideWarnings(
            running = listOf(running("j1", "none")),
            notified = mapOf("j1" to "loss_stalled", "gone" to "loss_stalled"),
        )

        assertEquals(emptyList<WarningAlert>(), decision.alerts)
        assertEquals(emptyMap<String, String>(), decision.notified)
    }

    @Test
    fun limitsAlertsAndLeavesTheRestForNextTime() {
        val decision = decideWarnings((1..5).map { running("j$it", "loss_stalled") }, emptyMap(), limit = 3)

        assertEquals(listOf("j1", "j2", "j3"), decision.alerts.map { it.job })
        assertEquals(setOf("j1", "j2", "j3"), decision.notified.keys)
    }

    @Test
    fun alreadyNotifiedWarningsDoNotUseTheLimit() {
        val notified = mapOf("j1" to "loss_stalled", "j2" to "loss_stalled")
        val decision = decideWarnings(listOf(running("j1", "loss_stalled"), running("j2", "loss_stalled"), running("j3", "loss_stalled")), notified, limit = 1)

        assertEquals(listOf("j3"), decision.alerts.map { it.job })
    }

    @Test
    fun partialListKeepsJobsMissingFromTheList() {
        val notified = mapOf("j1" to "loss_stalled", "j2" to "loss_stalled", "gone" to "loss_not_finite")
        val list = listOf(running("j2", "none"), running("j3", "loss_stalled"))

        val partial = decideWarnings(list, notified, partial = true)
        val whole = decideWarnings(list, notified)

        // 一覧に無い j1 と gone は残し, 一覧にある j2 (none に戻った) は削除する
        assertEquals(mapOf("j3" to "loss_stalled", "j1" to "loss_stalled", "gone" to "loss_not_finite"), partial.notified)
        assertEquals(listOf("j3"), partial.alerts.map { it.job })
        assertEquals(mapOf("j3" to "loss_stalled"), whole.notified)
    }

    @Test
    fun sameJobTwiceIsNotifiedOnce() {
        val decision = decideWarnings(listOf(running("j1", "loss_stalled"), running("j1", "loss_stalled")), emptyMap())

        assertEquals(1, decision.alerts.size)
    }

    @Test
    fun alertCarriesProblemAndConnection() {
        val decision = decideWarnings(listOf(running("j1", "loss_stalled", problem = "p9")), emptyMap(), connection = 42)

        assertEquals(WarningAlert("j1", "p9", "問題 p9", TrainingWarning.LossStalled, 42), decision.alerts.single())
    }
}
