package io.github.victor_von_pooh.mlmobile.widget

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.Button
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.MainActivity
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.notification.TrainingNotifier
import io.github.victor_von_pooh.mlmobile.ui.common.Message

/**
 * 学習の進みを出すホーム画面のウィジェット (Jetpack Glance).
 *
 * Glance は, Compose に似た書き方でウィジェットの画面を作る道具. 描く中身は Android が別の仕組み (RemoteViews) で
 * ホーム画面のアプリ (ランチャー) に渡す. 通信は描くときにしない. 最後に読んだ様子 ([WidgetStore]) を描くだけで,
 * 読み直しは [TrainingWidgetUpdater] が行う.
 */
class TrainingWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as MLMobileApplication).container
        // 初めてホーム画面に置かれたときは覚えた様子が無いので, 1 度だけ読む
        val snapshot = container.widgetStore.snapshot() ?: container.widgetUpdater.load()
        // 画面がロックされている間は問題の名前を出さない. 通知がロック画面で名前を隠す決め (VISIBILITY_PRIVATE) と合わせる
        val locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val text = widgetText(snapshot, hideName = locked)
        val openIntent = openTrainingIntent(context, snapshot.state, includeName = !locked)

        provideContent {
            // GlanceTheme は端末の色 (Android 12 以降は壁紙の色) と暗い表示に合わせる
            GlanceTheme {
                WidgetContent(context, text, openIntent)
            }
        }
    }
}

/** ホーム画面にウィジェットを置いたときに Android が呼ぶ窓口. AndroidManifest.xml の receiver が指す. */
class TrainingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TrainingWidget()
}

/** 更新のボタンを押したときの処理. 学習の様子を読み直して, ウィジェットを描き直す. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val container = (context.applicationContext as MLMobileApplication).container
        container.widgetUpdater.refresh()
    }
}

/**
 * ウィジェットを押したときに学習のタブを開く Intent.
 *
 * 通知を押したときと同じ道を使う. 問題の識別子と名前を extra に載せると, [MainActivity] が頼み
 * ([io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests]) に預け, 学習のタブでその問題を選ぶ.
 * 問題が決まらない様子 (つないでいない, 選んでいない) では extra を付けず, アプリを開くだけにする.
 * 名前は [includeName] が false なら載せない (アプリが名前を引き直す).
 */
fun openTrainingIntent(context: Context, state: WidgetState, includeName: Boolean): Intent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val problem = when (state) {
        is WidgetState.NoTraining -> state.problemId to state.problemName
        is WidgetState.Job -> state.problemId to state.problemName
        is WidgetState.Unreadable -> state.problemId to state.problemName
        WidgetState.NotConnected, WidgetState.NoProblem -> null
    }
    if (problem != null) {
        intent.putExtra(TrainingNotifier.EXTRA_PROBLEM_ID, problem.first)
        if (includeName) intent.putExtra(TrainingNotifier.EXTRA_PROBLEM_NAME, problem.second)
    }
    return intent
}

private fun Message.resolve(context: Context): String = context.getString(id, *args.toTypedArray())

@Composable
private fun WidgetContent(context: Context, text: WidgetText, openIntent: Intent) {
    val problem = text.problem?.resolve(context)
    val status = text.status.resolve(context)
    val updated = text.updated.resolve(context)
    // 読み上げは 3 行を 1 つの文にまとめ, 押すと学習のタブが開くことも伝える (行ごとに読むと途切れるため)
    val spoken = listOfNotNull(problem, status, updated, context.getString(R.string.widget_open_spoken))
        .joinToString(". ")

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(16.dp)
            .padding(12.dp),
    ) {
        // 文の部分を押すとアプリの学習のタブが開く
        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .defaultWeight()
                .clickable(actionStartActivity(openIntent))
                .semantics { contentDescription = spoken },
        ) {
            if (problem != null) {
                Text(
                    text = problem,
                    maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                )
            }
            Text(
                text = status,
                maxLines = 3,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = updated,
                maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                modifier = GlanceModifier.defaultWeight(),
            )
            Spacer(modifier = GlanceModifier.width(8.dp))
            Button(
                text = context.getString(R.string.widget_refresh),
                onClick = actionRunCallback<RefreshAction>(),
                modifier = GlanceModifier.semantics {
                    contentDescription = context.getString(R.string.widget_refresh_spoken)
                },
            )
        }
    }
}
