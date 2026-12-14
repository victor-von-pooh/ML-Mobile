package io.github.victor_von_pooh.mlmobile.ui.photo

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryStore
import io.github.victor_von_pooh.mlmobile.ui.common.PrimaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ExperimentVerdict
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHeldVerdict
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.ui.camera.CameraPermissionGate
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.LoadableColumn
import io.github.victor_von_pooh.mlmobile.ui.common.LocalProblemParts
import io.github.victor_von_pooh.mlmobile.ui.common.MessagePanel
import io.github.victor_von_pooh.mlmobile.ui.common.ProblemPanel
import io.github.victor_von_pooh.mlmobile.ui.common.partTitleMessage
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import io.github.victor_von_pooh.mlmobile.ui.results.ExperimentVerdictLine
import io.github.victor_von_pooh.mlmobile.ui.results.HeldNotice
import io.github.victor_von_pooh.mlmobile.ui.results.bundleKindMessage
import io.github.victor_von_pooh.mlmobile.ui.share.ShareButton
import io.github.victor_von_pooh.mlmobile.ui.share.photoShareText
import io.github.victor_von_pooh.mlmobile.ui.share.shareProblemName
import io.github.victor_von_pooh.mlmobile.ui.share.words

/**
 * 写真で推論の画面. ViewModel から状態を読み, 描画は [PhotoContent] に任せる.
 *
 * この関数は, Android の API (カメラのアプリ, ギャラリー, 写真を開く ContentResolver) との連携を受け持つ.
 * 描画するコンポーネントを ViewModel と Android の API なしで画面のテストやプレビューで動かせるよう, 描画する側とは分けてある.
 *
 * 写真を得る方法は 2 つ.
 * - ギャラリー: Android の Photo Picker (`PickMultipleVisualMedia`). アプリがストレージ全体を読む許可を持たず,
 *   利用者が選んだ写真 (最大 [PhotoViewModel.MAX_PHOTOS] 枚) だけを一時的に受け取る. 許可のダイアログは表示されない
 * - カメラ: 端末のカメラのアプリに撮ってもらう (`TakePicture`). カメラの許可を宣言しているアプリは,
 *   許可の無いままカメラのアプリを呼ぶとクラッシュするので, ML-Studio との接続の画面と同じ [CameraPermissionGate] で
 *   先に聞く
 *
 * @param viewModel この問題の写真で推論の ViewModel
 * @param problemName 選んだ問題の名前
 * @param problemId 選んだ問題の識別子 (共有の文に識別子を入れないための比べ用)
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param historyFilter 履歴の絞り込みの値と替える呼び出しの組 (保持するのは `MainViewModel`). null なら画面の中で保持する (回転では残す)
 */
