package io.github.victor_von_pooh.mlmobile.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.victor_von_pooh.mlmobile.MainActivity
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.FinalLoss
import io.github.victor_von_pooh.mlmobile.data.FinishedTraining
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.data.ResultAlert
import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import io.github.victor_von_pooh.mlmobile.data.TRAIN_LOSS_SERIES
import io.github.victor_von_pooh.mlmobile.data.TrainingWarning
import io.github.victor_von_pooh.mlmobile.data.VALID_LOSS_SERIES
import io.github.victor_von_pooh.mlmobile.data.WarningAlert
import io.github.victor_von_pooh.mlmobile.ui.training.curveSeriesLabel
import io.github.victor_von_pooh.mlmobile.ui.training.warningText
import io.github.victor_von_pooh.mlmobile.ui.training.formatEpoch
import io.github.victor_von_pooh.mlmobile.ui.training.formatValue

/** 通知の題. 終わった 3 つの状態に自然な文を当てる. それ以外の状態は通知しないので null. */
@StringRes
fun finishedTitle(state: JobState): Int? =
    when (state) {
        JobState.Completed -> R.string.notification_training_completed
        JobState.Stopped -> R.string.notification_training_stopped
        JobState.Failed -> R.string.notification_training_failed
        JobState.Running, JobState.Finishing, JobState.Unknown -> null
    }

/** 警告の通知の題. 画面の警告の文と同じ ([warningText]). 警告が無い ([TrainingWarning.None]) ときは null. */
fun warningTitle(warning: TrainingWarning, names: ScreenNames): String? = warningText(warning, names)

/** loss の行の系列の名前 (学習用の loss, 検証用の loss). 曲線の系列名と同じ ([curveSeriesLabel]). */
fun lossSeriesName(loss: FinalLoss, names: ScreenNames): String =
    curveSeriesLabel(names, if (loss.validation) VALID_LOSS_SERIES else TRAIN_LOSS_SERIES)

/**
 * 通知の本文.
 *
 * @property collapsed 折りたたんだときの 1 行. 行が 2 つあれば「 / 」で連結する. 行が無ければ null
 * @property expanded 広げたときの本文. 行が 2 つあるときだけ, 改行で連結して持つ. それ以外は null (折りたたんだ行のままでよいため)
 */
data class NotificationBody(val collapsed: String?, val expanded: String?)

/** 問題の行 [problem] と loss の行 [loss] (どちらも無ければ null) から, 通知の本文を作る. */
fun notificationBody(problem: String?, loss: String?): NotificationBody {
    val lines = listOfNotNull(problem, loss)
    return NotificationBody(
        collapsed = lines.takeIf { it.isNotEmpty() }?.joinToString(" / "),
        expanded = lines.takeIf { it.size > 1 }?.joinToString("\n"),
    )
}

/**
 * 学習の終わりを端末の通知に表示する.
 *
 * 通知は「チャネル」に属して表示する (Android 8 以上の決まり). 利用者は端末の設定でチャネルごとに音や表示を決められるので,
 * 種類の違う通知を追加するときは別のチャネルにする. 今は「学習の終わり」の 1 つだけ.
 *
 * @param context 通知を表示する Context. 作り方は WorkManager の仕事 ([TrainingEventsWorker]) から渡す
 * @param names ML-Studio から受け取った名前の表を返す. 警告の題と loss の行の系列名に使う
 */
