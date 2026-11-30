package io.github.victor_von_pooh.mlmobile.ui.notification

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.notification.TrainingNotifier

/** 通知の許可の様子. */
enum class NotificationAccess {
    /** 通知を出せる. 何も出さない. */
    Granted,

    /** まだ許可の窓を出していない. 理由を書いて, 押されたら許可の窓を出す. */
    Ask,

    /** 許されていない. 許可の窓はもう出せないので, 端末の設定で許してもらう. */
    Denied,

    /** アプリの通知は許されているが, 端末の設定で「学習の終わり」のチャネルだけが切られている. */
    ChannelOff,
}

/**
 * 通知の許可の様子を決める.
 *
 * @param enabled 今, 通知を出せるか
 * @param canAsk この端末が許可の窓を出せるか. 通知の許可を聞く決まりができたのは Android 13 (API 33) 以降で,
 *   それより前の端末は入れたときから許されていて, 利用者が設定で切ったときだけ出せなくなる
 * @param asked この画面で許可の窓を出し終えたか. 出して断られたなら, 続けて聞かずに設定の案内にする
 * @param channelEnabled 「学習の終わり」のチャネルが切られていないか (重要度が「なし」でないか)
 */
fun notificationAccess(
    enabled: Boolean,
    canAsk: Boolean,
    asked: Boolean,
    channelEnabled: Boolean = true,
): NotificationAccess =
    when {
        enabled && !channelEnabled -> NotificationAccess.ChannelOff
        enabled -> NotificationAccess.Granted
        canAsk && !asked -> NotificationAccess.Ask
        else -> NotificationAccess.Denied
    }

/**
 * 学習のタブの上に出す, 通知の許可を求める部品. 許されていれば何も出さない.
 *
 * 流れは次のとおり (カメラの許可 [io.github.victor_von_pooh.mlmobile.ui.camera.CameraPermissionGate] と同じ考え).
 * 1. 許されていなければ, 何のために通知を使うかを書き, 押されてから Android の許可の窓を出す
 *    (開いてすぐに窓を出すと, 利用者が理由を知らないまま断りやすいため)
 * 2. 断られたら, 通知が来なくなることと次の手 (端末の設定で許す) を出す
 * 3. 設定から戻ったら, 許可を見直す
 */
@Composable
fun NotificationPermissionGate(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(notificationsEnabled(context)) }
    // 画面の回転をまたいでも値を持つ (断られた画面を回転で聞き直しの画面に戻さないため)
    var asked by rememberSaveable { mutableStateOf(false) }
    var channelEnabled by remember { mutableStateOf(channelEnabled(context)) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        asked = true
        enabled = notificationsEnabled(context)
    }

    // 画面が前に出るたびに許可を見直す (端末の設定で許したり切ったりして戻ったとき)
    LifecycleResumeEffect(Unit) {
        enabled = notificationsEnabled(context)
        channelEnabled = channelEnabled(context)
        onPauseOrDispose { }
    }

    NotificationPermissionCard(
        access = notificationAccess(enabled, canAsk = canAskNotifications(), asked = asked, channelEnabled = channelEnabled),
        onRequest = {
            // 許可の窓は Android 13 以降だけ. Ask はそれ以降にしか出ないので, 実行時の版の検査は lint のためのもの
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onOpenSettings = {
            // チャネルだけが切られているときは, そのチャネルの設定を開く
            if (!channelEnabled && enabled) openChannelSettings(context) else openNotificationSettings(context)
        },
        modifier = modifier,
    )
}

/**
 * 通知の許可の部品の見た目. 様子 [access] を受けて描くだけ (許可の窓や設定は呼ぶ側が [onRequest] と [onOpenSettings] で渡す.
 * 端末に頼らず画面のテストで動かせるようにするため).
 */
@Composable
fun NotificationPermissionCard(
    access: NotificationAccess,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (access == NotificationAccess.Granted) return
    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val ask = access == NotificationAccess.Ask
            Text(
                text = stringResource(
                    when (access) {
                        NotificationAccess.Ask -> R.string.notification_permission_ask
                        NotificationAccess.ChannelOff -> R.string.notification_permission_channel_off
                        else -> R.string.notification_permission_denied
                    },
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(onClick = if (ask) onRequest else onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(
                        if (ask) R.string.notification_permission_allow else R.string.notification_permission_open_settings,
                    ),
                )
            }
        }
    }
}

/** 「学習の終わり」のチャネルが切られていないか. チャネルがまだ無ければ (これから作るので) 切られていない扱い. */
private fun channelEnabled(context: Context): Boolean {
    val channel = NotificationManagerCompat.from(context).getNotificationChannel(TrainingNotifier.CHANNEL_ID)
    return channel == null || channel.importance != NotificationManagerCompat.IMPORTANCE_NONE
}

/** 端末の設定の, 「学習の終わり」のチャネルの頁を開く. */
private fun openChannelSettings(context: Context) {
    val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, TrainingNotifier.CHANNEL_ID)
    context.startActivity(intent)
}

/** 許可の窓を出せる端末か (Android 13 以降). */
private fun canAskNotifications(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * 今, 通知を出せるか. Android 13 以降は通知の許可の有無を含み, それより前は端末の設定で切られていないかを表す.
 */
private fun notificationsEnabled(context: Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled()

/** 端末の設定の, このアプリの通知の頁を開く (許可を利用者が自分で入れられる所). */
private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    context.startActivity(intent)
}
