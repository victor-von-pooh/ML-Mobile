package io.github.victor_von_pooh.mlmobile.e2e

import io.github.victor_von_pooh.mlmobile.ui.problems.clickCardHeader
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.navigation.MLMobileNavHost
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectStatus
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectViewModel
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress

/**
 * 本物の ML-Studio につないで, 4 つのタブ (問題, 学習, 結果, 写真) を通す確認.
 *
 * 他の画面のテストは偽の API で動くが, これだけは CI が起動した本物の ML-Studio を相手にする
 * (`scripts/studio-e2e.sh`. 接続コードとサンプルの問題を用意してから動かす). 接続コードは instrumentation の引数
 * `studioCode` と `studioPort` で受け取る. 引数が無いとき (手元や android-ui の全部の実行) は何もせず飛ばす.
 *
 * エミュレータは Mac の 127.0.0.1 に `10.0.2.2` で届く. アプリは平文の http を `*.ts.net` の名前にだけ
 * 許す (network_security_config) ので, 名前は QR コードと同じ [STUDIO_HOST] のまま, 名前の引き方だけを
 * このテストで `10.0.2.2` に替える. アプリの設定や接続先の検査は緩めない.
 *
 * スクリプトは 2 つの問題に学習のプロジェクト (ML-Dashboard の demo) を結び付ける. 1 つ目の問題では数エポックで終わる学習と
 * 動き続ける学習を 1 本ずつ, 2 つ目の問題では動き続ける学習を 1 本開始しておく.
 * 学習のタブはこれらを確認し, 曲線, エポックの進み, 実行中の学習の欄 (全ての問題), 「学習を止める」を確認する.
 * 結果のタブと写真のタブは, 推論をしていない ML-Studio の「まだ無い」状態の案内が, 誤りを出さずに出ることを確認する
 * (写真の推論の通しは手元の Pixel 8 で確認する).
 */
