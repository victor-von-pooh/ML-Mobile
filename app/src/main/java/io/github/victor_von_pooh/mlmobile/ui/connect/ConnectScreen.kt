package io.github.victor_von_pooh.mlmobile.ui.connect

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.StudioInfo
import io.github.victor_von_pooh.mlmobile.ui.camera.CameraPermissionGate
import io.github.victor_von_pooh.mlmobile.ui.camera.QrScanner
import io.github.victor_von_pooh.mlmobile.ui.common.DangerOutlinedButton
import io.github.victor_von_pooh.mlmobile.ui.common.DangerTextButton
import io.github.victor_von_pooh.mlmobile.ui.common.PrimaryButton
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/**
 * ML-Studio との接続の画面. ViewModel から状態を読み, 描画は [ConnectContent] に任せる.
 *
 * 画面を「状態を読むコンポーネント」と「受け取った状態を描画するだけのコンポーネント」に分けるのは,
 * 描画するコンポーネントを ViewModel なしで画面のテストやプレビュー (Preview) で動かせるようにするため.
 */
@Composable
fun ConnectScreen(
    viewModel: ConnectViewModel,
    autoOpen: Boolean,
    onOpenMain: () -> Unit,
    modifier: Modifier = Modifier,
    startScanning: Boolean = false,
) {
    // collectAsStateWithLifecycle は, 画面がバックグラウンドにある間は読むのを止める (電池を使わないため)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val openNow = shouldOpenMain(state, autoOpen)
    // rememberUpdatedState は, 再描画で渡された最新の onOpenMain を下の LaunchedEffect の中から読めるようにする
    val currentOnOpenMain by rememberUpdatedState(onOpenMain)
    // LaunchedEffect は, キー (ここでは openNow) が変わったときに中の処理を 1 度だけ動かす.
    // 描画の途中で画面を移ると再描画のたびに移ろうとするので, 移る操作は描画の処理の外に置く
    LaunchedEffect(openNow) {
        if (openNow) currentOnOpenMain()
    }
    // 設定の「新しい ML-Studio を追加」から来たときは, 開いてすぐ QR コードを読み取り始める.
    // 回転や「やめる」の後に再読み込みしないよう, 1 度使ったらフラグを下ろす (回転では保持される)
    var pendingScan by rememberSaveable { mutableStateOf(startScanning) }
    LaunchedEffect(pendingScan) {
        if (pendingScan) {
            pendingScan = false
            viewModel.startScan()
        }
    }
    ConnectContent(
        state = state,
        onOpenMain = onOpenMain,
        onStartScan = viewModel::startScan,
        onCancelScan = viewModel::cancelScan,
        onScanned = viewModel::onScanned,
        onRetry = viewModel::retry,
        onForget = viewModel::forget,
        modifier = modifier,
    )
}

/**
 * ML-Studio との接続の画面の中身.
 *
 * @param scanner QR コードを読み取るコンポーネント. 既定はカメラ. 画面のテストではカメラの代わりのコンポーネントを渡す
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectContent(
    state: ConnectUiState,
    onOpenMain: () -> Unit,
    onStartScan: () -> Unit,
    onCancelScan: () -> Unit,
    onScanned: (String) -> Unit,
    onRetry: () -> Unit,
    onForget: () -> Unit,
    modifier: Modifier = Modifier,
    scanner: @Composable (onScanned: (String) -> Unit, onCancel: () -> Unit) -> Unit = { scanned, cancel ->
        CameraScanner(onScanned = scanned, onCancel = cancel)
    },
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.app_name)) })
        },
    ) { innerPadding ->
        // innerPadding は上の帯と端末の帯の分の余白. 中身がその下に隠れないように使う
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            if (state.scanning) {
                // 読んでいる間は端末の「戻る」で読むのをやめる (アプリを閉じずに元の画面に戻す)
                BackHandler(onBack = onCancelScan)
                scanner(onScanned, onCancelScan)
            } else {
                ConnectBody(
                    state = state,
                    onOpenMain = onOpenMain,
                    onStartScan = onStartScan,
                    onRetry = onRetry,
                    onForget = onForget,
                )
            }
        }
    }
}

/**
 * カメラで QR コードを読み取るコンポーネント (許可を求める所から).
 *
 * @param permissionGate カメラの許可を求めてから中身を表示するコンポーネント. 画面のテストでは許可のダイアログを表示しないものを渡す
 * @param qrScanner 映像を表示して QR コードを読み取るコンポーネント. 画面のテストではカメラを使わないものを渡す
 */
