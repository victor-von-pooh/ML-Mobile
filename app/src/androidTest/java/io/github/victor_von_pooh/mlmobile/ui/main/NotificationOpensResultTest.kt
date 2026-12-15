package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequest
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsViewModel
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 新しい結果の通知をタップしたとき, 結果のタブでその結果の詳細が開くことを確認する. */
@RunWith(AndroidJUnit4::class)
class NotificationOpensResultTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)
    private val requests = TrainingOpenRequests()
    private val mainViewModel = MainViewModel(SavedStateHandle())

    private fun result(id: String, decided: String) = InferenceResult(
        id = id,
        bundle = "パッケージ $id",
        kind = "image", kindName = "画像",
        brief = Brief(decided = decided, verdict = "reliable", reason = "当てになります", next = "試してください"),
    )

    /** 取得する結果の一覧. テストの途中で替えて, 後から結果が増えたことを作る. */
    @Volatile
    private var listed = listOf(result("r1", "前の結果の結論"))

    /** どの問題でも, [listed] を返す結果のタブの ViewModel の作り方. */
    private val resultsFactory: (String) -> ViewModelProvider.Factory = {
        viewModelFactory {
            initializer {
                ResultsViewModel {
                    ApiResult.Ok(listed)
                }
            }
        }
    }

    private fun show() {
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    openRequests = requests,
                    mainViewModel = mainViewModel,
                    resultsViewModelFactory = resultsFactory,
                )
            }
        }
    }

    @Test
    fun opensDetailOfNotifiedResult() {
        listed = listOf(result("r2", "新しい結果の結論"), result("r1", "前の結果の結論"))
        show()
        composeRule.runOnIdle { requests.post(TrainingOpenRequest("p1", "解約の引き止め", resultId = "r2")) }

        composeRule.waitUntil(5_000) { requests.request.value == null && mainViewModel.requestedResult.value == null }
        assertEquals(SelectedProblem("p1", "解約の引き止め"), mainViewModel.selected.value)
        composeRule.waitUntilCount(hasText("新しい結果の結論", substring = true))
        composeRule.onNodeWithText("新しい結果の結論", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun opensAnotherNotifiedResultWhileADetailIsOpen() {
        show()
        composeRule.runOnIdle { requests.post(TrainingOpenRequest("p1", "解約の引き止め", resultId = "r1")) }
        composeRule.waitUntilCount(hasText("前の結果の結論", substring = true))

        // 一覧を取得した後に結果が増えた. 通知から開くときに取得し直すので, 詳細が見つかる
        listed = listOf(result("r2", "新しい結果の結論"), result("r1", "前の結果の結論"))
        composeRule.runOnIdle { requests.post(TrainingOpenRequest("p1", "解約の引き止め", resultId = "r2")) }

        composeRule.waitUntilCount(hasText("新しい結果の結論", substring = true))
        composeRule.waitUntil(5_000) { requests.request.value == null && mainViewModel.requestedResult.value == null }
    }

    @Test
    fun opensOnlyTheResultsTabWhenTheResultIsMissing() {
        show()
        composeRule.runOnIdle { requests.post(TrainingOpenRequest("p1", "解約の引き止め", resultId = "gone")) }

        // 一覧に無い結果でも落ちず, 要求は空になる
        composeRule.waitUntil(5_000) { requests.request.value == null && mainViewModel.requestedResult.value == null }
        assertEquals("p1", mainViewModel.selected.value?.id)
    }
}
