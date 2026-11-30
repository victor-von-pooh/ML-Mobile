package io.github.victor_von_pooh.mlmobile.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.victor_von_pooh.mlmobile.MainActivity
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.FinishedTraining
import io.github.victor_von_pooh.mlmobile.data.JobState

/** 通知の題. 終わった 3 つの状態に自然な文を当てる. それ以外の状態は知らせないので null. */
@StringRes
fun finishedTitle(state: JobState): Int? =
    when (state) {
        JobState.Completed -> R.string.notification_training_completed
        JobState.Stopped -> R.string.notification_training_stopped
        JobState.Failed -> R.string.notification_training_failed
        JobState.Running, JobState.Finishing, JobState.Unknown -> null
    }

/**
 * 学習の終わりを端末の通知に出す.
 *
 * 通知は「チャネル」に属して出す (Android 8 以上の決まり). 利用者は端末の設定でチャネルごとに音や表示を決められるので,
 * 種類の違う通知を足すときは別のチャネルにする. 今は「学習の終わり」の 1 つだけ.
 *
 * @param context 通知を出す Context. 作り方は WorkManager の仕事 ([TrainingEventsWorker]) から渡す
 */
class TrainingNotifier(private val context: Context) {
    /**
     * [items] を 1 件 1 通知で出す. 通知が許されていなければ (Android 13 以降の許可を断られた, 端末の設定で切った) 何も出さない.
     *
     * 通知は `notify(tag, id, ...)` で出し, tag にジョブの識別子を使う. 同じジョブをもう一度出したときは
     * 新しい通知が重ならずに古い通知を置き換えるので, 知らせの二重はここでも防げる.
     */
    // 許可は areNotificationsEnabled で確かめている (Android 13 以降は POST_NOTIFICATIONS の許可を含む). lint はこの形を読み取れないので抑える
    @SuppressLint("MissingPermission")
    fun show(items: List<FinishedTraining>) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        createChannel(context)
        for (item in items) {
            val title = finishedTitle(item.state) ?: continue
            val name = item.problemName ?: context.getString(R.string.value_none)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tab_training)
                .setContentTitle(context.getString(title))
                .setContentText(context.getString(R.string.notification_training_problem, name))
                .setContentIntent(openIntent(item))
                // 押したら通知を消す
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .build()
            manager.notify(item.job, NOTIFICATION_ID, notification)
        }
    }

    /**
     * 通知を押したときにアプリを開く PendingIntent.
     *
     * PendingIntent は「後で, 別のアプリ (ここでは通知の画面) がこのアプリの権限で実行する Intent」の預かり証.
     * `FLAG_IMMUTABLE` は受け取った側が中身を書き換えられない印で, Android 12 以降は付ける決まり.
     * 問題の識別子と名前は extra として運び, [MainActivity] が読んで学習のタブを開く.
     * 要求の番号 (`requestCode`) をジョブごとに変えるのは, 別のジョブの通知が同じ預かり証として混ざらないため.
     */
    private fun openIntent(item: FinishedTraining): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            // 開いているアプリがあれば新しい画面を重ねず, それを前に出す
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            item.problemId?.let {
                putExtra(EXTRA_PROBLEM_ID, it)
                putExtra(EXTRA_PROBLEM_NAME, item.problemName)
            }
        }
        return PendingIntent.getActivity(
            context,
            item.job.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        /** 「学習の終わり」のチャネルの識別子. 一度作ったら変えない (変えると利用者の設定が別のチャネルになる). */
        const val CHANNEL_ID = "training_finished"

        /** 通知の番号. 通知は (tag, id) の組で区別し, tag にジョブの識別子を使う. */
        private const val NOTIFICATION_ID = 1

        /** 通知を押したときに運ぶ問題の識別子の名前. */
        const val EXTRA_PROBLEM_ID = "io.github.victor_von_pooh.mlmobile.PROBLEM_ID"

        /** 通知を押したときに運ぶ問題の名前の名前. */
        const val EXTRA_PROBLEM_NAME = "io.github.victor_von_pooh.mlmobile.PROBLEM_NAME"

        /**
         * 「学習の終わり」のチャネルを作る. 作ってあれば何も起きないので, アプリの始まりと通知を出す前の両方で呼んでよい.
         * 許可の窓より前にチャネルがあると, 端末の通知の設定にこのアプリの項目が出る.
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
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