@Composable
internal fun CameraScanner(
    onScanned: (String) -> Unit,
    onCancel: () -> Unit,
    permissionGate: @Composable (onCancel: () -> Unit, deniedModifier: Modifier, content: @Composable () -> Unit) -> Unit =
        { cancel, deniedModifier, content ->
            CameraPermissionGate(onCancel = cancel, deniedModifier = deniedModifier, content = content)
        },
    qrScanner: @Composable (onScanned: (String) -> Unit, modifier: Modifier) -> Unit = { scanned, modifier ->
        QrScanner(onScanned = scanned, modifier = modifier)
    },
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.scan_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier
                .padding(16.dp)
                .semantics { heading() },
        )
        // 許可を断られた画面は, 残りの高さの中でスクロールさせる (横向きで文字が大きいと, ボタンが画面の外に押し出されるため)
        permissionGate(onCancel, Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                text = stringResource(R.string.scan_guide),
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            qrScanner(
                onScanned,
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
            )
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Text(stringResource(R.string.scan_cancel))
            }
        }
    }
}

/** カメラで読んでいないときの中身. 状態ごとに表示する項目を変える. */
@Composable
private fun ConnectBody(
    state: ConnectUiState,
    onOpenMain: () -> Unit,
    onStartScan: () -> Unit,
    onRetry: () -> Unit,
    onForget: () -> Unit,
) {
    // 確認のダイアログを開いているか. 画面を回しても開いたままにする
    var confirmingForget by rememberSaveable { mutableStateOf(false) }
    // 文字を大きくする設定でも全てを読めるように, 縦に流せるようにする
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.connect_title),
            style = MaterialTheme.typography.headlineMedium,
            // 読み上げで見出しとして扱う (見出しの間を飛んで読めるようにする)
            modifier = Modifier.semantics { heading() },
        )

        // 削除した ML-Studio の代わりに別の ML-Studio に接続した案内. 読み上げでも伝える
        state.forgetNotice?.let { notice ->
            Text(
                stringResource(R.string.connect_forget_notice, notice.removed, notice.next),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        // 状態の変化を読み上げで伝える. 後から表示されるコンポーネントでなく, 常にあるコンテナに liveRegion を付ける
        Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            when (val status = state.status) {
                ConnectStatus.Loading -> Progress(stringResource(R.string.connect_loading))
                ConnectStatus.NoConnection -> Text(stringResource(R.string.connect_intro))
                ConnectStatus.Checking -> Progress(stringResource(R.string.connect_checking))
                is ConnectStatus.Connected -> ConnectedCard(info = status.info, url = state.url)
                is ConnectStatus.Failed -> ProblemCard(problem = status.problem)
            }
        }

        // 問い合わせの途中はタップできる項目を表示しない (同じ問い合わせを重ねないため)
        val busy = state.status == ConnectStatus.Loading || state.status == ConnectStatus.Checking
        if (!busy) {
            if (state.status is ConnectStatus.Connected) {
                PrimaryButton(onClick = onOpenMain, modifier = Modifier.fillMaxWidth().testTag(PRIMARY_BUTTON_TAG)) {
                    Text(stringResource(R.string.connect_open_main))
                }
            }
            val failed = state.status as? ConnectStatus.Failed
            if (failed != null && canRetry(failed.problem)) {
                PrimaryButton(onClick = onRetry, modifier = Modifier.fillMaxWidth().testTag(PRIMARY_BUTTON_TAG)) {
                    Text(stringResource(R.string.connect_retry))
                }
            }
            val scanLabel = if (state.status == ConnectStatus.NoConnection) {
                R.string.connect_scan
            } else {
                R.string.connect_rescan
            }
            // 塗りのボタンは次に押す 1 つだけにする. 上の「問題を見る」か「もう一度接続する」が無いときは, 読み取りが次に押すボタン
            val scanIsNext = state.status !is ConnectStatus.Connected && !(failed != null && canRetry(failed.problem))
            if (scanIsNext) {
                PrimaryButton(onClick = onStartScan, modifier = Modifier.fillMaxWidth().testTag(PRIMARY_BUTTON_TAG)) {
                    Text(stringResource(scanLabel))
                }
            } else {
                OutlinedButton(onClick = onStartScan, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(scanLabel))
                }
            }
            if (state.hasSaved) {
                // 接続先の削除は取り消せないので, 赤の枠のボタンにする. タップしたら確認のダイアログを出す
                DangerOutlinedButton(
                    text = stringResource(R.string.connect_forget),
                    onClick = { confirmingForget = true },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    // 保存した接続先が無くなったり問い合わせが始まったりしたら, ダイアログを閉じる (消す相手が変わるかもしれないため).
    // 開いたままの印を残すと, 問い合わせが済んだときにダイアログがひとりでに出直すので, 印も下ろす
    val canForget = state.hasSaved && state.status != ConnectStatus.Loading && state.status != ConnectStatus.Checking
    LaunchedEffect(canForget) {
        if (!canForget) confirmingForget = false
    }
    if (confirmingForget && canForget) {
        val name = (state.status as? ConnectStatus.Connected)?.info?.name ?: state.url
        // AlertDialog は確認のダイアログ. ダイアログの外をタップしたり「戻る」をタップしたりしたら onDismissRequest が呼ばれる
        AlertDialog(
            onDismissRequest = { confirmingForget = false },
            title = { Text(stringResource(R.string.connect_forget_title)) },
            text = {
                Text(
                    if (name != null) {
                        stringResource(R.string.connect_forget_message, name)
                    } else {
                        stringResource(R.string.connect_forget_message_unnamed)
                    },
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                DangerTextButton(
                    text = stringResource(R.string.connect_forget_confirm),
                    onClick = {
                        confirmingForget = false
                        onForget()
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmingForget = false }) { Text(stringResource(R.string.common_dismiss)) }
            },
        )
    }
}

/** 待っている間のインジケーターと文. */
@Composable
private fun Progress(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp))
        Text(text)
    }
}

