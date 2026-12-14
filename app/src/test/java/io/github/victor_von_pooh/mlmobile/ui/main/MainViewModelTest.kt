package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.lifecycle.SavedStateHandle
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoHistoryFilter
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** タブの間で共有する状態 (選んだ問題) を確認する. */
class MainViewModelTest {
    @Test
    fun startsWithoutSelection() {
        assertNull(MainViewModel(SavedStateHandle()).selected.value)
    }

    @Test
    fun sharesSelectedProblem() {
        val viewModel = MainViewModel(SavedStateHandle())

        viewModel.select(SelectedProblem.of(Problem(id = "a1b2c3d4e5f6", name = "解約の引き止め")))

        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"), viewModel.selected.value)
    }

    @Test
    fun restoresFromSavedState() {
        // Android がアプリを止めて開き直したときは, 同じ置き場の値で ViewModel を作り直す
        val savedState = SavedStateHandle()
        MainViewModel(savedState).select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"))

        val restored = MainViewModel(savedState)

        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"), restored.selected.value)
    }

    @Test
    fun followsRenamedProblem() {
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"))

        viewModel.update(listOf(Problem(id = "a1b2c3d4e5f6", name = "解約の引き止め (2 回目)")))

        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め (2 回目)"), viewModel.selected.value)
    }

    @Test
    fun keepsAndFollowsParts() {
        // 段の並びも持ち, 開き直しでも戻し, 一覧の段の並びが替われば新しくする (段の呼び名の順に使うため)
        val savedState = SavedStateHandle()
        val viewModel = MainViewModel(savedState)
        viewModel.select(SelectedProblem.of(Problem(id = "p1", name = "傘が要るか", parts = listOf("天気", "傘"))))
        assertEquals(listOf("天気", "傘"), MainViewModel(savedState).selected.value?.parts)

        viewModel.update(listOf(Problem(id = "p1", name = "傘が要るか", parts = listOf("天気", "傘", "服"))))

        assertEquals(SelectedProblem("p1", "傘が要るか", listOf("天気", "傘", "服")), viewModel.selected.value)
    }

    @Test
    fun keepsPartsWhenReselectingWithoutThem() {
        // ショートカットや実行中の学習の欄から, 段の並びを持たずに同じ問題を選び直しても, 段の並びを残す
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.select(SelectedProblem("p1", "傘が要るか", listOf("天気", "傘")))

        viewModel.select(SelectedProblem("p1", "傘が要るか"))

        assertEquals(listOf("天気", "傘"), viewModel.selected.value?.parts)
    }

    @Test
    fun takesPartsFromLoadedListWhenOpenedFromNotification() {
        // 一覧を読んだ後に, 通知から段の並びを持たずに別の問題を開いても, 一覧から段の並びを付ける
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.update(
            listOf(
                Problem(id = "p1", name = "解約の引き止め"),
                Problem(id = "p2", name = "傘が要るか", parts = listOf("天気", "傘")),
            ),
        )
        viewModel.select(SelectedProblem("p1", "解約の引き止め"))

        viewModel.openResult(SelectedProblem("p2", "傘が要るか"), "r1")

        assertEquals(SelectedProblem("p2", "傘が要るか", listOf("天気", "傘")), viewModel.selected.value)
    }

    @Test
    fun followsPartsRemovedFromList() {
        // 一覧で段が 1 つに減った問題は, 前の段の並びを残さない
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.select(SelectedProblem("p1", "傘が要るか", listOf("天気", "傘")))

        viewModel.update(listOf(Problem(id = "p1", name = "傘が要るか")))

        assertEquals(emptyList<String>(), viewModel.selected.value?.parts)
    }

    @Test
    fun keepsSelectionMissingFromList() {
        // 一覧に無い問題を選んでいても, 選んだまま残す
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"))

        viewModel.update(listOf(Problem(id = "0123456789ab", name = "図形の写真の仕分け")))

        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"), viewModel.selected.value)
    }

    @Test
    fun openJobTellsWhetherItCameFromResult() {
        val viewModel = MainViewModel(SavedStateHandle())

        viewModel.openJob(SelectedProblem("p1", "解約の引き止め"), "a1b2c3d4e5f6", fromResult = true)
        assertEquals("a1b2c3d4e5f6", viewModel.requestedJob.value)
        assertEquals(true, viewModel.requestedFromResult.value)

        // 実行中の学習や通知から開くときは false に戻す
        viewModel.openJob(SelectedProblem("p1", "解約の引き止め"), "j2")
        assertEquals(false, viewModel.requestedFromResult.value)
    }

    @Test
    fun selectingAnotherProblemClearsRequestedFromResult() {
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.openJob(SelectedProblem("p1", "解約の引き止め"), "a1b2c3d4e5f6", fromResult = true)

        // 別の問題に切り替えると, 結果の詳細から開く要求も消える
        viewModel.select(SelectedProblem("p2", "別の問題"))
        assertNull(viewModel.requestedJob.value)
        assertEquals(false, viewModel.requestedFromResult.value)
    }

