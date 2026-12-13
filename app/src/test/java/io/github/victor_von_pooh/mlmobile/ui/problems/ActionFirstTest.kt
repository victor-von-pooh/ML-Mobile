package io.github.victor_von_pooh.mlmobile.ui.problems

import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import org.junit.Assert.assertEquals
import org.junit.Test

/** 手を入れる段階がある問題を上に並べる [actionFirst] を確認する. */
class ActionFirstTest {
    private fun problem(id: String, vararg progress: Pair<String, String>) =
        Problem(id = id, progress = progress.associate { (stage, state) -> stage to StageProgress(state) })

    @Test
    fun putsProblemsWithActionFirstAndKeepsOrder() {
        val done = problem("done", "problem" to "done")
        val stale = problem("stale", "problem" to "done", "data" to "stale")
        val fresh = problem("fresh", "problem" to "none")
        val blocked = problem("blocked", "problem" to "blocked")
        val running = problem("running", "train" to "running")

        val ordered = actionFirst(listOf(done, stale, fresh, blocked, running))

        // 古いと前提が不足が先. それぞれの中は ML-Studio が返した順のまま. 未着手と実行中は手を入れる段階に数えない
        assertEquals(listOf("stale", "blocked", "done", "fresh", "running"), ordered.map { it.id })
    }

    @Test
    fun keepsOrderWhenNoProblemNeedsAction() {
        val list = listOf(problem("a", "problem" to "done"), problem("b"), problem("c", "infer" to "skip"))

        assertEquals(list, actionFirst(list))
    }
}
