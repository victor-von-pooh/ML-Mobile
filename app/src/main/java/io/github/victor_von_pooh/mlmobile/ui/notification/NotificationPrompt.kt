package io.github.victor_von_pooh.mlmobile.ui.notification

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.SettingsStore
import io.github.victor_von_pooh.mlmobile.ui.common.PrimaryButton
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** 通知の案内に置くエミルの絵の testTag. 画面のテストで, 絵があることと読み上げないことを確認する. */
const val EMIL_TAG = "notification_prompt_emil"

// エミルの絵の高さ. 横の文 (bodyLarge) の 2 行ほどにし, 文より目立たせない
private val EMIL_HEIGHT = 48.dp

/** 学習のタブで, 動いている学習の近くに出す通知の案内. */
enum class NotificationPrompt {
    /** 何も出さない. */
    None,

    /** 1 文の理由と「通知を許可する」「今はしない」を出す. */
    Ask,

    /** 断った直後に 1 度だけ, 後から許可できる場所を伝える. */
    Declined,
}

/**
 * 学習のタブで出す通知の案内を決める.
 *
 * - 通知を送れるなら何も出さない
 * - 断った直後 ([justDeclined]) は, 後から許可できる場所を 1 度だけ伝える
 * - まだ求めておらず ([done] が偽), 許可のダイアログを出せるときだけ求める
 * - それ以外 (求め終えた, 端末の設定で通知やチャネルをオフにしている) は出さない. 案内は設定の画面にだけ残す
 *
 * @param access 通知の許可の状態
 * @param done 学習のタブで許可を求め終えたか (保存した値. アプリを開き直しても残る)
 * @param justDeclined この画面で断った直後か
 */
fun notificationPrompt(access: NotificationAccess, done: Boolean, justDeclined: Boolean): NotificationPrompt =
    when {
        access == NotificationAccess.Granted -> NotificationPrompt.None
        justDeclined -> NotificationPrompt.Declined
        access == NotificationAccess.Ask && !done -> NotificationPrompt.Ask
        else -> NotificationPrompt.None
    }

/**
 * 学習のタブの「実行中の学習」の欄で, 動いている学習の下に出す通知の案内. 何を出すかは [notificationPrompt] で決める.
 *
 * Mac で学習を始めて外出した人が, スマホで進み具合を見る場面で求める. 動いている学習があるときは, 通知が役に立つと分かるためである.
 * 欄の上に常に出すと, 毎回見る進み具合を押し下げるので, ここに 1 度だけ出す.
 * 求め終えたかは [SettingsStore.notificationPromptDone] に保存する. 保存先が無いとき (画面のテストの入れ物など) は何も出さない.
 */
@Composable
fun TrainingNotificationPrompt(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store: SettingsStore? = remember(context) {
        (context.applicationContext as? MLMobileApplication)?.container?.settingsStore
    }
    // 読み終えるまでは「求め終えた」として扱い, 一瞬だけカードが出ることを防ぐ
    val done by remember(store) { store?.notificationPromptDone ?: flowOf(true) }.collectAsState(initial = true)
    var enabled by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    // 画面の回転をまたいでも残す (断った直後の案内を回転で消さないため)
    var justDeclined by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        justDeclined = !granted && !enabled
        scope.launch { store?.setNotificationPromptDone() }
    }

    // 画面が前面に来るたびに許可を確認し直す (端末の設定で許可して戻ったとき)
    LifecycleResumeEffect(Unit) {
        enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose { }
    }

    val access = notificationAccess(
        enabled = enabled,
        canAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
        asked = false,
    )
    NotificationPromptCard(
        prompt = notificationPrompt(access, done = done, justDeclined = justDeclined),
        onAllow = {
            // 許可のダイアログは Android 13 以降だけ. Ask はそれ以降にしか返らないので, 実行時のバージョンの検査は lint のためのもの
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onLater = {
            justDeclined = true
            scope.launch { store?.setNotificationPromptDone() }
        },
        onClose = { justDeclined = false },
        modifier = modifier,
    )
}

/**
 * 通知の案内の見た目. [prompt] を受けて描画するだけ (許可のダイアログと保存は呼ぶ側が渡す. 端末に頼らず画面のテストで動かすため).
 *
 * @param onAllow 「通知を許可する」をタップしたとき
 * @param onLater 「今はしない」をタップしたとき
 * @param onClose 断った後の案内の「閉じる」をタップしたとき
 */
@Composable
fun NotificationPromptCard(
    prompt: NotificationPrompt,
    onAllow: () -> Unit,
    onLater: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (prompt == NotificationPrompt.None) return
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val ask = prompt == NotificationPrompt.Ask
            val text = stringResource(if (ask) R.string.notification_prompt_ask else R.string.notification_prompt_declined)
            if (ask) {
                // 通知することを, 文より先に絵で分かるようにする. エミルは飾りなので読み上げない (意味は横の文が伝える).
                // 文より目立たない大きさにし, 文が長く折り返しても絵は上にそろえる
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Image(
                        painter = painterResource(R.drawable.emil_notify),
                        contentDescription = null,
                        modifier = Modifier.height(EMIL_HEIGHT).testTag(EMIL_TAG),
                    )
                    Text(text = text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                }
            } else {
                Text(text = text, style = MaterialTheme.typography.bodyLarge)
            }
            // 文字が大きいときは 2 つのボタンを折り返す (横に並べると画面の外にはみ出すため)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ask) {
                    PrimaryButton(onClick = onAllow) { Text(stringResource(R.string.notification_permission_allow)) }
                    TextButton(onClick = onLater) { Text(stringResource(R.string.notification_prompt_later)) }
                } else {
                    TextButton(onClick = onClose) { Text(stringResource(R.string.notification_prompt_close)) }
                }
            }
        }
    }
}