    @Test
    fun remembersAcknowledgedAndClearsOnLeavingResultsTab() {
        val viewModel = MainViewModel(SavedStateHandle())

        assertEquals(emptySet<String>(), viewModel.acknowledged.value)
        viewModel.acknowledge("r1")
        viewModel.acknowledge("r2")
        assertEquals(setOf("r1", "r2"), viewModel.acknowledged.value)
        viewModel.clearAcknowledged()
        assertEquals(emptySet<String>(), viewModel.acknowledged.value)
    }

    @Test
    fun clearsAcknowledgedWhenProblemChangesButNotOnRename() {
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.select(SelectedProblem("p1", "解約の引き止め"))
        viewModel.acknowledge("r1")

        // 同じ問題の名前の更新では消さない
        viewModel.update(listOf(Problem(id = "p1", name = "解約の予測")))
        assertEquals(setOf("r1"), viewModel.acknowledged.value)
        // 別の問題へ替えると, 古い問題の承知は残さない
        viewModel.select(SelectedProblem("p2", "図形の仕分け"))
        assertEquals(emptySet<String>(), viewModel.acknowledged.value)
    }

    @Test
    fun keepsResultsFilterUntilProblemChanges() {
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.select(SelectedProblem("p1", "解約の引き止め"))
        val filter = ResultsFilter(levels = setOf(VerdictLevel.Bad))
        viewModel.setResultsFilter(filter)

        // 名前の更新や同じ問題の選び直しでは外さない
        viewModel.update(listOf(Problem(id = "p1", name = "解約の予測")))
        viewModel.select(SelectedProblem("p1", "解約の予測"))
        assertEquals(filter, viewModel.resultsFilter.value)
        // 別の問題へ替えると外す
        viewModel.select(SelectedProblem("p2", "図形の仕分け"))
        assertEquals(ResultsFilter(), viewModel.resultsFilter.value)
    }

    @Test
    fun opensJobOfAnotherProblemAndConsumesRequest() {
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.select(SelectedProblem("p1", "解約の引き止め"))

        viewModel.openJob(SelectedProblem("p2", "図形の仕分け"), "j9")

        assertEquals(SelectedProblem("p2", "図形の仕分け"), viewModel.selected.value)
        assertEquals("j9", viewModel.requestedJob.value)
        // 別のジョブの要求を消さない
        viewModel.consumeRequestedJob("other")
        assertEquals("j9", viewModel.requestedJob.value)
        viewModel.consumeRequestedJob("j9")
        assertNull(viewModel.requestedJob.value)
    }

    @Test
    fun dropsRequestedJobWhenAnotherProblemIsSelected() {
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.openJob(SelectedProblem("p1", "解約の引き止め"), "j1")

        viewModel.select(SelectedProblem("p2", "図形の仕分け"))

        assertNull(viewModel.requestedJob.value)
    }

    @Test
    fun keepsRequestedJobWhenSameProblemIsSelectedAgain() {
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.openJob(SelectedProblem("p1", "解約の引き止め"), "j1")

        viewModel.select(SelectedProblem("p1", "解約の引き止め"))

        assertEquals("j1", viewModel.requestedJob.value)
    }

    @Test
    fun openResultSelectsProblemAndKeepsRequestUntilConsumed() {
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.select(SelectedProblem("p1", "解約の引き止め"))

        viewModel.openResult(SelectedProblem("p2", "図形の仕分け"), "r9")

        assertEquals(SelectedProblem("p2", "図形の仕分け"), viewModel.selected.value)
        assertEquals("r9", viewModel.requestedResult.value)
        // 別の結果の要求を消さない
        viewModel.consumeRequestedResult("other")
        assertEquals("r9", viewModel.requestedResult.value)
        viewModel.consumeRequestedResult("r9")
        assertNull(viewModel.requestedResult.value)
    }

    @Test
    fun dropsRequestedResultWhenAnotherProblemIsSelected() {
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.openResult(SelectedProblem("p1", "解約の引き止め"), "r1")

        viewModel.select(SelectedProblem("p2", "図形の仕分け"))

        assertNull(viewModel.requestedResult.value)
    }

    @Test
    fun dropsPhotoHistoryFilterOnlyWhenProblemChanges() {
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.select(SelectedProblem("p1", "解約の引き止め"))
        val filter = PhotoHistoryFilter(bundleIds = setOf("b1"))
        viewModel.setPhotoHistoryFilter(filter)

        // 同じ問題の選び直しでは外さない
        viewModel.select(SelectedProblem("p1", "解約の予測"))
        assertEquals(filter, viewModel.photoHistoryFilter.value)
        // 別の問題へ替えると外す
        viewModel.select(SelectedProblem("p2", "図形の仕分け"))
        assertEquals(PhotoHistoryFilter(), viewModel.photoHistoryFilter.value)
    }
}
