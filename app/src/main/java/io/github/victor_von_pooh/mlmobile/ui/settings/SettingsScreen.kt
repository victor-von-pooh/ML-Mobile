package io.github.victor_von_pooh.mlmobile.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.NotificationKinds
import io.github.victor_von_pooh.mlmobile.data.QuietHours
import io.github.victor_von_pooh.mlmobile.data.SavedStudio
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

/** 通知する種類 (学習の完了, 中断, 失敗, 学習の警告, 新しい結果). 設定画面のスイッチに対応する. */
enum class NotificationKind { Completed, Stopped, Failed, Warning, Results }

internal fun NotificationKinds.isOn(kind: NotificationKind): Boolean =
    when (kind) {
        NotificationKind.Completed -> completed
        NotificationKind.Stopped -> stopped
        NotificationKind.Failed -> failed
        NotificationKind.Warning -> warning
        NotificationKind.Results -> results
    }

/** 終わりの種類のスイッチに出す文. */
@StringRes
internal fun kindLabel(kind: NotificationKind): Int =
    when (kind) {
        NotificationKind.Completed -> R.string.settings_kind_completed
        NotificationKind.Stopped -> R.string.settings_kind_stopped
        NotificationKind.Failed -> R.string.settings_kind_failed
        NotificationKind.Warning -> R.string.settings_kind_warning
        NotificationKind.Results -> R.string.settings_kind_results
    }