@Composable
fun PhotoScreen(
    viewModel: PhotoViewModel,
    problemName: String,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    problemId: String? = null,
    historyFilter: PhotoHistoryFilterState? = null,
) {
    // 絞り込みを外から渡されないときは, この画面の中で保持する
    var ownFilter by rememberSaveable(stateSaver = PhotoHistoryFilterSaver) { mutableStateOf(PhotoHistoryFilter()) }
    val filterState = historyFilter ?: PhotoHistoryFilterState(ownFilter) { ownFilter = it }
    // collectAsStateWithLifecycle は, 画面が見えている間だけ Flow の最新の値を Compose の状態として受け取る
    val bundles by viewModel.bundles.collectAsStateWithLifecycle()
    val selectedBundle by viewModel.selectedBundle.collectAsStateWithLifecycle()
    val send by viewModel.send.collectAsStateWithLifecycle()
    val history by viewModel.historyEntries.collectAsStateWithLifecycle()

    // 履歴に残す問題の名前を ViewModel に伝える (問題の名前は画面が知っているため)
    LaunchedEffect(problemName) { viewModel.updateProblemName(problemName) }

    // 画面が前面に来るたびにパッケージの一覧を再読み込みする. カメラやギャラリーから戻ったときにも起きる (再読み込みは重ならない)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    // 写真を開く ContentResolver. applicationContext から取るので, 画面が閉じた後まで Activity を保持し続けない
    val context = LocalContext.current
    val resolver = context.applicationContext.contentResolver

    // ギャラリーで選んだ写真. 選ばずに閉じたら uri は null
    // 複数枚を選べる Photo Picker. 1 枚だけ選んだときは今までの 1 枚の流れ, 2 枚以上は 1 枚ずつ順に送る流れにする.
    // 上限を超えて返る端末 (古い Android の代わりの選び方) に備え, 受け取った枚数も上限で切る
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(PhotoViewModel.MAX_PHOTOS),
    ) { uris ->
        val picked = uris.take(PhotoViewModel.MAX_PHOTOS)
        if (picked.size == 1) {
            viewModel.submit { PhotoReader.prepare(resolver, picked[0]) }
        } else if (picked.size > 1) {
            viewModel.submitBatch(picked.map { uri -> suspend { PhotoReader.prepare(resolver, uri) } })
        }
    }

    // カメラの許可を聞く流れを表示しているか. 回転で消えないよう rememberSaveable (画面の回転をまたいで残る値) に置く
    var askingCamera by rememberSaveable { mutableStateOf(false) }
    // 撮る写真の書き込み先の名前. カメラのアプリが前面にある間に, こちらのアプリが Android に止められて
    // 作り直されても結果を受け取れるよう, これも rememberSaveable に置く
    var captureName by rememberSaveable { mutableStateOf<String?>(null) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val name = captureName
        captureName = null
        if (name != null) {
            val file = PhotoCapture.file(context, name)
            if (taken) {
                val accepted = viewModel.submit {
                    try {
                        PhotoReader.prepare(resolver, file.toUri())
                    } finally {
                        // 撮った写真は縮小したら不要 (端末の cache に残さないため)
                        file.delete()
                    }
                }
                // 受け付けなかったとき (縮小している最中など) は縮小の処理が動かないので, ここで消す
                if (!accepted) file.delete()
            } else {
                file.delete()
            }
        }
    }

    PhotoContent(
        bundles = bundles,
        selectedBundle = selectedBundle,
        send = send,
        problemName = problemName,
        problemId = problemId,
        onRefresh = viewModel::refresh,
        onOpenConnect = onOpenConnect,
        onSelectBundle = viewModel::selectBundle,
        onTakePhoto = { askingCamera = true },
        onPickPhoto = {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        onResend = viewModel::resend,
        onCancelBatch = viewModel::cancelBatch,
        modifier = modifier,
        history = history,
        loadThumbnail = { id ->
            // 画像の読み出しと復号は重いので, メインスレッドから外す
            withContext(Dispatchers.Default) {
                viewModel.thumbnail(id)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
            }
        },
        onDeleteHistory = viewModel::deleteHistory,
        onClearHistory = viewModel::clearHistory,
        historyFilter = filterState,
        cameraGate = {
            if (askingCamera) {
                CameraPermissionGate(onCancel = { askingCamera = false }) {
                    // 許可がそろったときに 1 度だけ, カメラのアプリを開く. 開いたらこの流れは終える
                    // (カメラのランチャー `camera` はこのコンポーネントの外で作ってあるので, 流れを消しても結果を受け取れる)
                    LaunchedEffect(Unit) {
                        val name = PhotoCapture.newName(context)
                        captureName = name
                        askingCamera = false
                        try {
                            camera.launch(PhotoCapture.uri(context, name))
                        } catch (_: ActivityNotFoundException) {
                            captureName = null
                            viewModel.reject(PrepareFailure.NoCamera)
                        }
                    }
                }
            }
        },
    )
}

/**
 * 写真で推論の画面の中身. 見出し, 問題の名前, パッケージの選び方, 写真を得るボタン, 送っている状態か結果の順に並べる.
 *
 * @param bundles 写真を受け付けるパッケージの一覧を読む状態
 * @param selectedBundle 利用者が選んだパッケージの識別子. 無い (または一覧に無い) ときは一覧の先頭を使う
 * @param send 写真を送る流れの状態
 * @param problemName 選んだ問題の名前
 * @param onRefresh 一覧を再読み込みするとき (スワイプしたときと「再読み込み」)
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param onSelectBundle パッケージ (識別子) を選んだとき
 * @param onTakePhoto 「写真を撮る」をタップしたとき
 * @param onPickPhoto 「ギャラリーから選ぶ」をタップしたとき
 * @param onResend 「もう一度送る」をタップしたとき
 * @param onCancelBatch まとめて送っている途中で「やめる」をタップしたとき
 * @param cameraGate カメラの許可を聞く流れを表示する場所. ボタンの下に置く
 * @param history 今の問題の履歴 (新しい順)
 * @param historyLimit 問題ごとに残す履歴の件数の上限 (注意書きに表示する)
 * @param loadThumbnail 履歴の縮小画像を読む. 無ければ null
 * @param onDeleteHistory 履歴を 1 件消すとき (識別子)
 * @param onClearHistory 今の問題の履歴を全て消すとき
 * @param historyFilter 履歴の絞り込みの値と替える呼び出しの組
 * @param problemId 選んだ問題の識別子 (共有の文に識別子を入れないための比べ用)
 */
