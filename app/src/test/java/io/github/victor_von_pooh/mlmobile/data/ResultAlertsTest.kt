package io.github.victor_von_pooh.mlmobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 新しい結果の判定 ([decideResults]) を確認する. 期待値は固定の値で書く. */
class ResultAlertsTest {
    private fun listed(problem: String, vararg ids: String) = ids.map { ListedResult(problem, "問題 $problem", it) }

    private val problems = setOf("p1", "p2")

    @Test
    fun firstTimeNotifiesNothingAndRemembersEverything() {
        val decision = decideResults(listed("p1", "r1", "r2") + listed("p2", "r3"), seen = null, problems = problems)

        assertEquals(emptyList<ResultAlert>(), decision.alerts)
        assertEquals(listOf("p1/r1", "p1/r2", "p2/r3"), decision.seen)
    }

    @Test
    fun firstTimeWithNoResultsRemembersAnEmptyBaseline() {
        val decision = decideResults(emptyList(), seen = null, problems = problems)

        assertEquals(emptyList<String>(), decision.seen)
    }

    @Test
    fun firstTimeWithAPartialReadDoesNotSaveABaseline() {
        val decision = decideResults(listed("p1", "r1"), seen = null, problems = problems, complete = false)

        assertEquals(emptyList<ResultAlert>(), decision.alerts)
        assertNull(decision.seen)
    }

    @Test
    fun notifiesResultsThatWereNotSeen() {
        val decision = decideResults(
            listed("p1", "r3", "r2", "r1"),
            seen = listOf("p1/r1"),
            problems = problems,
            connection = 7,
        )

        assertEquals(
            listOf(ResultAlert("p1", "問題 p1", "r3", 7), ResultAlert("p1", "問題 p1", "r2", 7)),
            decision.alerts,
        )
        assertEquals(listOf("p1/r1", "p1/r3", "p1/r2"), decision.seen)
    }

    @Test
    fun nothingNewNotifiesNothing() {
        val decision = decideResults(listed("p1", "r1"), seen = listOf("p1/r1"), problems = problems)

        assertEquals(emptyList<ResultAlert>(), decision.alerts)
        assertEquals(listOf("p1/r1"), decision.seen)
    }

    @Test
    fun keepsSeenResultsThatAreMissingFromTheListButDropsRemovedProblems() {
        val decision = decideResults(
            listed("p1", "r2"),
            seen = listOf("p1/r1", "p3/r9"),
            problems = problems,
        )

        assertEquals(listOf("p1/r1", "p1/r2"), decision.seen)
    }

    @Test
    fun resultsBeyondTheLimitAreLeftForTheNextCheck() {
        val decision = decideResults(listed("p1", "a", "b", "c"), seen = emptyList(), problems = problems, limit = 2)

        assertEquals(listOf("a", "b"), decision.alerts.map { it.resultId })
        assertEquals(listOf("p1/a", "p1/b"), decision.seen)
    }

    @Test
    fun sameResultTwiceInTheListIsNotifiedOnce() {
        val decision = decideResults(listed("p1", "r1", "r1"), seen = emptyList(), problems = problems)

        assertEquals(1, decision.alerts.size)
    }

    @Test
    fun listedResultsAreKeptWhenOverTheCapSoTheyAreNotNotifiedAgain() {
        // 一番古いキーが一覧に載っている. 上限で捨てると, 次の確認で新しい結果として通知され続ける
        val old = listOf("p1/listed") + (1..MAX_RESULTS_SEEN).map { "p1/o$it" }
        val first = decideResults(listed("p1", "listed"), seen = old, problems = problems)

        assertEquals(emptyList<ResultAlert>(), first.alerts)
        assertEquals(true, first.seen?.contains("p1/listed"))
        assertEquals(MAX_RESULTS_SEEN, first.seen?.size)
        val second = decideResults(listed("p1", "listed"), seen = first.seen, problems = problems)
        assertEquals(emptyList<ResultAlert>(), second.alerts)
    }

    @Test
    fun listedResultsAreAllKeptEvenWhenTheyAloneExceedTheCap() {
        val ids = (1..MAX_RESULTS_SEEN + 3).map { "r$it" }
        val first = decideResults(listed("p1", *ids.toTypedArray()), seen = null, problems = problems)
        assertEquals(ids.size, first.seen?.size)

        val second = decideResults(listed("p1", *ids.toTypedArray()), seen = first.seen, problems = problems)
        assertEquals(emptyList<ResultAlert>(), second.alerts)
        assertEquals(ids.size, second.seen?.size)
    }

    @Test
    fun keepsOnlyTheNewestSeenWhenOverTheCap() {
        val old = (1..MAX_RESULTS_SEEN).map { "p1/o$it" }
        val decision = decideResults(listed("p1", "new"), seen = old, problems = problems)

        assertEquals(MAX_RESULTS_SEEN, decision.seen?.size)
        assertEquals("p1/new", decision.seen?.last())
        assertEquals("p1/o2", decision.seen?.first())
    }

    @Test
    fun sinceAdvancesOnlyWhenNothingIsHeldBack() {
        fun response(truncated: Boolean = false, incomplete: Boolean = false, now: String? = "t") =
            RecentResultsResponse(now, emptyList(), truncated, incomplete)

        assertEquals(true, shouldAdvanceResultsSince(response(), deferred = false))
        assertEquals(false, shouldAdvanceResultsSince(response(incomplete = true), deferred = false))
        assertEquals(true, shouldAdvanceResultsSince(response(truncated = true, incomplete = true), deferred = false))
        assertEquals(false, shouldAdvanceResultsSince(response(), deferred = true))
        assertEquals(false, shouldAdvanceResultsSince(response(now = null), deferred = false))
    }
}
