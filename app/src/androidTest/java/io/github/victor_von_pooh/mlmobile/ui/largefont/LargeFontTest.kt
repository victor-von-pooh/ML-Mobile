package io.github.victor_von_pooh.mlmobile.ui.largefont

import androidx.activity.ComponentActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.height
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.SavedStudio
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.data.StudioInfo
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.PARTIAL_MARK_TAG
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectContent
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectStatus
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectUiState
import io.github.victor_von_pooh.mlmobile.ui.main.MainScreen
import io.github.victor_von_pooh.mlmobile.ui.main.MainViewModel
import io.github.victor_von_pooh.mlmobile.ui.main.WidthClass
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoContent
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoHistoryFilter
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoHistoryFilterState
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoSend
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsContent
import io.github.victor_von_pooh.mlmobile.ui.problems.STAGE_ROW_TAG
import io.github.victor_von_pooh.mlmobile.ui.problems.STAGE_TOGGLE_MARK_TAG
import io.github.victor_von_pooh.mlmobile.ui.results.RESULT_DETAIL_TAG
import io.github.victor_von_pooh.mlmobile.ui.results.ResultDetailContent
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsContent
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsContent
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsState
import io.github.victor_von_pooh.mlmobile.NamedTheme
import io.github.victor_von_pooh.mlmobile.ui.training.RunningJobsContent
import io.github.victor_von_pooh.mlmobile.ui.training.StopState
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingContent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 端末の文字の大きさを最大 (fontScale 2.0) にしたときの各画面のテスト.
 * 文が切れる, 横にはみ出す, 重なる, タップできる部品が 48dp 未満になる, のどれも起きないことを [assertFitsLargeFont] で調べ,
 * 大事な文が表示されていることも確認する. 画面ごとの描き方は, 通常の大きさのテストと同じ部品に状態を渡して作る.
 */
