package io.github.victor_von_pooh.mlmobile.e2e

import android.app.Notification
import android.app.NotificationManager
import android.service.notification.StatusBarNotification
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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import io.github.victor_von_pooh.mlmobile.data.PollResult
import io.github.victor_von_pooh.mlmobile.data.fetchProblems
import io.github.victor_von_pooh.mlmobile.navigation.MLMobileNavHost
import io.github.victor_von_pooh.mlmobile.notification.trainingEventsPollerOf
import io.github.victor_von_pooh.mlmobile.notificationPermissionRule
import io.github.victor_von_pooh.mlmobile.shortcut.ShortcutTarget
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectStatus
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectViewModel
import io.github.victor_von_pooh.mlmobile.ui.problems.clickCardHeader
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.widget.WidgetProblem
import io.github.victor_von_pooh.mlmobile.widget.connectionKeyOf
import io.github.victor_von_pooh.mlmobile.widget.widgetText
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArraySet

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
 * 7. 今使っている B を削除すると A に替わる. 最後の 1 件の A を削除すると, 接続の画面に「QR コードを読み取る」が表示される
 *
 * 上の流れの途中で, 切り替えた後の写真の履歴の消去と, ショートカットで開く学習のタブも確認する.
 * 写真の履歴は, 推論の代わりに履歴の保存先へ直接 1 件追加し, 切り替えた後に保存先が空になることを確認する (推論は StudioE2ETest で確認する).
 *
 * 別のテストで, 次の 3 つを確認する.
 * - 切り替えた後のウィジェットと通知: 下の [widgetAndNotificationsFollowTheActiveStudioAfterSwitching] の KDoc に書く
 * - 5 件の上限: 同じ ML-Studio を別の名前 (studio-e2e-c.ts.net など) で追加して 5 件にし, 6 件目は上限のエラーになる. 切り替えた直後の Activity の再作成も確認する
 * - 接続の画面の「接続先を削除」: 今使っている ML-Studio に接続できないとき (名前解決を失敗させる), もう一方に切り替わる. 接続の画面を開いたままショートカットを使った場合も確認する
 */
