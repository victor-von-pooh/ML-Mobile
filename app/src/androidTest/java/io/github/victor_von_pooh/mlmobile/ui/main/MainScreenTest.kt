package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasContentDescription
import io.github.victor_von_pooh.mlmobile.data.ConnectionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.navigation.ProblemsRoute
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequest
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests
import io.github.victor_von_pooh.mlmobile.shortcut.ShortcutRequests
import io.github.victor_von_pooh.mlmobile.shortcut.ShortcutTarget
import io.github.victor_von_pooh.mlmobile.ui.connect.ForgetNotice
import io.github.victor_von_pooh.mlmobile.ui.connect.ForgetNotices
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoViewModel
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsViewModel
import io.github.victor_von_pooh.mlmobile.ui.problems.clickCardHeader
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsViewModel
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingViewModel
import io.github.victor_von_pooh.mlmobile.waitUntilOrReport
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import io.github.victor_von_pooh.mlmobile.ui.results.RESULT_DETAIL_TAG
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/** 接続した後の画面 (上の帯と下のタブ) のテスト. */
@RunWith(AndroidJUnit4::class)
class MainScreenTest {
    @get:Rule
    // createAndroidComposeRule は, 画面を載せる Activity をテストから扱える形 (作り直しを起こすため)
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var openedConnect = 0
    private var openedSettings = 0

