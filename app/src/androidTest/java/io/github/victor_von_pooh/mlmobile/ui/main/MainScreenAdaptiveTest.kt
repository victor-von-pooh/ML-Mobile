package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsViewModel
import io.github.victor_von_pooh.mlmobile.ui.problems.clickCardHeader
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsViewModel
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import io.github.victor_von_pooh.mlmobile.ui.results.RESULT_DETAIL_TAG
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 画面の幅ごとの作りのテスト. 幅の区分は [MainScreen] の引数で決めて渡す.
 * 広い幅の確認では, 画面の密度を下げて (1dp を 1 ピクセルにして) 端末の画面を広く使い, 2 列が収まるようにする.
 */
@RunWith(AndroidJUnit4::class)
class MainScreenAdaptiveTest {
    /**
     * 結果の一覧の目印. 一覧の頭の「問題: 解約の引き止め」の行 (詳細の欄の中の同じ行は除く).
     * 画面の名前「結果の要約」は上の帯にあり, 詳細を開いても残るので, 一覧があるかの目印にはしない.
     */
    private val resultsList = hasText("問題: 解約の引き止め") and !hasAnyAncestor(hasTestTag(RESULT_DETAIL_TAG))

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)

    private val fakeProblems = viewModelFactory {
        initializer {
            ProblemsViewModel { ApiResult.Ok(listOf(Problem(id = "a1b2c3d4e5f6", name = "解約の引き止め"))) }
        }
    }

    /** 判定が赤の結果 1 件を返す結果のタブの ViewModel の作り方. */
    private val redResults: (String) -> ViewModelProvider.Factory = {
        viewModelFactory {
            initializer {
                ResultsViewModel {
                    ApiResult.Ok(
                        listOf(
                            InferenceResult(
                                id = "r1", bundle = "解約の予測", createdAt = "2026-12-01T09:30:00",
                                brief = Brief(decided = "解約を見分けます"),
                                experimentVerdictJson = buildJsonObject {
                                    put("level", "bad")
                                    put("reason", "比べる相手を明らかに下回りました。")
                                },
                            ),
                        ),
                    )
                }
            }
        }
    }

    private fun showWith(activity: ComponentActivity, widthClass: WidthClass, mainViewModel: MainViewModel? = null) {
        activity.setContent {
            // 広い幅は 2 列が収まる大きさにするため, 密度を 1 に下げる
            val density = if (widthClass.isExpanded) Density(1f) else LocalDensity.current
            CompositionLocalProvider(LocalDensity provides density) {
                MLMobileTheme {
                    MainScreen(
                        container = container,
                        onOpenConnect = {},
                        onOpenSettings = {},
                        widthClass = widthClass,
                        mainViewModel = mainViewModel ?: androidx.lifecycle.viewmodel.compose.viewModel(factory = MainViewModel.factory),
                        problemsViewModelFactory = fakeProblems,
                        resultsViewModelFactory = redResults,
                    )
                }
            }
        }
    }

    private fun show(widthClass: WidthClass, mainViewModel: MainViewModel? = null) {
        composeRule.activityRule.scenario.onActivity { showWith(it, widthClass, mainViewModel) }
    }

    /** 問題のカードを探す条件. 一覧は非同期で表示されるので, 使う前に waitUntilCount で待つ. */
    private val problemCard = hasText("解約の引き止め", substring = true) and hasClickAction()

    private fun openResultsTab() {
        composeRule.waitUntilCount(problemCard)
        composeRule.onNode(problemCard).clickCardHeader()
        composeRule.onNodeWithText("結果").performClick()
    }

    @Test
    fun compactUsesBottomBarAndOneColumn() {
        show(WidthClass.Compact)

        composeRule.onNode(hasTestTag(TAB_BAR_TAG)).assertIsDisplayed()
        composeRule.onAllNodes(hasTestTag(TAB_RAIL_TAG)).assertCountEquals(0)

        // 詳細を開くと一覧と入れ替わり, 「結果の一覧へ戻る」が表示される
        openResultsTab()
        composeRule.clickDetail(CHURN)
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("結果の一覧へ戻る").assertIsDisplayed()
        composeRule.onNode(resultsList).assertDoesNotExist()
    }

    @Test
    fun mediumUsesRailButKeepsOneColumn() {
        show(WidthClass.Medium)

        composeRule.onNode(hasTestTag(TAB_RAIL_TAG)).assertIsDisplayed()
        composeRule.onAllNodes(hasTestTag(TAB_BAR_TAG)).assertCountEquals(0)
        composeRule.onNodeWithText("問題").assertIsSelected()

        // 縦の帯でもタブは移れ, 結果の詳細は一覧と入れ替わる
        openResultsTab()
        composeRule.onNodeWithText("結果").assertIsSelected()
        composeRule.clickDetail(CHURN)
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        composeRule.onNode(resultsList).assertDoesNotExist()
        composeRule.onNodeWithText("結果").assertIsSelected()
    }

    @Test
    fun expandedShowsListAndDetailSideBySideWithRedBriefHeld() {
        show(WidthClass.Expanded)

        composeRule.onNode(hasTestTag(TAB_RAIL_TAG)).assertIsDisplayed()
        composeRule.onAllNodes(hasTestTag(TAB_BAR_TAG)).assertCountEquals(0)

        // 結果を選ぶ前は, 右に案内を表示する
        openResultsTab()
        composeRule.onNode(resultsList).assertIsDisplayed()
        composeRule.onNodeWithText("一覧から結果を選ぶと、右の欄に詳細を表示します。").assertIsDisplayed()

        // 選ぶと, 一覧を残したまま右に詳細が表示される. 赤の判定の結論は隠れたまま
        composeRule.clickDetail(CHURN)
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        composeRule.onNode(resultsList).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("結果の一覧へ戻る").assertDoesNotExist()
        composeRule.onAllNodesWithText("承知の上で結論を見る").assertCountEquals(2)
        composeRule.onNodeWithText("解約を見分けます").assertDoesNotExist()
        composeRule.onNodeWithText("結果").assertIsSelected()

        // 一覧が左, 詳細が右に並ぶ (読み上げもこの順). 画面の名前は上の帯にあるので, 2 つの欄の「問題: 解約の引き止め」の行で比べる
        val problemLine = hasText("問題: 解約の引き止め")
        val list = composeRule.onNode(problemLine and !hasAnyAncestor(hasTestTag(RESULT_DETAIL_TAG))).getUnclippedBoundsInRoot()
        val detail = composeRule.onNode(problemLine and hasAnyAncestor(hasTestTag(RESULT_DETAIL_TAG))).getUnclippedBoundsInRoot()
        assertTrue("詳細が一覧の右にあること", detail.left > list.left)
        assertTrue("一覧と同じ高さから始まること", detail.top < list.bottom + 80.dp && list.top < detail.bottom + 80.dp)
    }

    @Test
    fun expandedKeepsAcknowledgeRulesAndRotationState() {
        show(WidthClass.Expanded)
        openResultsTab()
        composeRule.clickDetail(CHURN)

        // 右の詳細で結論を見ると, 左の一覧でも見える
        composeRule.onAllNodesWithText("承知の上で結論を見る").onFirst().performClick()
        composeRule.onAllNodesWithText("解約を見分けます").assertCountEquals(2)

        // 画面の回転と同じに作り直しても, 選んだ結果と承知は残る
        composeRule.activityRule.scenario.recreate()
        show(WidthClass.Expanded)
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        // 作り直した後は一覧を再読み込みするので, 結論が 2 か所に表示されるのを待つ
        composeRule.waitUntilCount(hasText("解約を見分けます"), 2)
        composeRule.onAllNodesWithText("解約を見分けます").assertCountEquals(2)

        // 結果のタブを離れて戻ると, 隠し直され, 詳細も保たれる
        composeRule.onNodeWithText("問題").performClick()
        composeRule.onNodeWithText("結果").performClick()
        composeRule.waitUntilCount(hasText("承知の上で結論を見る"), 2)
        composeRule.onAllNodesWithText("承知の上で結論を見る").assertCountEquals(2)
        composeRule.onNodeWithText("解約を見分けます").assertDoesNotExist()
    }

    @Test
    fun expandedStartsFromListWhenProblemChanges() {
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(WidthClass.Expanded, mainViewModel)
        openResultsTab()
        composeRule.clickDetail(CHURN)
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()

        composeRule.onNodeWithText("問題").performClick()
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("p2", "図形の仕分け")) }
        composeRule.onNodeWithText("結果").performClick()

        composeRule.onNodeWithText("問題: 図形の仕分け").assertIsDisplayed()
        composeRule.onNodeWithText("一覧から結果を選ぶと、右の欄に詳細を表示します。").assertIsDisplayed()
    }

    @Test
    fun widthChangeKeepsSelectedResult() {
        // 折りたたみを開く (狭い幅から広い幅へ) ときも, 選んだ結果が残る
        val widthClass = androidx.compose.runtime.mutableStateOf(WidthClass.Compact)
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                val density = if (widthClass.value.isExpanded) Density(1f) else LocalDensity.current
                CompositionLocalProvider(LocalDensity provides density) {
                    MLMobileTheme {
                        MainScreen(
                            container = container,
                            onOpenConnect = {},
                            onOpenSettings = {},
                            widthClass = widthClass.value,
                            problemsViewModelFactory = fakeProblems,
                            resultsViewModelFactory = redResults,
                        )
                    }
                }
            }
        }
        openResultsTab()
        composeRule.clickDetail(CHURN)
        composeRule.onNodeWithContentDescription("結果の一覧へ戻る").assertIsDisplayed()

        composeRule.runOnIdle { widthClass.value = WidthClass.Expanded }

        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        composeRule.onNode(resultsList).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("結果の一覧へ戻る").assertDoesNotExist()
    }

    /** 読み込みの回数を数える, 結果 2 件の一覧を返す結果のタブの ViewModel の作り方. */
    private fun twoResults(loads: java.util.concurrent.atomic.AtomicInteger): (String) -> ViewModelProvider.Factory = {
        viewModelFactory {
            initializer {
                ResultsViewModel {
                    loads.incrementAndGet()
                    ApiResult.Ok(
                        listOf(
                            InferenceResult(id = "r1", bundle = "解約の予測", createdAt = "2026-12-01T09:30:00", brief = Brief(decided = "解約を見分けます")),
                            InferenceResult(id = "r2", bundle = "文字の分類", createdAt = "2026-12-02T10:00:00", brief = Brief(decided = "文字を分けます")),
                        ),
                    )
                }
            }
        }
    }

    @Test
    fun expandedDoesNotReloadWhenSelectingResultsAndBackReturnsToList() {
        val loads = java.util.concurrent.atomic.AtomicInteger()
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    MLMobileTheme {
                        MainScreen(
                            container = container,
                            onOpenConnect = {},
                            onOpenSettings = {},
                            widthClass = WidthClass.Expanded,
                            problemsViewModelFactory = fakeProblems,
                            resultsViewModelFactory = twoResults(loads),
                        )
                    }
                }
            }
        }
        openResultsTab()
        // 結果の一覧は非同期で表示されるので, カードが表示されるのを待つ
        composeRule.waitUntilCount(hasText(LETTERS))
        composeRule.onNodeWithText(LETTERS).assertIsDisplayed()
        composeRule.waitForIdle()
        val afterOpen = loads.get()

        // 2 件続けて選んでも再読み込みしない. 選んだカードには「選択中」が付く
        composeRule.clickDetail(CHURN)
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        composeRule.clickDetail(LETTERS)
        composeRule.onNodeWithText("選択中").assertIsDisplayed()
        composeRule.waitForIdle()
        assertEquals(afterOpen, loads.get())

        // 戻る操作を 1 回行うと一覧 (詳細を選ぶ前) に戻る
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.onNodeWithText("一覧から結果を選ぶと、右の欄に詳細を表示します。").assertIsDisplayed()
        composeRule.onNode(resultsList).assertIsDisplayed()
    }

    @Test
    fun expandedFitsLandscapePhoneHeight() {
        // 高さが低い横向きの電話 (800 x 360dp). 縦の帯は縦に流せ, 一覧と詳細は 2 列のまま
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    MLMobileTheme {
                        Box(Modifier.size(800.dp, 360.dp)) {
                            MainScreen(
                                container = container,
                                onOpenConnect = {},
                                onOpenSettings = {},
                                widthClass = WidthClass.Expanded,
                                problemsViewModelFactory = fakeProblems,
                                resultsViewModelFactory = redResults,
                            )
                        }
                    }
                }
            }
        }
        // 見えている部品を座標でタップする (見えない, 他の部品に覆われている配置の不具合を隠さないため)
        // (密度を 1 にしているので, ウィンドウの余白 (上と下の帯) も dp 扱いになり, テストの領域は実機より狭い. そのため一覧はスクロールして見る)
        composeRule.waitUntilCount(problemCard)
        composeRule.onNode(problemCard)
            .performScrollTo()
            .assertIsDisplayed()
            .clickCardHeader()
        composeRule.onNodeWithText("結果").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitUntilCount(hasContentDescription("詳細を見る: $CHURN"))
        composeRule.onNode(hasContentDescription("詳細を見る: $CHURN")).performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        // 一覧はカードまでスクロールしてあるので, 一覧の頭は画面の外にある (一覧が左に残っていることだけ見る)
        composeRule.onNode(resultsList).assertExists()
        // 縦の帯がスクロールできるので, 一番下のタブにも届く
        composeRule.onNodeWithText("写真").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun expandedReloadsWhenReenteringResultsTabWithDetailSelected() {
        val loads = java.util.concurrent.atomic.AtomicInteger()
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    MLMobileTheme {
                        MainScreen(
                            container = container,
                            onOpenConnect = {},
                            onOpenSettings = {},
                            widthClass = WidthClass.Expanded,
                            problemsViewModelFactory = fakeProblems,
                            resultsViewModelFactory = twoResults(loads),
                        )
                    }
                }
            }
        }
        openResultsTab()
        composeRule.clickDetail(CHURN)
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        composeRule.waitForIdle()
        val beforeLeaving = loads.get()

        // 詳細を選んだまま他のタブへ移って戻ると, 詳細が戻り, 一覧を再読み込みする
        composeRule.onNodeWithText("問題").performClick()
        composeRule.onNodeWithText("結果").performClick()
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        composeRule.waitForIdle()
        assertTrue("戻ったときに読み直すこと", loads.get() > beforeLeaving)
    }
}

// 結果のカードの題 (作成日時から作る. 解約の予測と文字の分類の結果)
private const val CHURN = "12/1 09:30 の結果"
private const val LETTERS = "12/2 10:00 の結果"