/**
 * 設定の画面. 上の帯 (戻る) と中身 [SettingsContent] を持つ.
 *
 * @param viewModel 設定の画面の動き
 * @param versionName 画面に出すアプリの版. 読めなければ null (「-」を出す)
 * @param onBack 戻る操作 (上の帯の矢印) のとき
 * @param onDisconnected 覚えた最後の ML-Studio を消し終えたとき (ML-Studio との接続の画面へ移る)
 * @param onSwitched つなぐ先を切り替え終えたとき (新しいつなぐ先につなぎ直す画面へ移る)
 * @param onAddStudio 「新しい ML-Studio を追加」を押したとき (QR コードを読む画面へ移る)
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
    onSwitched: () -> Unit,
    onAddStudio: () -> Unit,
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
            onKindsChange = { kind, enabled ->
                when (kind) {
                    NotificationKind.Completed -> viewModel.setNotifyCompleted(enabled)
                    NotificationKind.Stopped -> viewModel.setNotifyStopped(enabled)
                    NotificationKind.Failed -> viewModel.setNotifyFailed(enabled)
                    NotificationKind.Warning -> viewModel.setNotifyWarning(enabled)
                    NotificationKind.Results -> viewModel.setNotifyResults(enabled)
                }
            },
            onIntervalSelect = viewModel::setCheckInterval,
            onQuietEnabledChange = viewModel::setQuietEnabled,
            onQuietStartChange = viewModel::setQuietStart,
            onQuietEndChange = viewModel::setQuietEnd,
            onSwitch = { viewModel.switchTo(it, onSwitched) },
            onRemove = { viewModel.remove(it, onSwitched, onDisconnected) },
            onAddStudio = onAddStudio,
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
    onKindsChange: (NotificationKind, Boolean) -> Unit,
    onIntervalSelect: (CheckInterval) -> Unit,
    onSwitch: (url: String) -> Unit,
    onRemove: (url: String) -> Unit,
    onAddStudio: () -> Unit,
    modifier: Modifier = Modifier,
    permissionContent: @Composable () -> Unit = {},
    onQuietEnabledChange: (Boolean) -> Unit = {},
    onQuietStartChange: (Int) -> Unit = {},
    onQuietEndChange: (Int) -> Unit = {},
) {
    // 保存した値を読み終えるまでは何も出さない (初めの値を見せて, すぐ替わらないようにするため)
    if (!state.loaded) return

    // 削除の確認の窓を出している ML-Studio の宛先 (出していなければ null). 画面の回転では出したままにする
    var confirmingRemove by rememberSaveable { mutableStateOf<String?>(null) }
    // 切り替えの確認の窓を出している ML-Studio の宛先 (出していなければ null)
    var confirmingSwitch by rememberSaveable { mutableStateOf<String?>(null) }

    // 時刻を選ぶ窓を出している側 (出していなければ null). 画面の回転では出したままにする
    var pickingQuiet by rememberSaveable { mutableStateOf<QuietEdge?>(null) }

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
        // 終わり方ごとのスイッチ. 全体の知らせの子だと分かるよう, 補足を置き, 左の余白を深くする.
        // 全体の知らせが切れている間は押せない (値は覚えたまま)
        Text(
            stringResource(R.string.settings_kinds_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 32.dp, end = 16.dp),
        )
        NotificationKind.entries.forEach { kind ->
            KindSwitch(
                kind = kind,
                checked = state.kinds.isOn(kind),
                enabled = state.notificationsEnabled,
                onChange = { onKindsChange(kind, it) },
            )
        }
        // 全ての種類が切れているときだけ, 確認は続くことを伝える (全体のスイッチを切ると確認も止まる)
        if (state.notificationsEnabled && NotificationKind.entries.none { state.kinds.isOn(it) }) {
            Text(
                stringResource(R.string.settings_kinds_all_off),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 32.dp, end = 16.dp, top = 4.dp),
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        SectionHeading(R.string.settings_section_interval)
        Text(
            stringResource(R.string.settings_interval_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        // selectableGroup は, 中の選び肢をひとまとまりの選択肢として読み上げさせる
        // 見出しが上にあるので, グループには名前を付けない (付けると「確認の間隔」が 2 回読み上げられる)
        val intervalGroup = stringResource(R.string.settings_section_interval)
        Column(modifier = Modifier.selectableGroup()) {
            CheckInterval.entries.forEach { interval ->
                val label = stringResource(intervalLabel(interval))
                // タッチで探索するときは見出しに触れないので, 選択肢の文の後に, 見出しの文を続ける
                val spoken = stringResource(R.string.common_choice_spoken, label, intervalGroup)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = state.checkInterval == interval,
                            role = Role.RadioButton,
                            onClick = { onIntervalSelect(interval) },
                        )
                        .semantics { contentDescription = spoken }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 行の全体で押すので, ラジオボタン自体は見た目だけ (onClick を null にする)
                    RadioButton(selected = state.checkInterval == interval, onClick = null)
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        QuietHoursSection(
            quiet = state.quietHours,
            onEnabledChange = onQuietEnabledChange,
            onPick = { pickingQuiet = it },
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        SectionHeading(R.string.settings_section_connection)
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.studios.isEmpty()) {
                Text(stringResource(R.string.settings_no_connection), style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(
                    stringResource(R.string.settings_studios_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.settings_studios_summary_switch),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.studios.forEachIndexed { index, studio ->
                if (index > 0) HorizontalDivider()
                StudioItem(
                    studio = studio,
                    enabled = !state.busy,
                    onSwitch = { confirmingSwitch = studio.url },
                    onRemove = { confirmingRemove = studio.url },
                )
            }
            state.switchProblem?.let { problem ->
                Text(
                    stringResource(
                        when (problem) {
                            SwitchProblem.Temporary -> R.string.settings_switch_temporary
                            SwitchProblem.Unreadable -> R.string.settings_switch_unreadable
                            SwitchProblem.Failed -> R.string.settings_switch_failed
                        },
                    ),
                    color = MaterialTheme.colorScheme.error,
                    // 出たときに読み上げで知らせる
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (state.canAdd) {
                OutlinedButton(onClick = onAddStudio, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.settings_add_studio))
                }
            } else {
                Text(
                    stringResource(R.string.settings_studios_full, ConnectionStore.MAX_STUDIOS),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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

    pickingQuiet?.let { edge ->
        QuietTimeDialog(
            edge = edge,
            initialMinute = if (edge == QuietEdge.Start) state.quietHours.startMinute else state.quietHours.endMinute,
            onDismiss = { pickingQuiet = null },
            onConfirm = { minute ->
                pickingQuiet = null
                if (edge == QuietEdge.Start) onQuietStartChange(minute) else onQuietEndChange(minute)
            },
        )
    }

    val switching = state.studios.firstOrNull { it.url == confirmingSwitch }
    if (switching != null) {
        AlertDialog(
            onDismissRequest = { confirmingSwitch = null },
            title = { Text(stringResource(R.string.settings_switch_title)) },
            text = {
                Text(
                    stringResource(R.string.settings_switch_message, switching.name ?: stringResource(R.string.settings_studio_name_unknown)),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingSwitch = null
                        onSwitch(switching.url)
                    },
                ) { Text(stringResource(R.string.settings_switch_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingSwitch = null }) { Text(stringResource(R.string.common_dismiss)) }
            },
        )
    }

    val removing = state.studios.firstOrNull { it.url == confirmingRemove }
    if (removing != null) {
        // AlertDialog は確認の窓. 窓の外を押したり「戻る」を押したりしたら onDismissRequest が呼ばれる
        AlertDialog(
            onDismissRequest = { confirmingRemove = null },
            title = { Text(stringResource(R.string.settings_remove_title)) },
            text = {
                Text(
                    stringResource(
                        if (removing.active) R.string.settings_remove_message_active else R.string.settings_remove_message,
                        removing.name ?: stringResource(R.string.settings_studio_name_unknown),
                        removing.url,
                    ),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingRemove = null
                        onRemove(removing.url)
                    },
                ) { Text(stringResource(R.string.settings_remove_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRemove = null }) { Text(stringResource(R.string.common_dismiss)) }
            },
        )
    }
}

/**
 * 覚えた ML-Studio 1 件の行. 名前と宛先を上に, 「切り替える」(今使っていない件だけ) と「削除」を下に出す.
 * 名前と宛先は 1 つにつなげて読み上げる. 押す物の読み上げには ML-Studio の名前を含める (同じ文字のボタンが並ぶため).
 */