@Composable
fun PhotoContent(
    bundles: Loadable<List<PhotoBundle>>,
    selectedBundle: String?,
    send: PhotoSend,
    problemName: String,
    onRefresh: () -> Unit,
    onOpenConnect: () -> Unit,
    onSelectBundle: (String) -> Unit,
    onTakePhoto: () -> Unit,
    onPickPhoto: () -> Unit,
    onResend: () -> Unit,
    modifier: Modifier = Modifier,
    onCancelBatch: () -> Unit = {},
    cameraGate: @Composable () -> Unit = {},
    history: List<PhotoHistoryEntry> = emptyList(),
    historyLimit: Int = PhotoHistoryStore.DEFAULT_LIMIT,
    loadThumbnail: suspend (String) -> ImageBitmap? = { null },
    onDeleteHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    problemId: String? = null,
    historyFilter: PhotoHistoryFilterState = PhotoHistoryFilterState(),
) {
    LoadableColumn(
        // 題は上の帯に出す (MainTopBar). タブの頭に題の行を置かず, 中身を上に寄せるため
        title = null,
        state = bundles,
        onRefresh = onRefresh,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
        header = {
            Text(
                text = stringResource(R.string.main_selected_problem, problemName),
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        // 履歴は端末の中にあるので, パッケージの一覧を読み込み中でも, 読めなくても (未接続でも) 見せる
        footer = {
            PhotoHistorySection(
                history = history,
                limit = historyLimit,
                loadThumbnail = loadThumbnail,
                onDelete = onDeleteHistory,
                onClear = onClearHistory,
                filter = historyFilter.filter,
                onFilterChange = historyFilter.onChange,
            )
        },
    ) { list ->
        if (list.isEmpty()) {
            Text(stringResource(R.string.photo_empty))
        } else {
            val chosen = effectiveBundle(list, selectedBundle)
            val busy = send.busy
            // 選ぶ部分は 1 行の帯にまとめ, 選び直すときだけシートを開く (縦向きで上の帯が画面の 4 分の 1 を超えないようにするため)
            BundleBar(list, chosen, enabled = !busy, onSelect = onSelectBundle)
            // 縮小している間と送っている間はボタンをタップできなくし, 二重に送らない
            val canStart = chosen != null && !busy
            // 2 つのボタンは横に半分ずつ並べる (縦に積むと, 撮った後も選ぶ部分が結果の上に大きく残るため).
            // 文字が大きいときは半分の幅に収まらないので, 全幅にして縦に積む
            val take: @Composable (Modifier) -> Unit = { m ->
                PrimaryButton(onClick = onTakePhoto, enabled = canStart, modifier = m.heightIn(min = 48.dp).testTag(PHOTO_TAKE_TAG)) {
                    Text(stringResource(R.string.photo_take))
                }
            }
            val pick: @Composable (Modifier) -> Unit = { m ->
                OutlinedButton(onClick = onPickPhoto, enabled = canStart, modifier = m.heightIn(min = 48.dp).testTag(PHOTO_PICK_TAG)) {
                    Text(stringResource(R.string.photo_pick))
                }
            }
            if (LocalDensity.current.fontScale > PHOTO_BUTTONS_STACK_MIN_FONT_SCALE) {
                take(Modifier.fillMaxWidth())
                pick(Modifier.fillMaxWidth())
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    take(Modifier.weight(1f))
                    pick(Modifier.weight(1f))
                }
            }
            // 使い方の説明は, まだ何も送っていないときだけ出す (結果が出たら, 結果を上に寄せるため)
            if (send == PhotoSend.Idle) {
                Text(stringResource(R.string.photo_hint, PhotoViewModel.MAX_PHOTOS))
            }
            cameraGate()
            // 常にあるコンテナに liveRegion を付ける (後から表示されるコンポーネントに付けると読まれないことがあるため)
            Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                SendStatus(send = send, problemName = problemName, problemId = problemId, onOpenConnect = onOpenConnect, onResend = onResend)
            }
            // まとめて送った一覧は読み上げで伝える領域の外に置く (1 枚ごとに一覧の全体を再読み上げさせないため)
            if (send is PhotoSend.Batch) {
                BatchResults(send.batch, problemName, problemId, onCancel = onCancelBatch, onOpenConnect = onOpenConnect)
            }
        }
    }
}

