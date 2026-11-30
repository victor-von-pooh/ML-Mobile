package io.github.victor_von_pooh.mlmobile.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.ui.common.InfoRow
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.notification.NotificationPermissionGate
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/** 確認の間隔の選び肢に出す文. */
@StringRes
internal fun intervalLabel(interval: CheckInterval): Int =
    when (interval) {
        CheckInterval.Minutes15 -> R.string.settings_interval_15_minutes
        CheckInterval.Minutes30 -> R.string.settings_interval_30_minutes
        CheckInterval.Hour1 -> R.string.settings_interval_1_hour
        CheckInterval.Hours3 -> R.string.settings_interval_3_hours
    }

/**
 * 設定の画面. 上の帯 (戻る) と中身 [SettingsContent] を持つ.
 *
 * @param viewModel 設定の画面の動き
 * @param versionName 画面に出すアプリの版. 読めなければ null (「-」を出す)
 * @param onBack 戻る操作 (上の帯の矢印) のとき
 * @param onDisconnected 接続を解除し終えたとき (ML-Studio との接続の画面へ移る)
 * @param permissionContent 知らせを入れているときに, スイッチの下へ出す通知の許可の案内.
 *   既定は学習のタブと同じ部品 (許されていれば何も出ない). 画面のテストでは端末に頼らない物に替えられる
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    versionName: String?,
    onBack: () -> Unit,
    onDisconnected: () -> Unit,
    modifier: Modifier = Modifier,
    permissionContent: @Composable () -> Unit = { NotificationPermissionGate() },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    // IconButton は 48dp の押せる大きさを持つ. 印だけなので読み上げの名前を付ける
                    IconButton(onClick = onBack) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        SettingsContent(
            state = state,
            versionName = versionName,
            onNotificationsChange = viewModel::setNotificationsEnabled,
            onIntervalSelect = viewModel::setCheckInterval,
            onDisconnect = { viewModel.disconnect(onDisconnected) },
            permissionContent = permissionContent,
            modifier = Modifier.padding(innerPadding),
        )
    }
}

/**
 * 設定の中身. 様子 [state] を受けて描くだけで, 値の保存や仕事の登録は呼ぶ側が渡す関数で行う
 * (端末に頼らず画面のテストで動かせるようにするため).
 */
@Composable
fun SettingsContent(
    state: SettingsState,
    versionName: String?,
    onNotificationsChange: (Boolean) -> Unit,
    onIntervalSelect: (CheckInterval) -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
    permissionContent: @Composable () -> Unit = {},
) {
    // 保存した値を読み終えるまでは何も出さない (初めの値を見せて, すぐ替わらないようにするため)
    if (!state.loaded) return

    // 解除の確認の窓を出しているか. 画面の回転では出したままにする
    var confirmingDisconnect by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
    ) {
        SectionHeading(R.string.settings_section_notifications)
        // 行の全体を押せる物 (toggleable) にし, スイッチ自体は押せない見た目だけの物にする.
        // Role.Switch を付けると, 読み上げで「スイッチ, オン」のように状態が分かる
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .toggleable(
                    value = state.notificationsEnabled,
                    role = Role.Switch,
                    onValueChange = onNotificationsChange,
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_notifications_switch), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.settings_notifications_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = state.notificationsEnabled, onCheckedChange = null)
        }
        // 知らせを入れているのに通知が許されていないときだけ, 許可の案内が出る
        if (state.notificationsEnabled) permissionContent()

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        SectionHeading(R.string.settings_section_interval)
        val intervalGroupName = stringResource(R.string.settings_section_interval)
        Text(
            stringResource(R.string.settings_interval_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        // selectableGroup は, 中の選び肢をひとまとまりの選択肢として読み上げさせる
        // 見出しの名前をグループに付け, 読み上げで「確認の間隔」の中の選び肢だと分かるようにする
        Column(modifier = Modifier.selectableGroup().semantics { contentDescription = intervalGroupName }) {
            CheckInterval.entries.forEach { interval ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = state.checkInterval == interval,
                            role = Role.RadioButton,
                            onClick = { onIntervalSelect(interval) },
                        )
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 行の全体で押すので, ラジオボタン自体は見た目だけ (onClick を null にする)
                    RadioButton(selected = state.checkInterval == interval, onClick = null)
                    Text(stringResource(intervalLabel(interval)), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        SectionHeading(R.string.settings_section_connection)
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val connection = state.connection
            if (connection == null) {
                Text(stringResource(R.string.settings_no_connection), style = MaterialTheme.typography.bodyLarge)
            } else {
                LabeledValue(R.string.connect_label_name, state.studioName)
                LabeledValue(R.string.connect_label_url, connection.url)
                TextButton(
                    onClick = { confirmingDisconnect = true },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.settings_disconnect))
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        SectionHeading(R.string.settings_section_about)
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            InfoRow(
                R.string.settings_version,
                versionName?.let { Message(R.string.settings_value, listOf(it)) } ?: Message(R.string.value_none),
            )
        }
    }

    if (confirmingDisconnect) {
        // AlertDialog は確認の窓. 窓の外を押したり「戻る」を押したりしたら onDismissRequest が呼ばれる
        AlertDialog(
            onDismissRequest = { confirmingDisconnect = false },
            title = { Text(stringResource(R.string.settings_disconnect_title)) },
            text = { Text(stringResource(R.string.settings_disconnect_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingDisconnect = false
                        onDisconnect()
                    },
                ) { Text(stringResource(R.string.settings_disconnect_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDisconnect = false }) { Text(stringResource(R.string.common_dismiss)) }
            },
        )
    }
}

/**
 * 項目の名前を上に, 値を下に出す. 長い値 (つなぐ先の URL) が折り返しても名前が潰れないよう, InfoRow の横並びにはしない.
 * 読み上げでは名前と値を 1 つにつなげて読む.
 */
@Composable
private fun LabeledValue(@StringRes label: Int, value: String?) {
    val labelText = stringResource(label)
    // 値が無いときの「-」は記号として読まれてしまうので「なし」と読ませる (InfoRow と同じ)
    val spoken = if (value == null) {
        stringResource(R.string.value_spoken_none, labelText)
    } else {
        stringResource(R.string.value_spoken, labelText, value)
    }
    Column(modifier = Modifier.clearAndSetSemantics { contentDescription = spoken }) {
        Text(labelText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: stringResource(R.string.value_none), style = MaterialTheme.typography.bodyLarge)
    }
}

/** 設定の区切りの見出し. 読み上げの見出しの移動 (heading) で飛べる. */
@Composable
private fun SectionHeading(@StringRes text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { heading() },
    )
}

/** Android Studio で見た目を確認するための下書き. アプリには出ない. */
@Preview(showBackground = true)
@Composable
private fun SettingsContentPreview() {
    MLMobileTheme {
        SettingsContent(
            state = SettingsState(
                loaded = true,
                connection = Connection("https://example.ts.net", "token"),
                studioName = "ML-Studio",
            ),
            versionName = "0.1.0",
            onNotificationsChange = {},
            onIntervalSelect = {},
            onDisconnect = {},
        )
    }
}
