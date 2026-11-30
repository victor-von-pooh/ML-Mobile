package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.lifecycle.SavedStateHandle
import io.github.victor_von_pooh.mlmobile.data.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** タブの間で共有する様子 (選んだ問題) を確かめる. */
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
    fun keepsSelectionMissingFromList() {
        // 一覧に無い問題を選んでいても, 選んだまま残す
        val viewModel = MainViewModel(SavedStateHandle())
        viewModel.select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"))

        viewModel.update(listOf(Problem(id = "0123456789ab", name = "図形の写真の仕分け")))

        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"), viewModel.selected.value)
    }
}