/**
 * 選んでいる推論パッケージの 1 行の帯. 「推論パッケージ」の小さな見出しの下に, 名前と種類を表示する.
 * パッケージが 2 つ以上あるときだけ「変更」を表示し, タップするとシートに選択肢 ([BundleChoice]) を出す.
 * 選ぶとシートを閉じる. 結果のタブの絞り込みと同じく, 選択肢が多くても上の帯の高さが変わらないようにするため.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BundleBar(
    bundles: List<PhotoBundle>,
    chosen: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    // シートを開いているか. rememberSaveable は画面を回しても値を保つ (回転でシートが閉じないように)
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    val canChange = bundles.size >= 2
    // 送り始めたときと, 再読み込みで選択肢が 1 つになったときはシートを閉じる (選べないシートを残さないため)
    LaunchedEffect(enabled, canChange) {
        if (!enabled || !canChange) sheetOpen = false
    }
    val bundle = bundles.firstOrNull { it.id == chosen }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(PHOTO_BUNDLE_BAR_TAG),
    ) {
        // 見出しと名前と種類は, 読み上げで 1 つにまとめて読む
        Column(modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(
                text = stringResource(R.string.photo_bundles_heading),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (bundle != null) {
                // FlowRow は, 名前と種類が横に収まらないときだけ種類を次の行へ回す (文字を大きくしても横にはみ出さないため)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = bundleName(bundle), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = bundleDetail(bundle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (canChange) {
            TextButton(onClick = { sheetOpen = true }, enabled = enabled) {
                Text(stringResource(R.string.photo_bundle_change))
            }
        }
    }
    if (sheetOpen) {
        // skipPartiallyExpanded は, シートを半分の高さで止めずに中身の高さまで開く指定 (選択肢が下に隠れないように)
        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // 文字を大きくしたときや横向きでも, 最後の「閉じる」まで届くようにスクロールさせる
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
                    .testTag(PHOTO_BUNDLE_SHEET_TAG),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BundleChoice(
                    bundles = bundles,
                    chosen = chosen,
                    enabled = enabled,
                    onSelect = {
                        sheetOpen = false
                        onSelect(it)
                    },
                )
                TextButton(onClick = { sheetOpen = false }, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.photo_bundles_close))
                }
            }
        }
    }
}

/** パッケージの名前. 名前が無いときは識別子を出す. */
private fun bundleName(bundle: PhotoBundle): String = bundle.name?.takeUnless { it.isBlank() } ?: bundle.id

/** パッケージの種類 (「種類: 画像」). 段に分けた問題の推論パッケージだけ, 作った段を続ける. */
@Composable
private fun bundleDetail(bundle: PhotoBundle): String {
    val kind = bundleKindMessage(bundle.bundleKind)
    val kindText = stringResource(R.string.photo_bundle_kind, stringResource(kind.id, *kind.args.toTypedArray()))
    val partText = bundle.part?.let { partTitleMessage(LocalProblemParts.current, it).resolve(LocalContext.current) }
    return listOfNotNull(kindText, partText).joinToString("、")
}