@RunWith(AndroidJUnit4::class)
class LargeFontTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun showLarge(content: @androidx.compose.runtime.Composable () -> Unit) {
        composeRule.setContent { LargeFont { NamedTheme { content() } } }
    }

    // ---- ML-Studio との接続 ----

    private fun showConnect(state: ConnectUiState) = showLarge {
        ConnectContent(
            state = state,
            onOpenMain = {}, onStartScan = {}, onCancelScan = {}, onScanned = {}, onRetry = {}, onForget = {},
            scanner = { scanned, _ -> Button(onClick = { scanned("x") }) { Text("読んだことにする") } },
        )
    }

    @Test
    fun connectWithoutConnection() {
        showConnect(ConnectUiState(status = ConnectStatus.NoConnection))

        composeRule.onNodeWithText("ML-Studio との接続").assertIsDisplayed()
        composeRule.onNodeWithText("QR コードを読み取る").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun connectConnected() {
        showConnect(
            ConnectUiState(
                status = ConnectStatus.Connected(StudioInfo(name = "ML-Studio", version = "0.4.0", machine = "家の Mac のとても長い名前")),
                url = "https://home-mac.example.ts.net:8765",
                hasSaved = true,
            ),
        )

        composeRule.onNodeWithText("接続しました。").assertIsDisplayed()
        composeRule.onNodeWithText("問題を見る").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("接続先を削除").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun connectFailed() {
        showConnect(ConnectUiState(status = ConnectStatus.Failed(ConnectProblem.CodeRejected), hasSaved = true))

        composeRule.onNodeWithText("QR コードをもう一度読み取る").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    // ---- 問題 ----

    private val churn = Problem(
        id = "a1b2c3d4e5f6",
        name = "解約の引き止めと顧客の離れ方の分析",
        progress = mapOf(
            "problem" to StageProgress("done", "学習のプロジェクトを書き出しました"),
            "data" to StageProgress("stale", "問題の答えが変わりました。データの分析をやり直してください"),
            "model" to StageProgress("blocked", "前の段階が終わっていません"),
            "train" to null,
            "infer" to StageProgress("paused"),
        ),
    )

    @Test
    fun problemsAndStageDetail() {
        showLarge {
            ProblemsContent(
                state = Loadable(value = listOf(churn)),
                selectedId = churn.id,
                onRefresh = {}, onSelect = {}, onOpenConnect = {},
            )
        }

        composeRule.assertFitsLargeFont()

        // 長い段階名が 1 行に収まる (高さが短い段階名と同じ)
        val longName = composeRule.onNodeWithText("モデルの作成・選定", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val shortName = composeRule.onNodeWithText("推論", useUnmergedTree = true).getUnclippedBoundsInRoot()
        // 0.5dp 以内の誤差は許す. 折り返せば 1 行分 (20dp 以上) 変わる
        assertEquals(shortName.height.value, longName.height.value, 0.5f)

        // 段階の理由は 1 行に切らず, 全文を折り返して表示する
        val summary = composeRule.onNodeWithText("問題の答えが変わりました。データの分析をやり直してください", useUnmergedTree = true)
            .fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.runOnUiThread { summary.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) }
        val layout = layouts.single()
        assertTrue("理由が 1 行に切られている", layout.lineCount > 1)
        assertFalse("理由が切られている", (0 until layout.lineCount).any { layout.isLineEllipsized(it) })

        // 開閉の印 (▼) は段階名の行の右端にある. 縦の位置は段階名の文字の範囲に入る
        val dataName = composeRule.onNodeWithText("データの分析", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val row = composeRule.onAllNodesWithTag(STAGE_ROW_TAG, useUnmergedTree = true)[1].getUnclippedBoundsInRoot()
        val mark = composeRule.onAllNodesWithTag(STAGE_TOGGLE_MARK_TAG, useUnmergedTree = true)[1].getUnclippedBoundsInRoot()
        val markCenter = (mark.top + mark.bottom) / 2
        assertTrue("▼ が段階名の行に無い: $mark, $dataName", markCenter >= dataName.top && markCenter <= dataName.bottom)
        assertEquals("▼ が右端に無い", row.right.value, mark.right.value, 1f)

        // 段階の行を開いた詳細も調べる
        composeRule.onNode(hasText("データの分析") and hasClickAction()).performScrollTo().performClick()
        composeRule.onNodeWithText("理由:", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun partialStageFits() {
        // 必須の問いを残して書き出した問題の設定 (途中). 段階の帯と行に半分の丸の印と「途中」を出し, 大きな文字でもはみ出さない
        val umbrella = Problem(
            id = "fedcba987654",
            name = "傘を持っていくかの判断",
            progress = mapOf(
                "problem" to StageProgress("partial", "学習のプロジェクトは書き出しましたが、答えていない必須の問いが 2 件残っています。"),
                "data" to StageProgress("none"),
            ),
        )
        showLarge {
            ProblemsContent(
                state = Loadable(value = listOf(umbrella)),
                selectedId = umbrella.id,
                onRefresh = {}, onSelect = {}, onOpenConnect = {},
            )
        }

        composeRule.onAllNodesWithTag(PARTIAL_MARK_TAG, useUnmergedTree = true).assertCountEquals(2)
        composeRule.onNodeWithText("途中", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    // ---- 学習 ----

    private val running = TrainingJob(
        job = "j2", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00",
        epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0, remainingSec = 700.0,
    )
    private val completed = TrainingJob(
        job = "j1", state = "completed", stateName = "完了", finishedAt = "2026-11-30T21:35:00",
        epoch = EpochProgress(10.0, 10.0), elapsedSec = 600.0,
    )
    private val curve = Curve(
        monitor = "valid/loss",
        series = listOf(
            CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6), listOf(3.0, 0.45))),
            CurveSeries("valid/loss", listOf(listOf(1.0, 0.8), listOf(2.0, 0.7), listOf(3.0, 0.55))),
        ),
    )

    @Test
    fun trainingJobsAndCurve() {
        showLarge {
            TrainingContent(
                state = Loadable(value = listOf(running, completed)),
                problemName = "解約の引き止め",
                selectedJob = "j2",
                curve = Loadable(value = curve),
                stop = StopState(),
                onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                onDismissStopProblem = {}, onOpenConnect = {},
            )
        }

        composeRule.onNodeWithText("loss の曲線").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun trainingCurvesComparedAndFailedToReload() {
        showLarge {
            TrainingContent(
                state = Loadable(value = listOf(running, completed)),
                problemName = "解約の引き止め",
                selectedJob = "j2",
                curve = Loadable(value = curve),
                stop = StopState(),
                onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                onDismissStopProblem = {}, onOpenConnect = {},
                compareJob = "j1",
                compareCurve = Loadable(value = curve, problem = ApiProblem.Unreachable),
                onCompare = {},
            )
        }

        composeRule.onNodeWithText("比べるのをやめる").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("再読み込み").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun jobCardsWithWarnings() {
        val warned = running.copy(job = "j4", warning = "loss_not_finite")
        val stalled = running.copy(job = "j5", warning = "loss_stalled")
        showLarge {
            RunningJobsContent(
                state = Loadable(
                    value = listOf(
                        RunningJob("p1", "解約の引き止めと顧客の離れ方の分析", warned),
                        RunningJob("p2", "図形の写真の仕分け", stalled),
                    ),
                    loadedAtMs = 0L,
                ),
                failed = 0,
                nowMs = 0L,
                onOpen = {},
                onRetry = {},
                onOpenConnect = {},
            )
        }

        composeRule.onNodeWithText("loss が NaN か無限大になりました。").assertIsDisplayed()
        // 欄は縦に並べるだけで, 画面の外のカードは描かれないことがある. 文があることだけを確認する
        composeRule.onNodeWithText("loss が下がっていません。").assertExists()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun trainingJobCardWithWarning() {
        showLarge {
            TrainingContent(
                state = Loadable(value = listOf(running.copy(job = "j6", warning = "loss_not_finite"), completed)),
                problemName = "解約の引き止め",
                selectedJob = null,
                curve = Loadable(),
                stop = StopState(),
                onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                onDismissStopProblem = {}, onOpenConnect = {},
            )
        }

        composeRule.onNodeWithText("loss が NaN か無限大になりました。").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun runningJobsSection() {
        val jobs = listOf(
            RunningJob("p1", "解約の引き止めと顧客の離れ方の分析", running),
            RunningJob("p2", "図形の写真の仕分け", running.copy(job = "j3")),
        )
        showLarge {
            RunningJobsContent(
                state = Loadable(value = jobs, loadedAtMs = 0L),
                failed = 0,
                nowMs = 0L,
                onOpen = {},
                onRetry = {},
                onOpenConnect = {},
            )
        }

        composeRule.onNodeWithText("解約の引き止めと顧客の離れ方の分析", substring = true).assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    // ---- 結果 ----

    private val withBrief = InferenceResult(
        id = "r2", bundle = "解約の予測", kind = "image", kindName = "画像", createdAt = "2026-12-01T09:30:00",
        brief = Brief(
            decided = "解約しそうな顧客を見分けます",
            verdict = "reliable",
            reason = "当てになる。accuracy は 91% です",
            next = "新しい顧客で試してください",
        ),
        experimentVerdictJson = buildJsonObject {
            put("level", "good")
            put("reason", "比べる相手を上回りました。")
        },
    )
    private val red = InferenceResult(
        id = "r3", bundle = "赤のパッケージ", kind = "ready", kindName = "学習済みのモデル",
        brief = Brief(decided = "決めた赤", verdict = "unreliable", reason = "当てにならない", next = "次の赤"),
        experimentVerdictJson = buildJsonObject {
            put("level", "bad")
            put("reason", "比べる相手を明らかに下回りました。")
        },
    )

    @Test
    fun resultsListWithFilter() {
        showLarge {
            ResultsContent(
                state = Loadable(value = listOf(withBrief, red)),
                problemName = "解約の引き止め",
                onRefresh = {}, onOpenConnect = {},
            )
        }

        composeRule.onNodeWithText("12/1 09:30 の結果").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun resultCardTitleAndKindTagAtLargeFont() {
        // 段の名前が入った長い題と, 長い種類 (学習済みのモデル) を同じ 1 行目に置く
        val long = red.copy(id = "r9", createdAt = "2026-12-01T09:30:00", partJson = kotlinx.serialization.json.JsonPrimitive("明日の天気"))
        showLarge {
            ResultsContent(
                state = Loadable(value = listOf(long)),
                problemName = "解約の引き止め",
                onRefresh = {}, onOpenConnect = {},
            )
        }

        val title = composeRule.onNodeWithText("12/1 09:30 の結果 (「明日の天気」の段)").performScrollTo().fetchSemanticsNode().boundsInRoot
        val kind = composeRule.onNode(hasContentDescription("推論パッケージの種類 学習済みのモデル")).fetchSemanticsNode().boundsInRoot
        // 種類のカードは折り返し, 題に 1 行目の幅の半分以上を残す
        assertTrue("題の幅 ${title.width} と種類の幅 ${kind.width}", title.width >= kind.width)
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun resultDetailGreen() {
        showResultDetail(withBrief)

        composeRule.onNodeWithTag(RESULT_DETAIL_TAG).assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun resultDetailRedBeforeAndAfterAcknowledge() {
        showResultDetail(red)

        composeRule.onNodeWithText("結論はまだ出していません。").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
        composeRule.onNodeWithText("承知の上で結論を見る").performScrollTo().performClick()
        composeRule.onNodeWithText("決めた赤").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    private fun showResultDetail(result: InferenceResult) = showLarge {
        var acknowledged by remember { mutableStateOf(false) }
        ResultDetailContent(
            state = Loadable(value = listOf(result)),
            resultId = result.id,
            onRefresh = {},
            problemName = "解約の引き止め",
            acknowledged = acknowledged,
            onAcknowledge = { acknowledged = true },
            onBack = {},
        )
    }

    // ---- 写真 ----

    private val bundles = listOf(
        PhotoBundle("b1", "図形の分類", "image", kindName = "画像"),
        PhotoBundle("b2", "学習済みの分類のとても長い名前のパッケージ", "ready", kindName = "学習済みのモデル"),
    )
    private val prediction = PhotoPrediction(
        id = "r1", bundle = "図形の分類",
        classes = listOf(PhotoClass("丸", 0.873), PhotoClass("四角", 0.127)),
        conclusion = "丸の可能性が高いです",
    )

    private fun entry(id: String, bundleId: String, bundleName: String, top: String) = PhotoHistoryEntry(
        id = id, problemId = "p1", problemName = "図形の仕分け", bundleId = bundleId, bundleName = bundleName,
        savedAtMillis = 1_764_549_000_000L, classes = listOf(PhotoClass(top, 0.873)), conclusion = "$top の可能性が高いです",
    )

    @Test
    fun photoBundlesAndPrediction() {
        showLarge {
            PhotoContent(
                bundles = Loadable(value = bundles),
                selectedBundle = "b1",
                send = PhotoSend.Done(prediction),
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
            )
        }

        composeRule.onNodeWithText("写真を撮る").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun photoHistoryAndFilter() {
        val history = listOf(
            entry("h1", "b1", "図形の分類", "丸"),
            entry("h2", "b2", "学習済みの分類のとても長い名前のパッケージ", "四角"),
        )
        showLarge {
            var filter by remember { mutableStateOf(PhotoHistoryFilter()) }
            PhotoContent(
                bundles = Loadable(value = bundles),
                selectedBundle = "b1",
                send = PhotoSend.Idle,
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
                history = history,
                historyFilter = PhotoHistoryFilterState(filter) { filter = it },
            )
        }

        composeRule.onNodeWithText("丸 87.3%").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
        // 履歴の詳細のダイアログ
        composeRule.onNodeWithText("丸 87.3%").performClick()
        composeRule.onNodeWithText("履歴の詳細").assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    // ---- 設定 ----

    @Test
    fun settingsWithTwoStudios() {
        val home = SavedStudio("https://home.example.ts.net:8765", "家の Mac のとても長い名前", active = true)
        val lab = SavedStudio("https://lab.example.ts.net:8765", "研究室の Mac", active = false)
        showLarge {
            SettingsContent(
                state = SettingsState(
                    loaded = true,
                    studios = listOf(home, lab),
                    notificationsEnabled = true,
                    checkInterval = CheckInterval.Default,
                ),
                versionName = "0.1.0",
                onNotificationsChange = {}, onKindsChange = { _, _ -> }, onIntervalSelect = {},
                onSwitch = {}, onRemove = {}, onAddStudio = {},
            )
        }

        composeRule.onNodeWithText("学習の終わりを通知する").assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    // ---- 上の帯と下のタブ ----

    @Test
    fun mainBarsAndTabs() {
        val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)
        val mainViewModel = MainViewModel(SavedStateHandle())
        showLarge {
            MainScreen(
                container = container,
                widthClass = WidthClass.Compact,
                onOpenConnect = {}, onOpenSettings = {},
                mainViewModel = mainViewModel,
            )
        }

        composeRule.onNodeWithText("問題の一覧と進捗").assertIsDisplayed()
        composeRule.onNodeWithText("問題").assertIsDisplayed()
        composeRule.onNodeWithText("写真").assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    private val TOP_BAR_ORDER = listOf("問題の一覧と進捗", "ML-Studio との接続: 確認中", "設定を開く")

    /** 上の帯の 3 つの部品を読み上げる順 (traversalIndex の小さい順) の名前. 3 つが同じ group の直下にあることも確認する. */
    private fun topBarReadingOrder(): List<String> {
        val nodes = composeRule.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.TraversalIndex),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertEquals(3, nodes.size)
        val parents = nodes.map { it.parent!!.id }.distinct()
        assertEquals("3 つが同じ親の直下にあること", 1, parents.size)
        assertTrue(
            "親が traversal group であること",
            nodes.first().parent!!.config.contains(androidx.compose.ui.semantics.SemanticsProperties.IsTraversalGroup),
        )
        return nodes.sortedBy { it.config[androidx.compose.ui.semantics.SemanticsProperties.TraversalIndex] }.map { node ->
            node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.firstOrNull()?.text
                ?: node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.firstOrNull()
                ?: node.children.firstNotNullOfOrNull {
                    it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.firstOrNull()?.text
                        ?: it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.firstOrNull()
                }
                ?: "?"
        }
    }

    /**
     * 文字を最大にして, ボタンが下の行に回ったときの読み上げの順番を確認する.
     * 読み上げの順番が画面上の並びと変わるのは, このときだけ.
     * 名前とボタンが横に並ぶ場合は確認しない. 800dp 幅に固定すると CI の画面幅を超え, 画面の外の部品の情報を作れないため.
     */
    @Test
    fun topBarReadsNameConnectSettingsWhenStacked() {
        showLarge { io.github.victor_von_pooh.mlmobile.ui.main.MainTopBar(title = "問題の一覧と進捗", useRail = false, onOpenConnect = {}, onOpenSettings = {}) }

        // 文字が大きいので, ボタンは下の行に回る
        val connect = composeRule.onNodeWithContentDescription("ML-Studio との接続: 確認中").fetchSemanticsNode().positionInRoot.y
        val name = composeRule.onNodeWithText("問題の一覧と進捗").fetchSemanticsNode().positionInRoot.y
        assertTrue("ボタンが名前の下の行にある", connect > name)
        assertEquals(TOP_BAR_ORDER, topBarReadingOrder())
        assertEquals(TOP_BAR_ORDER, composeRule.talkBackOrder(TOP_BAR_ORDER.reversed()))
    }

    /**
     * 接続の状態の語で一番長い「再接続が必要」でも, 文字を最大にしたときにボタンが下の行に回り, 画面に収まることを確認する.
     */
    @Test
    fun topBarFitsLongestConnectionStateWhenStacked() {
        showLarge {
            io.github.victor_von_pooh.mlmobile.ui.main.MainTopBar(
                title = "問題の一覧と進捗",
                useRail = false,
                onOpenConnect = {},
                onOpenSettings = {},
                connection = io.github.victor_von_pooh.mlmobile.data.ConnectionState.NeedsConnect,
            )
        }

        composeRule.onNodeWithContentDescription("ML-Studio との接続: 再接続が必要").assertIsDisplayed()
        val connect = composeRule.onNodeWithContentDescription("ML-Studio との接続: 再接続が必要").fetchSemanticsNode().positionInRoot.y
        val name = composeRule.onNodeWithText("問題の一覧と進捗").fetchSemanticsNode().positionInRoot.y
        assertTrue("ボタンが名前の下の行にある", connect > name)
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun mainWithRailInTwoColumns() {
        val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)
        val mainViewModel = MainViewModel(SavedStateHandle())
        showLarge {
            MainScreen(
                container = container,
                widthClass = WidthClass.Expanded,
                onOpenConnect = {}, onOpenSettings = {},
                mainViewModel = mainViewModel,
            )
        }

        composeRule.onNodeWithText("問題の一覧と進捗").assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }
}