@RunWith(AndroidJUnit4::class)
class StudioMultiE2ETest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** 通知を許可しておく (API 33 以降のエミュレータは既定で未許可のため). */
    @get:Rule
    val permission: TestRule = notificationPermissionRule()

    private val args = InstrumentationRegistry.getArguments()
    private val portA: String? = args.getString("studioMultiPortA")
    private val controlA: String = args.getString("studioMultiControlA") ?: "8780"
    private val portB: String = args.getString("studioMultiPortB") ?: "8771"
    private val controlB: String = args.getString("studioMultiControlB") ?: "8781"
    private val problemA: String = args.getString("studioMultiProblemA") ?: "総菜を作る量"
    private val problemB: String = args.getString("studioMultiProblemB") ?: "解約の引き止め"
    private lateinit var container: AppContainer
    private lateinit var dns: Dns
    private lateinit var okClient: OkHttpClient
    private var shown = 0

    /** 名前解決を失敗させる ML-Studio の名前 (接続できない状態にする). */
    private val unreachable = CopyOnWriteArraySet<String>()

    private val urlA get() = "http://$HOST_A:$portA"
    private val urlB get() = "http://$HOST_B:$portB"

    /** 名前が [host] の ML-Studio の宛先. B だけ別のポートで, ほかは A と同じ ML-Studio を別の名前で指す. */
    private fun urlOf(host: String) = if (host == HOST_B) urlB else "http://$host:$portA"

    @Before
    fun setUp() {
        assumeTrue("実際の ML-Studio の引数 (studioMultiPortA) が無いのでスキップする", portA != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = EmulatorDns(ALL_HOSTS, unreachable)
        dns = resolver
        // 接続できない状態にするとき, 使い回している接続を破棄できるよう, 接続のプール (connectionPool) を持っておく
        okClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).dns(resolver).build()
        val engine = OkHttp.create { preconfigured = okClient }
        container = AppContainer(context, engine)
        // 前のテストが保存した接続先を全て削除する
        clearAllStudios()
    }

    @After
    fun tearDown() {
        if (portA != null) clearAllStudios()
    }

    private fun clearAllStudios() = runBlocking {
        // clear は今使っている 1 件しか消さないので, 保存済みの接続先を 1 件ずつ削除する
        for (studio in container.connectionStore.studios.first()) container.connectionStore.remove(studio.url)
        container.connectionStore.clear()
    }

    @Test
    fun addsSwitchesAndRemovesStudiosAgainstRealStudios() {
        // 1. A に接続し, 接続した後の画面を開く
        pair(HOST_A, portA!!, controlA)
        showApp()
        waitForText("問題の一覧と進捗")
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
        waitForText("問題の一覧と進捗")
        waitForText(problemB, substring = true)
        assertTrue("B に接続したのに A の問題が表示されています", !exists(problemA, substring = true))
        selectProblem(problemB)
        // 写真の履歴を 1 件作る. 推論の代わりに履歴の保存先へ直接追加する
        val problemBId = (runBlocking { container.studioClient.fetchProblems() } as ApiResult.Ok).value
            .first { it.name?.contains(problemB) == true }.id
        runBlocking {
            container.photoHistory.add(
                PhotoHistoryEntry(id = "e2e-history-1", problemId = problemBId, problemName = problemB, bundleId = "e2e", savedAtMillis = System.currentTimeMillis()),
                null,
            )
        }
        assertEquals(1, runBlocking { container.photoHistory.observe(problemBId).first().size })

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
        waitForText("問題の一覧と進捗", timeoutMillis = LONG_WAIT)
        waitForText(problemA, substring = true, timeoutMillis = LONG_WAIT)
        assertTrue("切り替えた後に B の問題が残っています", !exists(problemB, substring = true))
        assertTrue("切り替えた後に問題が選ばれたままです", !exists("選択中", substring = true))
        // 2. 切り替えると, 前の ML-Studio の写真の履歴は消える
        assertEquals(0, runBlocking { container.photoHistory.observe(problemBId).first().size })

        // 3. 切り替えた後にショートカットの「学習」を使うと, 学習のタブが開く. 前に選んでいた B の問題は表示されない
        container.shortcutRequests.post(ShortcutTarget.Training)
        waitForText("学習の進捗", timeoutMillis = LONG_WAIT)
        waitForText("問題のタブで問題を選んでください。")
        assertTrue("ショートカットで B の問題が復元されています", !exists(problemB, substring = true))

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

        // 6. B を追加し直す (削除した後なので, 新しい 1 件として追加される)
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
        waitForText("問題の一覧と進捗", timeoutMillis = LONG_WAIT)
        waitForText(problemA, substring = true, timeoutMillis = LONG_WAIT)
        assertTrue("B を削除した後に B の問題が残っています", !exists(problemB, substring = true))
        // 設定から削除したときも, 黙って替えずに案内を問題のタブに表示する
        composeRule.waitUntil(LONG_WAIT) {
            composeRule.onAllNodes(hasText("を削除して", substring = true) and hasText("に接続しました", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }

        // 7. 最後の 1 件の A を削除すると, 接続の画面に戻って「QR コードを読み取る」が表示される
        openSettings()
        scrollToAndWaitDisplayed(hasText(urlA))
        assertEquals(listOf(urlA), rowUrls())
        removeButtonOf(urlA).performScrollTo().performClick()
        waitUntilDisplayed("この ML-Studio を削除しますか")
        dialogButton("削除する").performClick()
        waitForText("QR コードを読み取る", timeoutMillis = LONG_WAIT)
        assertTrue("全て削除したのに設定の画面が残っています", !exists("接続先"))
    }

    @Test
    fun limitsStudiosToFiveAndKeepsConsistentWhenRecreatedRightAfterSwitching() {
        // A と B に, A と同じ ML-Studio を別の名前 (C, D, E) で追加して 5 件にする. 起動する ML-Studio は増やさない
        pair(HOST_A, portA!!, controlA)
        pair(HOST_B, portB, controlB)
        for (host in listOf(HOST_C, HOST_D, HOST_E)) pair(host, portA, controlA)
        showApp()
        waitForText("問題の一覧と進捗")
        openSettings()
        val expected = listOf(HOST_E, HOST_D, HOST_C, HOST_B, HOST_A).map(::urlOf)
        scrollToAndWaitDisplayed(hasText(urlOf(HOST_A)))
        assertEquals(expected, rowUrls())

        // 5. 5 件のとき, 設定の「新しい ML-Studio を追加」の代わりに上限の案内が表示される
        scrollToAndWaitDisplayed(hasText("保存できるのは 5 件までです", substring = true))
        assertTrue("5 件なのに「新しい ML-Studio を追加」が表示されています", !exists("新しい ML-Studio を追加"))

        // 5. 6 件目を読み取ると上限のエラーになり, 保存済みの接続先は変わらない
        val status = pairStatus(HOST_F, portA, controlA)
        assertTrue("6 件目が上限のエラーになっていません: $status", status is ConnectStatus.Failed && status.problem == ConnectProblem.StudioLimit)
        assertEquals(5, runBlocking { container.connectionStore.studios.first().size })
        assertEquals(expected, rowUrls())
        assertTrue(isActiveRow(urlOf(HOST_E)))

        // 7. 確認ダイアログの「切り替える」をタップした直後に Activity を作り直す (回転と同じ). 作り直した後も保存済みの接続先は 5 件で, 今使っているのは 1 件だけ
        // 切り替えが途中で止まっても, 切り替える前の E か切り替え先の D のどちらかの 1 件が今使っている行になる
        val before = urlOf(HOST_E)
        val target = urlOf(HOST_D)
        switchButtons()[0].performScrollTo().performClick()
        waitUntilDisplayed("ML-Studio を切り替えますか")
        dialogButton("切り替える").performClick()
        composeRule.activityRule.scenario.recreate()
        showApp()
        // 今使っている ML-Studio の問題のタブが開き, その ML-Studio の問題の一覧が表示される
        waitForText("問題の一覧と進捗", timeoutMillis = LONG_WAIT)
        waitForText(problemA, substring = true, timeoutMillis = LONG_WAIT)
        openSettings()
        scrollToAndWaitDisplayed(hasText(urlOf(HOST_A)))
        val rows = rowUrls()
        assertEquals(expected.toSet(), rows.toSet())
        assertEquals(5, rows.size)
        assertEquals(1, rows.count { isActiveRow(it) })
        assertTrue("今使っている行が先頭ではありません", isActiveRow(rows.first()))
        assertTrue("今使っている行が切り替え前でも切り替え先でもありません: ${rows.first()}", rows.first() == before || rows.first() == target)
        assertEquals(4, switchButtons().fetchSemanticsNodes().size)
    }

    /**
     * 接続プールの接続を全て消す. 名前解決を失敗させても, 前に開いた接続が残っていると, それを使い回して届いてしまうため.
     * 追加した直後は, 名前の表を読む処理 (`GET /names`) などが裏で通信していることがある. 使用中の接続は [okhttp3.ConnectionPool.evictAll] で
     * 消えず, 通信が終わってからプールに戻るので, 接続が 0 になるまで消し直す.
     */
    private fun dropPooledConnections() {
        val deadline = System.currentTimeMillis() + LONG_WAIT
        while (true) {
            okClient.connectionPool.evictAll()
            if (okClient.connectionPool.connectionCount() == 0) return
            assertTrue("接続プールの接続が消えませんでした", System.currentTimeMillis() < deadline)
            Thread.sleep(100)
        }
    }

    @Test
    fun forgetsUnreachableActiveStudioFromConnectScreenWithoutOpeningShortcutTab() {
        // A と B を追加する (B が今使っている方). その後, B の名前解決を失敗させ, 接続できない状態にする
        pair(HOST_A, portA!!, controlA)
        pair(HOST_B, portB, controlB)
        unreachable.add(HOST_B)
        dropPooledConnections()

        // アプリを開くと B に接続できず, 接続の画面で止まる. 「接続先を削除」が表示される
        showApp()
        waitForText("接続先を削除", timeoutMillis = LONG_WAIT)

        // 12. 接続の画面を開いたままショートカットの「学習」を使っても, 接続の画面のまま
        container.shortcutRequests.post(ShortcutTarget.Training)
        // 要求が処理される時間を見込み, 数秒の間, 接続の画面のままであることを確認する
        var moved = false
        try {
            composeRule.waitUntil(SHORT_WAIT) {
                moved = !exists("接続先を削除") || exists("学習の進捗")
                moved
            }
        } catch (_: androidx.compose.ui.test.ComposeTimeoutException) {
            // 数秒の間, 移らなかった (期待どおり)
        }
        assertTrue("接続の画面なのに別の画面に移っています", !moved)

        // 6. 「接続先を削除」で B が消え, もう一方の A に接続する. 「何も無い」状態にならず, 案内が表示され, 問題のタブが開く
        // 確認のダイアログで「削除する」をタップしてから消える
        composeRule.onNodeWithText("接続先を削除").performClick()
        waitUntilDisplayed("この ML-Studio を削除しますか")
        composeRule.onNode(hasText("削除する") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        // 保存済みの接続先に接続できたので, 問題を見る操作なしで, 問題のタブがそのまま開く
        waitForText("問題の一覧と進捗", timeoutMillis = LONG_WAIT)
        // 案内は 1 つの文 (「…」を削除して, 「…」に接続しました). 接続の画面から引き継いで, 問題のタブに残る
        composeRule.waitUntil(LONG_WAIT) {
            composeRule.onAllNodes(hasText("を削除して", substring = true) and hasText("に接続しました", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        waitForText(problemA, substring = true, timeoutMillis = LONG_WAIT)
        assertTrue("A に切り替わったのに QR コードを読み取る案内になっています", !exists("QR コードを読み取る"))

        // 13. 削除で保持していたショートカットの要求は破棄される. 問題のタブのままで, 学習のタブへは移らない
        assertNull(container.shortcutRequests.request.value)
        assertTrue("学習のタブが開いています", !exists("学習の進捗"))

        // 6. 設定を開くと, 保存済みの接続先は A の 1 件になっている
        openSettings()
        scrollToAndWaitDisplayed(hasText(urlA))
        assertEquals(listOf(urlA), rowUrls())
        assertTrue(isActiveRow(urlA))
    }

    /**
     * 切り替えた後に, ウィジェットの内容と通知が新しい ML-Studio のものになることを確認する.
     *
     * ホーム画面にウィジェットを置く操作と, 通知シェードでの操作は使わない. 代わりに次の処理を直接呼ぶ.
     * - ウィジェットの内容: [io.github.victor_von_pooh.mlmobile.widget.TrainingWidgetUpdater] が実際の ML-Studio から学習の状態を読み, [widgetText] が文にする
     * - 通知: 実際のワーカーと同じ構成の Poller ([trainingEventsPollerOf]) が, 実際の ML-Studio で完了した学習から通知を表示する.
     *   表示された通知は NotificationManager の `activeNotifications` から読む
     *
     * A の学習は, `studio-e2e-server.py` の `/train` で任意のタイミングで完了させる (数エポックの学習が完了するまで待つ).
     * 流れは次のとおり.
     * 1. B を今使う状態にする. B を確認した後に A の学習が完了しても, 通知は表示されない
     * 2. A に切り替える. 切り替える前に完了した学習は通知されない. A の問題を選ぶと, ウィジェットに A の問題の名前が表示される
     * 3. A の学習が完了し, A の通知が表示される
     * 4. B に切り替える. 通知は残る. ウィジェットに A の問題は表示されず, B の問題を選ぶと B の問題の名前が表示される
     * 5. A の通知の PendingIntent を送ると, アプリが保存した開く要求に A の接続先のキーが含まれる.
     *    この要求は, B に接続したテスト側の画面に手動で渡す. 画面は要求を使わずに削除し, 問題の選択を変えず, 学習のタブも開かない
     *
     * 実際の Activity が要求を保存する部分と, 実際の画面が要求を削除する部分を, 1 つの流れでは確認しない.
     * 要求を保存する部分は [io.github.victor_von_pooh.mlmobile.notification.OpenRequestIntentTest] が, 画面が削除する部分はこのテストの手動の受け渡しが確認する.
     * ウィジェットの確認では, [io.github.victor_von_pooh.mlmobile.widget.TrainingWidgetUpdater.refresh] をテストが明示的に呼ぶ.
     * 接続先の変更を受けて自動で更新されるきっかけ (`watchConnection`) は, このテストでは確認しない.
     */
    @Test
    fun widgetAndNotificationsFollowTheActiveStudioAfterSwitching() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.cancelAll()
        val app = context.applicationContext as MLMobileApplication
        app.container.trainingOpenRequests.clear()
        val keyA = connectionKeyOf(urlA)
        val keyB = connectionKeyOf(urlB)
        try {
            // 1. A, B の順に追加し, B を今使う状態にする
            pair(HOST_A, portA!!, controlA)
            pair(HOST_B, portB, controlB)
            val poller = trainingEventsPollerOf(context, container)
            // 最初の確認は基準の時刻を保存するだけ
            assertEquals(PollResult.Started, runBlocking { poller.poll() })

            // 使っていない A の学習が完了しても, B を使っている間は通知が表示されない
            val firstJob = trainOnA()
            assertEquals(0, shownBy(runBlocking { poller.poll() }))
            assertEquals(0, awaitShown(notifications, 0).size)

            // 2. A に切り替える. 切り替える前に完了した学習 (firstJob) は通知されない
            switchTo(urlA)
            assertEquals(PollResult.Started, runBlocking { poller.poll() })
            assertEquals(0, shownBy(runBlocking { poller.poll() }))
            assertEquals(0, awaitShown(notifications, 0).size)
            // A の問題を選ぶと, ウィジェットに A の問題の名前が表示される
            val problemOfA = selectInWidget(problemA, keyA)
            assertTrue("ウィジェットに A の問題が表示されません", widgetProblemLine().contains(problemOfA.name))

            // 3. A の学習が完了すると, A の通知が表示される
            val secondJob = trainOnA()
            assertTrue(firstJob != secondJob)
            assertEquals(1, shownBy(runBlocking { poller.poll() }))
            val note = awaitShown(notifications, 1).single()
            assertEquals(secondJob, note.tag)
            assertEquals("学習が終わりました。", note.notification.extras.getString(Notification.EXTRA_TITLE))
            assertTrue(note.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains(problemA))

            // 4. B に切り替える. A の通知は残る
            switchTo(urlB)
            assertEquals(1, awaitShown(notifications, 1).size)
            // 切り替えると, A の問題はウィジェットから消える (問題を選び直すまで問題の無い状態になる)
            runBlocking { container.widgetUpdater.refresh() }
            assertEquals(null, runBlocking { container.widgetStore.problem() })
            runBlocking { container.widgetUpdater.load() }
            assertFalse("切り替えた後のウィジェットに A の問題が残っています", widgetProblemLine().contains(problemA))
            // B の問題を選ぶと, ウィジェットに B の問題の名前が表示される
            val problemOfB = selectInWidget(problemB, keyB)
            val line = widgetProblemLine()
            assertTrue("ウィジェットに B の問題が表示されません: $line", line.contains(problemOfB.name))
            assertFalse(line.contains(problemA))
            // B の確認では, A の通知は増えない
            assertEquals(PollResult.Started, runBlocking { poller.poll() })
            assertEquals(1, awaitShown(notifications, 1).size)

            // 5. A の通知をタップする. 開く要求に A の接続先のキーが含まれ, B では開かない
            val request = tapAndReadOpenRequest(app, note)
            assertEquals(keyA, request.connection)
            assertEquals(secondJob, request.jobId)
            assertFalse("A の通知の要求が B で開く要求になっています", request.isFor(keyB))
            // B に接続した画面に要求を渡すと, 要求は使われずに削除される. 問題の選択は変わらず, 学習のタブも開かない
            container.trainingOpenRequests.post(request)
            showApp()
            waitForText("問題の一覧と進捗", timeoutMillis = LONG_WAIT)
            waitForText(problemB, substring = true, timeoutMillis = LONG_WAIT)
            composeRule.waitUntil(LONG_WAIT) { container.trainingOpenRequests.request.value == null }
            composeRule.waitForIdle()
            assertTrue("A の通知で学習のタブが開きました", !exists("学習の進捗"))
            assertTrue("A の通知で問題が選ばれました", !exists("選択中", substring = true))
        } finally {
            app.container.trainingOpenRequests.clear()
            notifications.cancelAll()
            finishOpenedActivities()
            runBlocking { container.widgetStore.clear() }
        }
    }

    /** A で数エポックの学習を実行し, 完了したジョブの ID を返す. */
    private fun trainOnA(): String {
        val client = OkHttpClient.Builder().dns(dns).readTimeout(java.time.Duration.ofSeconds(170)).build()
        val request = Request.Builder().url("http://$HOST_A:$controlA/train").build()
        client.newCall(request).execute().use { response ->
            val body = response.body.string().trim()
            check(response.isSuccessful) { "A の学習を実行できませんでした (${response.code}): $body" }
            return body
        }
    }

    /** 保存済みの接続先から [url] に切り替え, 切り替わったことを確認する. 画面のダイアログを使う切り替えは, 別のテストで確認する. */
    private fun switchTo(url: String) {
        val result = runBlocking { container.connectionStore.switchTo(url) }
        assertEquals(io.github.victor_von_pooh.mlmobile.data.SwitchResult.Switched, result)
    }

    /** 今使っている ML-Studio の問題 [name] を, アプリで選んだときと同じように, 問題をウィジェットに保存する. その後, 学習の状態を読む. 保存した問題を返す. */
    private fun selectInWidget(name: String, connectionKey: Int): WidgetProblem {
        val found = (runBlocking { container.studioClient.fetchProblems() } as ApiResult.Ok).value
            .first { it.name?.contains(name) == true }
        val problem = WidgetProblem(found.id, found.name.orEmpty(), connectionKey)
        runBlocking {
            container.widgetStore.saveProblem(problem)
            container.widgetUpdater.load()
        }
        return problem
    }

    /** ウィジェットに表示される「問題: 〈名前〉」の行. 問題の名前が表示されない状態では空の文字列. */
    private fun widgetProblemLine(): String {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val snapshot = runBlocking { container.widgetStore.snapshot() }
        return widgetText(snapshot, container.screenNames.names.value).problem?.resolve(context).orEmpty()
    }

    /** アプリが送った通知が [count] 件になるまで最大 10 秒待ち, そのときの通知を返す. Android が自動で追加するグループのサマリーは数えない. */
    private fun awaitShown(manager: NotificationManager, count: Int): List<StatusBarNotification> {
        fun shown() = manager.activeNotifications.filter { (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
        val deadline = System.currentTimeMillis() + 10_000
        var notes = shown()
        while (notes.size != count && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
            notes = shown()
        }
        return notes
    }

    /** 通知をタップしたときと同じように PendingIntent を送り, アプリが保存した開く要求を読む. 開いた Activity は閉じる. */
    private fun tapAndReadOpenRequest(app: MLMobileApplication, note: StatusBarNotification): io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequest {
        note.notification.contentIntent.send()
        val deadline = System.currentTimeMillis() + 10_000
        while (app.container.trainingOpenRequests.request.value == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
        }
        val request = app.container.trainingOpenRequests.request.value
        app.container.trainingOpenRequests.clear()
        finishOpenedActivities()
        return checkNotNull(request) { "通知をタップしても開く要求が届きません" }
    }

    /** 通知のタップで開いた MainActivity を閉じる (テストの画面に戻す). テスト自身の Activity は閉じない. */
    private fun finishOpenedActivities() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (stage in Stage.values()) {
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage)
                    .filter { it is io.github.victor_von_pooh.mlmobile.MainActivity }
                    .forEach { it.finish() }
            }
        }
    }

    /**
     * 実際の ML-Studio から新しい接続コードを取得し, QR コードを読み取った後と同じ処理で追加する.
     * 処理の内容は, 中身の解析, 接続コードの交換, 情報の取得, 保存の順. 接続して保存するまで待つ.
     */
    private fun pair(host: String, port: String, control: String) {
        val status = pairStatus(host, port, control)
        check(status is ConnectStatus.Connected) { "$host に接続できませんでした: $status" }
    }

    /** [pair] と同じ手順で追加し, 終わった時点の接続の状態を返す (上限のエラーの確認に使う). */
    private fun pairStatus(host: String, port: String, control: String): ConnectStatus {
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
        return viewModel.state.value.status
    }

    /** 制御用のエンドポイントから, 新しい接続コードを 1 つ取得する (前のコードは使えなくなる). */
    private fun fetchCode(host: String, control: String): String = fetchCode(dns, host, control)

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
        val rows = ALL_HOSTS.map(::urlOf).mapNotNull { url ->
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

        /** 5 件の上限の確認で, A と同じ ML-Studio を別の名前で指すための名前 (C, D, E は保存し, F は 6 件目で上限のエラーになる). */
        const val HOST_C = "studio-e2e-c.ts.net"
        const val HOST_D = "studio-e2e-d.ts.net"
        const val HOST_E = "studio-e2e-e.ts.net"
        const val HOST_F = "studio-e2e-f.ts.net"
        val ALL_HOSTS = listOf(HOST_A, HOST_B, HOST_C, HOST_D, HOST_E, HOST_F)

        /** 接続の画面での再接続や, 実際の通信を含む画面遷移のタイムアウト. */
        const val LONG_WAIT = 60_000L

        /** 件数が落ち着くまでの短いタイムアウト. */
        const val SHORT_WAIT = 5_000L
    }

    /**
     * 確認の結果から, 表示した終わりの通知の件数を取り出す. 確認に成功しなかったときは失敗にする.
     * 件数だけを比べる (動いている学習の数や完了の印は ML-Studio の版と学習の進み方で変わるため).
     */
    private fun shownBy(result: PollResult): Int {
        assertTrue("確認に成功しませんでした: $result", result is PollResult.Checked)
        return (result as PollResult.Checked).shown
    }
}