@RunWith(AndroidJUnit4::class)
class StudioE2ETest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val args = InstrumentationRegistry.getArguments()
    private val code: String? = args.getString("studioCode")
    private val port: String = args.getString("studioPort") ?: "8760"
    private val otherProblem: String = args.getString("studioOtherProblem") ?: "総菜を作る量"
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        assumeTrue("本物の ML-Studio の接続コード (studioCode) が無いので飛ばす", code != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = OkHttp.create {
            config {
                followRedirects(false)
                followSslRedirects(false)
                dns(
                    object : Dns {
                        override fun lookup(hostname: String): List<InetAddress> =
                            if (hostname == STUDIO_HOST) {
                                listOf(InetAddress.getByName(EMULATOR_HOST_ADDRESS))
                            } else {
                                Dns.SYSTEM.lookup(hostname)
                            }
                    },
                )
            }
        }
        container = AppContainer(context, engine)
        // 前のテストが覚えたつなぐ先を削除
        runBlocking { container.connectionStore.clear() }
    }

    @After
    fun tearDown() {
        if (code != null) runBlocking { container.connectionStore.clear() }
    }

    @Test
    fun walksFourTabsAgainstRealStudio() {
        // 1. QR コードを読んだのと同じ道 (中身を解く, 接続コードを交換する, 情報を読む, 覚える)
        val link = "mlstudio://connect?v=2&url=http%3A%2F%2F$STUDIO_HOST%3A$port&code=$code"
        lateinit var viewModel: ConnectViewModel
        composeRule.runOnUiThread {
            viewModel = ConnectViewModel(container.connectionStore, container.studioApi)
            viewModel.onScanned(link)
        }
        composeRule.waitUntil(30_000) {
            val status = viewModel.state.value.status
            status is ConnectStatus.Connected || status is ConnectStatus.Failed
        }
        val status = viewModel.state.value.status
        check(status is ConnectStatus.Connected) { "本物の ML-Studio につながりませんでした: $status" }

        // 2. 覚えたつなぐ先で, つながった後の画面が開く
        composeRule.runOnUiThread {
            composeRule.activity.setContent { MLMobileTheme { MLMobileNavHost(container = container) } }
        }
        composeRule.waitUntil(30_000) { exists("問題の一覧と進み") }

        // 3. 問題のタブ: サンプルの問題が一覧に出て, 選べる
        waitForText(PROBLEM_NAME, substring = true)
        composeRule.onNode(hasText(PROBLEM_NAME, substring = true) and hasClickAction()).clickCardHeader()
        waitUntilDisplayed("選択中", substring = true)

        // 4. 問題のタブ: 5 つの段階の状態が, ML-Studio の段階ごとの API が返す状態と同じ (スクリプトが渡す)
        val stageNames = listOf("問題の設定", "データの分析", "モデルの作成・選定", "学習・評価", "推論")
        val expectedStates = checkNotNull(args.getString("studioStages")).split(",")
        assertEquals(stageNames.size, expectedStates.size)
        stageNames.zip(expectedStates).forEach { (stage, expected) ->
            assertEquals(stage, STATE_NAMES.getValue(expected), stageRowTexts(stage)[1])
        }

        // 5. 学習のタブ: 選んだ問題の名前と, 終わった学習と動き続ける学習の 2 本
        openTab("学習", "学習の進み具合")
        // 実行中の学習の欄が上にあり, 問題の名前が画面の下になることがあるので, スクロールして表示する
        waitForText("問題: $PROBLEM_NAME")
        composeRule.onNodeWithText("問題: $PROBLEM_NAME").performScrollTo().assertIsDisplayed()
        waitUntilJobCard("完了")
        waitUntilJobCard("実行中")

        // 6. 終わった学習のカードをタップすると, 損失の曲線がグラフで出る. カードにはエポックが出る
        jobCard("完了").performScrollTo().performClick()
        composeRule.waitUntil(30_000) { exists("損失の曲線") }
        composeRule.onNodeWithText("損失の曲線").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("学習の損失").assertExists()
        assertTrue(jobCardTexts("完了").contains("3 / 3"))

        // 7. 動き続ける学習は「実行中」で, 再取得するたびにエポックが進む
        // (再取得の間はカードが消えることがあるので, カードが見えて前より大きいエポックが読めたときだけ進んだことにする)
        var epoch = 0
        repeat(3) {
            val before = epoch
            waitWithRefresh(30_000) {
                val now = runningEpoch()
                if (now != null && now > before) epoch = now
                epoch > before
            }
        }

        // 7b. 実行中の学習の欄に, 2 つの問題の学習が出る
        waitWithRefresh(30_000) { hasRunningCard(PROBLEM_NAME) && hasRunningCard(otherProblem) }

        // 7c. 問題のタブで 2 つ目の問題を選んでから学習のタブを開いても, 欄には全ての問題の学習が出る
        openTab("問題", "問題の一覧と進み")
        composeRule.onNode(hasText(otherProblem, substring = true) and hasClickAction()).clickCardHeader()
        openTab("学習", "学習の進み具合")
        waitForText("問題: $otherProblem")
        waitWithRefresh(30_000) { hasRunningCard(PROBLEM_NAME) && hasRunningCard(otherProblem) }

        // 7d. 1 つ目の問題のカードをタップすると, 選んでいる問題が 1 つ目に切り替わり, 損失の曲線が出る
        // カードが見えるまで待つ (再取得の途中でカードが消えていることがある)
        waitWithRefresh(30_000) { hasRunningCard(PROBLEM_NAME) }
        composeRule.onAllNodes(runningCardMatcher(PROBLEM_NAME))[0].performScrollTo().performClick()
        waitForText("問題: $PROBLEM_NAME")
        waitForText("損失の曲線")

        // 8. 「学習を止める」をタップすると確認のダイアログが出て, 「やめる」では何も起きず学習は動き続ける
        // 曲線を開いた後は一覧が再描画されるので, 「学習を止める」が出るのを待ってからタップする
        waitForText("学習を止める")
        composeRule.onNodeWithText("学習を止める").performScrollTo().performClick()
        waitUntilDisplayed("この学習を止めますか")
        composeRule.onNodeWithText("やめる").performClick()
        composeRule.onNodeWithText("この学習を止めますか").assertDoesNotExist()
        waitUntilJobCard("実行中")

        // 9. もう一度「学習を止める」をタップして「止める」をタップすると「止めるように頼みました」が出て,
        // 再取得するとジョブが「中断」になる
        waitForText("学習を止める")
        composeRule.onNodeWithText("学習を止める").performScrollTo().performClick()
        waitUntilDisplayed("この学習を止めますか")
        composeRule.onNodeWithText("止める").performClick()
        waitForText("止めるように頼みました", substring = true)
        waitWithRefresh(60_000) { hasJobCard("中断") }

        // 9b. 止めた学習は実行中の学習の欄から消え, 動かしている 2 つ目の問題の学習は残る
        // 再取得の途中で欄のカードが全て消えた瞬間を, 止めた学習が消えたことにしないよう, 1 つの条件で待つ
        waitWithRefresh(60_000) { !hasRunningCard(PROBLEM_NAME) && hasRunningCard(otherProblem) }

        // 10. 結果のタブ: 推論の結果がまだ無い案内
        openTab("結果", "結果の要約")
        waitForText("まだ推論の結果がありません", substring = true)
        waitForText("問題: $PROBLEM_NAME")

        // 11. 写真のタブ: 写真を受け付ける一式がまだ無い案内
        openTab("写真", "写真で推論")
        waitForText("この問題に写真を受け付ける一式がありません", substring = true)
        waitForText("問題: $PROBLEM_NAME")

        // 12. 問題のタブへ戻っても, 選んだ問題が残っている
        openTab("問題", "問題の一覧と進み")
        waitUntilDisplayed("選択中", substring = true)
    }

    private fun exists(text: String, substring: Boolean = false): Boolean =
        composeRule.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    /** [text] が出るのを待つ. 出なければ待ちの上限で落ちる (画面の読み込みは本物の通信なので長めに待つ). */
    private fun waitForText(text: String, substring: Boolean = false) {
        composeRule.waitUntil(30_000) { exists(text, substring) }
    }

    /**
     * [text] が画面に表示されるのを待つ. 画面の切り替えやダイアログは, ノードが作られてから表示されるまでに時間差がある
     * (CI のエミュレータは遅いので, 作られた直後の確認では表示されていないことがある).
     */
    private fun waitUntilDisplayed(text: String, substring: Boolean = false) {
        composeRule.waitUntil(30_000) {
            try {
                composeRule.onNode(hasText(text, substring = substring)).assertIsDisplayed()
                true
            } catch (_: AssertionError) {
                false
            }
        }
    }

    /** 下のタブ [tab] を押し, 画面の見出し [title] が出て, タブに印が付くのを確かめる. */
    private fun openTab(tab: String, title: String) {
        composeRule.onNodeWithText(tab).performClick()
        waitForText(title)
        composeRule.onNodeWithText(tab).assertIsSelected()
    }

    /**
     * 画面を再取得する (再取得の完了は待たない. 呼ぶ側が条件で待つ).
     *
     * プルして更新する操作は, このテストの画面では効かなかった. そこで, 同じ再取得を呼ぶアクセシビリティの操作
     * 「もう一度読む」を呼ぶ. プルして更新する操作は, 実機の手順 (2 章の手順 10 など) で確認する.
     */
    private fun refresh() {
        val label = "もう一度読む"
        val nodes = composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
            .fetchSemanticsNodes()
        val action = nodes.firstNotNullOfOrNull { node ->
            node.config[SemanticsActions.CustomActions].firstOrNull { it.label == label }
        } ?: error("アクセシビリティの操作「$label」を持つノードがありません (操作を持つノード ${nodes.size} 件)")
        composeRule.runOnUiThread { action.action() }
        composeRule.waitForIdle()
    }

    /** 状態 [state] のジョブのカード. タップできるカードは中のテキストを 1 つにまとめるので, 状態名を含むノードで探す. */
    private fun jobCard(state: String) = composeRule.onAllNodes(jobCardMatcher(state))[0]

    private fun hasJobCard(state: String): Boolean =
        composeRule.onAllNodes(jobCardMatcher(state)).fetchSemanticsNodes().isNotEmpty()

    /**
     * 学習のタブに出る, 選んでいる問題のジョブのカード. 実行中の学習の欄のカードにも問題の名前が出るので, 条件から除く
     * (除かないと, 欄のカードをジョブのカードと取り違える).
     */
    private fun jobCardMatcher(state: String) =
        hasText(state) and hasClickAction() and hasText(PROBLEM_NAME).not() and hasText(otherProblem).not()

    /** 実行中の学習の欄の, 問題 [problem] のカード. */
    private fun runningCardMatcher(problem: String) = hasText(problem) and hasText("実行中") and hasClickAction()

    private fun hasRunningCard(problem: String): Boolean =
        composeRule.onAllNodes(runningCardMatcher(problem)).fetchSemanticsNodes().isNotEmpty()

    private fun waitUntilJobCard(state: String) {
        composeRule.waitUntil(30_000) { hasJobCard(state) }
    }

    private fun jobCardTexts(state: String): List<String> =
        jobCard(state).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }

    /** 動き続ける学習のカードのエポック (「12 / 100000」の 12). カードが出ていないか, エポックが読めなければ null. */
    private fun runningEpoch(): Int? {
        // ノードの取得は 1 回だけにする (確認と読み取りの間に再取得でカードが消えても, 例外にしない)
        val card = composeRule.onAllNodes(jobCardMatcher("実行中")).fetchSemanticsNodes().firstOrNull() ?: return null
        val texts = card.config.getOrNull(SemanticsProperties.Text) ?: return null
        return texts.firstNotNullOfOrNull { EPOCH_PATTERN.matchEntire(it.text)?.groupValues?.get(1)?.toInt() }
    }

    /** 1 秒に 1 回だけ再取得しながら, [check] が true になるのを待つ ([check] は何度でも呼ぶので, 再取得は含めない). */
    private fun waitWithRefresh(timeoutMillis: Long, check: () -> Boolean) {
        var lastRefresh = 0L
        composeRule.waitUntil(timeoutMillis) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastRefresh >= 1_000) {
                lastRefresh = now
                refresh()
            }
            check()
        }
    }

    /** 段階 [stage] の行の中の文を, 読み上げの順に並べたリスト (段階の名前, 状態の名前, ...). */
    private fun stageRowTexts(stage: String): List<String> {
        val rows = composeRule.onAllNodes(hasText(stage, substring = true) and hasClickAction()).fetchSemanticsNodes()
        val row = rows.firstOrNull() ?: error("段階「$stage」の行がありません")
        return row.config[SemanticsProperties.Text].map { it.text }
    }

    private companion object {
        /** QR コードに載る宛先の名前 (`--mobile-host` に渡す名前と同じ). */
        const val STUDIO_HOST = "studio-e2e.ts.net"

        /** エミュレータから見た, 動かしている Mac (CI のランナー) の 127.0.0.1. */
        const val EMULATOR_HOST_ADDRESS = "10.0.2.2"

        /** `scripts/studio-e2e.sh` が作るサンプルの問題の名前. */
        const val PROBLEM_NAME = "解約の引き止め"

        /** ML-Studio の API が返す段階の状態と, アプリが出す状態の名前. */
        val STATE_NAMES = mapOf(
            "skip" to "不要",
            "blocked" to "前提が不足",
            "running" to "実行中",
            "stale" to "古い",
            "done" to "済み",
            "none" to "未着手",
        )

        /** 動き続ける学習 (エポック 10 万) のカードのエポックの文. */
        val EPOCH_PATTERN = Regex("""(\d+) / 100000""")
    }
}