class TrainingNotifier(private val context: Context, private val names: () -> ScreenNames = { ScreenNames.EMPTY }) {
    /**
     * [items] を 1 件 1 通知で表示し, 個別には表示しなかった分 [overflow] 件があれば「ほか N 件の学習が終わりました」の通知 1 つにまとめる.
     * 通知が許されていなければ (Android 13 以降の許可を断った, 端末の設定でオフにした) 何も表示しない.
     *
     * 通知は `notify(tag, id, ...)` で表示し, tag にジョブの識別子を使う. 同じジョブをもう一度表示したときは
     * 新しい通知が重ならずに古い通知を置き換えるので, 通知の二重はここでも防げる.
     */
    // 許可は areNotificationsEnabled で確認している (Android 13 以降は POST_NOTIFICATIONS の許可を含む). lint はこの形を読み取れないので抑える
    @SuppressLint("MissingPermission")
    fun show(items: List<FinishedTraining>, overflow: Int = 0) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        createChannel(context)
        for (item in items) {
            val title = finishedTitle(item.state) ?: continue
            val builder = builder(context.getString(title), openIntent(item))
            // 問題の名前が無いときはその行を省く (「問題: -」と表示しても意味が無いため)
            val body = notificationBody(
                item.problemName?.let { context.getString(R.string.notification_training_problem, it) },
                item.loss?.let {
                    context.getString(R.string.notification_training_loss, lossSeriesName(it, names()), formatValue(it.value), formatEpoch(it.epoch))
                },
            )
            body.collapsed?.let { builder.setContentText(it) }
            body.expanded?.let { builder.setStyle(NotificationCompat.BigTextStyle().bigText(it)) }
            manager.notify(item.job, NOTIFICATION_ID, builder.build())
        }
        if (overflow > 0) {
            val title = context.getString(R.string.notification_training_more, overflow)
            manager.notify(OVERFLOW_TAG, NOTIFICATION_ID, builder(title, openIntent(null, OVERFLOW_TAG)).build())
        }
    }

    /**
     * 学習の警告を 1 件 1 通知で表示する. 通知が許されていなければ何も表示しない.
     *
     * 学習の終わりとは別のチャネル ([WARNING_CHANNEL_ID]) で表示する. 通知の tag は `warning!` にジョブの ID を付けたものにして,
     * 同じジョブの完了通知と置き換わらないようにする. 同じジョブの同じ警告をもう一度表示したときは置き換わる.
     * タップしたときの開き方は完了通知と同じ ([openIntentOf]).
     */
    @SuppressLint("MissingPermission")
    fun showWarnings(alerts: List<WarningAlert>) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        createChannel(context)
        for (alert in alerts) {
            val title = warningTitle(alert.warning, names()) ?: continue
            val tag = WARNING_TAG_PREFIX + alert.job
            // 開く先の作り方は完了通知と同じ. 終わった状態は使わないので, 動いている状態を入れる
            val target = FinishedTraining(alert.job, alert.problemId, alert.problemName, JobState.Running, alert.connection)
            val builder = builder(title, openIntent(target, tag), WARNING_CHANNEL_ID)
                .setContentText(context.getString(R.string.notification_training_problem, alert.problemName))
            manager.notify(tag, NOTIFICATION_ID, builder.build())
        }
    }

    /**
     * 新しい結果を 1 件 1 通知で表示する. 通知が許されていなければ何も表示しない.
     *
     * 学習の通知とは別のチャネル ([RESULT_CHANNEL_ID]) で表示する. 通知の tag は `result!<問題の ID>!<結果の ID>` の形にして,
     * 学習の通知と置き換わらないようにする. 同じ結果をもう一度表示したときは置き換わる.
     * タップすると, 結果のタブでその結果の詳細を開く ([resultIntentOf]).
     */
    @SuppressLint("MissingPermission")
    fun showResults(alerts: List<ResultAlert>) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        createChannel(context)
        for (alert in alerts) {
            val tag = "$RESULT_TAG_PREFIX${alert.problemId}!${alert.resultId}"
            val intent = PendingIntent.getActivity(
                context,
                tag.hashCode(),
                resultIntentOf(context, alert),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val builder = builder(context.getString(R.string.notification_result_new), intent, RESULT_CHANNEL_ID)
                .setContentText(context.getString(R.string.notification_training_problem, alert.problemName))
            manager.notify(tag, NOTIFICATION_ID, builder.build())
        }
    }

    /**
     * 通知の共通の作り. 題 [title] と, タップしたときの [intent] を付ける.
     *
     * ロック画面では問題の名前を隠す (`VISIBILITY_PRIVATE`). 隠す間は, 名前の無い公開用の通知 (`setPublicVersion`) を表示する.
     * 画面を開いた後は, 名前の入った通常の通知が表示される.
     */
    private fun builder(title: String, intent: PendingIntent, channel: String = CHANNEL_ID): NotificationCompat.Builder {
        val public = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_tab_training)
            .setContentTitle(title)
            .build()
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_tab_training)
            .setContentTitle(title)
            .setContentIntent(intent)
            // タップしたら通知を消す
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
    }

    /**
     * 通知をタップしたときにアプリを開く PendingIntent.
     *
     * PendingIntent は「後で, 別のアプリ (ここでは通知の画面) がこのアプリの権限で実行する Intent」を包んで渡すもの.
     * `FLAG_IMMUTABLE` は受け取った側が中身を書き換えられないことを示すフラグで, Android 12 以降は付ける決まり.
     * 要求の番号 (`requestCode`) をジョブごとに変えるが, 番号 (hashCode) は別のジョブと重なることがある.
     * 重なっても別の PendingIntent になるよう, Intent の `data` にジョブごとの Uri を入れる (`FLAG_UPDATE_CURRENT` で extra が上書きされないため).
     * Intent の中身は [openIntentOf] が作る.
     */
    private fun openIntent(item: FinishedTraining?, key: String = item?.job.orEmpty()): PendingIntent =
        PendingIntent.getActivity(
            context,
            key.hashCode(),
            openIntentOf(context, item),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        /** 「学習の終わり」のチャネルの識別子. 一度作ったら変えない (変えると利用者の設定が別のチャネルになる). */
        const val CHANNEL_ID = "training_finished"

        /** 「学習の警告」のチャネルの ID. 一度作ったら変えない. */
        const val WARNING_CHANNEL_ID = "training_warning"

        /** 「新しい結果」のチャネルの ID. 一度作ったら変えない. */
        const val RESULT_CHANNEL_ID = "new_result"

        /** 新しい結果の通知の tag の先頭. ジョブの ID や警告の tag と重ならない形 (ID に `!` は入らない). */
        private const val RESULT_TAG_PREFIX = "result!"

        /** 警告の通知の tag の先頭. ジョブの ID や「ほか N 件」の tag と重ならない形 (ID に `!` は入らない). */
        private const val WARNING_TAG_PREFIX = "warning!"

        /** 通知の番号. 通知は (tag, id) の組で区別し, tag にジョブの識別子を使う. */
        private const val NOTIFICATION_ID = 1

        /** 「ほか N 件」の通知の tag. ジョブの識別子と重ならない形 (識別子は `-` と英数字だけ). */
        private const val OVERFLOW_TAG = "overflow!"

        /** 通知をタップしたときに運ぶ問題の識別子の名前. */
        const val EXTRA_PROBLEM_ID = "io.github.victor_von_pooh.mlmobile.PROBLEM_ID"

        /** 終わったジョブの識別子を運ぶ extra のキー. */
        const val EXTRA_JOB = "io.github.victor_von_pooh.mlmobile.JOB"

        /** 通知を表示したときの接続先のキー ([io.github.victor_von_pooh.mlmobile.widget.connectionKeyOf]) を運ぶ extra のキー. */
        const val EXTRA_CONNECTION = "io.github.victor_von_pooh.mlmobile.CONNECTION"

        /** 通知をタップしたときに開く結果の ID を運ぶ extra のキー. */
        const val EXTRA_RESULT = "io.github.victor_von_pooh.mlmobile.RESULT"

        /** 通知をタップしたときに運ぶ問題の名前の名前. */
        const val EXTRA_PROBLEM_NAME = "io.github.victor_von_pooh.mlmobile.PROBLEM_NAME"

        /**
         * 「学習の終わり」「学習の警告」「新しい結果」のチャネルを作る. 作ってあれば何も起きないので, アプリの始まりと通知を表示する前の両方で呼んでよい.
         * 許可のダイアログより前にチャネルがあると, 端末の通知の設定にこのアプリの項目が表示される.
         */
        fun createChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                // 既定の重要度: 音は鳴るが, 画面に飛び出さない
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.notification_channel_description)
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
            // 警告は完了より急ぐので, 音や表示を別に決められるよう別のチャネルにする
            manager.createNotificationChannel(
                NotificationChannel(
                    WARNING_CHANNEL_ID,
                    context.getString(R.string.notification_warning_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = context.getString(R.string.notification_warning_channel_description) },
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    RESULT_CHANNEL_ID,
                    context.getString(R.string.notification_result_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = context.getString(R.string.notification_result_channel_description) },
            )
        }
    }
}

