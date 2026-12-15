package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.SnapshotSlot
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsViewModel
import io.github.victor_von_pooh.mlmobile.ui.problems.clickCardHeader
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsViewModel
import io.github.victor_von_pooh.mlmobile.ui.results.closeResultsFilter
import io.github.victor_von_pooh.mlmobile.ui.results.openResultsFilter
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingViewModel
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import io.github.victor_von_pooh.mlmobile.ui.results.RESULT_DETAIL_TAG
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import io.github.victor_von_pooh.mlmobile.kindNameOf

/**
 * 結果の一覧の絞り込みとスクロール位置が, 画面遷移をまたいで残ることのテスト.
 * 一覧の部品だけのテストは `ResultsScreenTest` にある. ここは `MainScreen` ごと表示して,
 * タブの切り替え, 画面の回転 (Activity の再作成), 詳細画面への遷移, 戻る操作を順に確認する.
 * 広い幅の確認は, 画面の密度を 1 に下げて 2 列が収まるようにする (`MainScreenAdaptiveTest` と同じ).
 */
@RunWith(AndroidJUnit4::class)
class ResultsFilterNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)

    private val fakeProblems = viewModelFactory {
        initializer {
            ProblemsViewModel { ApiResult.Ok(listOf(Problem(id = "a1b2c3d4e5f6", name = "解約の引き止め"))) }
        }
    }

    private fun result(id: String, kind: String, level: String?, time: String) = InferenceResult(
        id = id, bundle = "パッケージ $id", kind = kind, kindName = kindNameOf(kind), createdAt = "2026-12-01T$time:00",
        brief = Brief(decided = "決めた $id"),
        experimentVerdictJson = level?.let { buildJsonObject { put("level", it) } },
    )

    /** 緑 (上回る), 赤 (下回る) の画像と, 黄 (差なし) の既製のモデル. */
    private val threeResults = listOf(
        result("g", "image", "good", "01:00"),
        result("y", "ready", "unclear", "02:00"),
        result("r", "image", "bad", "03:00"),
    )

    // カードの題 (作成日時から作る. 緑の画像, 黄の既製のモデル, 赤の画像)
    private val greenImage = "12/1 01:00 の結果"
    private val yellowReady = "12/1 02:00 の結果"
    private val redImage = "12/1 03:00 の結果"

    private fun resultsFactory(results: List<InferenceResult>): (String) -> ViewModelProvider.Factory = {
        viewModelFactory { initializer { ResultsViewModel { ApiResult.Ok(results) } } }
    }

    private fun show(
        widthClass: WidthClass = WidthClass.Compact,
        results: List<InferenceResult> = threeResults,
        mainViewModel: MainViewModel? = null,
    ) {
        composeRule.activityRule.scenario.onActivity { showIn(it, widthClass, results, mainViewModel) }
    }

    private fun showIn(
        activity: ComponentActivity,
        widthClass: WidthClass,
        results: List<InferenceResult>,
        mainViewModel: MainViewModel?,
    ) {
        activity.setContent {
            val density = if (widthClass.isExpanded) Density(1f) else LocalDensity.current
            CompositionLocalProvider(LocalDensity provides density) {
                MLMobileTheme {
                    MainScreen(
                        container = container,
                        widthClass = widthClass,
                        onOpenConnect = {},
                        onOpenSettings = {},
                        mainViewModel = mainViewModel
                            ?: androidx.lifecycle.viewmodel.compose.viewModel(factory = MainViewModel.factory),
                        problemsViewModelFactory = fakeProblems,
                        resultsViewModelFactory = resultsFactory(results),
                    )
                }
            }
        }
    }

    private val problemCard = hasText("解約の引き止め", substring = true) and hasClickAction()

    private fun openResultsTab() {
        composeRule.waitUntilCount(problemCard)
        composeRule.onNode(problemCard).clickCardHeader()
        composeRule.onNodeWithText("結果").performClick()
    }

    /** 絞り込みのチップ. カードの中の同じ文字列と区別するため, クリックできる要素に絞る. */
    private fun chip(text: String) = hasText(text) and hasClickAction()

    /** 帯に並ぶ, 選んだ判定の条件を読み上げの文で探す. */
    private fun selectedLevel(text: String) = hasContentDescription("絞り込み中: 学習の評価 $text")

    /** 帯の「絞り込み」でシートを開き, チップをタップしてシートを閉じる (ユーザーの操作と同じ順). */
    private fun clickChip(text: String) {
        composeRule.waitUntilCount(hasText("絞り込み") and hasClickAction())
        composeRule.openResultsFilter()
        composeRule.onNode(chip(text)).performClick()
        composeRule.closeResultsFilter()
    }

    private fun pressBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    @Test
    fun keepsScrollPositionAfterReturningFromDetail() {
        val many = (1..15).map { result("id$it", "image", "good", "%02d:00".format(it)) }
        show(results = many)
        openResultsTab()
        val lastButton = hasContentDescription("詳細を見る: 12/1 15:00 の結果")
        composeRule.waitUntilCount(lastButton)
        // 一番下のカードは, スクロール前は画面の外にある
        composeRule.onNode(lastButton).assertIsNotDisplayed()

        composeRule.onNode(lastButton).performScrollTo().performClick()
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        pressBack()

        // 一覧に戻り, スクロール位置が保たれている (先頭に戻らず, 一番下のカードが見える)
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertDoesNotExist()
        composeRule.onNode(lastButton).assertIsDisplayed()
        composeRule.onNodeWithText("12/1 01:00 の結果").assertIsNotDisplayed()
    }

    @Test
    fun filterStaysAfterSwitchingTabs() {
        show()
        openResultsTab()
        clickChip("下回る")
        composeRule.onNodeWithText("3 件のうち 1 件を表示しています。").assertIsDisplayed()

        composeRule.onNodeWithText("問題").performClick()
        composeRule.onNodeWithText("結果").performClick()

        composeRule.waitUntilCount(selectedLevel("下回る"))
        composeRule.onNodeWithText(redImage).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText(greenImage).assertCountEquals(0)
        composeRule.onNodeWithText("3 件のうち 1 件を表示しています。").assertIsDisplayed()
    }

    @Test
    fun filterStaysAfterRecreate() {
        show()
        openResultsTab()
        clickChip("下回る")

        // 画面を回転したときと同じように Activity を再作成しても, 絞り込みは残る
        composeRule.activityRule.scenario.recreate()
        show()
        composeRule.onNodeWithText("結果").performClick()

        composeRule.waitUntilCount(selectedLevel("下回る"))
        composeRule.onNodeWithText(redImage).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText(greenImage).assertCountEquals(0)
    }

    @Test
    fun filterIsClearedWhenAnotherProblemIsSelected() {
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel = mainViewModel)
        openResultsTab()
        clickChip("下回る")
        composeRule.onNode(selectedLevel("下回る")).assertExists()

        composeRule.onNodeWithText("問題").performClick()
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("p2", "図形の仕分け")) }
        composeRule.onNodeWithText("結果").performClick()

        composeRule.onNodeWithText("問題: 図形の仕分け").assertIsDisplayed()
        composeRule.waitUntilCount(hasText("絞り込み") and hasClickAction())
        composeRule.onAllNodes(selectedLevel("下回る")).assertCountEquals(0)
        composeRule.onNodeWithText(greenImage).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(redImage).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun expandedShowsPlaceholderWhenFilterHidesSelectedResult() {
        show(widthClass = WidthClass.Expanded)
        openResultsTab()
        composeRule.clickDetail(redImage)
        composeRule.onNodeWithText("詳しく").assertIsDisplayed()

        // 詳細を表示している赤の結果が隠れる絞り込みにすると, 右の詳細欄は案内に戻る
        clickChip("上回る")
        composeRule.onNodeWithText("一覧から結果を選ぶと、右の欄に詳細を表示します。").assertIsDisplayed()
        composeRule.onNodeWithText("詳しく").assertDoesNotExist()
        composeRule.onNodeWithText(greenImage).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun backAfterDetailWasHiddenByFilterLeavesResultsTab() {
        show(widthClass = WidthClass.Expanded)
        openResultsTab()
        composeRule.clickDetail(redImage)
        clickChip("上回る")
        composeRule.onNodeWithText("一覧から結果を選ぶと、右の欄に詳細を表示します。").assertIsDisplayed()

        // 何も起きない戻りにならず, 1 回の戻る操作で結果のタブから抜ける
        pressBack()

        composeRule.onNodeWithText("問題").assertIsSelected()
        composeRule.onNodeWithText("結果の要約").assertDoesNotExist()
    }

    /** 読み込みが必ず失敗し, 保存済みの一覧だけを返す学習タブ用の ViewModel を作る. */
    private val snapshotTraining: (String) -> ViewModelProvider.Factory = {
        val slot = object : SnapshotSlot<List<TrainingJob>> {
            override suspend fun save(value: List<TrainingJob>) = Unit
            override suspend fun restore() = Snapshot(
                listOf(TrainingJob("job-a", "completed", stateName = "完了", epoch = EpochProgress(20.0, 20.0))),
                "2026-11-30T21:05:00",
            )
        }
        viewModelFactory {
            initializer {
                TrainingViewModel(
                    loadJobs = { ApiResult.Failed(ApiProblem.TimedOut) },
                    stopJob = { error("止めない") },
                    clock = { 0L },
                    openSnapshot = { slot },
                )
            }
        }
    }

    private fun showSnapshotTraining(activity: ComponentActivity) {
        activity.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    problemsViewModelFactory = fakeProblems,
                    trainingViewModelFactory = snapshotTraining,
                )
            }
        }
    }

    @Test
    fun trainingSnapshotAndBannerStayAfterRecreate() {
        val banner = "ML-Studio に接続できません。11/30 21:05 の時点の進捗です。"
        composeRule.activityRule.scenario.onActivity(::showSnapshotTraining)
        composeRule.waitUntilCount(problemCard)
        composeRule.onNode(problemCard).clickCardHeader()
        composeRule.onNodeWithText("学習").performClick()
        composeRule.waitUntilCount(hasText(banner))
        composeRule.onNodeWithText("20 / 20").assertIsDisplayed()

        // 画面を回転したときと同じように Activity を再作成しても, 一覧と帯は残る
        composeRule.activityRule.scenario.recreate()
        composeRule.activityRule.scenario.onActivity(::showSnapshotTraining)
        composeRule.onNodeWithText("学習").performClick()

        composeRule.waitUntilCount(hasText(banner))
        composeRule.onNodeWithText(banner).assertIsDisplayed()
        composeRule.onNodeWithText("20 / 20").assertIsDisplayed()
        composeRule.onNodeWithText("接続するまで「学習を止める」は使えません。").assertIsDisplayed()
    }
}
