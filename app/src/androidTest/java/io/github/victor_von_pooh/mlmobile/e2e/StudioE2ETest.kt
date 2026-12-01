package io.github.victor_von_pooh.mlmobile.e2e

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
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
 * (`scripts/studio-e2e.sh`. 接続コードと見本の問題を用意してから動かす). 接続コードは instrumentation の引数
 * `studioCode` と `studioPort` で受け取る. 引数が無いとき (手元や android-ui の全部の実行) は何もせず飛ばす.
 *
 * エミュレータは Mac の 127.0.0.1 に `10.0.2.2` で届く. アプリは平文の http を `*.ts.net` の名前にだけ
 * 許す (network_security_config) ので, 名前は QR コードと同じ [STUDIO_HOST] のまま, 名前の引き方だけを
 * このテストで `10.0.2.2` に替える. アプリの設定や接続先の検査は緩めない.
 *
 * 学習と推論は回さない. 学習のタブと結果のタブと写真のタブは, 問題を作っただけの ML-Studio の「まだ無い」
 * 状態の一覧が, 誤りを出さずに出ることを見る (本物の学習は重く, 写真の推論の通しは手元の Pixel 8 で確認する).
 */
@RunWith(AndroidJUnit4::class)
class StudioE2ETest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val args = InstrumentationRegistry.getArguments()
    private val code: String? = args.getString("studioCode")
    private val port: String = args.getString("studioPort") ?: "8760"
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

        // 3. 問題のタブ: 見本の問題が一覧に出て, 選べる
        waitForText(PROBLEM_NAME, substring = true)
        // 札の上の余白を押す (段階の行は別に押せるので, 札の真ん中を押すと段階の行に当たる)
        composeRule.onNode(hasText(PROBLEM_NAME, substring = true) and hasClickAction())
            .performTouchInput { click(Offset(centerX, 8.dp.toPx())) }
        composeRule.onNodeWithText("選択中", substring = true).assertIsDisplayed()

        // 4. 学習のタブ: 選んだ問題の名前と, 学習がまだ無い案内
        openTab("学習", "学習の進み具合")
        waitForText("この問題の学習はまだありません", substring = true)
        composeRule.onNodeWithText("問題: $PROBLEM_NAME").assertIsDisplayed()

        // 5. 結果のタブ: 推論の結果がまだ無い案内
        openTab("結果", "結果の要約")
        waitForText("まだ推論の結果がありません", substring = true)

        // 6. 写真のタブ: 写真を受け付ける一式がまだ無い案内
        openTab("写真", "写真で推論")
        waitForText("この問題に写真を受け付ける一式がありません", substring = true)

        // 7. 問題のタブへ戻っても, 選んだ問題が残っている
        openTab("問題", "問題の一覧と進み")
        composeRule.onNodeWithText("選択中", substring = true).assertIsDisplayed()
    }

    private fun exists(text: String, substring: Boolean = false): Boolean =
        composeRule.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    /** [text] が出るのを待つ. 出なければ待ちの上限で落ちる (画面の読み込みは本物の通信なので長めに待つ). */
    private fun waitForText(text: String, substring: Boolean = false) {
        composeRule.waitUntil(30_000) { exists(text, substring) }
    }

    /** 下のタブ [tab] を押し, 画面の見出し [title] が出て, タブに印が付くのを確かめる. */
    private fun openTab(tab: String, title: String) {
        composeRule.onNodeWithText(tab).performClick()
        waitForText(title)
        composeRule.onNodeWithText(tab).assertIsSelected()
    }

    private companion object {
        /** QR コードに載る宛先の名前 (`--mobile-host` に渡す名前と同じ). */
        const val STUDIO_HOST = "studio-e2e.ts.net"

        /** エミュレータから見た, 動かしている Mac (CI のランナー) の 127.0.0.1. */
        const val EMULATOR_HOST_ADDRESS = "10.0.2.2"

        /** `scripts/studio-e2e.sh` が作る見本の問題の名前. */
        const val PROBLEM_NAME = "解約の引き止め"
    }
}