/**
 * 通知をタップしたときにアプリを開く Intent. [item] が null なら「ほか N 件」の通知のもので, extra は載せない.
 *
 * extra には, 問題の識別子, 問題の名前, 終わったジョブの識別子を載せる. [MainActivity] はこれを読み, 学習のタブと曲線を開く.
 * `data` にはジョブごとに違う Uri (`mlmobile://training/<問題>/<ジョブ>`) を入れる. これは同じ Intent かどうかを
 * 区別するためだけの値で, [MainActivity] は読まない. Intent は開く画面 (Activity) を名前で指しているので, AndroidManifest に intent-filter は必要ない.
 */
internal fun openIntentOf(context: Context, item: FinishedTraining?): Intent =
    Intent(context, MainActivity::class.java).apply {
        // 開いているアプリがあれば新しい画面を重ねず, それを前面に表示する
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        val uri = Uri.Builder().scheme("mlmobile").authority("training")
        if (item == null) {
            uri.appendPath("overflow")
        } else {
            item.problemId?.let {
                putExtra(TrainingNotifier.EXTRA_PROBLEM_ID, it)
                putExtra(TrainingNotifier.EXTRA_PROBLEM_NAME, item.problemName)
                uri.appendPath(it)
            }
            putExtra(TrainingNotifier.EXTRA_JOB, item.job)
            item.connection?.let { putExtra(TrainingNotifier.EXTRA_CONNECTION, it) }
            uri.appendPath(item.job)
        }
        data = uri.build()
    }

/**
 * 新しい結果の通知をタップしたときにアプリを開く Intent.
 *
 * extra には, 問題の ID, 問題の名前, 結果の ID, 接続先のキーを載せる. [MainActivity] はこれを読み, 結果のタブで詳細を開く.
 * `data` には結果ごとに違う Uri (`mlmobile://result/<問題>/<結果>`) を入れる. 同じ Intent かどうかを区別するためだけの値で,
 * [MainActivity] は読まない.
 */
internal fun resultIntentOf(context: Context, alert: ResultAlert): Intent =
    Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(TrainingNotifier.EXTRA_PROBLEM_ID, alert.problemId)
        putExtra(TrainingNotifier.EXTRA_PROBLEM_NAME, alert.problemName)
        putExtra(TrainingNotifier.EXTRA_RESULT, alert.resultId)
        alert.connection?.let { putExtra(TrainingNotifier.EXTRA_CONNECTION, it) }
        data = Uri.Builder().scheme("mlmobile").authority("result")
            .appendPath(alert.problemId).appendPath(alert.resultId).build()
    }
