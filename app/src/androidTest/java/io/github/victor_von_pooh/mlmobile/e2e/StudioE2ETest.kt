package io.github.victor_von_pooh.mlmobile.e2e

import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import io.github.victor_von_pooh.mlmobile.data.TRAIN_LOSS_SERIES
import io.github.victor_von_pooh.mlmobile.ui.training.curveSeriesLabel
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentProviderClient
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.core.app.ActivityOptionsCompat
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.PollResult
import io.github.victor_von_pooh.mlmobile.navigation.MLMobileNavHost
import io.github.victor_von_pooh.mlmobile.notification.trainingEventsPollerOf
import io.github.victor_von_pooh.mlmobile.notificationPermissionRule
import io.github.victor_von_pooh.mlmobile.screenTexts
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectStatus
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectViewModel
import io.github.victor_von_pooh.mlmobile.ui.photo.PHOTO_HEADLINE_TAG
import io.github.victor_von_pooh.mlmobile.ui.problems.clickCardHeader
import io.github.victor_von_pooh.mlmobile.ui.results.RESULT_DETAIL_TAG
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.waitUntilOrReport
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalTime

/**
 * 本物の ML-Studio に接続して, 4 つのタブ (問題, 学習, 結果, 写真) を順に確認する.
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
 * 学習のタブはこれらに加えて, 曲線, エポックの進捗, 実行中の学習の欄 (全ての問題), 「学習を止める」,
 * 「同じ設定でやり直す」を確認する.
 * 結果のタブは, 推論をしていない ML-Studio の「まだ無い」状態の案内が, エラーを伴わずに表示されることを確認する.
 *
 * スクリプトは 1 つ目の問題に, 写真を受け付けるパッケージ (画像の分類) も結び付ける.
 * 写真のタブでは, テストが端末に書いた写真のファイルを「ギャラリーから選ぶ」の結果として渡す.
 * システムのファイル選択のダイアログは開かない. 選んだ後の流れ (縮小, 送信, 結果, 履歴) は本物と同じに動く.
 * 送る写真は 1 枚, 大きな写真, 縦の写真 (EXIF の向きを持つ), 3 枚の一括 (EXIF の向きを持つ写真を含む) の順にする.
 * それぞれで ML-Studio の結果が画面に表示されることと, 履歴が増えることを確認する.
 * 1 枚目と縦の写真は, 制御サーバーの `POST /predict` で ML-Studio の API (推論の段階) でも推論し, 画面の結果と同じことを確認する.
 * 1 枚目は結果が表示されるまでが 150 秒以内なことも確認する. 3 枚の一括は ML-Studio を一時停止して送り始め, 1 枚目の表示と, ボタンが無効になることを確認してから再開する.
 * 2 枚目と 3 枚目は, アプリが写真を開くところで待たせる (androidTest の `GatedPhotoProvider`) ので, 「2 枚目」「3 枚目」の表示を確認してから進める (5 章の手順 22).
 * 4 枚の一括では, 2 枚目を待たせている間に ML-Studio を一時停止し, 2 枚目を許してから強制停止する.
 * 1 枚目の結果が残って送信が止まることを確認する (1 枚目が成功した後の停止).
 * 写真を受け付けるパッケージが無い問題では, 案内が表示されることも確認する.
 * 既製のモデル (resnet18) の問題では, 既製のモデルの推論パッケージで 1 枚送る. 写真を開くところで待たせて「写真を縮小しています」を, ML-Studio を一時停止して「推論しています」を表示させ,
 * どちらの間もボタンが無効なことを確認する (5 章の手順 3 の表示と 4). 再開した後, 150 秒以内に上位 5 つの種類が表示され, ML-Studio の API (推論の段階) の結果と同じことを確認する (手順 5).
 *
 * スクリプトは, 学習を持たない追加の問題のうち 2 つに, 学習の警告と赤の判定のサンプルも結び付ける.
 * 1 つ目の問題は, loss が NaN か無限大になる学習と, loss が下がらない学習を持つ. 学習のタブに表示される警告と, 警告の通知を確認する.
 * 2 つ目の問題は, 赤の判定の結果と, 判定が灰 (判定できない) の結果を持つ. 赤の判定の結果は, ラベルを入れ替えた学習から作った推論パッケージで推論したもの.
 * 結果のタブでは, 赤の判定の結論が隠れることを確認する. 「承知の上で結論を見る」をタップすると結論が開くことも確認する.
 * 判定が灰の結果は, 出力の形をベクトルにした推論パッケージで推論したもの. カードで, 判定の言葉と決めたことの文が表示されることも確認する.
 * 赤の判定の結果は, この ML-Studio に無いジョブの識別子を持つ. 詳細の「元の学習の loss 曲線」をタップすると, 学習のタブで, 一覧に無いという文が表示される.
 *
 * 接続が切れたときの動きの確認は, 写真のタブで ML-Studio を停止してから 3 枚を送り, エラーが 2 回続いて一括が止まることから始める.
 * 次に, 接続が切れたときの動きを確認する. テストは, スクリプトが実行する小さな HTTP サーバー
 * (`scripts/studio-e2e-server.py`. ポートは引数 `studioControlPort`) に, ML-Studio の停止と起動を要求する.
 * 停止して起動し直すと, スマホのトークンが使えなくなり, 新しい接続コードが返る.
 * 一時停止と再開では, トークンを残したまま, ML-Studio が応答しない状態を作る (Tailscale をオフにしたときと同じ).
 * テストのプロセスは終了できないので, アプリの終了の代わりに [AppContainer] と画面を作り直す.
 * DataStore はプロセスに 1 つなので, ディスクから再読み込みすることまでは確認しない (実機で確認する).
 *
 * 接続が切れた後は, 最後に読めた一覧と帯も確認する.
 * 一時停止の後に初めて開いた学習と結果のタブには, 帯と, キャッシュから表示した一覧のカードが表示される.
 * このとき「学習を止める」と「詳細を見る」は表示されない. 再開すると帯が消える.
 * 1 度読めたタブは, 一時停止すると前の一覧が残ってエラーが追加され, 帯は付かない.
 * 最後に, 設定で今の ML-Studio を削除して, 新しい接続コードで再接続する.
 * その後, ML-Studio を一時停止して, 学習と結果のタブを初めて開く.
 * この 2 つのタブには, エラーだけが表示され, 帯と前の一覧は表示されない (削除するときに, 一覧のキャッシュも全て削除されるため).
 */