/** パッケージを 1 つ選ぶリスト. 名前と種類を表示し, 選んだ項目にマークを付ける. */
@Composable
private fun BundleChoice(
    bundles: List<PhotoBundle>,
    chosen: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    val group = stringResource(R.string.photo_bundles_heading)
    Text(
        text = group,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
    // selectableGroup は, 中の選べる行を 1 つの選び分けの組として読み上げに伝える
    // 見出しが上にあるので, グループには名前を付けない (付けると, 見出しと重ねて読み上げられるおそれがある)
    Column(modifier = Modifier.selectableGroup()) {
        bundles.forEach { bundle ->
            val name = bundle.name?.takeUnless { it.isBlank() } ?: bundle.id
            val kind = bundleKindMessage(bundle.bundleKind)
            val kindText = stringResource(R.string.photo_bundle_kind, stringResource(kind.id, *kind.args.toTypedArray()))
            // 段に分けた問題の推論パッケージだけ, 作った段を種類の後に出す
            val partText = bundle.part?.let { partTitleMessage(LocalProblemParts.current, it).resolve(LocalContext.current) }
            // タッチで探索するときは見出しに触れないので, 選択肢の文の後に, 見出しの文を続ける
            val spoken = stringResource(R.string.photo_bundle_spoken, name, listOfNotNull(kindText, partText).joinToString("、"), group)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    // 行の全体をタップできるようにする (小さい丸だけを狙わせないため). 役割を RadioButton にして読み上げる
                    .selectable(
                        selected = bundle.id == chosen,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(bundle.id) },
                    )
                    .semantics { contentDescription = spoken }
                    // タップできる範囲は 48dp 以上にする (小さい丸の行でもタップしやすくするため)
                    .heightIn(min = 48.dp)
                    .padding(vertical = 4.dp),
            ) {
                // onClick を null にして, タップは行の側で受ける (同じ操作を二重に受けないため)
                RadioButton(selected = bundle.id == chosen, onClick = null, enabled = enabled)
                Column {
                    Text(text = name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = kindText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    partText?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 送る流れの状態. 何もしていなければ何も表示しない. */
@Composable
private fun SendStatus(send: PhotoSend, problemName: String, problemId: String?, onOpenConnect: () -> Unit, onResend: () -> Unit) {
    when (send) {
        PhotoSend.Idle -> Unit
        PhotoSend.Preparing -> Progress(R.string.photo_preparing)
        PhotoSend.Sending -> Progress(R.string.photo_sending)
        is PhotoSend.Batch -> BatchSummary(send.batch)
        is PhotoSend.Done -> PredictionCard(send.prediction, send.finishedAtMillis, problemName, problemId)
        is PhotoSend.Rejected -> MessagePanel(prepareFailureMessage(send.failure))
        is PhotoSend.Failed -> ProblemPanel(
            problem = send.problem,
            // 送り直して成功しうる理由のときだけ「もう一度送る」を表示する. 写真やパッケージの問題は別のを選んでもらう
            onRetry = if (canResend(send.problem)) onResend else null,
            onOpenConnect = onOpenConnect,
            message = photoProblemMessage(send.problem),
            retryLabel = R.string.photo_resend,
        )
    }
}

/** 回るインジケーターと文. 読み上げで伝える処理は, 呼ぶ側の常にあるコンテナ (liveRegion) が受け持つ. */
@Composable
private fun Progress(messageId: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp))
        Text(stringResource(messageId))
    }
}

/**
 * 推論の結果のカード. 1 行目に結論を大きく出し, その下にパッケージの名前, 確からしさの高い種類 (百分率) を並べる.
 * 赤の判定のときは, 結論の代わりに結果の数の 1 文 (「20 枚中 3 枚だけ当たりました」) を 1 行目に出し, その後に判定の理由を続ける.
 * 1 行目に出す文が無いときは「推論の結果」を見出しにする.
 * 撮った人が最初に知りたいのは結論なので, 一番上に一番大きく置く.
 */
@Composable
private fun PredictionCard(prediction: PhotoPrediction, finishedAtMillis: Long?, problemName: String, problemId: String?) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val held = prediction.heldVerdict
            val conclusion = prediction.conclusion?.takeUnless { it.isBlank() }
            val headline = if (held != null) held.text else conclusion
            Text(
                text = headline ?: stringResource(R.string.photo_result_heading),
                style = if (headline != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(PHOTO_HEADLINE_TAG).semantics { heading() },
            )
            prediction.bundle?.takeUnless { it.isBlank() }?.let {
                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (held != null) {
                // 赤の判定のときは, 種類の確からしさの代わりに判定を表示する. 結果の数の 1 文は 1 行目に出したので繰り返さない
                HeldVerdictLines(held, showText = false)
            } else {
                Text(
                    text = stringResource(R.string.photo_result_classes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                prediction.classes.forEach { ClassRow(it) }
            }
            val context = LocalContext.current
            ShareButton(
                bundleName = prediction.bundle,
                textProvider = {
                    photoShareText(
                        words = context.words(),
                        bundleName = prediction.bundle,
                        problemName = shareProblemName(problemName, problemId),
                        // 履歴と同じく, 推論を終えた端末の時刻 (ML-Studio の時刻は使わない)
                        time = finishedAtMillis?.let { millisTimeText(it) },
                        classes = prediction.classes,
                        conclusion = prediction.conclusion,
                        heldVerdict = held,
                    )
                },
            )
        }
    }
}

/** 結果のカードの 1 行目 (結論か, 赤の判定の結果の数の 1 文か, 「推論の結果」) の testTag. */
internal const val PHOTO_HEADLINE_TAG = "photo_headline"

/**
 * 文字の倍率がこの値より大きいとき, 「写真を撮る」と「ギャラリーから選ぶ」を縦に積む.
 * 倍率 1.3 までは, 幅 360dp の端末でも半分の幅に 2 つの文が収まる.
 */
internal const val PHOTO_BUTTONS_STACK_MIN_FONT_SCALE = 1.3f

/** 「写真を撮る」の testTag. 横に並ぶことを画面のテストで確認するため. */
internal const val PHOTO_TAKE_TAG = "photo_take"

/** 「ギャラリーから選ぶ」の testTag. */
internal const val PHOTO_PICK_TAG = "photo_pick"

/** 選んでいる推論パッケージの帯の testTag. 上の帯の高さを画面のテストで測るため. */
internal const val PHOTO_BUNDLE_BAR_TAG = "photo_bundle_bar"

/** 推論パッケージを選ぶシートの中身の testTag. */
internal const val PHOTO_BUNDLE_SHEET_TAG = "photo_bundle_sheet"

/**
 * 赤の判定 (結論を出していない結果) の表示. 結果の数を入れた 1 文, 結果のタブと同じ「学習の評価」の行と理由, 「結論はまだ出していません」の見出しと本文の順に並べる.
 * 1 文を理由より先に置くのは, どれだけ外れたかが一番知りたいことのため.
 * 結論そのものは応答に無いので, 結果のタブの「承知の上で結論を見る」は表示しない. 1 文 ([PhotoHeldVerdict.text]) が無ければ表示しない.
 *
 * @param showText 1 文を表示するか. 推論の結果のカードは 1 文を 1 行目に大きく出すので, 重ねて出さない
 */
@Composable
internal fun HeldVerdictLines(verdict: PhotoHeldVerdict, showText: Boolean = true) {
    if (showText) verdict.text?.let { Text(text = it, style = MaterialTheme.typography.bodyLarge) }
    ExperimentVerdictLine(ExperimentVerdict(level = "bad", reason = verdict.reason))
    HeldNotice()
}

/** 結論の文. 見出しの文字と本文を 1 つに連結せずに並べる. */
@Composable
internal fun ColumnScope.ConclusionLines(conclusion: String) {
    Text(
        text = stringResource(R.string.photo_result_conclusion),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(text = conclusion, style = MaterialTheme.typography.bodyLarge)
}

/**
 * 種類 1 つの行. 名前, 百分率, 割合の棒を表示する. 棒は読み上げず, 「犬 87.3%」の形でまとめて読む
 * (数を文字で持つので, 棒の長さだけで伝わる情報を作らないため).
 */
@Composable
internal fun ClassRow(item: PhotoClass) {
    val percent = percentText(item.probability)
    val spoken = stringResource(R.string.photo_class_spoken, item.name, percent)
    val percentLabel = stringResource(R.string.photo_percent, percent)
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = spoken },
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).clearAndSetSemantics {},
            )
            Text(
                text = percentLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                // 読み上げは上の contentDescription (名前と値) に任せ, この文字は読ませない.
                // 画面のテストが見える文字を確認できるよう, testTag と text だけを残す
                modifier = Modifier.clearAndSetSemantics {
                    testTag = "photo_percent"
                    text = AnnotatedString(percentLabel)
                },
            )
        }
        LinearProgressIndicator(
            // progress は 0 から 1 の割合を返す関数. 範囲の外と NaN は 0 から 1 に収める
            progress = { item.probability.takeUnless { it.isNaN() }?.coerceIn(0.0, 1.0)?.toFloat() ?: 0f },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        )
    }
}