@Composable
private fun StudioItem(studio: SavedStudio, enabled: Boolean, onSwitch: () -> Unit, onRemove: () -> Unit) {
    val unknown = stringResource(R.string.settings_studio_name_unknown)
    // 名前が読めていないときは宛先を名前の代わりにしない (宛先を 2 度読み上げないため)
    val label = studio.name ?: unknown
    val inUse = stringResource(R.string.settings_studio_in_use)
    val spoken = if (studio.active) {
        stringResource(R.string.settings_studio_spoken_active, label, studio.url)
    } else {
        stringResource(R.string.settings_studio_spoken, label, studio.url)
    }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = spoken }) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(studio.url, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (studio.active) {
                Text(inUse, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!studio.active) {
                val switchName = stringResource(R.string.settings_switch_named, label)
                TextButton(
                    onClick = onSwitch,
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = switchName },
                ) { Text(stringResource(R.string.settings_switch)) }
            }
            val removeName = stringResource(R.string.settings_remove_named, label)
            TextButton(
                onClick = onRemove,
                enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = removeName },
            ) { Text(stringResource(R.string.settings_remove)) }
        }
    }
}

/**
 * 終わりの種類 1 つのスイッチの行. 行の全体を押せる物にし (48dp 以上), 読み上げで「スイッチ, オン」と状態が分かる.
 * [enabled] が偽のときは押せず, 読み上げも「無効」になる.
 */
@Composable
private fun KindSwitch(kind: NotificationKind, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            // 左の余白を全体のスイッチより深くし, 子の項目だと見せる
            .padding(start = 32.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(kindLabel(kind)),
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** 時間帯の始まりと終わりのどちらか. */
enum class QuietEdge { Start, End }

@StringRes
private fun quietEdgeLabel(edge: QuietEdge): Int =
    if (edge == QuietEdge.Start) R.string.settings_quiet_start else R.string.settings_quiet_end

/** 知らせを出さない時間帯の区切り. 使うスイッチと, 使うときだけ始まりと終わりの時刻の行を出す. */
@Composable
private fun QuietHoursSection(quiet: QuietHours, onEnabledChange: (Boolean) -> Unit, onPick: (QuietEdge) -> Unit) {
    SectionHeading(R.string.settings_section_quiet)
    Text(
        stringResource(R.string.settings_quiet_summary),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = quiet.enabled, role = Role.Switch, onValueChange = onEnabledChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.settings_quiet_switch),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = quiet.enabled, onCheckedChange = null)
    }
    if (!quiet.enabled) return
    QuietEdge.entries.forEach { edge ->
        val minute = if (edge == QuietEdge.Start) quiet.startMinute else quiet.endMinute
        val label = stringResource(quietEdgeLabel(edge))
        val time = stringResource(R.string.settings_quiet_time, minute / 60, minute % 60)
        // 「23:00」は読み上げが数字の並びになりやすいので, 「23 時 0 分」で読ませる
        val spoken = stringResource(R.string.settings_quiet_time_spoken, label, minute / 60, minute % 60)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clearAndSetSemantics {
                    contentDescription = spoken
                    role = Role.Button
                    onClick { onPick(edge); true }
                }
                .clickable(onClick = { onPick(edge) })
                .padding(start = 32.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(time, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
    val note = if (quiet.isEmptyRange) {
        stringResource(R.string.settings_quiet_empty)
    } else {
        stringResource(
            R.string.settings_quiet_range,
            stringResource(R.string.settings_quiet_time, quiet.startMinute / 60, quiet.startMinute % 60),
            stringResource(R.string.settings_quiet_time, quiet.endMinute / 60, quiet.endMinute % 60),
        )
    }
    Text(
        note,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 16.dp, top = 4.dp),
    )
}

/**
 * 時刻を選ぶ窓. Material 3 の TimePicker (24 時間表示) を使う. 画面が小さい向きや文字が大きいときも
 * 切れないよう, 中身を流せるようにする.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuietTimeDialog(edge: QuietEdge, initialMinute: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val pickerState = rememberTimePickerState(initialHour = initialMinute / 60, initialMinute = initialMinute % 60, is24Hour = true)
    // 時計の盤は TalkBack で操作しにくいことがあるので, 数字の入力 (TimeInput) に切り替えられるようにする. 回転でも残す
    var inputMode by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_quiet_pick, stringResource(quietEdgeLabel(edge)))) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                if (inputMode) TimeInput(state = pickerState) else TimePicker(state = pickerState)
                // TextButton は 48dp の押せる大きさを持つ. 文が切り替え先を表すので, 読み上げでも切り替え先が分かる
                TextButton(onClick = { inputMode = !inputMode }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(if (inputMode) R.string.settings_quiet_to_dial else R.string.settings_quiet_to_input))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pickerState.hour * 60 + pickerState.minute) }) {
                Text(stringResource(R.string.settings_quiet_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_dismiss)) } },
    )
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
                studios = listOf(
                    SavedStudio("http://home.example.ts.net:8000", "家の Mac", active = true),
                    SavedStudio("http://lab.example.ts.net:8000", "研究室の Mac", active = false),
                ),
            ),
            versionName = "0.1.0",
            onNotificationsChange = {},
            onKindsChange = { _, _ -> },
            onIntervalSelect = {},
            onSwitch = {},
            onRemove = {},
            onAddStudio = {},
        )
    }
}
