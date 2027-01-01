package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.SavedStudio
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.largefont.talkBackOrderOfAll
import io.github.victor_von_pooh.mlmobile.ui.photo.BatchItem
import io.github.victor_von_pooh.mlmobile.ui.photo.BatchOutcome
import io.github.victor_von_pooh.mlmobile.ui.photo.PHOTO_BUNDLE_SHEET_TAG
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoBatch
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoContent
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoSend
import io.github.victor_von_pooh.mlmobile.ui.photo.PrepareFailure
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsContent
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsContent
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsContent
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsState
import io.github.victor_von_pooh.mlmobile.NamedTheme
import io.github.victor_von_pooh.mlmobile.ui.training.CurveChart
import io.github.victor_von_pooh.mlmobile.ui.training.CurveView
import io.github.victor_von_pooh.mlmobile.ui.training.StopState
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingContent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 主な画面を TalkBack が読み上げる順番のテスト.
 * 画面にある文を読み上げる順に並べ, 期待する並びと比べる.
 * 期待する並びは固定の文字列で書く. 本体と同じ関数で作ると, 本体が壊れてもテストが成功してしまうため.
 * 並べ方は [talkBackOrderOfAll] を参照. 実際の TalkBack での聞こえ方は, 実機で確認する.
 */
@RunWith(AndroidJUnit4::class)
class ReadingOrderTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent { NamedTheme { content() } }
    }

    private fun assertReadingOrder(expected: List<String>) {
        // 1 行に 1 つずつ並べて比べると, 失敗したときに違う所が分かりやすい
        assertEquals(expected.joinToString("\n"), composeRule.talkBackOrderOfAll().joinToString("\n"))
    }

    // ---- 問題のタブ ----

    @Test
    fun problemsTab() {
        val problem = Problem(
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
        show {
            ProblemsContent(
                state = Loadable(value = listOf(problem)),
                selectedId = problem.id,
                onRefresh = {}, onSelect = {}, onOpenConnect = {},
            )
        }

        assertReadingOrder(
            listOf(
                "解約の引き止めと顧客の離れ方の分析 | 選択中 | 段階の進み: 問題の設定 済み、データの分析 古い、モデルの作成・選定 前提が不足、学習・評価 なし、推論 不明",
                "問題の設定 | 済み | 学習のプロジェクトを書き出しました | 閉じています",
                "データの分析 | 古い | 問題の答えが変わりました。データの分析をやり直してください | 閉じています",
                "モデルの作成・選定 | 前提が不足 | 前の段階が終わっていません | 閉じています",
                "学習・評価 なし | 閉じています",
                "推論 | 不明 | 閉じています",
            ),
        )
    }

    // ---- 学習のタブ ----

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
    fun trainingTab() {
        show {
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

        assertReadingOrder(
            listOf(
                "問題: 解約の引き止め",
                "実行中 | 開始時刻 11/30 21:05 | エポック 3 / 20",
                "残り時間 約 12 分",
                "経過時間 2 分",
                "学習を止める",
                // 選んでいるのは実行中のジョブ (j2) なので, その曲線のボタンは「閉じる」と読む
                "loss の曲線を閉じる",
                "完了 | 開始時刻 なし | エポック 10 / 10 | 所要時間 10 分 | 終了時刻 11/30 21:35",
                "同じ設定でやり直す",
                "loss の曲線を見る",
                "loss の曲線",
                "学習用の loss | 表示中",
                "検証用の loss | 表示中",
                "loss の曲線のグラフ。横はエポック、縦は loss。学習用の loss: 最新 0.450 (エポック 3 / 20)、最初は 0.900 (エポック 1)。検証用の loss: 最新 0.550 (エポック 3 / 20)、最初は 0.800 (エポック 1)",
                "ほかの学習と比べる",
            ),
        )
    }

    // ---- 結果のタブ ----

    @Test
    fun resultsTab() {
        val green = InferenceResult(
            id = "r2", bundle = "解約の予測", kind = "image", kindName = "画像", createdAt = "2026-12-01T09:30:00",
            brief = Brief(decided = "解約しそうな顧客を見分けます", verdict = "reliable", reason = "当てになる", next = "新しい顧客で試してください"),
            experimentVerdictJson = buildJsonObject {
                put("level", "good")
                put("reason", "比べる相手を上回りました。")
            },
        )
        val red = InferenceResult(
            id = "r3", bundle = "赤のパッケージ", kind = "ready", kindName = "学習済みのモデル", createdAt = "2026-12-02T10:00:00",
            brief = Brief(decided = "決めた赤", verdict = "unreliable", reason = "当てにならない", next = "次の赤"),
            experimentVerdictJson = buildJsonObject {
                put("level", "bad")
                put("reason", "比べる相手を明らかに下回りました。")
            },
        )
        show {
            ResultsContent(
                state = Loadable(value = listOf(green, red)),
                problemName = "解約の引き止め",
                onRefresh = {}, onOpenConnect = {},
            )
        }

        assertReadingOrder(
            listOf(
                "問題: 解約の引き止め",
                "絞り込み",
                "12/1 09:30 の結果",
                "推論パッケージの種類 画像",
                "学習の評価: 上回る",
                "比べる相手を上回りました。",
                "決めたこと 解約しそうな顧客を見分けます",
                "この結果",
                "当てになる",
                "次にすること 新しい顧客で試してください",
                "詳細を見る: 12/1 09:30 の結果",
                "12/2 10:00 の結果",
                "推論パッケージの種類 学習済みのモデル",
                "学習の評価: 下回る",
                "比べる相手を明らかに下回りました。",
                "結論はまだ出していません。 | この推論パッケージは、学習の評価で比べる相手を明らかに下回った実験から作ったため、結論を出していません。",
                "承知の上で結論を見る: 12/2 10:00 の結果",
                "詳細を見る: 12/2 10:00 の結果",
            ),
        )
    }

    // ---- 写真のタブ ----

    private val bundles = listOf(PhotoBundle("b1", "図形の分類", "image", kindName = "画像"))

    @Test
    fun photoTab() {
        val prediction = PhotoPrediction(
            id = "r1", bundle = "図形の分類",
            classes = listOf(PhotoClass("丸", 0.873), PhotoClass("四角", 0.127)),
            conclusion = "丸の可能性が高いです",
        )
        show {
            PhotoContent(
                bundles = Loadable(value = bundles),
                selectedBundle = "b1",
                send = PhotoSend.Done(prediction),
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
            )
        }

        assertReadingOrder(
            listOf(
                "問題: 図形の仕分け",
                "推論パッケージ | 図形の分類 | 種類: 画像",
                "写真を撮る",
                "ギャラリーから選ぶ",
                "丸の可能性が高いです",
                "図形の分類",
                "確からしさの高い種類",
                "丸 87.3%",
                "四角 12.7%",
                "図形の分類 の結果を共有する",
                "履歴",
                "推論の結果と小さな写真を、この端末だけに残します。この問題では新しい 50 件まで残し、超えると古いものから消えます。",
                "まだ履歴がありません。写真で推論すると、ここに残ります。",
            ),
        )
    }

    // ---- 設定 ----

    @Test
    fun settings() {
        val home = SavedStudio("https://home.example.ts.net:8765", "家の Mac", active = true)
        val lab = SavedStudio("https://lab.example.ts.net:8765", "研究室の Mac", active = false)
        show {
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

        assertReadingOrder(
            listOf(
                "学習の終わりの通知",
                "学習の終わりを通知する | オフにすると、学習が終わっても通知しません。",
                "通知する種類を選びます。上のスイッチをオフにしている間は選べません。",
                "完了した学習を通知する",
                "中断した学習を通知する",
                "失敗した学習を通知する",
                "学習の警告を通知する",
                "新しい結果を通知する",
                "確認の間隔",
                "学習が動いていない間に、ML-Studio に学習の終わりを確認する間隔です。短いほど早く気付きますが、電池を多く使います。学習が動いている間とアプリを開いている間は、約 1 分ごとに確認します。",
                "15 分、確認の間隔",
                "30 分、確認の間隔",
                "1 時間、確認の間隔",
                "3 時間、確認の間隔",
                "通知しない時間帯",
                "設定した時間帯の間は、学習が終わっても通知しません。時間帯が終わった後の最初の確認で、その間に終わった学習を通知します。多いときは、「ほか N 件の学習が終わりました」の 1 つにまとまります。ウィジェットとタイルは、時間帯の間も更新します。",
                "通知しない時間帯を使う",
                "接続先",
                "学習の終わりの通知は、今使っている ML-Studio の分だけ届きます。",
                "切り替えると、写真の履歴と選んでいる問題は消えます。",
                "家の Mac、https://home.example.ts.net:8765、今使っています",
                "家の Mac を削除",
                "研究室の Mac、https://lab.example.ts.net:8765",
                "研究室の Mac に切り替える",
                "研究室の Mac を削除",
                "新しい ML-Studio を追加",
                "アプリ",
                "バージョン 0.1.0",
            ),
        )
    }

    // ---- 選択肢の読み上げ ----

    /**
     * 選択肢の読み上げに, 何の選択肢か ([group]) が入っていることを確認する.
     * タッチで探索するときは見出しに触れないので, 選択肢だけで何の選択肢か分かる必要がある.
     * 見出しの文だけのノードは, 読み上げの順番に 1 回だけ現れることも確認する (グループに名前を付けて 2 回読み上げられないようにするため).
     */
    private fun assertChoicesNameTheirGroup(group: String, choiceCount: Int) {
        val radios = composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .fetchSemanticsNodes()
        assertEquals(choiceCount, radios.size)
        radios.forEach { node ->
            val spoken = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")
            assertTrue("選択肢の読み上げ「$spoken」に「$group」が無い", spoken.endsWith("、$group"))
        }
        assertEquals(1, composeRule.talkBackOrderOfAll().count { it == group })
    }

    @Test
    fun intervalChoicesNameTheirGroup() {
        show {
            SettingsContent(
                state = SettingsState(loaded = true, notificationsEnabled = true, checkInterval = CheckInterval.Default),
                versionName = "0.1.0",
                onNotificationsChange = {}, onKindsChange = { _, _ -> }, onIntervalSelect = {},
                onSwitch = {}, onRemove = {}, onAddStudio = {},
            )
        }

        assertChoicesNameTheirGroup("確認の間隔", choiceCount = CheckInterval.entries.size)
        // 選択状態も伝わり続ける. 既定の間隔だけが選択済みになる
        composeRule.onNode(hasContentDescription("15 分、確認の間隔")).assertIsSelected()
        listOf("30 分", "1 時間", "3 時間").forEach {
            composeRule.onNode(hasContentDescription("$it、確認の間隔")).assertIsNotSelected()
        }
    }

    @Test
    fun bundleChoicesNameTheirGroup() {
        show {
            PhotoContent(
                bundles = Loadable(value = listOf(PhotoBundle("b1", "図形の分類", "image", kindName = "画像"), PhotoBundle("b2", "学習済みの分類", "ready", kindName = "学習済みのモデル"))),
                selectedBundle = "b1",
                send = PhotoSend.Idle,
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
            )
        }

        // 選択肢は「変更」で開くシートに並ぶ. シートは別のウィンドウなので, 読み上げの順番を集める処理 (ルートが 1 つの画面だけを読む) は使わず,
        // 選択肢の読み上げに何の選択肢かが入っていることと, シートの見出しが 1 つだけであることを直接確認する
        composeRule.onNodeWithText("変更").performClick()
        val radios = composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .fetchSemanticsNodes()
        assertEquals(2, radios.size)
        radios.forEach { node ->
            val spoken = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")
            assertTrue("選択肢の読み上げ「$spoken」に「推論パッケージ」が無い", spoken.endsWith("、推論パッケージ"))
        }
        composeRule.onAllNodes(hasText("推論パッケージ") and hasAnyAncestor(hasTestTag(PHOTO_BUNDLE_SHEET_TAG)))
            .assertCountEquals(1)
        // 名前と種類の後に, 何の選択肢かが続く
        // 選択状態も伝わり続ける. 選んでいる b1 だけが選択済みになる
        composeRule.onNode(hasContentDescription("図形の分類、種類: 画像、推論パッケージ")).assertIsSelected()
        composeRule.onNode(hasContentDescription("学習済みの分類、種類: 学習済みのモデル、推論パッケージ")).assertIsNotSelected()
    }

    // ---- 曲線の値の表示 ----

    @Test
    fun curveValueReadout() {
        val series = listOf(
            CurveSeries("train/loss", (1..10).map { listOf(it.toDouble(), 2.0 / it) }),
            CurveSeries("valid/loss", (1..10).map { listOf(it.toDouble(), 2.4 / it) }),
        )
        show {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CurveChart(curve = Curve(series = series), view = CurveView(selected = 5.0), onViewChange = {}, totalEpochs = 10.0)
            }
        }

        assertReadingOrder(
            listOf(
                "学習用の loss | 表示中",
                "検証用の loss | 表示中",
                "loss の曲線のグラフ。横はエポック、縦は loss。学習用の loss: 最新 0.200 (エポック 10 / 10)、最初は 2.00 (エポック 1)。検証用の loss: 最新 0.240 (エポック 10 / 10)、最初は 2.40 (エポック 1)",
                "エポック 5 | 学習用の loss: 0.400 | 検証用の loss: 0.480",
                "閉じる",
                "エポック 1 から 10 を見ています。",
                "拡大する",
                "縮小する",
                "ピンチで拡大、ドラッグで移動、タップで値を表示します。",
            ),
        )
    }

    // ---- 写真の一括送信の一覧 ----

    @Test
    fun photoBatchList() {
        fun done(number: Int, name: String, conclusion: String?) = BatchItem(
            number,
            BatchOutcome.Done(
                PhotoPrediction(id = "r$number", bundle = "図形の分類", classes = listOf(PhotoClass(name, 0.873)), conclusion = conclusion),
                finishedAtMillis = 1_764_549_000_000L,
            ),
            thumbnail = null,
        )
        val batch = PhotoBatch(
            total = 3,
            items = listOf(
                done(1, "丸", "丸の可能性が高いです"),
                BatchItem(2, BatchOutcome.Failed(ApiProblem.UnexpectedStatus(413)), null),
                BatchItem(3, BatchOutcome.Rejected(PrepareFailure.Unreadable), null),
            ),
            running = false,
        )
        show {
            PhotoContent(
                bundles = Loadable(value = bundles),
                selectedBundle = "b1",
                send = PhotoSend.Batch(batch),
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
            )
        }

        assertReadingOrder(
            listOf(
                "問題: 図形の仕分け",
                "推論パッケージ | 図形の分類 | 種類: 画像",
                "写真を撮る",
                "ギャラリーから選ぶ",
                "3 枚のうち 1 枚の推論が成功しました。推論できなかったのは 2 枚です。",
                "写真ごとの結果",
                "1 枚目: 丸 87.3% | 丸の可能性が高いです",
                "2 枚目: 推論できませんでした。 | 写真が大きすぎて、ML-Studio が受け付けませんでした。別の写真を選ぶか、撮り直してください。",
                "3 枚目: 推論できませんでした。 | この写真を読めませんでした。別の写真を選んでください。",
                "履歴",
                "推論の結果と小さな写真を、この端末だけに残します。この問題では新しい 50 件まで残し、超えると古いものから消えます。",
                "まだ履歴がありません。写真で推論すると、ここに残ります。",
            ),
        )
    }
}
