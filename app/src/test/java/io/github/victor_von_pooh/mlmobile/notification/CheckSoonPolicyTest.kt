package io.github.victor_von_pooh.mlmobile.notification

import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 前面に来たときのすぐの確認の登録の仕方 ([checkSoonPolicy]) を確認する. */
class CheckSoonPolicyTest {
    @Test
    fun enqueuesWhenNoWorkExists() {
        assertEquals(ExistingWorkPolicy.REPLACE, checkSoonPolicy(emptyList()))
    }

    @Test
    fun replacesWaitingWorkSoTheCheckRunsNow() {
        // 約 1 分後を待っている仕事 (ENQUEUED) は, すぐに動く仕事に置き換える
        assertEquals(ExistingWorkPolicy.REPLACE, checkSoonPolicy(listOf(WorkInfo.State.ENQUEUED)))
        // 終わった仕事だけが残っているときも, 新しく登録する
        assertEquals(ExistingWorkPolicy.REPLACE, checkSoonPolicy(listOf(WorkInfo.State.SUCCEEDED, WorkInfo.State.CANCELLED)))
    }

    @Test
    fun keepsRunningWork() {
        // 動いている最中の仕事は取り消さない. 後ろに繋いだ仕事 (BLOCKED) があっても同じ
        assertNull(checkSoonPolicy(listOf(WorkInfo.State.RUNNING)))
        assertNull(checkSoonPolicy(listOf(WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)))
    }
}