    /** 画面が使うオブジェクト. 保存した接続先が無ければ, 問題のタブは「接続先がありません」を表示する. */
    private val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)

    private fun show(
        mainViewModel: MainViewModel = MainViewModel(SavedStateHandle()),
        openRequests: TrainingOpenRequests = TrainingOpenRequests(),
        shortcutRequests: ShortcutRequests = ShortcutRequests(),
        rememberedProblem: suspend () -> SelectedProblem? = { null },
        findProblemName: suspend (String) -> String? = { null },
        currentConnection: suspend () -> Int? = { CONNECTION_KEY },
        forgetNotices: ForgetNotices = ForgetNotices(),
        connectionState: StateFlow<ConnectionState> = container.studioStatus.connection,
    ) {
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = { openedConnect++ },
                    onOpenSettings = { openedSettings++ },
                    openRequests = openRequests,
                    shortcutRequests = shortcutRequests,
                    forgetNotices = forgetNotices,
                    rememberedProblem = rememberedProblem,
                    findProblemName = findProblemName,
                    currentConnection = currentConnection,
                    connectionState = connectionState,
                    mainViewModel = mainViewModel,
                )
            }
        }
    }

    @Test
    fun showsConnectionStateOnEveryTab() {
        val state = MutableStateFlow(ConnectionState.Unreachable)
        show(connectionState = state)

        // 4 つのタブのどれを開いても, 上の帯のボタンが接続の状態を表示する
        for (tab in listOf("問題", "学習", "結果", "写真")) {
            composeRule.onNodeWithText(tab).performClick()
            composeRule.onNodeWithContentDescription("ML-Studio との接続: 接続できない").assertIsDisplayed()
        }

        // 状態が替わると, 開いているタブのまま表示も替わる
        state.value = ConnectionState.Connected
        composeRule.onNodeWithContentDescription("ML-Studio との接続: 接続中").assertIsDisplayed()
    }

    @Test
    fun showsConnectionStateFromTabRead() {
        // 接続先を保存していないので, 問題のタブの読み込みが「接続先が無い」で失敗し, 上の帯は「再接続が必要」になる
        show()

        composeRule.waitUntilOrReport("上の帯に接続の状態が出ません") {
            composeRule.onAllNodes(hasContentDescription("ML-Studio との接続: 再接続が必要")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun startsAtProblemsTab() {
        show()

        // 上の帯の題は, アプリの名前でなく今のタブの画面の名前
        composeRule.onNodeWithText("ML-Mobile").assertDoesNotExist()
        composeRule.onNodeWithText("問題の一覧と進捗")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithText("問題").assertIsSelected()
        composeRule.onNodeWithText("学習").assertIsNotSelected()
    }

    @Test
    fun showsForgetNoticeUntilClosed() {
        val notices = ForgetNotices()
        notices.post(ForgetNotice("B", "A"))
        show(forgetNotices = notices)

        // 接続の画面から引き継いだ案内が, 問題のタブで読める. 他のタブへ移っても残る
        composeRule.onNodeWithText("「B」を削除して、「A」に接続しました。").assertIsDisplayed()
        composeRule.onNodeWithText("学習").performClick()
        composeRule.onNodeWithText("「B」を削除して、「A」に接続しました。").assertIsDisplayed()

        // 「閉じる」で消え, 置き場からも消える
        composeRule.onNodeWithText("閉じる").performClick()
        composeRule.waitUntilOrReport("案内が消えません") {
            composeRule.onAllNodes(hasText("を削除して", substring = true)).fetchSemanticsNodes().isEmpty()
        }
        assertNull(notices.notice.value)
    }

    @Test
    fun showsNoForgetNoticeWhenNothingPosted() {
        show()

        composeRule.onNodeWithText("問題の一覧と進捗").assertIsDisplayed()
        assertTrue(composeRule.onAllNodes(hasText("を削除して", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun openingSettingsClearsForgetNotice() {
        val notices = ForgetNotices()
        notices.post(ForgetNotice("B", "A"))
        show(forgetNotices = notices)
        composeRule.onNodeWithText("「B」を削除して、「A」に接続しました。").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("設定を開く").performClick()

        // 設定から戻ったときに古い案内を出し直さない
        assertEquals(1, openedSettings)
        assertNull(notices.notice.value)
    }

    @Test
    fun switchesTabs() {
        show()

        // タブをタップすると, その画面の見出しが表示され, タップしたタブが選択の状態になる
        val tabs = listOf(
            "学習" to "学習の進捗",
            "結果" to "結果の要約",
            "写真" to "写真で推論",
            "問題" to "問題の一覧と進捗",
        )
        for ((tab, title) in tabs) {
            composeRule.onNodeWithText(tab).performClick()

            composeRule.onNodeWithText(title)
                .assertIsDisplayed()
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            composeRule.onNodeWithText(tab).assertIsSelected()
        }
    }

    @Test
    fun everyTabHasScreen() {
        // MainTab の全ての行き先が NavHost に結んであり, 各タブの見出しが表示される.
        // 移った後の「戻る」の先は最初のタブだけ (タブを逆にたどらない)
        lateinit var navController: TestNavHostController
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            MLMobileTheme {
                MainScreen(container = container, widthClass = WidthClass.Compact, onOpenConnect = {}, onOpenSettings = {}, navController = navController)
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        for (tab in MainTab.entries.reversed()) {
            composeRule.runOnIdle { navController.openTab(tab) }

            composeRule.onNodeWithText(context.getString(tab.title)).assertIsDisplayed()
            assertTrue(navController.currentDestination!!.hasRoute(tab.route::class))
            val previous = navController.previousBackStackEntry
            if (tab == MainTab.Problems) {
                assertNull(previous)
            } else {
                assertTrue(previous!!.destination.hasRoute<ProblemsRoute>())
            }
        }
    }

    @Test
    fun sharesSelectedProblemWithOtherTabs() {
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel)

        // 選ぶ前は, 問題のタブで選ぶように案内する
        composeRule.onNodeWithText("学習").performClick()
        composeRule.onNodeWithText("問題のタブで問題を選んでください。").assertIsDisplayed()

        // 問題のタブで選んだ問題 (ここでは ViewModel に直接選ばせる) を, 他のタブが名前で表示する
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め")) }
        for (tab in listOf("学習", "結果", "写真")) {
            composeRule.onNodeWithText(tab).performClick()
            composeRule.onNodeWithText("問題: 解約の引き止め").assertIsDisplayed()
        }
    }

    @Test
    fun opensTrainingTabForNotificationRequest() {
        val requests = TrainingOpenRequests()
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel, requests)
        composeRule.onNodeWithText("問題").assertIsSelected()

        // 通知をタップしたときの要求. 問題を選んで学習のタブへ移り, 要求は空になる
        val request = TrainingOpenRequest("a1b2c3d4e5f6", "解約の引き止め")
        composeRule.runOnIdle { requests.post(request) }

        composeRule.waitUntil(5_000) { mainViewModel.selected.value != null }
        composeRule.onNodeWithText("学習").assertIsSelected()
        composeRule.onNodeWithText("学習の進捗").assertIsDisplayed()
        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"), mainViewModel.selected.value)
        composeRule.waitUntil(5_000) { requests.request.value == null }
    }

    @Test
    fun opensTabsForShortcutRequests() {
        val requests = ShortcutRequests()
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel, shortcutRequests = requests)

        // 問題を選んでいなければ, 開いたタブが問題のタブで選ぶ案内を表示する
        composeRule.runOnIdle { requests.post(ShortcutTarget.Photo) }
        composeRule.onNodeWithText("写真").assertIsSelected()
        composeRule.onNodeWithText("問題のタブで問題を選んでください。").assertIsDisplayed()
        composeRule.waitUntil(5_000) { requests.request.value == null }

        // 選んでいる問題はそのまま (ショートカットは問題を替えない)
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め")) }
        composeRule.runOnIdle { requests.post(ShortcutTarget.Training) }
        composeRule.onNodeWithText("学習").assertIsSelected()
        composeRule.onNodeWithText("学習の進捗").assertIsDisplayed()
        composeRule.waitUntil(5_000) { requests.request.value == null }
        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"), mainViewModel.selected.value)
    }

    @Test
    fun shortcutTabsShowSelectedProblemName() {
        val requests = ShortcutRequests()
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel, shortcutRequests = requests)
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め")) }

        // 「学習」と「写真」のショートカットは, どちらも選んでいた問題の名前を表示して開く
        for ((target, tab) in listOf(ShortcutTarget.Training to "学習", ShortcutTarget.Photo to "写真")) {
            composeRule.runOnIdle { requests.post(target) }
            composeRule.waitUntil(5_000) { requests.request.value == null }
            composeRule.onNodeWithText(tab).assertIsSelected()
            composeRule.onNodeWithText("問題: 解約の引き止め").assertIsDisplayed()
        }
    }

    @Test
    fun restoresRememberedProblemForShortcutWhenNoneSelected() {
        val requests = ShortcutRequests()
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(
            mainViewModel,
            shortcutRequests = requests,
            rememberedProblem = { SelectedProblem("a1b2c3d4e5f6", "解約の引き止め") },
        )

        // ランチャーが画面を作り直した後 (選んでいる問題が空) は, 保存した問題を戻して開く
        composeRule.runOnIdle { requests.post(ShortcutTarget.Photo) }
        composeRule.waitUntil(5_000) { mainViewModel.selected.value != null }
        composeRule.onNodeWithText("写真").assertIsSelected()
        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"), mainViewModel.selected.value)
    }

    @Test
    fun keepsSelectedProblemForShortcutEvenIfRemembered() {
        val requests = ShortcutRequests()
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel, shortcutRequests = requests, rememberedProblem = { SelectedProblem("z9", "別の問題") })
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め")) }

        composeRule.runOnIdle { requests.post(ShortcutTarget.Training) }
        composeRule.waitUntil(5_000) { requests.request.value == null }
        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"), mainViewModel.selected.value)
    }

    @Test
    fun dropsNotificationRequestOfOtherConnection() {
        val requests = TrainingOpenRequests()
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel, requests)

        // 切り替える前の ML-Studio の通知 (接続先のタグが今と違う) は, 問題を選ばず学習のタブも開かずに空にする
        composeRule.runOnIdle { requests.post(TrainingOpenRequest("a1b2c3d4e5f6", "解約の引き止め", connection = CONNECTION_KEY + 1)) }

        composeRule.waitUntil(5_000) { requests.request.value == null }
        composeRule.runOnIdle {
            assertNull(mainViewModel.selected.value)
        }
        composeRule.onNodeWithText("問題").assertIsSelected()
    }

    @Test
    fun dropsNotificationRequestWhenCurrentConnectionCannotBeRead() {
        val requests = TrainingOpenRequests()
        val mainViewModel = MainViewModel(SavedStateHandle())
        // 今の接続先を読むときに保存の失敗が起きても, アプリは落ちず, タグの付いた要求は開かずに空にする
        show(mainViewModel, requests, currentConnection = { throw java.io.IOException("読めない") })

        composeRule.runOnIdle { requests.post(TrainingOpenRequest("a1b2c3d4e5f6", "解約の引き止め", connection = CONNECTION_KEY)) }

        composeRule.waitUntil(5_000) { requests.request.value == null }
        composeRule.runOnIdle { assertNull(mainViewModel.selected.value) }
        composeRule.onNodeWithText("問題").assertIsSelected()
    }

    @Test
    fun opensNotificationRequestOfCurrentConnection() {
        val requests = TrainingOpenRequests()
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel, requests)

        composeRule.runOnIdle { requests.post(TrainingOpenRequest("a1b2c3d4e5f6", "解約の引き止め", connection = CONNECTION_KEY)) }

        composeRule.waitUntil(5_000) { mainViewModel.selected.value != null }
        composeRule.onNodeWithText("学習").assertIsSelected()
    }

    @Test
    fun looksUpNameWhenNotificationHasNoName() {
        val requests = TrainingOpenRequests()
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel, requests, findProblemName = { "解約の引き止め" })

        composeRule.runOnIdle { requests.post(TrainingOpenRequest("a1b2c3d4e5f6", null)) }

        composeRule.waitUntil(5_000) { mainViewModel.selected.value != null }
        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"), mainViewModel.selected.value)
    }

    @Test
    fun showsDashWhenNameCannotBeFound() {
        val requests = TrainingOpenRequests()
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel, requests)

        composeRule.runOnIdle { requests.post(TrainingOpenRequest("a1b2c3d4e5f6", null)) }

        composeRule.waitUntil(5_000) { mainViewModel.selected.value != null }
        // 識別子は名前として表示しない
        assertEquals(SelectedProblem("a1b2c3d4e5f6", "-"), mainViewModel.selected.value)
    }

    /** 決まった一覧を返す問題のタブの ViewModel の作り方 (ML-Studio に接続せずにカードをタップするため). */
    private val fakeProblems = viewModelFactory {
        initializer {
            ProblemsViewModel { ApiResult.Ok(listOf(Problem(id = "a1b2c3d4e5f6", name = "解約の引き止め"))) }
        }
    }

    /** 問題のカードを探す条件. 一覧は非同期で表示されるので, タップする前に waitUntilCount で待つ. */
    private val problemCard = hasText("解約の引き止め", substring = true) and hasClickAction()

    private fun clickProblemCard() {
        composeRule.waitUntilCount(problemCard)
        composeRule.onNode(problemCard).clickCardHeader()
    }

    /** 結論を隠している帯のボタン「承知の上で結論を見る」をタップする. 結果の一覧か詳細が表示されるまで待ってからタップする. */
    private fun clickAcknowledge() {
        val button = hasText("承知の上で結論を見る")
        composeRule.waitUntilCount(button)
        composeRule.onNode(button).performClick()
    }

    /**
     * Activity [activity] に, 決まった一覧を読む, 接続した後の画面を載せる.
     * 選んだ問題の ViewModel は既定のまま Activity から受け取る (作り直しの後も残るかを確認するため).
     */
    private fun showWithProblems(activity: ComponentActivity) {
        activity.setContent {
            MLMobileTheme {
                MainScreen(container = container, widthClass = WidthClass.Compact, onOpenConnect = {}, onOpenSettings = {}, problemsViewModelFactory = fakeProblems)
            }
        }
    }

    @Test
    fun selectsProblemByCardAndShowsItInOtherTabs() {
        composeRule.activityRule.scenario.onActivity(::showWithProblems)

        // 問題のカードをタップして選ぶ
        clickProblemCard()
        composeRule.onNodeWithText("選択中", substring = true).assertIsDisplayed()

        for (tab in listOf("学習", "結果", "写真")) {
            composeRule.onNodeWithText(tab).performClick()
            composeRule.onNodeWithText("問題: 解約の引き止め").assertIsDisplayed()
        }
    }

    @Test
    fun keepsSelectedProblemAfterRecreate() {
        composeRule.activityRule.scenario.onActivity(::showWithProblems)
        clickProblemCard()
        composeRule.onNodeWithText("選択中", substring = true).assertIsDisplayed()

        // 画面の回転と同じに Activity を作り直す. 中身は作り直した Activity に載せ直す
        composeRule.activityRule.scenario.recreate()
        composeRule.activityRule.scenario.onActivity(::showWithProblems)

        composeRule.onNodeWithText("学習").performClick()
        composeRule.onNodeWithText("問題: 解約の引き止め").assertIsDisplayed()
    }

    @Test
    fun reloadsResultsEveryTimeTabIsOpened() {
        // 読む処理は ViewModel のコルーチンで主スレッドから数が増え, テストのスレッドがその数を読むので, スレッド間で値が見える AtomicInteger で数える
        val loads = AtomicInteger(0)
        // 決まった結果を返す結果のタブの ViewModel の作り方. 読んだ回数を数える
        val fakeResults: (String) -> ViewModelProvider.Factory = {
            viewModelFactory {
                initializer {
                    ResultsViewModel {
                        loads.incrementAndGet()
                        ApiResult.Ok(listOf(InferenceResult(id = "r1", bundle = "解約の予測", createdAt = "2026-12-01T09:30:00")))
                    }
                }
            }
        }
        val mainViewModel = MainViewModel(SavedStateHandle())
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    mainViewModel = mainViewModel,
                    resultsViewModelFactory = fakeResults,
                )
            }
        }
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め")) }

        composeRule.onNodeWithText("結果").performClick()
        // 負荷のある環境では, タブを開いてから読むまでに 5 秒を超えることがあるので, 30 秒まで待つ
        composeRule.waitUntilOrReport("結果のタブを開いても、1 回目の読み込みが行われませんでした (読み込みの回数 ${loads.get()})") { loads.get() == 1 }
        composeRule.onNodeWithText("12/1 09:30 の結果").assertIsDisplayed()

        // 他のタブへ移って戻ると, 再読み込みする
        composeRule.onNodeWithText("問題").performClick()
        composeRule.onNodeWithText("結果").performClick()
        composeRule.waitUntilOrReport("結果のタブを開き直しても、2 回目の読み込みが行われませんでした (読み込みの回数 ${loads.get()})") { loads.get() == 2 }
        // 余計な再読み込みが無いことも確認する
        composeRule.waitForIdle()
        assertEquals(2, loads.get())
    }

    @Test
    fun loadsPhotoBundlesPerSelectedProblem() {
        val loadedFor = mutableListOf<String>()
        // 問題ごとに別のパッケージを返す写真のタブの ViewModel の作り方
        val fakePhoto: (String) -> ViewModelProvider.Factory = { problem ->
            viewModelFactory {
                initializer {
                    PhotoViewModel(
                        loadBundles = {
                            loadedFor += problem
                            ApiResult.Ok(listOf(PhotoBundle("b-$problem", "パッケージ $problem", "image", kindName = "画像")))
                        },
                        upload = { _, _, _ -> error("送らない") },
                    )
                }
            }
        }
        val mainViewModel = MainViewModel(SavedStateHandle())
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    mainViewModel = mainViewModel,
                    photoViewModelFactory = fakePhoto,
                )
            }
        }

        // 問題を選ぶ前は選ぶ案内を表示し, パッケージは読まない
        composeRule.onNodeWithText("写真").performClick()
        composeRule.onNodeWithText("問題のタブで問題を選んでください。").assertIsDisplayed()
        assertTrue(loadedFor.isEmpty())

        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("p1", "解約の引き止め")) }
        composeRule.waitUntil(5_000) { "p1" in loadedFor }
        composeRule.onNodeWithText("パッケージ p1").assertIsDisplayed()
        composeRule.onNodeWithText("写真を撮る").assertIsDisplayed()

        // 問題を選び替えると, 別の問題のパッケージを読む
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("p2", "図形の仕分け")) }
        composeRule.waitUntil(5_000) { "p2" in loadedFor }
        composeRule.onNodeWithText("パッケージ p2").assertIsDisplayed()
    }

    @Test
    fun loadsTrainingJobsPerSelectedProblem() {
        val loadedFor = java.util.concurrent.CopyOnWriteArrayList<String>()
        // 問題ごとに呼ばれたことを記録する学習のタブの ViewModel の作り方
        val fakeTraining: (String) -> ViewModelProvider.Factory = { problem ->
            viewModelFactory {
                initializer {
                    TrainingViewModel(
                        clock = { 0L },
                        loadJobs = {
                            loadedFor += problem
                            ApiResult.Ok(emptyList())
                        },
                        stopJob = { error("止めない") },
                    )
                }
            }
        }
        val mainViewModel = MainViewModel(SavedStateHandle())
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    mainViewModel = mainViewModel,
                    trainingViewModelFactory = fakeTraining,
                )
            }
        }
        composeRule.onNodeWithText("学習").performClick()
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("p1", "解約の引き止め")) }
        composeRule.waitUntil(5_000) { "p1" in loadedFor }

        // 学習のタブを開いたまま問題を選び替えても (通知から別の問題へ移る場合), 別の問題のジョブを再読み込みする
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("p2", "図形の仕分け")) }
        composeRule.waitUntil(5_000) { "p2" in loadedFor }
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

    private fun showWithRedResults(activity: ComponentActivity, mainViewModel: MainViewModel? = null) {
        activity.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    mainViewModel = mainViewModel ?: androidx.lifecycle.viewmodel.compose.viewModel(factory = MainViewModel.factory),
                    problemsViewModelFactory = fakeProblems,
                    resultsViewModelFactory = redResults,
                )
            }
        }
    }

    @Test
    fun hidesRedBriefAgainAfterLeavingResultsTab() {
        composeRule.activityRule.scenario.onActivity(::showWithRedResults)
        clickProblemCard()
        composeRule.onNodeWithText("結果").performClick()
        clickAcknowledge()
        composeRule.onNodeWithText("解約を見分けます").assertIsDisplayed()

        // 他のタブへ移って戻ると, 隠し直す
        composeRule.onNodeWithText("問題").performClick()
        composeRule.onNodeWithText("結果").performClick()

        composeRule.onNodeWithText("承知の上で結論を見る").assertIsDisplayed()
        composeRule.onNodeWithText("解約を見分けます").assertDoesNotExist()
    }

    @Test
    fun opensDetailFromCardAndKeepsRedHeldThenReturnsToList() {
        composeRule.activityRule.scenario.onActivity(::showWithRedResults)
        clickProblemCard()
        composeRule.onNodeWithText("結果").performClick()

        // カードの「詳細を見る」で詳細が開き, 赤の結論は隠れたまま. 下の帯は「結果」のまま
        composeRule.clickDetail("12/1 09:30 の結果")
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("結論はまだ出していません。").assertIsDisplayed()
        composeRule.onNodeWithText("解約を見分けます").assertDoesNotExist()
        composeRule.onNodeWithText("結果").assertIsSelected()

        // 詳細で結論を見ると, 戻った一覧でも表示されている
        clickAcknowledge()
        composeRule.onNodeWithText("解約を見分けます").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("結果の一覧へ戻る").performClick()
        composeRule.onNodeWithText("結果の要約").assertIsDisplayed()
        composeRule.onNodeWithText("解約を見分けます").assertIsDisplayed()

        // 他のタブへ移ると隠し直す
        composeRule.clickDetail("12/1 09:30 の結果")
        composeRule.onNodeWithText("問題").performClick()
        composeRule.onNodeWithText("結果").performClick()
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("解約を見分けます").assertDoesNotExist()
    }

    @Test
    fun doesNotRestoreDetailOfAnotherProblem() {
        val mainViewModel = MainViewModel(SavedStateHandle())
        composeRule.activityRule.scenario.onActivity { showWithRedResults(it, mainViewModel) }
        clickProblemCard()
        composeRule.onNodeWithText("結果").performClick()
        composeRule.clickDetail("12/1 09:30 の結果")
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()

        // 詳細を開いたまま他のタブで問題を選び替え, 結果のタブへ戻ると, 古い問題の詳細でなく一覧から始まる
        composeRule.onNodeWithText("問題").performClick()
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("p2", "図形の仕分け")) }
        composeRule.onNodeWithText("結果").performClick()

        composeRule.onNodeWithText("結果の要約").assertIsDisplayed()
        composeRule.onNodeWithText("問題: 図形の仕分け").assertIsDisplayed()
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertDoesNotExist()
    }

    @Test
    fun clearsAcknowledgedWhenProblemChanges() {
        val mainViewModel = MainViewModel(SavedStateHandle())
        composeRule.activityRule.scenario.onActivity { showWithRedResults(it, mainViewModel) }
        clickProblemCard()
        composeRule.onNodeWithText("結果").performClick()
        clickAcknowledge()
        composeRule.onNodeWithText("解約を見分けます").assertIsDisplayed()

        // 問題を替えて元へ戻しても, 前の問題の承知は残らない
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("p2", "図形の仕分け")) }
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め")) }

        composeRule.onNodeWithText("承知の上で結論を見る").assertIsDisplayed()
        composeRule.onNodeWithText("解約を見分けます").assertDoesNotExist()
    }

    @Test
    fun resultsTabTapReturnsFromDetailToList() {
        composeRule.activityRule.scenario.onActivity(::showWithRedResults)
        clickProblemCard()
        composeRule.onNodeWithText("結果").performClick()
        composeRule.clickDetail("12/1 09:30 の結果")
        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()

        composeRule.onNodeWithText("結果").performClick()

        composeRule.onNodeWithText("結果の要約").assertIsDisplayed()
    }

    @Test
    fun keepsAcknowledgedRedBriefAfterRecreate() {
        composeRule.activityRule.scenario.onActivity(::showWithRedResults)
        clickProblemCard()
        composeRule.onNodeWithText("結果").performClick()
        clickAcknowledge()

        // 画面の回転と同じに Activity を作り直しても, 見た状態は保つ
        composeRule.activityRule.scenario.recreate()
        composeRule.activityRule.scenario.onActivity(::showWithRedResults)
        composeRule.onNodeWithText("結果").performClick()

        // 作り直した後は一覧を再読み込みするので, 結論が表示されるのを待つ
        composeRule.waitUntilCount(hasText("解約を見分けます"))
        composeRule.onNodeWithText("解約を見分けます").assertIsDisplayed()
        composeRule.onNodeWithText("承知の上で結論を見る").assertDoesNotExist()
    }

    @Test
    fun guidesToProblemTabWhenNoProblemSelectedInResultsTab() {
        show()

        composeRule.onNodeWithText("結果").performClick()

        composeRule.onNodeWithText("結果の要約").assertIsDisplayed()
        composeRule.onNodeWithText("問題のタブで問題を選んでください。").assertIsDisplayed()
    }

    @Test
    fun opensConnect() {
        show()

        composeRule.onNodeWithTag(CONNECTION_BUTTON_TAG).performClick()

        assertEquals(1, openedConnect)
    }

    @Test
    fun opensSettingsFromGearIcon() {
        show()

        // 歯車はアイコンだけなので, 読み上げの名前 (contentDescription) で探す
        composeRule.onNodeWithContentDescription("設定を開く").performClick()

        assertEquals(1, openedSettings)
    }

    /** 履歴を入れた写真のタブの ViewModel の作り方. パッケージ「図形」(種類は丸) 1 件と, パッケージ「文字」(種類はあ) 1 件を履歴に持つ. */
    private fun seededPhoto(directory: java.io.File): (String) -> ViewModelProvider.Factory {
        val store = io.github.victor_von_pooh.mlmobile.data.PhotoHistoryStore(directory)
        kotlinx.coroutines.runBlocking {
            listOf("b1" to ("図形" to "丸"), "b2" to ("文字" to "あ")).forEachIndexed { i, (id, named) ->
                store.add(
                    io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry(
                        id = "", problemId = "a1b2c3d4e5f6", problemName = "解約の引き止め", bundleId = id, bundleName = named.first,
                        savedAtMillis = 1_000L + i,
                        classes = listOf(io.github.victor_von_pooh.mlmobile.data.PhotoClass(named.second, 0.873)),
                    ),
                    null,
                )
            }
        }
        return { problem ->
            viewModelFactory {
                initializer {
                    PhotoViewModel(
                        loadBundles = { ApiResult.Ok(listOf(PhotoBundle("b1", "図形", "image", kindName = "画像"))) },
                        upload = { _, _, _ -> error("送らない") },
                        problemId = problem,
                        history = store,
                    )
                }
            }
        }
    }

    private fun showWithSeededPhoto(activity: ComponentActivity, photo: (String) -> ViewModelProvider.Factory) {
        activity.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    mainViewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = MainViewModel.factory),
                    problemsViewModelFactory = fakeProblems,
                    photoViewModelFactory = photo,
                )
            }
        }
    }

    @Test
    fun keepsPhotoHistoryFilterAfterRecreate() {
        val directory = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "photo-filter-${System.nanoTime()}")
        try {
            val photo = seededPhoto(directory)
            composeRule.activityRule.scenario.onActivity { showWithSeededPhoto(it, photo) }
            clickProblemCard()
            composeRule.onNodeWithText("写真").performClick()
            val chip = hasText("文字") and hasClickAction()
            composeRule.waitUntilCount(chip)
            composeRule.onNode(chip).performClick()
            composeRule.onNodeWithText("2 件のうち 1 件を表示しています。").assertExists()

            // 画面の回転と同じに Activity を作り直しても, 絞り込みは残る
            composeRule.activityRule.scenario.recreate()
            composeRule.activityRule.scenario.onActivity { showWithSeededPhoto(it, photo) }
            composeRule.waitUntilCount(hasText("2 件のうち 1 件を表示しています。"))
            composeRule.onNode(chip).assertIsSelected()
        } finally {
            directory.deleteRecursively()
        }
    }

    private companion object {
        /** 画面のテストで今の接続先とするタグ. */
        const val CONNECTION_KEY = 111
    }
}
