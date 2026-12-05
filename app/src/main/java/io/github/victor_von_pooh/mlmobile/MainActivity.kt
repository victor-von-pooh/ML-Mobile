package io.github.victor_von_pooh.mlmobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.victor_von_pooh.mlmobile.navigation.MLMobileNavHost
import io.github.victor_von_pooh.mlmobile.notification.AppVisibility
import io.github.victor_von_pooh.mlmobile.notification.TrainingNotifier
import io.github.victor_von_pooh.mlmobile.notification.trainingOpenRequestOf
import io.github.victor_von_pooh.mlmobile.shortcut.shortcutTargetOf
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * アプリの唯一の Activity.
 *
 * 画面の移り変わりは Compose の中 (MLMobileNavHost) で行うので, Activity は 1 つだけ置く.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 画面の端 (上の時刻の帯と下の操作の帯の背後) まで描く. 中身は Scaffold が帯を避けて置く
        enableEdgeToEdge()
        // アプリ全体で 1 つずつ使うもの (MLMobileApplication が持つ)
        val container = (application as MLMobileApplication).container
        // 通知をタップして開いたときは, 学習のタブでその問題を選ぶ. 画面の回転で作り直されたときは同じ Intent が
        // 残っていて選び直してしまうので, 新しく開いたとき (savedInstanceState が null) だけ読む
        if (savedInstanceState == null) postOpenRequest(intent)
        setContent {
            MLMobileTheme {
                MLMobileNavHost(container = container)
            }
        }
    }

    /**
     * 画面が見えたとき. 学習の終わりの確認をすぐに 1 回行い, 前面にある間は約 1 分ごとの確認を続ける
     * (開いている間に終わった学習をすぐ通知するため). 通知がオフなら何もしない.
     */
    override fun onStart() {
        super.onStart()
        AppVisibility.visible = true
        val container = (application as MLMobileApplication).container
        // DataStore の読み出しは suspend なので, 画面の寿命に合わせたコルーチンで読む
        lifecycleScope.launch {
            if (container.settingsStore.notificationsEnabled.first()) container.eventsScheduler.checkSoon()
        }
    }

    /** 画面が見えなくなったとき. 短い間隔の確認は, 学習が動いている間だけ続く. */
    override fun onStop() {
        AppVisibility.visible = false
        super.onStop()
    }

    /**
     * 開いている間に通知をタップされたとき, 新しい画面を作らずここに届く (AndroidManifest の `launchMode="singleTop"` のため).
     * [setIntent] で今の Intent を差し替えておく (差し替えないと, 後から読む `intent` が古いままになる).
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        postOpenRequest(intent)
    }

    /** 通知の Intent に問題の識別子があれば, またはショートカットの Intent なら, 学習のタブで開く要求として渡す. 形が合わないものは渡さない. */
    private fun postOpenRequest(intent: Intent?) {
        // ショートカットは action だけを見る (extra は読まない). 他のアプリが同じ Intent を送っても, 開くのはタブだけ
        shortcutTargetOf(intent?.action)?.let {
            (application as MLMobileApplication).container.shortcutRequests.post(it)
        }
        val request = trainingOpenRequestOf(
            problemId = intent?.getStringExtra(TrainingNotifier.EXTRA_PROBLEM_ID),
            problemName = intent?.getStringExtra(TrainingNotifier.EXTRA_PROBLEM_NAME),
            jobId = intent?.getStringExtra(TrainingNotifier.EXTRA_JOB),
            resultId = intent?.getStringExtra(TrainingNotifier.EXTRA_RESULT),
            // キーが無いか Int でないときは null (他のアプリが違う型で送っても読まない)
            connection = intent?.extras?.connectionOrNull(),
        ) ?: return
        (application as MLMobileApplication).container.trainingOpenRequests.post(request)
    }
}

/** 通知の Intent の extra から, 接続先のキーを読む. 無いとき, Int でないときは null. */
@Suppress("DEPRECATION") // 型を問わず読んで Int かを調べるため, 型ごとの読み出しでは足りない
private fun Bundle.connectionOrNull(): Int? = get(TrainingNotifier.EXTRA_CONNECTION) as? Int