@RunWith(AndroidJUnit4::class)
class StudioE2ETest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** 通知を許可しておく (Android 13 以降. 学習の警告の通知を表示するため). */
    @get:Rule
    val permission: TestRule = notificationPermissionRule()

    private val args = InstrumentationRegistry.getArguments()
    private val code: String? = args.getString("studioCode")
    private val port: String = args.getString("studioPort") ?: "8760"
    private val controlPort: String = args.getString("studioControlPort") ?: "8761"
    private val otherProblem: String = args.getString("studioOtherProblem") ?: "総菜を作る量"
    private val photoBundle: String = args.getString("studioPhotoBundle") ?: "明るさの分類"

    /** 学習の警告が付く学習を持つ問題と, 赤の判定の結果を持つ問題. 名前は空白を含み引数で渡せないので, scripts/studio-e2e.sh と合わせる. */
    private val warningProblem = "クーポンを配る相手 (効果の見積もり)"
    private val badProblem = "図形の写真の仕分け (自前の学習)"
    private val badBundle: String = args.getString("studioBadBundle") ?: "ラベルを入れ替えた明るさの分類"
    private val vectorBundle: String = args.getString("studioVectorBundle") ?: "明るさの出力の値"

    /** 既製のモデルの推論パッケージを持つ問題と, そのパッケージ. 問題の名前は空白を含み引数で渡せないので, scripts/studio-e2e.sh と合わせる. */
    private val readyProblem = "写真の仕分け (既製のモデル)"
    private val readyBundle: String = args.getString("studioReadyBundle") ?: "既製の画像の分類"
    private lateinit var container: AppContainer

    /** [container] が使う通信の下の層. [container] を作り直すときに閉じる. */
    private lateinit var engine: HttpClientEngine
    private val photoRegistry = PhotoRegistry()
    private val photoRegistryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry = photoRegistry
    }

    /** [showApp] が画面を作り直すたびに増やす値. */
    private var screenGeneration = 0

    @Before
    fun setUp() {
        assumeTrue("本物の ML-Studio の接続コード (studioCode) が無いので飛ばす", code != null)
        container = newContainer()
        // 前のテストの保存済みの接続先を削除する
        runBlocking { container.connectionStore.clear() }
    }

    /**
     * [AppContainer] を作る. 名前解決だけを変え, [STUDIO_HOST] を [EMULATOR_HOST_ADDRESS] に解決する.
     * 保存 (DataStore) はプロセスに 1 つなので, 作り直しても同じ保存済みの接続先を読む.
     */
    private fun newContainer(): AppContainer {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        engine = OkHttp.create {
            config {
                followRedirects(false)
                followSslRedirects(false)
                dns(emulatorDns)
            }
        }
        return AppContainer(context, engine)
    }

    @After
    fun tearDown() {
        // テストが途中で失敗しても, アプリが写真を開くところで待ち続けないよう, 待たせる指定を全て外す
        runCatching { gate("reset", null) }
        gateClient?.close()
        gateClient = null
        if (code != null) runBlocking { container.connectionStore.clear() }
    }

    @Test
    fun walksFourTabsAgainstRealStudio() {
        // 1. QR コードを読み取ったのと同じ手順 (中身を解く, 接続コードを交換する, 情報を読む, 保存する)
        val link = connectLink(checkNotNull(code))
        val status = scan(link)
        check(status is ConnectStatus.Connected) { "本物の ML-Studio に接続できませんでした: $status" }

        // 2. 保存した接続先で, 接続した後の画面が開く
        showApp()

        // 3. 問題のタブ: サンプルの問題が一覧に表示され, 選べる
        waitForText(PROBLEM_NAME, substring = true)
        // 問題が 6 つあり, 画面の下にはみ出すことがあるので, スクロールしてからタップする
        composeRule.onNode(hasText(PROBLEM_NAME, substring = true) and hasClickAction()).performScrollTo().clickCardHeader()
        scrollToAndWaitDisplayed(hasText("選択中", substring = true))

        // 4. 問題のタブ: 5 つの段階の状態が, ML-Studio の段階ごとの API が返す状態と同じ (スクリプトが渡す)
        // 問題は 6 つ (学習を持つ 3 つと, 持たない 3 つ) で行が並ぶので, 段階ごとに全ての状態を並び順に関わらず比べる
        val stageNames = listOf("問題の設定", "データの分析", "モデルの作成・選定", "学習・評価", "推論")
        val expectedStates = checkNotNull(args.getString("studioStages")).split(",")
        val otherStates = checkNotNull(args.getString("studioOtherStages")).split(",")
        assertEquals(stageNames.size, expectedStates.size)
        assertEquals(stageNames.size, otherStates.size)
        val extraStates = checkNotNull(args.getString("studioExtraStages")).split("/").map { it.split(",") }
        extraStates.forEach { assertEquals(stageNames.size, it.size) }
        stageNames.indices.forEach { index ->
            val stage = stageNames[index]
            val expected = (listOf(expectedStates[index], otherStates[index]) + extraStates.map { it[index] })
                .map { STATE_NAMES.getValue(it) }.sorted()
            // 全ての問題の行がそろうまで待つ (一覧の読み込み直後は一部しか無いことがある)
            composeRule.waitUntil(30_000) { stageRowStates(stage).size == expected.size }
            assertEquals(stage, expected, stageRowStates(stage).sorted())
        }

        // 5. 学習のタブ: 選んだ問題の名前と, 終わった学習と動き続ける学習の 2 本
        openTab("学習", "学習の進捗")
        // 問題が 6 つあっても, 実行中の学習の欄は下にスワイプして更新しなくても読み込まれ, 2 つの問題のカードが表示される
        // 読み込みが長く止まらないことを確認する
        composeRule.waitUntil(30_000) { hasRunningCard(PROBLEM_NAME) && hasRunningCard(otherProblem) }
        // 実行中の学習の欄が上にあり, 問題の名前が画面の下になることがあるので, スクロールして表示する
        waitForText("問題: $PROBLEM_NAME")
        scrollToAndWaitDisplayed(hasText("問題: $PROBLEM_NAME"))
        waitUntilJobCard("完了")
        waitUntilJobCard("実行中")

        // 6. 終わった学習のカードをタップすると, loss の曲線がグラフで表示される. カードにはエポックが表示される
        jobCard("完了").performScrollTo().performClick()
        composeRule.waitUntil(30_000) { exists("loss の曲線") }
        scrollToAndWaitDisplayed(hasText("loss の曲線"))
        // 「loss の曲線」の見出しは読み込み中も表示される. 凡例の系列名は曲線の読み込みが終わってから表示されるので, 表示されるまで待つ
        // 系列名は ML-Studio の名前の表 (GET /names の series) から出す. 表に無い古い ML-Studio では系列の値のまま
        val trainSeries = curveSeriesLabel(screenNames(), TRAIN_LOSS_SERIES)
        composeRule.waitUntilOrReport("30 秒待っても、凡例の「$trainSeries」が表示されませんでした") { exists(trainSeries) }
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

        // 7b. 実行中の学習の欄に, 2 つの問題の学習が表示される
        waitWithRefresh(30_000) { hasRunningCard(PROBLEM_NAME) && hasRunningCard(otherProblem) }

        // 7c. 問題のタブで 2 つ目の問題を選んでから学習のタブを開いても, 欄には全ての問題の学習が表示される
        openTab("問題", "問題の一覧と進捗")
        composeRule.onNode(hasText(otherProblem, substring = true) and hasClickAction()).performScrollTo().clickCardHeader()
        openTab("学習", "学習の進捗")
        waitForText("問題: $otherProblem")
        waitWithRefresh(30_000) { hasRunningCard(PROBLEM_NAME) && hasRunningCard(otherProblem) }

        // 7d. 1 つ目の問題のカードをタップすると, 選んでいる問題が 1 つ目に切り替わり, loss の曲線が表示される
        // カードが見えるまで待つ (再取得の途中でカードが消えていることがある)
        waitWithRefresh(30_000) { hasRunningCard(PROBLEM_NAME) }
        composeRule.onAllNodes(runningCardMatcher(PROBLEM_NAME))[0].performScrollTo().performClick()
        waitForText("問題: $PROBLEM_NAME")
        waitForText("loss の曲線")

        // 7e. 経過時間は, 再取得しなくても 1 分ごとに進む. 欄の 1 つ目の問題のカードと, 学習のジョブのカードで同じ値になる
        // 1 つ目の問題を選んでおり, 実行中の学習は 1 つだけなので, 欄の 1 つ目の問題のカードと学習のジョブのカードは同じジョブ
        composeRule.waitUntil(30_000) { runningCardElapsed(PROBLEM_NAME) != null && jobCardElapsed() != null }
        val elapsedBefore = checkNotNull(jobCardElapsed())
        // 再取得を呼ばずに待つ. 次の分の境目まで最大 60 秒かかる. それに, タイマーが動くまでの余裕を加える
        waitOrReport("学習のジョブのカードの経過時間が進みませんでした (経過時間 ${elapsedNodes()})", 180_000) {
            jobCardElapsed().let { it != null && it != elapsedBefore }
        }
        val elapsedAfter = checkNotNull(jobCardElapsed())
        // 欄の時計と学習のジョブの時計は読み込んだ時刻が違うので, 分の境目で数秒ずれることがある. 同じ値になるのを待つ
        composeRule.waitUntil(30_000) { runningCardElapsed(PROBLEM_NAME) == jobCardElapsed() }
        assertTrue("経過時間が進んでいません: $elapsedBefore -> $elapsedAfter", elapsedAfter != elapsedBefore)

        // 8. 「学習を止める」をタップすると確認のダイアログが表示され, 「やめる」では何も起きず学習は動き続ける
        // 曲線を開いた後は一覧が再描画されるので, 「学習を止める」が表示されるのを待ってからタップする
        waitForText("学習を止める")
        composeRule.onNodeWithText("学習を止める").performScrollTo().performClick()
        waitUntilDisplayed("この学習を止めますか")
        composeRule.onNodeWithText("やめる").performClick()
        composeRule.onNodeWithText("この学習を止めますか").assertDoesNotExist()
        waitUntilJobCard("実行中")

        // 9. もう一度「学習を止める」をタップし, ダイアログの「学習を止める」をタップすると「止めるよう要求しました」が表示され,
        // 再取得するとジョブが「中断」になる
        waitForText("学習を止める")
        composeRule.onNodeWithText("学習を止める").performScrollTo().performClick()
        waitUntilDisplayed("この学習を止めますか")
        composeRule.onNode(hasText("学習を止める") and hasAnyAncestor(isDialog())).performClick()
        // このメッセージはジョブを止められる間だけ表示される. 停止の要求が成功した後の再取得が速いと, すぐ「中断」のカードに置き換わる.
        // 負荷のある環境ではメッセージを確認する前に消えることがあるので, 「中断」のカードが表示されていれば, 要求は成功したとみなす
        composeRule.waitUntil(30_000) { exists("止めるよう要求しました", substring = true) || hasJobCard("中断") }
        waitWithRefresh(60_000) { hasJobCard("中断") }

        // 9b. 止めた学習は実行中の学習の欄から消え, 動かしている 2 つ目の問題の学習は残る
        // 再取得の途中で欄のカードが全て消えた瞬間を, 止めた学習が消えたことにしないよう, 1 つの条件で待つ
        waitWithRefresh(60_000) { !hasRunningCard(PROBLEM_NAME) && hasRunningCard(otherProblem) }

        // 9c. 完了した学習の「同じ設定でやり直す」をタップすると確認ダイアログが表示され, 「やめる」をタップしてもジョブが増えない
        waitUntilJobCard("完了")
        composeRule.waitForIdle()
        val jobsBefore = jobCardCount()
        rerunButtonOf("完了").performScrollTo().performClick()
        waitUntilDisplayed("同じ設定で学習をやり直しますか")
        composeRule.onNodeWithText("やめる").performClick()
        composeRule.onNodeWithText("同じ設定で学習をやり直しますか").assertDoesNotExist()
        composeRule.waitForIdle()
        assertEquals("「やめる」の後にジョブの数が変わりました. 画面のテキスト: ${screenTexts()}", jobsBefore, jobCardCount())

        // 9d. 「やり直す」をタップすると, 本物の ML-Studio が同じ設定で新しい学習を開始し, 一覧のジョブが 1 つ増える
        // (やり直すのは数エポックで終わる学習なので, 後片付けは要らない. ML-Studio は段階の応答を 120 秒まで待つ)
        rerunButtonOf("完了").performScrollTo().performClick()
        waitUntilDisplayed("同じ設定で学習をやり直しますか")
        composeRule.onNodeWithText("やり直す").performClick()
        // 失敗の文が表示されたら, 150 秒を待たずに理由を出力してテストを失敗させる
        val rerunFailures = listOf("学習を開始できませんでした", "このジョブの設定では学習を開始できません", "学習を開始できたか分かりませんでした", "見つかりません")
        waitOrReport("やり直しの結果が表示されませんでした", 150_000) {
            exists("新しい学習を開始しました。") || jobCardCount() > jobsBefore ||
                rerunFailures.any { exists(it, substring = true) }
        }
        rerunFailures.forEach { failure ->
            check(!exists(failure, substring = true)) { "やり直しが失敗しました: $failure. 画面のテキスト: ${screenTexts()}" }
        }
        waitWithRefreshOrReport("新しいジョブが一覧に表示されませんでした (前は $jobsBefore 件)", 60_000) {
            jobCardCount() == jobsBefore + 1
        }
        // やり直した学習が終わるのを待つ (次の写真の推論と同時に動かさず, 遅い CI で推論の時間切れを増やさないため)
        waitWithRefreshOrReport("やり直した学習が終わりませんでした", 120_000) {
            !hasJobCard("実行中") && !hasJobCard("終了処理中")
        }

        // 10. 結果のタブ: 推論の結果がまだ無い案内
        openTab("結果", "結果の要約")
        waitForText("まだ推論の結果がありません", substring = true)
        waitForText("問題: $PROBLEM_NAME")

        // 11. 写真のタブ: 写真を受け付けるパッケージが表示され, 1 枚の写真で推論の結果が表示される (ML-Studio の上限は 120 秒)
        openTab("写真", "写真で推論")
        waitForText("問題: $PROBLEM_NAME")
        waitForText(photoBundle)
        clearPhotoHistory()
        val brightPhoto = writePhoto("bright.jpg", 64, 48, 220)
        val sentAt = SystemClock.elapsedRealtime()
        pickPhotos(listOf(brightPhoto))
        waitForPhotoResult()
        // 写真を送ってから結果が表示されるまでが, アプリの待ち時間 (150 秒) に収まる
        val elapsedMillis = SystemClock.elapsedRealtime() - sentAt
        check(elapsedMillis <= PHOTO_LIMIT_MILLIS) { "写真の推論に ${elapsedMillis / 1000} 秒かかりました (上限は 150 秒)" }
        composeRule.onNodeWithText("確からしさの高い種類").assertExists()
        assertTrue(photoClassNames().isNotEmpty())
        assertConclusionHeadline()
        // 5 章の手順 6. 同じ写真を ML-Studio の API (推論の段階) で推論した結果と, 種類とパーセントが同じ
        assertSameAsStudio(brightPhoto)
        // 結果が表示されると履歴に 1 件残る
        waitForHistoryRows(1)

        // 11b. 大きな写真 (縮小して送る) でも, もう 1 回推論できる
        pickPhotos(listOf(writePhoto("large.jpg", 4_000, 3_000, 60)))
        waitForPhotoResult()
        waitForHistoryRows(2)

        // 11c. 縦に撮った写真 (EXIF の向きを持つ) をギャラリーから選ぶ (5 章の手順 8)
        // 向きが正しく送られたかは, ピクセルを回転して EXIF を持たない写真を ML-Studio の API (推論の段階) で推論した結果と比べる.
        // 向きで結果が変わる写真なので, 回転していない写真の結果とは大きく違うことも確認する (比べる意味があるため)
        val portrait = writePatternPhoto("portrait.jpg", exifOrientation = ExifInterface.ORIENTATION_ROTATE_90)
        val upright = writeRotatedPatternPhoto("upright.jpg")
        pickPhotos(listOf(portrait))
        waitForPhotoResult()
        assertSameAsStudio(upright)
        val unrotated = studioClasses(File(writePatternPhoto("unrotated.jpg", exifOrientation = null).path!!))
        val rotated = studioClasses(File(upright.path!!))
        val gap = maxPercentGap(unrotated, rotated)
        Log.i("StudioE2ETest", "向きの確認: 回転していない写真 $unrotated、回転した写真 $rotated、差 $gap")
        check(gap >= MIN_ORIENTATION_GAP) { "回転していない写真と回転した写真の結果の差が小さく ($gap)、向きの確認になりません: $unrotated と $rotated" }
        waitForHistoryRows(3)

        // 11d. 3 枚の一括は, 1 枚ずつ送られて 3 枚とも結果が表示される (EXIF の向きを持つ写真を含む)
        // ML-Studio を一時停止して送り始め, 1 枚目の途中で表示 (5 章の手順 22 の進捗と, 送信中のボタンが無効になること) を確認してから再開する
        // 一時停止の間は 1 枚目の結果が来ないので, 進捗の表示とボタンが無効な状態が確実に残る
        // 2 枚目と 3 枚目は, アプリが写真を開くときにテストが許すまで待たせる (GatedPhotoProvider). 1 枚目の結果が表示された後の「2 枚目」「3 枚目」の表示を,
        // 時刻に頼らず決まった順序で確認するため (アプリは「2 枚目を推論しています」のように表示してから写真を開く)
        val batch = listOf(
            gatedPhoto("dark.png", writePhoto("dark.png", 48, 64, 30)),
            gatedPhoto("portrait2.jpg", writePhoto("portrait2.jpg", 80, 40, 120, exifOrientation = ExifInterface.ORIENTATION_ROTATE_90)),
            gatedPhoto("mid.png", writePhoto("mid.png", 64, 64, 160)),
        )
        gate("hold", "portrait2.jpg")
        gate("hold", "mid.png")
        controlStudio("pause")
        try {
            pickPhotos(batch)
            // 負荷のある環境では, 選んだ後に画面が描かれるまで数秒から数十秒かかることがある (1 フレームが 5 秒かかった例がある).
            // そのため, 写真の推論の待ちと同じく長めに待つ. 推論の失敗の文が出たときは, すぐ失敗させる
            waitOrReport("3 枚の一括推論の進捗が表示されませんでした", BATCH_START_TIMEOUT_MILLIS) {
                exists("3 枚中 1 枚目を推論しています", substring = true) || photoFailureTexts.any { exists(it, substring = true) }
            }
            photoFailureTexts.firstOrNull { exists(it, substring = true) }?.let { failure ->
                error("写真の推論が失敗しました: 画面に「$failure」が表示されています")
            }
            // 送っている間は, 「写真を撮る」と「ギャラリーから選ぶ」が無効になる
            listOf("写真を撮る", "ギャラリーから選ぶ").forEach { label ->
                scrollToAndWaitDisplayed(hasText(label) and isNotEnabled())
            }
        } finally {
            controlStudio("resume")
        }
        // 手順 22 の 2 枚目と 3 枚目への進捗. 1 枚目が成功すると「2 枚目」を表示して, 2 枚目の写真を開くところで待つ. 許すと 3 枚目へ進む
        waitOrReport("3 枚の一括推論が 2 枚目へ進みませんでした", BATCH_START_TIMEOUT_MILLIS) {
            exists("3 枚中 2 枚目を推論しています", substring = true) || photoFailureTexts.any { exists(it, substring = true) }
        }
        gate("release", "portrait2.jpg")
        waitOrReport("3 枚の一括推論が 3 枚目へ進みませんでした", BATCH_START_TIMEOUT_MILLIS) {
            exists("3 枚中 3 枚目を推論しています", substring = true) || photoFailureTexts.any { exists(it, substring = true) }
        }
        gate("release", "mid.png")
        waitForPhotoOrFailure("枚のうち", substring = true, timeoutMillis = 480_000)
        waitForText("3 枚のうち 3 枚の推論が成功しました。", substring = true)
        // 「写真ごとの結果」に 3 行が並び, 履歴は 3 件増える
        waitForText("写真ごとの結果")
        (1..3).forEach { number -> waitForText("$number 枚目: ", substring = true) }
        waitForHistoryRows(6)

        // 11e. 写真を受け付けるパッケージが無い問題では, 案内が表示される
        openTab("問題", "問題の一覧と進捗")
        waitForText(otherProblem, substring = true)
        composeRule.onNode(hasText(otherProblem, substring = true) and hasClickAction()).performScrollTo().clickCardHeader()
        openTab("写真", "写真で推論")
        waitForText("この問題に写真を受け付ける推論パッケージがありません", substring = true)
        waitForText("問題: $otherProblem")

        // 11f. 1 つ目の問題へ戻すと, パッケージが表示される (選んでいる問題は次の手順のためにも 1 つ目へ戻す)
        openTab("問題", "問題の一覧と進捗")
        waitForText(PROBLEM_NAME, substring = true)
        composeRule.onNode(hasText(PROBLEM_NAME, substring = true) and hasClickAction()).performScrollTo().clickCardHeader()
        openTab("写真", "写真で推論")
        waitForText(photoBundle)

        // 11g. 既製のモデルの推論パッケージで写真を送る (5 章の手順 3 から 5). 写真はギャラリーの結果として渡す. 撮影とカメラの許可は端末で確認する
        // 既製のモデルの問題を選ぶと, 写真のタブにはその問題の既製のモデルのパッケージだけが表示される (選んでいる問題は後で 1 つ目へ戻す)
        openTab("問題", "問題の一覧と進捗")
        selectProblem(readyProblem)
        openTab("写真", "写真で推論")
        waitForText("問題: $readyProblem")
        waitForText(readyBundle)
        clearPhotoHistory()
        val readyPhoto = writePatternPhoto("ready.jpg", exifOrientation = null)
        val readyUri = gatedPhoto("ready.jpg", readyPhoto)
        // 写真を開くところで待たせ, 手順 3 の「写真を縮小しています…」が表示されている間に, 手順 4 のボタンが無効なことを確認する
        gate("hold", "ready.jpg")
        pickPhotos(listOf(readyUri))
        waitForPhotoOrFailure("写真を縮小しています", substring = true)
        listOf("写真を撮る", "ギャラリーから選ぶ").forEach { label ->
            scrollToAndWaitDisplayed(hasText(label) and isNotEnabled())
        }
        // 次に ML-Studio を一時停止して写真を開かせ, 「推論しています. 数十秒かかることがあります…」が表示されている間もボタンが無効なことを確認する
        controlStudio("pause")
        try {
            gate("release", "ready.jpg")
            waitForPhotoOrFailure("推論しています。数十秒かかることがあります", substring = true)
            listOf("写真を撮る", "ギャラリーから選ぶ").forEach { label ->
                scrollToAndWaitDisplayed(hasText(label) and isNotEnabled())
            }
        } finally {
            controlStudio("resume")
        }
        // 手順 5. 再開してから結果が表示されるまでが 150 秒以内 (既製のモデルの初めての推論は, 重みを読むので時間がかかる)
        val resumedAt = SystemClock.elapsedRealtime()
        waitForPhotoResult()
        val readyMillis = SystemClock.elapsedRealtime() - resumedAt
        Log.i("StudioE2ETest", "既製のモデルの推論: 再開してから結果が表示されるまで ${readyMillis / 1000} 秒")
        check(readyMillis <= PHOTO_LIMIT_MILLIS) { "既製のモデルの推論に ${readyMillis / 1000} 秒かかりました (上限は 150 秒)" }
        composeRule.onNodeWithText("確からしさの高い種類").assertExists()
        assertConclusionHeadline()
        // 種類は上位 5 つまで表示される (1000 種類のうち). ML-Studio の API (推論の段階) の結果と, 種類とパーセントが同じ
        val readyRows = readyCardClassRows()
        assertEquals("既製のモデルの結果の種類の数 (画面: $readyRows)", 5, readyRows.size)
        val readyScreen = readyRows.toMap()
        assertEquals("同じ名前の種類の行があります: $readyRows", 5, readyScreen.size)
        val readyStudio = studioClasses(File(readyPhoto.path!!), readyBundle)
        // 順位が拮抗するとき (5 位のパーセントが小さいとき) に, 画面と ML-Studio の種類の集合が食い違いやすい. 後で原因を調べられるよう, 差と 5 位のパーセントを残す
        val fifthPercent = readyScreen.values.min()
        val readyGap = if (readyScreen.keys == readyStudio.keys) maxPercentGap(readyScreen, readyStudio) else null
        Log.i("StudioE2ETest", "既製のモデルの結果: 画面 $readyScreen、ML-Studio $readyStudio、パーセントの差の最大 $readyGap, 5 位のパーセント $fifthPercent")
        check(sameClasses(readyScreen, readyStudio)) {
            "アプリの結果 $readyScreen が ML-Studio の API (推論の段階) の結果 $readyStudio と違います"
        }
        waitForHistoryRows(1)
        openTab("問題", "問題の一覧と進捗")
        selectProblem(PROBLEM_NAME)

        // 12. 問題のタブへ戻っても, 選んだ問題が残っている
        openTab("問題", "問題の一覧と進捗")
        waitUntilDisplayed("選択中", substring = true)

        // 12b から 12d は, 学習の警告 (DEVICE_CHECK.md の 6 章) と, 赤の判定の結果 (DEVICE_CHECK.md の 4 章の「自動テストで確認する」)
        // 12b. 警告の学習を持つ問題を選ぶ. 学習のタブで, 2 つのジョブのカードに警告が表示される
        // 1 つは loss が NaN になった学習, もう 1 つは loss が下がらない学習
        selectProblem(warningProblem)
        openTab("学習", "学習の進捗")
        waitForText("問題: $warningProblem")
        val warningTexts = warningTexts()
        waitWithRefresh(60_000) { warningTexts.all { hasJobCardWith(it) } }

        // 12c. 実際のワーカーと同じ構成の Poller で確認すると, 警告が通知される. もう一度確認しても, 同じ警告は通知されない
        // 他の問題で動き続ける demo の学習にも, loss が下がらなくなると警告が付く. そのため, 警告の学習を持つ問題の通知だけを数える
        checkWarningNotifications()

        // 12d. 赤の判定の結果を持つ問題を選ぶ. 結果のタブのカードでは, 結論が隠れる
        // 学習の評価の見出しと「承知の上で結論を見る」は表示される
        selectProblem(badProblem)
        openTab("結果", "結果の要約")
        waitForText("問題: $badProblem")
        waitForText(HELD_BRIEF)
        // カードの題は作成日時 (「12/10 22:53 の結果」) で, パッケージの名前は出さない
        waitOrReport("結果のカードの題が作成日時になっていません") { existsResultTitle() }
        assertStaysAbsent(badBundle, vectorBundle)
        // 判定の理由は ML-Studio の文 (末尾に「。」が無い) をそのまま出すので, 部分一致で探す
        waitForText("比べる相手を明らかに下回りました", substring = true)
        assertDecidedHidden()
        // 同じ問題で出力が列でない結果のカードでは, 判定の言葉と決めたことの文が表示される
        waitOrReport("出力が列でない結果のカードが表示されませんでした") { existsVectorCard() }
        assertVectorCardShowsUnknown("結果のカード")
        // 赤の判定のカードの「詳細を見る」をタップしても, 結論は隠れたまま
        // 「承知の上で結論を見る」をタップすると, 結論のカード (判定のラベルと結論) が開く
        composeRule.onNode(
            hasContentDescription("詳細を見る: ", substring = true) and hasClickAction() and hasAnyAncestor(badCard),
        ).performScrollTo().performClick()
        // 詳細の題は結果ごとに変わる (「12/10 22:53 の結果」) ので, 詳細の画面の目印で待つ
        composeRule.waitUntil(30_000) { detailShown() }
        waitForText("結論はまだ出していません。")
        assertDecidedHidden()
        composeRule.onAllNodes(hasText("承知の上で結論を見る") and hasClickAction())[0].performScrollTo().performClick()
        // 判定のラベル (「この結果: 失敗」など) は ML-Studio の名前の表 (GET /names) から出す.
        // 色で引く表 (level_verdicts) を返す ML-Studio ではその表, 返さない ML-Studio では前の表 (verdicts) を判定のキーで引く
        val names = screenNames()
        val verdictLabels = listOf("good", "unclear", "bad", "unknown").map { names.name(ScreenNames.LEVEL_VERDICTS, it) } +
            listOf("reliable", "unknown", "unreliable").map { names.name(ScreenNames.VERDICTS, it) }
        composeRule.waitUntilOrReport("判定のラベルが表示されませんでした") { verdictLabels.any { exists(it) } }
        composeRule.onNodeWithText("結論はまだ出していません。").assertDoesNotExist()
        // 決めたことは「詳しく」の中にある
        composeRule.onNode(hasText("詳しく") and hasClickAction()).performScrollTo().performClick()
        waitForText(BAD_DECIDED, substring = true)
        // 12e. 赤の判定の結果は, 元の実験を作ったジョブの識別子を持つ (学習のスクリプトに ML_FOUND_JOB_ID を渡した).
        // 「元の学習の loss 曲線」をタップすると学習のタブへ移り, この ML-Studio に無いジョブなので, 一覧に無いという文を表示する
        composeRule.onNode(hasText("元の学習の loss 曲線") and hasClickAction()).performScrollTo().performClick()
        waitForText("学習の進捗")
        waitForText("この結果の元になった学習は、この問題の学習の一覧にありません", substring = true)
        // 結果のタブへ戻る. 詳細が開いたままなら一覧へ戻し, 次の手順のために 1 つ目の問題を選び直す
        composeRule.onNodeWithText("結果").performClick()
        composeRule.waitUntil(10_000) { exists("結果の要約") || detailShown() }
        if (detailShown()) {
            composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        }
        waitForText("結果の要約")
        selectProblem(PROBLEM_NAME)

        // 13 から 19 は, 接続が切れたときの動き (DEVICE_CHECK.md の 2 章と 3 章の「自動テストで確認する」)
        // 13. 使用済みの接続コードをもう一度読み取ると, ML-Studio が拒否し, 接続コードが使えないエラーになる
        // 接続コードとトークンの交換が拒否されたときは何も保存しないので, 保存済みの接続先はそのまま使える
        val rejected = scan(link)
        check(rejected is ConnectStatus.Failed && rejected.problem == ConnectProblem.CodeRejected) {
            "使用済みの接続コードが拒否されませんでした: $rejected"
        }
        refresh()
        waitForProblemList()

        // 写真のタブで 3 枚を選ぶ前に ML-Studio を停止すると, エラーが 2 回続いたところで一括の送信が止まる
        // 1 枚目と 2 枚目は届かず, 3 枚目は送らない (履歴は増えない)
        openTab("写真", "写真で推論")
        waitForText(photoBundle)

        // 一括の送信の途中 (1 枚目が成功した後) に ML-Studio が止まると, 2 枚目から続けて失敗して送信が止まり, 1 枚目の結果は残る
        // 2 枚目は, アプリが写真を開くところで待たせる (GatedPhotoProvider). 「2 枚目」の表示を確認し, ML-Studio を一時停止してから許すので,
        // 2 枚目の要求は, 応答しない ML-Studio か, 既に止まった ML-Studio に出る (どちらでも結果は同じ). その状態で SIGKILL で停止して要求を切る (時刻に頼らない順序)
        val rowsBeforeMidStop = historyRowCount()
        gate("hold", "mid2.png")
        pickPhotos(
            listOf(
                gatedPhoto("mid1.png", writePhoto("mid1.png", 48, 64, 30)), gatedPhoto("mid2.png", writePhoto("mid2.png", 64, 48, 120)),
                gatedPhoto("mid3.png", writePhoto("mid3.png", 64, 64, 200)), gatedPhoto("mid4.png", writePhoto("mid4.png", 32, 32, 90)),
            ),
        )
        waitOrReport("4 枚の一括推論が 2 枚目へ進みませんでした", BATCH_START_TIMEOUT_MILLIS) {
            exists("4 枚中 2 枚目を推論しています", substring = true) || photoFailureTexts.any { exists(it, substring = true) }
        }
        // 失敗したときに ML-Studio が一時停止のまま残らないよう, 強制停止していなければ再開する (停止した後の resume はエラーなので無視する)
        var stopped = false
        try {
            controlStudio("pause")
            gate("release", "mid2.png")
            controlStudio("stop?force=1")
            stopped = true
        } finally {
            if (!stopped) runCatching { controlStudio("resume") }
        }
        waitForText("続けられないため、途中で止めました", substring = true, timeoutMillis = 120_000)
        waitForText("4 枚のうち 1 枚の推論が成功しています", substring = true)
        waitForText("写真を選び直してください", substring = true)
        // 1 枚目は結果が残り, 2 枚目と 3 枚目は失敗し, 4 枚目は送っていない. 履歴は 1 件だけ増える
        waitForText("1 枚目: ", substring = true)
        check(!exists("1 枚目: 推論できませんでした。")) { "1 枚目が失敗として表示されています" }
        waitForText("2 枚目: 推論できませんでした。")
        waitForText("3 枚目: 推論できませんでした。")
        waitForText("4 枚目: 送っていません。")
        waitForHistoryRows(rowsBeforeMidStop + 1)

        // 強制停止の後も, 念のため stop を送ってから, 停止した ML-Studio に 3 枚を送る (止まっていれば何もしない)
        controlStudio("stop")
        pickPhotos(listOf(writePhoto("stop1.png", 48, 64, 30), writePhoto("stop2.png", 64, 48, 120), writePhoto("stop3.png", 64, 64, 200)))
        waitForText("続けられないため、途中で止めました", substring = true, timeoutMillis = 120_000)
        waitForText("3 枚のうち 0 枚の推論が成功しています", substring = true)
        waitForText("写真を選び直してください", substring = true)
        waitForText("3 枚目: 送っていません。")
        waitForText("1 枚目: ", substring = true)
        waitForText("2 枚目: ", substring = true)
        openTab("問題", "問題の一覧と進捗")

        // 14. ML-Studio を停止して問題のタブを再取得すると, 接続できないエラーが表示される
        // (写真のタブの確認で停止済み. 停止済みの ML-Studio を停止しても何も起きない)
        controlStudio("stop")
        refresh()
        waitForText(UNREACHABLE_MESSAGE, substring = true)
        // エラーのカードの「再読み込み」が表示され, タップできる (自動の再読み込みの途中でも上限の後でも同じ)
        val retryButton = hasText("再読み込み") and hasClickAction()
        waitOrReport("「再読み込み」が表示されませんでした") { composeRule.onAllNodes(retryButton).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onAllNodes(retryButton)[0].performScrollTo().performClick()
        waitForText(UNREACHABLE_MESSAGE, substring = true)

        // 15. ML-Studio を起動し直して「再読み込み」をタップすると, 接続が切れたエラーが表示される
        // 起動し直すと前のトークンは使えないので, 401 が返る. 自動の再読み込みで先に 401 が表示されることもあるので,
        // 「再読み込み」のボタンが残っているときだけタップする
        val newCode = controlStudio("start")
        retryUntil("接続が切れたエラーが表示されませんでした") { exists(UNAUTHORIZED_MESSAGE, substring = true) }

        // 16. 「ML-Studio との接続を開く」をタップし, 新しい接続コードを読み取ると, 再接続して一覧が表示される
        composeRule.onNodeWithText("ML-Studio との接続を開く").performScrollTo().performClick()
        waitForText("ML-Studio との接続が切れました。Mac のターミナルに表示された QR コードをもう一度読み取ってください。")
        val reconnected = scan(connectLink(newCode))
        check(reconnected is ConnectStatus.Connected) { "起動し直した ML-Studio に接続できませんでした: $reconnected" }
        // カメラの代わりにテストが読み取ったので, 接続の画面には結果が届かない. 代わりに画面を作り直して一覧を開く
        showApp()
        waitForProblemList()

        // 17. ML-Studio を一時停止して再取得すると, 接続できないエラーが表示される
        // ML-Studio が応答しないので, エラーが表示されるまでにアプリの待ち時間 (10 秒) がかかる
        controlStudio("pause")
        refresh()
        composeRule.waitUntil(60_000) { exists(UNREACHABLE_MESSAGE, substring = true) }

        // 18. ML-Studio を再開して「再読み込み」をタップすると, 一覧が表示される
        // 自動の再読み込みが先に読めることもあるので, 「再読み込み」のボタンが残っているときだけタップする
        controlStudio("resume")
        retryUntil("エラーの無い問題の一覧が表示されませんでした") {
            exists(PROBLEM_NAME, substring = true) &&
                !exists(UNREACHABLE_MESSAGE, substring = true) &&
                !exists(UNAUTHORIZED_MESSAGE, substring = true)
        }

        // 19. AppContainer と画面を作り直しても, 保存済みの接続先から始まり, トークンを復号し直して一覧が表示される
        // Android Keystore の鍵での復号は, 新しい AppContainer が行う. プロセスの終了までは確認しない (実機で確認する)
        // 古い画面を外してから, 古い通信の下の層を閉じる (古い画面が閉じた層で通信しないため)
        composeRule.runOnUiThread { composeRule.activity.setContent { } }
        engine.close()
        container = newContainer()
        showApp()
        waitForProblemList()

        // 20 から 22 は, 実行中の学習の欄 (全ての問題の学習が並ぶ). DEVICE_CHECK.md の 15 章の「自動テストで確認する」に対応する
        // 20. 画面を作り直した後, 問題を選ばずに学習のタブを開くと, 選ぶ案内と欄が表示される. 欄のカードをタップすると, その問題が選ばれて曲線が表示される
        // 1 つ目の問題の学習は手順 9 で停止したので, 欄には 2 つ目の問題の学習だけが残っている
        openTab("学習", "学習の進捗")
        waitForText("問題のタブで問題を選んでください。")
        waitForText("実行中の学習")
        waitWithRefresh(30_000) { hasRunningCard(otherProblem) }
        composeRule.onAllNodes(runningCardMatcher(otherProblem))[0].performScrollTo().performClick()
        waitForText("問題: $otherProblem")
        waitForText("loss の曲線")

        // 21. ML-Studio を一時停止して再取得すると, 欄の中にエラーメッセージが表示される. 開いたままの画面は, 前に読めたカードをそのまま残す
        // 「再読み込み」の操作は, 学習のタブの全体を再取得する (欄も含む). 欄の中にエラーメッセージが表示されることで, 欄が再取得されたことを確認する
        // 最後に読めた一覧の帯は, 読めた一覧が無いまま読めなかったときだけ付く
        controlStudio("pause")
        refresh()
        waitOrReport("欄の中にエラーメッセージが表示されませんでした", 60_000) {
            inRunningSection(hasText(UNREACHABLE_MESSAGE, substring = true))
        }
        assertTrue("前に読めたカードが残っていません", hasRunningCard(otherProblem))

        // 22. ML-Studio を再開し, 欄の「再読み込み」をタップすると, 欄のエラーメッセージが消えて, カードをタップできる
        controlStudio("resume")
        var lastRetry = 0L
        var lastGone: AssertionError? = null
        try {
            waitOrReport("欄のエラーメッセージが消えませんでした", 60_000) {
                if (!inRunningSection(hasText(UNREACHABLE_MESSAGE, substring = true))) {
                    true
                } else {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastRetry >= 1_000) {
                        lastRetry = now
                        lastGone = clickRunningSectionRetry() ?: lastGone
                    }
                    false
                }
            }
        } catch (e: AssertionError) {
            // 時間切れのとき, タップで無視した失敗があれば付ける (ボタンが消えたのではなく, 別の原因で失敗し続けていないかを追うため)
            val gone = lastGone ?: throw e
            throw AssertionError("${e.message}. 最後にタップで無視した失敗: ${gone.message}", e)
        }
        composeRule.waitUntil(30_000) { hasRunningCard(otherProblem) }
        composeRule.onAllNodes(runningCardMatcher(otherProblem))[0].performScrollTo().performClick()
        waitForText("loss の曲線")

        // 23 から 28 は, 接続できないときの最後に読めた一覧と帯 (DEVICE_CHECK.md の 13 章の「自動テストで確認する」)
        // 帯と一覧のキャッシュは, まだ 1 度も読めていないタブにだけ表示される. 1 度読めたタブでは, 前の一覧が残ってエラーが追加されるだけで, 帯は付かない.
        // 画面を作り直したときに ML-Studio が応答しないと, 接続の画面に戻る.
        // そのため, 接続できる間に画面を作り直して問題のタブまでを開く. その後に ML-Studio を一時停止し, まだ開いていないタブを初めて開く
        // 23. 学習のタブと結果のタブを開き, 一覧を保存させる. 接続できている間は, 「学習を止める」と「詳細を見る」が表示され, 帯は表示されない
        selectProblem(PROBLEM_NAME)
        openTab("結果", "結果の要約")
        waitOrReport("結果のカードが表示されませんでした") { exists("詳細を見る") }
        // 赤の判定の結果を持つ問題でも, 結果の一覧を保存させる (手順 26b で, 保存した赤の判定のカードを見る)
        selectProblem(badProblem)
        openTab("結果", "結果の要約")
        waitOrReport("赤の判定のカードが表示されませんでした") { exists(HELD_BRIEF) && exists("詳細を見る") }
        selectProblem(otherProblem)
        openTab("学習", "学習の進捗")
        waitForText("問題: $otherProblem")
        waitUntilJobCard("実行中")
        waitForText("学習を止める")
        assertNoSnapshotBanner()

        // 24. 画面を作り直して問題のタブを開き, ML-Studio を一時停止して再取得する. エラーが表示され, 前の問題の一覧は残り, 帯は付かない
        showApp()
        waitForProblemList()
        selectProblem(otherProblem)
        controlStudio("pause")
        refresh()
        waitOrReport("エラーが表示されませんでした", 60_000) { exists(UNREACHABLE_MESSAGE, substring = true) }
        check(exists(PROBLEM_NAME, substring = true)) { "前に読めた問題の一覧が残っていません" }
        assertNoSnapshotBanner()

        // 25. 学習のタブを初めて開くと, エラーの下に帯と案内, 保存した実行中のジョブのカードが表示される
        // 「学習を止める」と loss の曲線は表示されず, カードをタップしても何も起きない
        openTab("学習", "学習の進捗")
        // 学習のタブの帯は「…の時点の進捗です」
        waitOrReport("学習のタブにエラーと帯が表示されませんでした", 60_000) {
            exists(UNREACHABLE_MESSAGE, substring = true) && exists(SNAPSHOT_BANNER_PROGRESS, substring = true)
        }
        waitForText("接続するまで「学習を止める」は使えません。")
        // 実行中の学習の欄にも, 保存したカードと「接続するまで曲線は開けません」の案内が表示される
        waitForText("接続するまで曲線は開けません。")
        // タップするのは, 学習のタブのジョブのカード (エポックの文を持つ). 実行中の学習の欄のカードは, 問題の名前を持つので除く
        val snapshotJobCard = hasText("実行中") and hasText("/ 100000", substring = true) and notRunningSectionCard()
        waitOrReport("実行中のジョブのカードが表示されませんでした") {
            composeRule.onAllNodes(snapshotJobCard).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodes(snapshotJobCard)[0].performScrollTo().performTouchInput { click() }
        assertStaysAbsent("学習を止める", "同じ設定でやり直す", "loss の曲線", "選択中")

        // 26. 結果のタブを初めて開くと, エラーの下に帯と案内, 保存した結果のカードが表示される. 「詳細を見る」は表示されない
        // 結果は 1 つ目の問題にしか無いので, 問題のタブで 1 つ目の問題に切り替える
        selectProblem(PROBLEM_NAME)
        openTab("結果", "結果の要約")
        waitOrReport("結果のタブにエラーと帯が表示されませんでした", 60_000) {
            exists(UNREACHABLE_MESSAGE, substring = true) && exists(SNAPSHOT_BANNER, substring = true)
        }
        waitOrReport("結果のカードと案内が表示されませんでした") {
            exists("接続するまで結果の詳細は開けません。") && existsResultTitle()
        }
        assertStaysAbsent("詳細を見る")
        // 26b. 赤の判定の結果を持つ問題に切り替えて結果のタブを開くと, 保存した赤の判定のカードが表示される
        // 結論は隠れたままで, 「承知の上で結論を見る」が表示される (DEVICE_CHECK.md の 13 章の「自動テストで確認する」)
        selectProblem(badProblem)
        openTab("結果", "結果の要約")
        waitOrReport("帯と赤の判定のカードが表示されませんでした", 60_000) {
            exists(SNAPSHOT_BANNER, substring = true) && exists(HELD_BRIEF) && exists("承知の上で結論を見る")
        }
        waitForText("結論はまだ出していません。")
        assertStaysAbsent("詳細を見る")
        assertDecidedHidden()
        // 出力が列でない結果の保存したカードでも, 判定の言葉が表示される
        waitOrReport("出力が列でない結果の保存したカードが表示されませんでした") { existsVectorCard() }
        assertVectorCardShowsUnknown("保存した結果のカード")

        // 27. ML-Studio を再開して「再読み込み」を実行すると, 帯が消えて新しい結果が表示される. 学習のタブには「学習を止める」が戻る
        controlStudio("resume")
        waitWithRefresh(60_000) { exists("詳細を見る") && !exists(SNAPSHOT_BANNER, substring = true) }
        selectProblem(otherProblem)
        openTab("学習", "学習の進捗")
        waitWithRefresh(60_000) { exists("学習を止める") && !exists(SNAPSHOT_BANNER_PROGRESS, substring = true) }
        // 実行中の学習の欄も, 帯が消えてカードをタップできる
        composeRule.waitUntil(30_000) { hasRunningCard(otherProblem) }
        // 欄のエラーが表示されなくなるのを待つ (次の手順の「エラーが表示される」が, ここで残った古いエラーで先に成功しないように)
        waitOrReport("実行中の学習の欄のエラーが表示されなくなりませんでした", 60_000) {
            !inRunningSection(hasText(UNREACHABLE_MESSAGE, substring = true))
        }

        // 28. もう一度一時停止して再取得する. 1 度読めた学習のタブは, エラーが表示され, 前の一覧が残り, 帯は付かない
        controlStudio("pause")
        refresh()
        waitOrReport("エラーが表示されませんでした", 60_000) { exists(UNREACHABLE_MESSAGE, substring = true) }
        check(exists("学習を止める")) { "前に読めた学習の一覧が残っていません" }
        assertNoSnapshotBanner()
        // 後のテストのために ML-Studio を再開する
        controlStudio("resume")

        // 29 と 30 は, 保存済みの接続先を削除して再接続した後の動き (DEVICE_CHECK.md の 13 章の手順 7 と 8)
        // 29. 設定で今の ML-Studio を削除すると, 接続の画面に移る. ML-Studio を起動し直して新しい接続コードを読み取ると, 再接続して一覧が表示される
        // 使用済みの接続コードは拒否されるので, 起動し直して得た新しい接続コードを使う
        openSettings()
        waitForText("接続先")
        // ML-Studio は 1 つだけなので, 先頭の「削除」が今の接続先
        composeRule.onAllNodes(hasText("削除") and hasClickAction())[0].performScrollTo().performClick()
        waitUntilDisplayed("この ML-Studio を削除しますか")
        composeRule.onNode(hasText("削除する") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitForText("QR コードを読み取る")
        controlStudio("stop")
        val codeAfterRemoval = controlStudio("start")
        val reconnectedAfterRemoval = scan(connectLink(codeAfterRemoval))
        check(reconnectedAfterRemoval is ConnectStatus.Connected) {
            "削除した後に再接続できませんでした: $reconnectedAfterRemoval"
        }
        showApp()
        // ML-Studio を起動し直した直後は, 負荷のある環境で最初の応答が遅れることがあるので, 60 秒まで待つ
        waitForProblemList(60_000)

        // 30. 再接続した後, まだ開いていない学習と結果のタブを, ML-Studio が応答しない状態で初めて開く. エラーだけが表示され, 帯と一覧は表示されない
        // 削除するときに, 一覧のキャッシュも全て削除されているため
        // 再接続した後は問題のタブの一覧を読めているので, そのタブを更新しても帯は付かない
        selectProblem(otherProblem)
        controlStudio("pause")
        openTab("学習", "学習の進捗")
        // 実行中の学習の欄のエラーで先に成功しないよう, 学習のジョブの欄 (タブ本体) のエラーを待つ
        waitOrReport("学習のタブ本体にエラーが表示されませんでした", 60_000) { hasErrorBelowJobsTop() }
        assertStaysAbsent("学習を止める", "実行中")
        // 遅れて付く帯も検出するため, 3 秒待った後に確認する
        assertNoSnapshotBanner()
        selectProblem(PROBLEM_NAME)
        openTab("結果", "結果の要約")
        waitOrReport("結果のタブにエラーが表示されませんでした", 60_000) { exists(UNREACHABLE_MESSAGE, substring = true) }
        assertStaysAbsent("詳細を見る")
        assertNoSnapshotBanner()
        // 後のテストのために ML-Studio を再開する
        controlStudio("resume")
    }

    /** 赤の判定で隠した結論 (決めたこと) が, 3 秒待っても表示されないことを確認する. 文の一部 [BAD_DECIDED] で探す. */
    private fun assertDecidedHidden() {
        val shown = try {
            composeRule.waitUntil(3_000) { exists(BAD_DECIDED, substring = true) }
            true
        } catch (_: ComposeTimeoutException) {
            false
        }
        check(!shown) { "隠れているはずの結論 (決めたこと) が表示されました" }
    }

    /**
     * 文 [text] (警告の文など) を持つジョブのカードがあるか. 学習のタブにあるカードだけを見る.
     * 実行中の学習の欄にあるカードは除く.
     */
    private fun hasJobCardWith(text: String): Boolean =
        composeRule.onAllNodes(hasText(text, substring = true) and hasClickAction() and notRunningSectionCard())
            .fetchSemanticsNodes().isNotEmpty()

    /** 結果のカードの題 (作成日時から作る「12/10 22:53 の結果」) を持つ部品. */
    private val resultTitle = SemanticsMatcher("結果のカードの題") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { RESULT_TITLE.matches(it.text) }
    }

    /** 結果の詳細の画面が表示されているか. */
    private fun detailShown(): Boolean = composeRule.onAllNodes(hasTestTag(RESULT_DETAIL_TAG)).fetchSemanticsNodes().isNotEmpty()

    /** 結果のカードの題があるか. */
    private fun existsResultTitle(): Boolean = composeRule.onAllNodes(resultTitle).fetchSemanticsNodes().isNotEmpty()

    /**
     * 赤の判定の結果のカード. 結論を隠した文 [HELD_BRIEF] と題を持ち, 決めたことの文 (「件を推論」) を持たない部分で探す.
     * 出力が列でない結果のカードと, それを含む一覧の全体は除かれる.
     */
    private val badCard = hasAnyDescendant(hasText(HELD_BRIEF)) and hasAnyDescendant(resultTitle) and
        hasAnyDescendant(hasText("件を推論", substring = true)).not()

    /**
     * 出力が列でない結果のカード. 決めたことの文 (「件を推論」) と題を持ち, 結論を隠した文 [HELD_BRIEF] を持たない部分で探す.
     * 赤の判定の結果のカードと, それを含む一覧の全体は除かれる.
     */
    private val vectorCard = hasAnyDescendant(hasText("件を推論", substring = true)) and hasAnyDescendant(resultTitle) and
        hasAnyDescendant(hasText(HELD_BRIEF)).not()

    /** 出力が列でない結果のカードがあるか. */
    private fun existsVectorCard(): Boolean = composeRule.onAllNodes(vectorCard).fetchSemanticsNodes().isNotEmpty()

    /**
     * 出力が列でない結果のカード ([where] は失敗の文に入れる場所) に, 判定の言葉と決めたことの文 (「件を推論」) があるか確認する.
     * 判定の色を返す ML-Studio では灰で, 灰の理由の文は頭の言葉を持たないので, 言葉はバッジの語 (GET /names の level_badges の
     * 「判定できない」). 色を返さない ML-Studio では判定のキー unknown の言葉 (前の表 verdict_heads). 画面の他の場所の同じ文は数えない.
     */
    private fun unknownHead(): String {
        val names = screenNames()
        return if (names.tables.containsKey(ScreenNames.LEVEL_VERDICTS)) {
            names.name(ScreenNames.LEVEL_BADGES, "unknown")
        } else {
            names.name(ScreenNames.VERDICT_HEADS, "unknown")
        }
    }

    private fun assertVectorCardShowsUnknown(where: String) {
        for (text in listOf(unknownHead(), "件を推論")) {
            val found = composeRule.onAllNodes(hasText(text, substring = true) and hasAnyAncestor(vectorCard))
                .fetchSemanticsNodes().isNotEmpty()
            assertTrue("$where に「$text」が表示されていません", found)
        }
    }

    /**
     * 学習の警告が通知されることを確認する. 実際のワーカーと同じ構成の Poller ([trainingEventsPollerOf]) で 3 回確認する.
     * 1 回目は基準を決めるだけで, 2 回目で警告が通知される. 通知を消してから 3 回目を確認し, 同じ警告がもう一度通知されないことを見る.
     * 通知しない時間帯に当たらないよう, 時刻は正午として確認する.
     */
    private fun checkWarningNotifications() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notifications = context.getSystemService(NotificationManager::class.java)
        // 警告の学習を持つ問題の通知だけを数える. 他の問題で動く demo の学習は, loss の動きで警告が付いたり消えたりするため
        fun warningTitles(): List<String> = notifications.activeNotifications
            .filter { it.tag?.startsWith("warning!") == true }
            .filter { it.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.contains(warningProblem) == true }
            .mapNotNull { it.notification.extras.getString(Notification.EXTRA_TITLE) }
        notifications.cancelAll()
        try {
            val poller = trainingEventsPollerOf(context, container, now = { LocalTime.NOON })
            assertEquals(PollResult.Started, runBlocking { poller.poll() })
            val second = runBlocking { poller.poll() }
            // 警告の学習の 2 つは必ず数える (他の問題で動く demo の学習に付いた警告も, 数に入ることがある)
            assertTrue("2 回目の確認で警告が 2 件以上ありません: $second", second is PollResult.Checked && second.warned >= 2)
            waitOrReport("学習の警告が通知されませんでした (${warningTitles()})", 10_000) {
                warningTitles().containsAll(warningTexts())
            }
            notifications.cancelAll()
            val third = runBlocking { poller.poll() }
            // 3 回目は確認に成功したうえで, 警告の学習を持つ問題の通知が 0 件であることを見る
            // (Failed や NoConnection で何も確認せずに戻った場合を, 通知が無いことと取り違えないため)
            assertTrue("3 回目の確認に成功しませんでした: $third", third is PollResult.Checked)
            // 通知は非同期に表示されるので, 少し待ってから数える
            Thread.sleep(2_000)
            assertEquals("同じ警告がもう一度通知されました", emptyList<String>(), warningTitles())
        } finally {
            notifications.cancelAll()
        }
    }

    /** 設定を開く. */
    private fun openSettings() {
        composeRule.waitUntil(30_000) {
            composeRule.onAllNodes(hasContentDescription("設定を開く")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("設定を開く").performClick()
    }

    /** 問題のタブで問題 [name] を選ぶ. 選んだ後は, どのタブを開いても [name] の問題が使われる. */
    private fun selectProblem(name: String) {
        openTab("問題", "問題の一覧と進捗")
        waitForText(name, substring = true)
        // 選んだ問題のカードにだけ「選択中」が付く. 前に選んでいた問題の「選択中」を誤って確認しないよう, 問題の名前と合わせて確認する
        val selected = hasText(name, substring = true) and hasText("選択中", substring = true)
        var lastClick = 0L
        waitOrReport("問題 $name を選べませんでした") {
            val now = SystemClock.elapsedRealtime()
            // 一覧の再取得と重なるとタップが効かないことがあるので, 選ばれるまで 3 秒おきにタップする
            if (!composeRule.onAllNodes(selected).fetchSemanticsNodes().isNotEmpty() && now - lastClick >= 3_000) {
                lastClick = now
                // 問題が 6 つあるので, カードが画面の外にあることがある. 先にスクロールして表示する
                composeRule.onNode(hasText(name, substring = true) and hasClickAction()).performScrollTo().clickCardHeader()
            }
            composeRule.onAllNodes(selected).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** 最後に読めた一覧の帯が表示されていないことを確認する. */
    private fun assertNoSnapshotBanner() {
        check(!exists(SNAPSHOT_BANNER, substring = true) && !exists(SNAPSHOT_BANNER_PROGRESS, substring = true)) {
            "最後に読めた一覧の帯が表示されています"
        }
    }

    /** [texts] のどれも, 3 秒の間表示されないことを確認する (タップした直後に何も起きないことの確認). */
    private fun assertStaysAbsent(vararg texts: String) {
        val shown = try {
            composeRule.waitUntil(3_000) { texts.any { exists(it) } }
            texts.first { exists(it) }
        } catch (_: ComposeTimeoutException) {
            null
        }
        check(shown == null) { "表示されないはずの「$shown」が表示されました" }
    }

    /** 接続コード [code] の QR コードの中身. */
    private fun connectLink(code: String) = "mlstudio://connect?v=2&url=http%3A%2F%2F$STUDIO_HOST%3A$port&code=$code"

    /** QR コードの中身 [link] を読み取ったときと同じ流れで接続し, 終わった後の状態を返す (接続できたか, 失敗したか). */
    private fun scan(link: String): ConnectStatus {
        lateinit var viewModel: ConnectViewModel
        composeRule.runOnUiThread { viewModel = ConnectViewModel(container.connectionStore, container.studioApi) }
        // ViewModel は作られるとすぐ, 保存済みの接続先に接続する. その確認が終わる前に読み取ると,
        // 確認の側が接続コードとトークンの交換を取り消すことがある. 確認が終わるのを待ってから読み取る
        composeRule.waitUntil(30_000) {
            val status = viewModel.state.value.status
            status !is ConnectStatus.Loading && status !is ConnectStatus.Checking
        }
        // onScanned は同じスレッドで状態を「確認中」にするので, 次の待ちが前の結果を拾うことはない
        composeRule.runOnUiThread { viewModel.onScanned(link) }
        composeRule.waitUntil(30_000) {
            val status = viewModel.state.value.status
            status is ConnectStatus.Connected || status is ConnectStatus.Failed
        }
        return viewModel.state.value.status
    }

    /** アプリの画面を初めから表示する. 保存済みの接続先に接続できると, 問題のタブが開く. */
    private fun showApp() {
        val shown = container
        // 同じ Activity で setContent を呼び直しても, 中身の形が同じなら remember した状態 (navController と ViewModel) が残る.
        // key の値を毎回変えて, 画面の状態を初めから作り直す
        val generation = ++screenGeneration
        // 「ギャラリーから選ぶ」をタップしたとき, 選択画面を開かずに [photoRegistry] の写真を結果として返す
        composeRule.runOnUiThread {
            composeRule.activity.setContent {
                key(generation) {
                    CompositionLocalProvider(LocalActivityResultRegistryOwner provides photoRegistryOwner) {
                        MLMobileTheme { MLMobileNavHost(container = shown) }
                    }
                }
            }
        }
        waitOrReport("問題のタブが開きませんでした") { exists("問題の一覧と進捗") }
    }

    /**
     * アプリが ML-Studio から受け取った名前の表 (GET /names). 名前はアプリに写しを持たないので, 画面の期待もこの表から作る.
     * 表を持たない古い ML-Studio では空で, 名前はキーのまま出る. 段階と状態の名前は, 4 の手順で ML-Studio と同じ名前かを確認する.
     */
    private fun screenNames(): ScreenNames = container.screenNames.names.value

    /** 学習の警告の 2 つの文 (loss が NaN か無限大, loss が下がらない). ML-Studio の名前の表の warnings から出す. */
    private fun warningTexts(): List<String> =
        listOf("loss_not_finite", "loss_stalled").map { screenNames().name(ScreenNames.WARNINGS, it) }

    /** [condition] が true になるのを待つ. 待ちの上限を超えたら, 画面のテキストを付けて失敗させる (CI のレポートで原因を追うため). */
    private fun waitOrReport(message: String, timeoutMillis: Long = 30_000, condition: () -> Boolean) =
        composeRule.waitUntilOrReport(message, timeoutMillis, condition)

    /** 画面にある全てのテキスト. */
    private fun screenTexts(): List<String> = composeRule.screenTexts()

    /** [waitWithRefresh] と同じだが, 時間切れのときは [message] と画面のテキストを出力してテストを失敗させる. */
    private fun waitWithRefreshOrReport(message: String, timeoutMillis: Long, check: () -> Boolean) {
        try {
            waitWithRefresh(timeoutMillis, check)
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("$message. 画面のテキスト: ${screenTexts()}", e)
        }
    }

    /** 問題のタブに, エラーが無いままサンプルの問題が表示されるのを待つ. 画面が自分で一覧を読み込んで表示することを確認するので, テストからは再読み込みしない. */
    private fun waitForProblemList(timeoutMillis: Long = 30_000) {
        waitOrReport("エラーの無い問題の一覧が表示されませんでした", timeoutMillis) {
            exists(PROBLEM_NAME, substring = true) &&
                !exists(UNREACHABLE_MESSAGE, substring = true) &&
                !exists(UNAUTHORIZED_MESSAGE, substring = true)
        }
    }

    /**
     * [done] を満たすまで待つ. 待つ間, エラーのカードに「再読み込み」が出ていれば 1 秒に 1 回までタップする.
     * ネットワークのエラーでは自動で再読み込みするので, ボタンが出ていない間は待つだけにする.
     */
    private fun retryUntil(message: String, timeoutMillis: Long = 60_000, done: () -> Boolean) {
        val button = hasText("再読み込み") and hasClickAction()
        var lastClick = 0L
        var lastGone: AssertionError? = null
        try {
            waitOrReport(message, timeoutMillis) {
                if (done()) {
                    true
                } else {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastClick >= 1_000 && composeRule.onAllNodes(button).fetchSemanticsNodes().isNotEmpty()) {
                        lastClick = now
                        lastGone = tapIfStillThere(button) ?: lastGone
                    }
                    false
                }
            }
        } catch (e: AssertionError) {
            // 時間切れのとき, タップで握りつぶした失敗があれば付ける (ボタンが消えたのではなく, 別の原因で失敗し続けていないかを追うため)
            val gone = lastGone ?: throw e
            throw AssertionError("${e.message}. 最後にタップで握りつぶした失敗: ${gone.message}", e)
        }
    }

    /**
     * 「再読み込み」のボタン [button] を, 残っていればタップする. 存在を確認してからタップするまでの間に,
     * 自動の再読み込みでボタンが消えることがある. そのときはタップを諦めて, 握りつぶした失敗を返す (タップできたら null).
     * 握りつぶすのはタップの操作だけで, 呼ぶ側の条件の確認には影響しない.
     */
    private fun tapIfStillThere(button: SemanticsMatcher): AssertionError? = tapIfStillThere { button }

    /**
     * [button] が返す matcher のボタンを, 残っていればタップする. スクロールとクリックの直前にそれぞれ [button] を呼び直すので,
     * スクロールで画面の位置が変わっても, 位置に頼る条件を取り直せる.
     */
    private fun tapIfStillThere(button: () -> SemanticsMatcher): AssertionError? =
        try {
            composeRule.onAllNodes(button())[0].performScrollTo()
            composeRule.onAllNodes(button())[0].performClick()
            null
        } catch (e: AssertionError) {
            e
        }

    /** 制御サーバーに ML-Studio の操作 [action] (stop, start, pause, resume) を要求する. start では新しい接続コードを返す. */
    private fun controlStudio(action: String): String = controlStudio(emulatorDns, STUDIO_HOST, controlPort, action)

    /** GatedPhotoProvider の Uri を作る前の, 操作の送り先 (テストの APK の ContentProvider). */
    private val gatedBase: Uri =
        Uri.parse("content://${InstrumentationRegistry.getInstrumentation().context.packageName}.gatedphotos")

    /** GatedPhotoProvider の操作 [method] (put, hold, release, reset) を, 写真の名前 [name] に対して送る. */
    /** provider のプロセスを, テストの間は生かしておく (メモリ不足で止められて, 登録した写真と待たせる指定が消えないように). */
    private var gateClient: ContentProviderClient? = null

    private fun gate(method: String, name: String?, extras: Bundle? = null) {
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        if (gateClient == null) gateClient = resolver.acquireContentProviderClient(gatedBase)
        checkNotNull(resolver.call(gatedBase, method, name, extras)) { "GatedPhotoProvider の $method に失敗しました" }
    }

    /** [file] の写真を GatedPhotoProvider に登録し, アプリに渡す Uri (content://) を返す. 名前は [name]. */
    private fun gatedPhoto(name: String, file: Uri): Uri {
        gate("put", name, Bundle().apply { putByteArray("data", File(file.path!!).readBytes()) })
        return gatedBase.buildUpon().appendPath(name).build()
    }

    /** 「ギャラリーから選ぶ」をタップする. 選択画面は開かず, [uris] がそのまま選んだ写真になる. */
    private fun pickPhotos(uris: List<Uri>) {
        photoRegistry.photos = uris
        // 送っている間はボタンが無効なので, 有効になってからタップする
        val button = hasText("ギャラリーから選ぶ") and isEnabled()
        scrollToAndWaitDisplayed(button)
        composeRule.onNode(button).performClick()
    }

    /** 失敗のメッセージ (アプリが表示する文の一部). 表示されたら推論が成功していないので, すぐテストを失敗させる. */
    private val photoFailureTexts = listOf(
        "推論が時間内に終わりませんでした", "ML-Studio から応答がありません", "ML-Studio が推論の結果を受け取れませんでした",
        "ML-Studio が写真を読めないか", "ML-Studio が対応していない形式", "写真が大きすぎて", "写真を縮小しても大きすぎて",
        "この写真を読めませんでした", "選んだ推論パッケージが ML-Studio に見つかりません", "ML-Studio がいま写真を受け付けられません",
        "続けられないため", "推論できなかったのは",
    )

    /** [text] か, 失敗のメッセージのどちらかが表示されるのを待つ. 失敗のメッセージが表示されたら, その文を出力してテストを失敗させる. */
    private fun waitForPhotoOrFailure(text: String, substring: Boolean = false, timeoutMillis: Long = 180_000) =
        waitForPhotoOrFailure(timeoutMillis) { exists(text, substring) }

    /** [shown] が成り立つか, 失敗のメッセージが表示されるのを待つ. 失敗のメッセージが表示されたら, その文を出力してテストを失敗させる. */
    private fun waitForPhotoOrFailure(timeoutMillis: Long = 180_000, shown: () -> Boolean) {
        composeRule.waitUntil(timeoutMillis) {
            shown() || photoFailureTexts.any { exists(it, substring = true) }
        }
        val failure = photoFailureTexts.firstOrNull { exists(it, substring = true) }
        check(failure == null) { "写真の推論が失敗しました: 画面に「$failure」が表示されています" }
    }

    /**
     * 1 枚の写真について, 推論結果のカードが表示されるのを待つ.
     * アプリは 150 秒まで待つので, テストはそれより長く待つ.
     */
    private fun waitForPhotoResult() = waitForPhotoOrFailure {
        // 結果のカードの 1 行目 (結論か「推論の結果」) で待つ. 1 行目の文は結果ごとに変わるので, testTag で探す
        composeRule.onAllNodes(hasTestTag(PHOTO_HEADLINE_TAG)).fetchSemanticsNodes().isNotEmpty()
    }

    /** 結果のカードの 1 行目に結論が出ている (結論が無いときの「推論の結果」でない) ことを確認する. */
    private fun assertConclusionHeadline() {
        val node = composeRule.onNode(hasTestTag(PHOTO_HEADLINE_TAG)).fetchSemanticsNode()
        val headline = node.config[SemanticsProperties.Text].joinToString("") { it.text }
        check(headline.isNotBlank() && headline != "推論の結果") { "結果のカードの 1 行目に結論がありません: 「$headline」" }
    }

    /** 履歴の 1 件の行 (タップすると結果を開く行). */
    private val historyRow = SemanticsMatcher("履歴の行") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label == "結果を開く"
    }

    private fun historyRowCount(): Int = composeRule.onAllNodes(historyRow).fetchSemanticsNodes().size

    /** 履歴が [count] 件になるのを待つ (履歴は結果が表示された後に書かれるので, 少し遅れる). */
    private fun waitForHistoryRows(count: Int) {
        composeRule.waitUntil(30_000) { historyRowCount() == count }
    }

    /** 前の実行で残った履歴を消す (件数を決まった値から数えるため). 履歴が無ければ何もしない. */
    private fun clearPhotoHistory() {
        if (historyRowCount() == 0) return
        composeRule.onNodeWithText("この問題の履歴を全て消す").performScrollTo().performClick()
        waitUntilDisplayed("履歴を全て消す")
        composeRule.onNodeWithText("全て消す").performClick()
        composeRule.waitUntil(30_000) { historyRowCount() == 0 }
    }

    /** [matcher] のノードが表示されるまで, スクロールしながら待つ (表示される前の確認でテストが失敗しないため). */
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

    /** 結果カードの種類の行の名前. 行は「light 55.1%」の形で読み上げられる. 明るい写真は light, 暗い写真は dark. */
    private fun photoClassNames(): List<String> = screenClasses().keys.toList()

    /** 結果カードの種類の行を, 名前とパーセントのペアにする. */
    private fun screenClasses(pattern: Regex = CLASS_PATTERN): Map<String, Double> {
        val nodes = composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription))
            .fetchSemanticsNodes()
        return nodes.flatMap { it.config[SemanticsProperties.ContentDescription] }
            .mapNotNull { pattern.matchEntire(it) }
            .associate { it.groupValues[1] to it.groupValues[2].toDouble() }
    }

    /** 既製のモデルの結果カードの種類の行を, 画面の順に名前とパーセントのペアにする. 数える範囲は「確からしさの高い種類」の見出しと同じカードの中だけ. */
    private fun readyCardClassRows(): List<Pair<String, Double>> {
        val card = composeRule.onNode(hasText("確からしさの高い種類")).onParent()
        return card.onChildren().fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
            .mapNotNull { READY_CLASS_PATTERN.matchEntire(it) }
            .map { it.groupValues[1] to it.groupValues[2].toDouble() }
    }

    /** 写真のファイル [file] を, 名前が [bundle] の推論パッケージで ML-Studio の API (推論の段階) で推論した結果の, 種類ごとのパーセント (制御サーバーが API を呼ぶ). */
    private fun studioClasses(file: File, bundle: String = photoBundle): Map<String, Double> {
        val json = JSONObject(predictViaStudio(emulatorDns, STUDIO_HOST, controlPort, bundle, file.readBytes()))
        val classes = json.getJSONArray("top_classes")
        return (0 until classes.length()).associate {
            classes.getJSONObject(it).getString("name") to classes.getJSONObject(it).getDouble("probability") * 100
        }
    }

    /** 2 つの結果の種類が同じで, パーセントの差がどれも [PERCENT_TOLERANCE] 以内か. */
    private fun sameClasses(left: Map<String, Double>, right: Map<String, Double>): Boolean =
        left.keys == right.keys && left.all { (name, percent) -> kotlin.math.abs(percent - right.getValue(name)) <= PERCENT_TOLERANCE }

    /** 2 つの結果で, 同じ種類のパーセントの差の最大. */
    private fun maxPercentGap(left: Map<String, Double>, right: Map<String, Double>): Double =
        left.maxOf { (name, percent) -> kotlin.math.abs(percent - right.getValue(name)) }

    /**
     * 画面の結果カードが, 写真 [uri] を ML-Studio の API (推論の段階) で推論した結果と同じか確認する.
     * アプリは写真を縮小して JPEG にして送るので, パーセントは [PERCENT_TOLERANCE] の差まで同じとみなす.
     */
    private fun assertSameAsStudio(uri: Uri) {
        val expected = studioClasses(File(uri.path!!))
        val actual = screenClasses()
        if (actual.keys == expected.keys) Log.i("StudioE2ETest", "アプリと ML-Studio の API (推論の段階) の差: ${maxPercentGap(actual, expected)}")
        check(sameClasses(actual, expected)) { "アプリの結果 $actual が ML-Studio の API (推論の段階) の結果 $expected と違います" }
    }

    /**
     * 8x8 の白と黒のマスを敷き詰めた画像. 平均の明るさが同じでも, 90 度回転すると結果が大きく変わる配置にしてある.
     * 画像の分類のパッケージの入力が 8x8 なので, 縮小した後もマスの配置が残る. 配置は, ML-Studio が作る乱数の重みに対して,
     * 回転した場合と回転していない場合の結果の差が, 正規化の前提を変えても大きくなるものを選んだ.
     */
    private fun patternBitmap(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val paint = Paint().apply { color = Color.WHITE }
        PATTERN_CELLS.forEachIndexed { row, cells ->
            cells.forEachIndexed { column, cell ->
                if (cell == '1') {
                    canvas.drawRect(width * column / 8f, height * row / 8f, width * (column + 1) / 8f, height * (row + 1) / 8f, paint)
                }
            }
        }
        return bitmap
    }

    /** 横長の [patternBitmap] を JPEG で書き, 向きのタグ [exifOrientation] を付ける (ピクセルは回転しない. null ならタグを付けない). */
    private fun writePatternPhoto(name: String, exifOrientation: Int?): Uri {
        val file = File(photoDirectory(), name)
        val bitmap = patternBitmap(80, 40)
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) { "写真のファイル $name を書けませんでした" } }
        } finally {
            bitmap.recycle()
        }
        if (exifOrientation != null) {
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, exifOrientation.toString())
                saveAttributes()
            }
        }
        return Uri.fromFile(file)
    }

    /** [writePatternPhoto] の写真を, 向きのタグどおりに (時計回りに 90 度) 回転したピクセルの JPEG. 向きのタグは付けない.
     * 端末で書いた PNG は ML-Studio の API (推論の段階) で読めなかったので (アプリは JPEG で送る), JPEG にする. */
    private fun writeRotatedPatternPhoto(name: String): Uri {
        val file = File(photoDirectory(), name)
        val source = patternBitmap(80, 40)
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, Matrix().apply { postRotate(90f) }, true)
        try {
            file.outputStream().use { check(rotated.compress(Bitmap.CompressFormat.JPEG, 95, it)) { "写真のファイル $name を書けませんでした" } }
        } finally {
            source.recycle()
            rotated.recycle()
        }
        return Uri.fromFile(file)
    }

    private fun photoDirectory(): File =
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "e2e-photos").apply { mkdirs() }

    /**
     * 端末に写真のファイルを書き, その URI を返す. [shade] (0 が黒, 255 が白) の 1 色で塗りつぶした画像にする.
     * [exifOrientation] があれば JPEG の向きのタグを付ける (画素は回さない).
     */
    private fun writePhoto(name: String, width: Int, height: Int, shade: Int, exifOrientation: Int? = null): Uri {
        val file = File(photoDirectory(), name)
        // 大きな写真でもメモリを使い切らないよう, 1 画素 2 バイトの形式にする
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        try {
            Canvas(bitmap).drawColor(Color.rgb(shade, shade, shade))
            file.outputStream().use { out ->
                val format = if (name.endsWith(".png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                check(bitmap.compress(format, 90, out)) { "写真のファイル $name を書けませんでした" }
            }
        } finally {
            bitmap.recycle()
        }
        if (exifOrientation != null) {
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, exifOrientation.toString())
                saveAttributes()
            }
        }
        return Uri.fromFile(file)
    }

    private fun exists(text: String, substring: Boolean = false): Boolean =
        composeRule.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    /** [text] が表示されるのを待つ. 表示されなければ待ちの上限で落ちる (画面の読み込みは本物の通信なので長めに待つ). */
    private fun waitForText(text: String, substring: Boolean = false, timeoutMillis: Long = 30_000) {
        composeRule.waitUntil(timeoutMillis) { exists(text, substring) }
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

    /** 下のタブ [tab] をタップし, 画面の見出し [title] が表示され, タブが選択の状態になるのを確認する. */
    private fun openTab(tab: String, title: String) {
        composeRule.onNodeWithText(tab).performClick()
        waitForText(title)
        composeRule.onNodeWithText(tab).assertIsSelected()
    }

    /**
     * 画面を再取得する (再取得の完了は待たない. 呼ぶ側が条件で待つ).
     *
     * プルして更新する操作は, このテストの画面では効かなかった. そこで, 同じ再取得を呼ぶアクセシビリティの操作
     * 「再読み込み」を実行する. 下にスワイプして更新する操作は, 実機の手順 (13 章の手順 4 など) で確認する.
     */
    private fun refresh() {
        val label = "再読み込み"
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
     * 学習のタブに表示される, 選んでいる問題のジョブのカード. 実行中の学習の欄のカードにも問題の名前が表示されるので, 条件から除く
     * (除かないと, 欄のカードをジョブのカードと取り違える).
     */
    private fun jobCardMatcher(state: String) =
        hasText(state) and hasClickAction() and notRunningSectionCard()

    /** 実行中の学習の欄にあるカードでないこと. 欄のカードは, 学習を持つ 3 つの問題の名前のどれかを持つ. */
    private fun notRunningSectionCard() =
        hasText(PROBLEM_NAME).not() and hasText(otherProblem).not() and hasText(warningProblem).not()

    /** 実行中の学習の欄の, 問題 [problem] のカード. */
    private fun runningCardMatcher(problem: String) = hasText(problem) and hasText("実行中") and hasClickAction()

    private fun hasRunningCard(problem: String): Boolean =
        composeRule.onAllNodes(runningCardMatcher(problem)).fetchSemanticsNodes().isNotEmpty()

    /** 選択中の問題にあるジョブのカードの数 (どの状態でも数える). 実行中の学習の欄のカードは数えない. */
    private fun jobCardCount(): Int =
        JOB_STATE_NAMES.sumOf { composeRule.onAllNodes(jobCardMatcher(it)).fetchSemanticsNodes().size }

    /**
     * 状態が [state] である最初のジョブのカードに付いた「同じ設定でやり直す」ボタン. ボタンはカードのタップできる領域の外にあるので,
     * カードより下にあるボタンのうち, 一番上のものを選ぶ (中断のカードのボタンを取り違えないため).
     */
    private fun rerunButtonOf(state: String): SemanticsNodeInteraction {
        val cardTop = composeRule.onAllNodes(jobCardMatcher(state)).fetchSemanticsNodes().first().positionInRoot.y
        val buttons = composeRule.onAllNodes(hasText("同じ設定でやり直す") and hasClickAction())
        val index = buttons.fetchSemanticsNodes().withIndex()
            .filter { it.value.positionInRoot.y > cardTop }
            .minBy { it.value.positionInRoot.y }
            .index
        return buttons[index]
    }

    private fun waitUntilJobCard(state: String) {
        composeRule.waitUntil(30_000) { hasJobCard(state) }
    }

    private fun jobCardTexts(state: String): List<String> =
        jobCard(state).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }

    /** [matcher] に合う最初のノードの, 画面の根からの縦の位置. 無ければ null. */
    private fun topOf(matcher: SemanticsMatcher): Float? =
        composeRule.onAllNodes(matcher).fetchSemanticsNodes().firstOrNull()?.positionInRoot?.y

    /** 学習のジョブの欄の上端. 「問題: 名前」の見出しがそれ. 実行中の学習の欄 (以下, 欄) は, この見出しより上にある. */
    private fun jobsTop(): Float? = topOf(hasText("問題: ", substring = true))

    /** 欄にある, [matcher] に合うノードの縦の位置. 欄は見出し「実行中の学習」から, 学習のジョブの欄の上端まで. */
    private fun runningSectionNodes(matcher: SemanticsMatcher): List<Float> {
        val top = topOf(hasText("実行中の学習")) ?: return emptyList()
        val bottom = jobsTop() ?: return emptyList()
        return composeRule.onAllNodes(matcher).fetchSemanticsNodes()
            .map { it.positionInRoot.y }
            .filter { it > top && it < bottom }
    }

    /** 学習のジョブの欄の上端より下に, 接続できないエラーがあるか (実行中の学習の欄のエラーは含まない). */
    private fun hasErrorBelowJobsTop(): Boolean {
        val top = jobsTop() ?: return false
        return composeRule.onAllNodes(hasText(UNREACHABLE_MESSAGE, substring = true)).fetchSemanticsNodes()
            .any { it.positionInRoot.y > top }
    }

    /** 欄の中に, [matcher] に合うノードがあるか. */
    private fun inRunningSection(matcher: SemanticsMatcher): Boolean = runningSectionNodes(matcher).isNotEmpty()

    /**
     * 欄の「再読み込み」をタップする. 学習のジョブの欄にも同じボタンがあるので, 欄の中のボタンだけを選ぶ.
     * 確認とタップの間にボタンが消えたら, タップをスキップして, 無視した失敗を返す (タップできたら null).
     * 欄の位置はスクロールで変わるので, スクロールとクリックの直前にそれぞれ取り直す. 別の欄のボタンはタップしない.
     */
    private fun clickRunningSectionRetry(): AssertionError? {
        val button = { sectionRetryButton() }
        if (composeRule.onAllNodes(button()).fetchSemanticsNodes().isEmpty()) return null
        return tapIfStillThere(button)
    }

    /** 欄の中の「再読み込み」のボタンの matcher. 欄の位置は呼んだ時点のもので, 欄が見つからなければ何にも合わない. */
    private fun sectionRetryButton(): SemanticsMatcher {
        val top = topOf(hasText("実行中の学習"))
        val bottom = jobsTop()
        if (top == null || bottom == null) return SemanticsMatcher("実行中の学習の欄が見つからない") { false }
        val inSection = SemanticsMatcher("実行中の学習の欄の中") { it.positionInRoot.y > top && it.positionInRoot.y < bottom }
        return hasText("再読み込み") and hasClickAction() and inSection
    }

    /** 画面にある経過時間の値 (「3 分」など) と, その縦の位置. 読み上げの文「経過時間 3 分」から値を取る. */
    private fun elapsedNodes(): List<Pair<Float, String>> =
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription))
            .fetchSemanticsNodes()
            .mapNotNull { node ->
                val text = node.config[SemanticsProperties.ContentDescription].firstOrNull { it.startsWith("経過時間 ") }
                text?.let { node.positionInRoot.y to it.removePrefix("経過時間 ") }
            }

    /** 欄にある問題 [problem] のカードの経過時間. 経過時間は, カードの直後にある. カードが無ければ null. */
    private fun runningCardElapsed(problem: String): String? {
        val cardTop = topOf(runningCardMatcher(problem)) ?: return null
        val bottom = jobsTop() ?: return null
        return elapsedNodes().filter { it.first > cardTop && it.first < bottom }.minByOrNull { it.first }?.second
    }

    /** 学習のジョブの欄にある, 実行中のジョブのカードの経過時間. ジョブのカードが無ければ null. */
    private fun jobCardElapsed(): String? {
        val top = jobsTop() ?: return null
        return elapsedNodes().filter { it.first > top }.minByOrNull { it.first }?.second
    }

    /** 動き続ける学習のカードのエポック (「12 / 100000」の 12). カードが表示されていないか, エポックが読めなければ null. */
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

    /**
     * 段階 [stage] の行 (問題ごとに 1 つ) の状態の名前. 行の中の文は読み上げの順に, 段階の名前, 状態の名前, ... と並ぶ.
     * 行が 1 つも無ければ空のリスト.
     */
    private fun stageRowStates(stage: String): List<String> {
        val nodes = composeRule.onAllNodes(hasText(stage, substring = true) and hasClickAction()).fetchSemanticsNodes()
        // 他の行の詳細にも段階の名前が表示されるので, 1 つ目の文が段階の名前そのものの行だけにする
        return nodes.map { it.config[SemanticsProperties.Text] }
            .filter { it.size >= 2 && it[0].text == stage }
            .map { it[1].text }
    }

    /** 写真の選択画面を開かず, [photos] をそのまま選んだ結果として返す入り口. */
    private class PhotoRegistry : ActivityResultRegistry() {
        var photos: List<Uri> = emptyList()

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            // ActivityResultContract の結果は Uri のリスト
            @Suppress("UNCHECKED_CAST")
            dispatchResult(requestCode, photos as O)
        }
    }

    private companion object {
        /** 3 枚の一括を選んでから, 1 枚目の進捗が表示されるまで待つ時間. 負荷のある環境で画面の描画が遅れることを考えた長さ. */
        const val BATCH_START_TIMEOUT_MILLIS = 120_000L

        /** [STUDIO_HOST] だけを [EMULATOR_HOST_ADDRESS] に解決する名前解決. 他のホスト名は通常どおり解決する. */
        val emulatorDns = EmulatorDns(listOf(STUDIO_HOST))

        /** ML-Studio に届かないときのエラー (メッセージの先頭). */
        const val UNREACHABLE_MESSAGE = "ML-Studio に接続できません"

        /** 帯に表示される文の一部 (「<時刻> の時点の一覧です. …」). */
        const val SNAPSHOT_BANNER = "の時点の一覧です"

        /** 学習のタブの帯に表示される文の一部 (「<時刻> の時点の進捗です. …」). 学習のタブだけ「一覧」でなく「進捗」と書く. */
        const val SNAPSHOT_BANNER_PROGRESS = "の時点の進捗です"

        /** トークンが使えないときのエラー (メッセージの先頭). */
        const val UNAUTHORIZED_MESSAGE = "ML-Studio との接続が切れました"

        /** QR コードに載る宛先の名前 (`--mobile-host` に渡す名前と同じ). */
        const val STUDIO_HOST = "studio-e2e.ts.net"

        /** `scripts/studio-e2e.sh` が作るサンプルの問題の名前. */
        const val PROBLEM_NAME = "解約の引き止め"

        /** ジョブのカードに表示する状態名 (ML-Studio が返す state_name). */
        val JOB_STATE_NAMES = listOf("実行中", "終了処理中", "完了", "中断", "失敗", "未完了")

        /** ML-Studio の API が返す段階の状態と, ML-Studio の名前の表 (GET /names の states) が返す状態の名前. */
        val STATE_NAMES = mapOf(
            "skip" to "不要",
            "blocked" to "前提が不足",
            "running" to "実行中",
            "stale" to "古い",
            "done" to "済み",
            "none" to "未着手",
        )

        /** 赤の判定で隠した結論 (決めたこと) の文の一部. 画像 1 枚の推論では「1 行のうち 1 行を「…」と判断しました」になる. */
        const val BAD_DECIDED = "と判断しました"

        /** 赤の判定の結果のカードで, 結論を隠したときの文. */
        const val HELD_BRIEF = "結論はまだ出していません。"

        /** 結果のカードの題の形 (「12/10 22:53 の結果」. 同じ分の結果には「 (画像)」のような手がかりが付く). */
        val RESULT_TITLE = Regex("""\d{1,2}/\d{1,2} \d{2}:\d{2} の結果( \(.+\))?""")

        /** 動き続ける学習 (エポック 10 万) のカードのエポックの文. */
        val EPOCH_PATTERN = Regex("""(\d+) / 100000""")

        /** 結果カードの種類の行が読み上げられる文字列. 名前, 空白, パーセントの順に並ぶ. */
        val CLASS_PATTERN = Regex("""(light|dark) (\d+(\.\d+)?)%""")

        /** 既製のモデルの結果カードの種類の行. 種類の名前は ImageNet の 1000 種類のどれかで, 空白を含む. */
        val READY_CLASS_PATTERN = Regex("""(.+) (\d+(\.\d+)?)%""")
        /** 写真を送ってから結果が表示されるまでの上限 (アプリの待ち時間と同じ 150 秒). */
        const val PHOTO_LIMIT_MILLIS = 150_000L
        /** アプリの結果と ML-Studio の API (推論の段階) の結果の, パーセントの差の許容 (アプリは写真を縮小して JPEG にして送る). */
        const val PERCENT_TOLERANCE = 3.0
        /** [patternBitmap] のマス. 1 が白. */
        val PATTERN_CELLS = listOf("10110010", "01110101", "01110100", "00000001", "10001111", "00000101", "11100001", "00100101")
        /** 向きの確認で, 回転した写真と回転していない写真の結果に必要な, パーセントの差の下限 (許容の 3 倍以上). */
        const val MIN_ORIENTATION_GAP = 10.0
    }
}
