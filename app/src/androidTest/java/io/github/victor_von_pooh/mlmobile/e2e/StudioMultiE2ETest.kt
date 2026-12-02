package io.github.victor_von_pooh.mlmobile.e2e

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.navigation.MLMobileNavHost
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectStatus
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectViewModel
import io.github.victor_von_pooh.mlmobile.ui.problems.clickCardHeader
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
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
 * 実際の ML-Studio を 2 台 (A と B) 使って, 設定の「接続先」の追加, 切り替え, 削除を確認する.
 *
 * `scripts/studio-e2e-multi.sh` が, ポートとデータのディレクトリを分けた 2 台を起動する.
 * A の問題は「総菜を作る量」, B の問題は「解約の引き止め」で, 切り替えた後に問題の一覧が入れ替わることを確認する.
 * 接続コードは使い捨てなので, 必要になるたびに `scripts/studio-e2e-server.py` のエンドポイントから新しいコードを取得する.
 * instrumentation の引数 (`studioMultiPortA` など) が無いとき (手元や android-ui の全部の実行) は何もせずスキップする.
 *
 * QR コードをカメラで読み取る部分は, 端末が無いと確認できない.
 * そこで, 読み取った後の処理 (中身の解析, 接続コードの交換, 保存) には [ConnectViewModel.onScanned] で直接渡す.
 * 設定の「新しい ML-Studio を追加」は, タップせずに表示だけ確認する.
 * 名前解決の差し替えは [StudioE2ETest] と同じにする. アプリの設定や宛先の検査は緩めない.
 *
 * 確認する順は次のとおり.
 * 1. A に接続し, 設定の「接続先」に A だけが「今使っています」で表示される. 「切り替える」は表示されず, 「新しい ML-Studio を追加」が表示される
 * 2. 設定を開いたまま B を追加すると, B が先頭で「今使っています」, A が 2 行目で「切り替える」が付く
 * 3. アプリを開き直して B の問題の一覧が表示されることを確認し, B の問題を選ぶ
 * 4. A に切り替える. 「やめる」では何も変わらない. 「切り替える」で A の問題の一覧に替わり, 選んでいた問題は消える
 * 5. 今使っていない B を削除する. 「やめる」では何も消えず, 「削除する」で B が消えて A はそのまま
 * 6. B を追加し直し, もう一度 B の QR コードを読み取る. 同じ宛先は上書きになり, 件数は増えない
 * 7. 今使っている B を削除すると A に替わる. 最後の 1 件の A を削除すると, 接続の画面に「QR コードを読む」が表示される
 */
