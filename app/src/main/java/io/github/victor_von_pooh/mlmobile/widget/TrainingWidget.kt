package io.github.victor_von_pooh.mlmobile.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.material3.ColorProviders
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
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
import io.github.victor_von_pooh.mlmobile.ui.common.formatWithNote
import io.github.victor_von_pooh.mlmobile.ui.common.joinSentences
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import io.github.victor_von_pooh.mlmobile.ui.theme.appColorScheme

/**
 * 学習の進捗を表示するホーム画面のウィジェット (Jetpack Glance) を描く.
 *
 * Glance は, Compose に似た書き方でウィジェットの画面を作る道具. 描く中身は Android が別の仕組み (RemoteViews) で
 * ホーム画面のアプリ (ランチャー) に渡す. 通信は描くときにしない. 最後に読んだ状態 ([WidgetStore]) を描くだけで,
 * 再読み込みは [TrainingWidgetUpdater] が行う.
 */
class TrainingWidget : GlanceAppWidget() {
    // 置かれた大きさに合わせて, 小さい表示と通常の表示を描き分ける. 2 つの値は, 描き分ける大きさの目安 (Glance が置かれた大きさに合う方を選び, LocalSize に入れる)
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SMALL_SIZE, REGULAR_SIZE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as MLMobileApplication).container
        val remembered = container.widgetStore.snapshot()
        val connection = container.widgetStore.problem()?.connection
        // 名前の表は通信せずに端末から読む (描くときは通信しないため)
        val names = container.screenNames.cached()

        provideContent {
            // 初めて置かれたときは保存した状態が無いので, 先に「まだ更新していません」を描き, 読み終えたら描き替える
            var snapshot by remember { mutableStateOf(remembered) }
            LaunchedEffect(Unit) {
                if (remembered == null) snapshot = container.widgetUpdater.load()
            }
            // 色はアプリと同じ決まった配色にし, 暗い表示に合わせて切り替える (壁紙の色に任せると, アプリと違う色になるため)
            GlanceTheme(colors = WIDGET_COLORS) {
                WidgetContent(context, widgetText(snapshot, names), snapshot?.state, connection)
            }
        }
    }
}

private val WIDGET_COLORS = ColorProviders(light = appColorScheme(darkTheme = false), dark = appColorScheme(darkTheme = true))

private val SMALL_SIZE = DpSize(110.dp, 40.dp)
private val REGULAR_SIZE = DpSize(180.dp, 100.dp)

/**
 * ホーム画面にウィジェットを置いたときに Android が呼ぶ入口. AndroidManifest.xml の receiver が指す.
 *
 * 最初の 1 つが置かれたとき ([onEnabled]) に再読み込みの定期の仕事を登録し, 最後の 1 つが消えたとき ([onDisabled]) に取り消す
 * (ウィジェットを使わない端末で, 仕事を動かし続けないため).
 */
class TrainingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TrainingWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        TrainingWidgetScheduler.setEnabled(context, enabled = true)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        TrainingWidgetScheduler.setEnabled(context, enabled = false)
    }
}

/** 更新のボタンをタップしたときの処理. 学習の状態を再読み込みして, ウィジェットを描き直す. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val container = (context.applicationContext as MLMobileApplication).container
        container.widgetUpdater.refresh()
    }
}

/**
 * ウィジェットをタップしたときに学習のタブを開く Intent.
 *
 * 通知をタップしたときと同じ経路を使う. 問題の識別子と名前を extra に載せると, [MainActivity] が要求
 * ([io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests]) に渡し, 学習のタブでその問題を選ぶ.
 * 問題が決まらない状態 (接続していない, 選んでいない) では extra を付けず, アプリを開くだけにする.
 * [connection] (保存した問題の接続先のキー) があれば `EXTRA_CONNECTION` に載せる. 切り替えた直後, 描き直す前にタップされても, 前の問題を開かないため.
 */
fun openTrainingIntent(context: Context, state: WidgetState?, connection: Int? = null): Intent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val problem = when (state) {
        is WidgetState.NoTraining -> state.problemId to state.problemName
        is WidgetState.Job -> state.problemId to state.problemName
        is WidgetState.Unreadable -> state.problemId to state.problemName
        WidgetState.NotConnected, WidgetState.NoProblem, null -> null
    }
    if (problem != null) {
        intent.putExtra(TrainingNotifier.EXTRA_PROBLEM_ID, problem.first)
        intent.putExtra(TrainingNotifier.EXTRA_PROBLEM_NAME, problem.second)
        // 問題を選んでいないときの実行中の学習は, 通知と同じく曲線まで開く
        (state as? WidgetState.Job)?.jobId?.let { intent.putExtra(TrainingNotifier.EXTRA_JOB, it) }
        // 接続先のキーは, 問題を選んでいるときは保存した問題のもの, 選んでいないときは実行中の 1 件を読んだときのものを使う
        val mark = (state as? WidgetState.Job)?.takeIf { it.jobId != null }?.connection ?: connection
        mark?.let { intent.putExtra(TrainingNotifier.EXTRA_CONNECTION, it) }
    }
    return intent
}

/** ウィジェットの中身. 大きさは `LocalSize` で決まる. テストから直接描くため internal にしている. */
@Composable
internal fun WidgetContent(context: Context, text: WidgetText, state: WidgetState?, connection: Int?) {
    val openIntent = openTrainingIntent(context, state, connection)
    val problem = text.problem?.resolve(context)
    val status = text.status.resolve(context)
    val notice = text.notice?.resolve(context)
    val updated = text.updated.resolve(context)
    // 読み上げは各行を 1 つの文にまとめ, タップすると学習のタブが開くことも伝える (行ごとに読むと途切れるため).
    // 状態の行は「12 / 20」の「/」を読ませないよう, 読み上げ用の文を使う
    val size = LocalSize.current.let { widgetSizeOf(it.width, it.height) }
    val spoken = joinSentences(spokenParts(text, size).map { it.resolve(context) })

    if (size == WidgetSize.Small) {
        // 小さい大きさ: 状態の 1 行だけ. 全体をタップすると学習のタブが開く. 更新のボタンは置かない
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.widgetBackground)
                .cornerRadius(16.dp)
                .padding(horizontal = 10.dp, vertical = 2.dp)
                .clickable(actionStartActivity(openIntent))
                .semantics { contentDescription = spoken },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                // 再読み込みに失敗して前の状態を表示しているときは, 見た目でも分かるよう「(古い)」を添える
                text = text.compactStatus.resolve(context).let {
                    if (notice != null) context.formatWithNote(R.string.widget_compact_stale, it) else it
                },
                maxLines = 2,
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold),
            )
        }
        return
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(16.dp)
            .padding(12.dp),
    ) {
        // 文の部分をタップするとアプリの学習のタブが開く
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
            if (notice != null) {
                Text(
                    text = notice,
                    maxLines = 2,
                    style = TextStyle(color = GlanceTheme.colors.error, fontSize = 12.sp),
                )
            }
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