/** 接続できたときのカード. ML-Studio の名前とバージョンを表示する. */
@Composable
private fun ConnectedCard(info: StudioInfo, url: String?) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.connect_connected),
                style = MaterialTheme.typography.titleLarge,
            )
            InfoRow(stringResource(R.string.connect_label_name), info.name)
            InfoRow(stringResource(R.string.connect_label_version), info.version)
            InfoRow(stringResource(R.string.connect_label_machine), info.machine)
            InfoRow(stringResource(R.string.connect_label_url), url)
        }
    }
}

/** 名前と値の 1 行. 値が無いときは「-」を表示する. */
@Composable
private fun InfoRow(label: String, value: String?) {
    // 読み上げで「名前, ML-Studio」のように名前と値を 1 つにまとめて読む
    Column(modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value ?: "-", style = MaterialTheme.typography.bodyLarge)
    }
}

/** 接続できなかったときのカード. 何が起きたかと次の操作を表示する. */
@Composable
private fun ProblemCard(problem: ConnectProblem) {
    val message = problemMessage(problem)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Text(
            // *message.args.toTypedArray() は, 並びを 1 つずつの引数に広げて渡す書き方
            text = stringResource(message.id, *message.args.toTypedArray()),
            modifier = Modifier.padding(16.dp),
        )
    }
}

/** Android Studio で画面の見た目を確認するためのプレビュー. アプリには表示されない. */
@Preview(showBackground = true)
@Composable
private fun ConnectContentPreview() {
    MLMobileTheme {
        ConnectContent(
            state = ConnectUiState(
                status = ConnectStatus.Connected(StudioInfo(name = "ML-Studio", version = "0.1.0", machine = "mac")),
                url = "http://mac.example.ts.net:8000",
                hasSaved = true,
            ),
            onOpenMain = {},
            onStartScan = {},
            onCancelScan = {},
            onScanned = {},
            onRetry = {},
            onForget = {},
        )
    }
}

/** 画面のテストが, 塗りのボタン (次に押す 1 つ) を見分けるためのタグ. */
internal const val PRIMARY_BUTTON_TAG = "primary_button"