@RunWith(AndroidJUnit4::class)
class StudioMultiE2ETest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val args = InstrumentationRegistry.getArguments()
    private val portA: String? = args.getString("studioMultiPortA")
    private val controlA: String = args.getString("studioMultiControlA") ?: "8780"
    private val portB: String = args.getString("studioMultiPortB") ?: "8771"
    private val controlB: String = args.getString("studioMultiControlB") ?: "8781"
    private val problemA: String = args.getString("studioMultiProblemA") ?: "総菜を作る量"
    private val problemB: String = args.getString("studioMultiProblemB") ?: "解約の引き止め"
    private lateinit var container: AppContainer
    private lateinit var dns: Dns
    private var shown = 0

    private val urlA get() = "http://$HOST_A:$portA"
    private val urlB get() = "http://$HOST_B:$portB"

    @Before
    fun setUp() {
        assumeTrue("実際の ML-Studio の引数 (studioMultiPortA) が無いのでスキップする", portA != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                if (hostname == HOST_A || hostname == HOST_B) {
                    listOf(InetAddress.getByName(EMULATOR_HOST_ADDRESS))
                } else {
                    Dns.SYSTEM.lookup(hostname)
                }
        }
        dns = resolver
        val engine = OkHttp.create {
            config {
                followRedirects(false)
                followSslRedirects(false)
                dns(resolver)
            }
        }
        container = AppContainer(context, engine)
        // 前のテストが保存した接続先を削除する (今使っている 1 件だけ消えるので, 全て消えるまで繰り返す)
        clearAllStudios()
    }

    @After
    fun tearDown() {
        if (portA != null) clearAllStudios()
    }

    private fun clearAllStudios() = runBlocking {
        repeat(MAX_STUDIOS) { container.connectionStore.clear() }
    }

    @Test
    fun addsSwitchesAndRemovesStudiosAgainstRealStudios() {
        // 1. A に接続し, 接続した後の画面を開く
        pair(HOST_A, portA!!, controlA)
        showApp()
        waitForText("問題の一覧と進み")
        waitForText(problemA, substring = true)
        assertTrue("A に接続したのに B の問題が表示されています", !exists(problemB, substring = true))

        // 1. 設定の「接続先」: A だけが「今使っています」で表示される. 「切り替える」は表示されず, 「新しい ML-Studio を追加」が表示される
        openSettings()
        waitForText("接続先")
        scrollToAndWaitDisplayed(hasText(urlA))
        assertTrue(isActiveRow(urlA))
        // 行には名前と宛先の両方が表示される
        assertTrue("A の行に名前が表示されていません", rowHasName(urlA))
        assertEquals(1, rowUrls().size)
        assertTrue("1 件だけのときに「切り替える」が表示されています", switchButtons().fetchSemanticsNodes().isEmpty())
        scrollToAndWaitDisplayed(hasText("新しい ML-Studio を追加"))

        // 2. 設定を開いたまま B を追加する. B が先頭で「今使っています」, A が 2 行目で「切り替える」が付く
        pair(HOST_B, portB, controlB)
        composeRule.waitUntil(LONG_WAIT) { rowUrls() == listOf(urlB, urlA) }
        assertTrue(isActiveRow(urlB))
        assertTrue(!isActiveRow(urlA))
        assertEquals(1, switchButtons().fetchSemanticsNodes().size)

        // 3. アプリを開き直すと, B の問題の一覧が表示される. B の問題を選ぶ
        showApp()
        waitForText("問題の一覧と進み")
        waitForText(problemB, substring = true)
        assertTrue("B に接続したのに A の問題が表示されています", !exists(problemA, substring = true))
        selectProblem(problemB)

        // 4. A に切り替える. 確認のダイアログで「やめる」をタップしても何も変わらない
        openSettings()
        scrollToAndWaitDisplayed(hasText(urlA))
        switchButtons()[0].performScrollTo().performClick()
        waitUntilDisplayed("ML-Studio を切り替えますか")
        waitForText("写真の履歴と選んでいる問題は消えます", substring = true)
        dialogButton("やめる").performClick()
        composeRule.waitUntil(LONG_WAIT) { !exists("ML-Studio を切り替えますか") }
        assertEquals(listOf(urlB, urlA), rowUrls())
        assertTrue(isActiveRow(urlB))

        // 4. もう一度「切り替える」をタップし, ダイアログで「切り替える」をタップする. 接続の画面で再接続し, A の問題の一覧が表示される. 選んでいた問題は消える
        switchButtons()[0].performScrollTo().performClick()
        waitUntilDisplayed("ML-Studio を切り替えますか")
        dialogButton("切り替える").performClick()
        waitForText("問題の一覧と進み", timeoutMillis = LONG_WAIT)
        waitForText(problemA, substring = true, timeoutMillis = LONG_WAIT)
        assertTrue("切り替えた後に B の問題が残っています", !exists(problemB, substring = true))
        assertTrue("切り替えた後に問題が選ばれたままです", !exists("選択中", substring = true))

        // 5. 設定を開くと A が今使っている方になり, B は「切り替える」が付く
        openSettings()
        scrollToAndWaitDisplayed(hasText(urlB))
        assertTrue(isActiveRow(urlA))
        assertTrue(!isActiveRow(urlB))
        assertEquals(setOf(urlA, urlB), rowUrls().toSet())

        // 5. 今使っていない B を削除する. 確認のダイアログに名前と宛先が表示され, 「やめる」では何も消えない
        // 設定の行にも宛先が表示されているので, ダイアログの中に名前と宛先があることを確認する
        removeButtonOf(urlB).performScrollTo().performClick()
        waitUntilDisplayed("この ML-Studio を削除しますか")
        waitForDialogText("「ML-Studio」($urlB)")
        dialogButton("やめる").performClick()
        composeRule.waitUntil(LONG_WAIT) { !exists("この ML-Studio を削除しますか") }
        assertEquals(setOf(urlA, urlB), rowUrls().toSet())

        // 5. 「削除する」で B が一覧から消え, 今使っている A はそのまま
        removeButtonOf(urlB).performScrollTo().performClick()
        waitUntilDisplayed("この ML-Studio を削除しますか")
        dialogButton("削除する").performClick()
        composeRule.waitUntil(LONG_WAIT) { rowUrls() == listOf(urlA) }
        assertTrue(isActiveRow(urlA))
        assertTrue("1 件に戻ったのに「切り替える」が表示されています", switchButtons().fetchSemanticsNodes().isEmpty())
        scrollToAndWaitDisplayed(hasText("新しい ML-Studio を追加"))

        // 6. B を追加し直す (削除した後なので, 新しい 1 件として足される)
        pair(HOST_B, portB, controlB)
        composeRule.waitUntil(LONG_WAIT) { rowUrls() == listOf(urlB, urlA) }
        assertTrue(isActiveRow(urlB))

        // 6. B の接続コードを再発行し, もう一度読み取る. 同じ宛先なので上書きになり, 一覧の件数は増えない
        // 件数が 2 のまま落ち着くことを短く待ってから確認する
        pair(HOST_B, portB, controlB)
        composeRule.waitUntil(SHORT_WAIT) { rowUrls() == listOf(urlB, urlA) && removeButtons().fetchSemanticsNodes().size == 2 }
        composeRule.waitForIdle()
        assertEquals(listOf(urlB, urlA), rowUrls())
        assertTrue(isActiveRow(urlB))
        assertEquals(2, removeButtons().fetchSemanticsNodes().size)

        // 7. 今使っている B を削除すると, 確認のダイアログに「今使っています」が表示される. 削除すると A に替わり, A の問題の一覧が表示される
        removeButtonOf(urlB).performScrollTo().performClick()
        waitUntilDisplayed("この ML-Studio を削除しますか")
        waitForDialogText("は今使っています", substring = true)
        dialogButton("削除する").performClick()
        waitForText("問題の一覧と進み", timeoutMillis = LONG_WAIT)
        waitForText(problemA, substring = true, timeoutMillis = LONG_WAIT)
        assertTrue("B を削除した後に B の問題が残っています", !exists(problemB, substring = true))

        // 7. 最後の 1 件の A を削除すると, 接続の画面に戻って「QR コードを読む」が表示される
        openSettings()
        scrollToAndWaitDisplayed(hasText(urlA))
        assertEquals(listOf(urlA), rowUrls())
        removeButtonOf(urlA).performScrollTo().performClick()
        waitUntilDisplayed("この ML-Studio を削除しますか")
        dialogButton("削除する").performClick()
        waitForText("QR コードを読む", timeoutMillis = LONG_WAIT)
        assertTrue("全て削除したのに設定の画面が残っています", !exists("接続先"))
    }

    /**
     * 実際の ML-Studio から新しい接続コードを取得し, QR コードを読み取った後と同じ処理で追加する.
     * 処理の内容は, 中身の解析, 接続コードの交換, 情報の取得, 保存の順. 接続して保存するまで待つ.
     */
    private fun pair(host: String, port: String, control: String) {
        val code = fetchCode(host, control)
        val link = "mlstudio://connect?v=2&url=http%3A%2F%2F$host%3A$port&code=$code"
        lateinit var viewModel: ConnectViewModel
        composeRule.runOnUiThread {
            viewModel = ConnectViewModel(container.connectionStore, container.studioApi)
        }
        // ViewModel は作られた直後に, 保存済みの接続先の確認 (Loading と Checking) を始める. 終わる前に onScanned を呼ぶと, 結果が上書きされる
        composeRule.waitUntil(LONG_WAIT) {
            val status = viewModel.state.value.status
            status !is ConnectStatus.Loading && status !is ConnectStatus.Checking
        }
        composeRule.runOnUiThread { viewModel.onScanned(link) }
        composeRule.waitUntil(LONG_WAIT) {
            val status = viewModel.state.value.status
            status is ConnectStatus.Connected || status is ConnectStatus.Failed
        }
        val status = viewModel.state.value.status
        check(status is ConnectStatus.Connected) { "$host に接続できませんでした: $status" }
    }

    /** 制御用のエンドポイントから, 新しい接続コードを 1 つ取得する (前のコードは使えなくなる). */
    private fun fetchCode(host: String, control: String): String {
        val client = OkHttpClient.Builder().dns(dns).build()
        val request = Request.Builder().url("http://$host:$control/reissue").build()
        client.newCall(request).execute().use { response ->
            val body = response.body.string().trim()
            check(response.isSuccessful) { "新しい接続コードを取得できませんでした (${response.code}): $body" }
            return body
        }
    }

    /** 接続した後の画面を開き直す. 保存した接続先に接続し, 接続できたら問題のタブが開く. */
    private fun showApp() {
        // 画面遷移の状態 (バックスタック) は同じ位置のコンポーザブルに引き継がれるので, 開くたびに key を変えて作り直す
        shown += 1
        val generation = shown
        composeRule.runOnUiThread {
            composeRule.activity.setContent {
                key(generation) { MLMobileTheme { MLMobileNavHost(container = container) } }
            }
        }
    }

    /** 上の帯の歯車で設定を開く. */
    private fun openSettings() {
        composeRule.waitUntil(LONG_WAIT) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasContentDescription("設定を開く")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("設定を開く").performClick()
        waitForText("接続先", timeoutMillis = LONG_WAIT)
    }

    /** 問題のタブで [name] の問題を選ぶ. */
    private fun selectProblem(name: String) {
        composeRule.onNode(hasText(name, substring = true) and hasClickAction()).clickCardHeader()
        waitUntilDisplayed("選択中", substring = true)
    }

    /** 接続先の行 (名前, 宛先, 「今使っています」を 1 つにまとめた行) の宛先を, 上から順に並べる. */
    private fun rowUrls(): List<String> {
        val rows = listOf(urlA, urlB).mapNotNull { url ->
            composeRule.onAllNodes(hasText(url)).fetchSemanticsNodes().firstOrNull()?.let { url to it.boundsInRoot.top }
        }
        return rows.sortedBy { it.second }.map { it.first }
    }

    /** 宛先 [url] の行に, ML-Studio の名前も表示されているか. */
    private fun rowHasName(url: String): Boolean =
        composeRule.onAllNodes(hasText(url) and hasText("ML-Studio")).fetchSemanticsNodes().isNotEmpty()

    private fun isActiveRow(url: String): Boolean =
        composeRule.onAllNodes(hasText(url) and hasText("今使っています")).fetchSemanticsNodes().isNotEmpty()

    /** 行の「切り替える」のボタン (ダイアログの同じ文字のボタンは含めない). */
    private fun switchButtons() =
        composeRule.onAllNodes(hasText("切り替える") and hasClickAction() and hasAnyAncestor(isDialog()).not())

    /** 行の「削除」のボタン (ダイアログの「削除する」は文字が違うので含まれない). */
    private fun removeButtons() = composeRule.onAllNodes(hasText("削除") and hasClickAction())

    /** 宛先 [url] の行の「削除」のボタン. ボタンは行と同じ並び順なので, 行の順番で選ぶ. */
    private fun removeButtonOf(url: String): androidx.compose.ui.test.SemanticsNodeInteraction {
        val index = rowUrls().indexOf(url)
        check(index >= 0) { "$url の行がありません" }
        return removeButtons()[index]
    }

    /** ダイアログの中のボタン. 行の同じ文字のボタンと区別する. */
    private fun dialogButton(text: String) =
        composeRule.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))

    /** ダイアログの中に [text] が表示されるのを待つ (設定の行にも同じ宛先があるので, ダイアログの中だけを見る). */
    private fun waitForDialogText(text: String, substring: Boolean = true) {
        composeRule.waitUntil(30_000) {
            composeRule.onAllNodes(hasText(text, substring = substring) and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun exists(text: String, substring: Boolean = false): Boolean =
        composeRule.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    /** [text] が表示されるのを待つ. 表示されなければタイムアウトでテストが失敗する. */
    private fun waitForText(text: String, substring: Boolean = false, timeoutMillis: Long = 30_000) {
        try {
            composeRule.waitUntil(timeoutMillis) { exists(text, substring) }
        } catch (error: androidx.compose.ui.test.ComposeTimeoutException) {
            // 失敗したときに画面の状態が分かるよう, 表示されている文を添える
            throw AssertionError("「$text」が表示されませんでした. 画面の文: ${visibleTexts()}", error)
        }
    }

    /** 画面に表示されている文を全て集める (失敗したときの手がかり). */
    private fun visibleTexts(): List<String> =
        composeRule.onAllNodes(androidx.compose.ui.test.hasText("", substring = true)).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    /** [text] が画面に表示されるのを待つ (ノードが作られてから表示されるまでの時間差を待つ). */
    private fun waitUntilDisplayed(text: String, substring: Boolean = false) {
        composeRule.waitUntil(30_000) {
            try {
                composeRule.onNode(hasText(text, substring = substring)).assertIsDisplayed()
                true
            } catch (_: AssertionError) {
                false
            } catch (_: IllegalStateException) {
                false
            }
        }
    }

    /** [matcher] のノードが表示されるまで, スクロールしながら待つ. */
    private fun scrollToAndWaitDisplayed(matcher: SemanticsMatcher) {
        composeRule.waitUntil(30_000) {
            try {
                composeRule.onNode(matcher).performScrollTo().assertIsDisplayed()
                true
            } catch (_: AssertionError) {
                false
            } catch (_: IllegalStateException) {
                false
            }
        }
    }

    private companion object {
        /** QR コードに載る宛先の名前. A と B は名前で区別する (`--mobile-host` に渡す名前と同じ). */
        const val HOST_A = "studio-e2e-a.ts.net"
        const val HOST_B = "studio-e2e-b.ts.net"

        /** エミュレータから見た, 動かしている Mac (CI のランナー) の 127.0.0.1. */
        const val EMULATOR_HOST_ADDRESS = "10.0.2.2"

        /** 接続の画面での再接続や, 実際の通信を含む画面遷移のタイムアウト. */
        const val LONG_WAIT = 60_000L

        /** 件数が落ち着くまでの短いタイムアウト. */
        const val SHORT_WAIT = 5_000L

        /** 保存できる ML-Studio の件数の上限 (前のテストの残りを全て消す回数). */
        const val MAX_STUDIOS = 5
    }
}
