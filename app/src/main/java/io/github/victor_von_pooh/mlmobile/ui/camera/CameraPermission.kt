package io.github.victor_von_pooh.mlmobile.ui.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.victor_von_pooh.mlmobile.R

/**
 * カメラの許可を求めてから [content] (カメラを使う部品) を出す.
 *
 * Android 6 以上では, カメラのような利用者の秘密に触れる許可は, 入れたときでなく使うときに
 * 利用者に聞く決まり (実行時の許可). 流れは次のとおり.
 * 1. 許可があれば, すぐ [content] を出す
 * 2. 無ければ, Android の許可の窓を出す
 * 3. 断られたら, 理由と次の手 (端末の設定で許す) を出す. 設定から戻ったら許可を見直す
 *
 * @param onCancel カメラを使うのをやめるときに呼ぶ
 * @param deniedModifier 断られた画面に渡す [Modifier]. 置く側が高さを決めてスクロールさせるときに使う
 */
@Composable
fun CameraPermissionGate(
    onCancel: () -> Unit,
    deniedModifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // remember は再描画をまたいで値を持つ. 値が変わると, それを読む部品が描き直される
    var granted by remember { mutableStateOf(hasCameraPermission(context)) }
    // rememberSaveable は画面の回転をまたいでも値を持つ (断られた画面を回転で失わないため)
    var denied by rememberSaveable { mutableStateOf(false) }

    // 許可の窓を出す口. 結果は Android が後で知らせるので, 受け取る所をここで決めておく
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { ok ->
        granted = ok
        denied = !ok
    }

    // この部品が出たときに 1 度だけ許可の窓を出す (LaunchedEffect は描くたびでなく, 鍵が変わったときだけ動く).
    // 断られた後に画面を回転したときは, 窓を出し直さずに断られた画面のままにする
    LaunchedEffect(Unit) {
        if (!granted && !denied) launcher.launch(Manifest.permission.CAMERA)
    }

    // 端末の設定から戻ったとき (画面が前に出たとき) に, 許可が変わったかを見直す
    LifecycleResumeEffect(Unit) {
        if (hasCameraPermission(context)) {
            granted = true
            denied = false
        }
        onPauseOrDispose { }
    }

    when {
        granted -> content()
        denied -> CameraPermissionDenied(
            onOpenSettings = { openAppSettings(context) },
            onCancel = onCancel,
            modifier = deniedModifier,
        )
        else -> Text(
            text = stringResource(R.string.camera_permission_waiting),
            modifier = Modifier.padding(16.dp),
        )
    }
}

/**
 * カメラの許可を断られたときの画面. 何が起きたかと次の手を出す.
 *
 * 2 度断られると Android はもう許可の窓を出さないので, 次の手は端末の設定で許すことにする.
 */
@Composable
fun CameraPermissionDenied(
    onOpenSettings: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // この部品自体はスクロールさせない (写真の画面のようにスクロールする列の中に置かれることがあり, 入れ子にすると落ちるため).
    // 低い高さで押し出されるときは, 置く側が [modifier] でスクロールさせる
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.camera_permission_denied),
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.camera_open_settings))
        }
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.scan_cancel))
        }
    }
}

/** カメラの許可があるか. */
private fun hasCameraPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

/** 端末の設定の, このアプリの頁を開く (許可を利用者が自分で入れられる所). */
private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        "package:${context.packageName}".toUri(),
    )
    context.startActivity(intent)
}
