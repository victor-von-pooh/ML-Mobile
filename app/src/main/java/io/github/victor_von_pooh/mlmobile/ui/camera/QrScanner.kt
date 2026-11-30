package io.github.victor_von_pooh.mlmobile.ui.camera

import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode

/**
 * カメラの映像を出し, 写った QR コードを読む. 読めたら中身の文字を [onScanned] に 1 度だけ渡す.
 *
 * カメラの許可がある前提で使う ([CameraPermissionGate] の中に置く).
 *
 * 仕組み:
 * - CameraX の [LifecycleCameraController] が, 画面の寿命 (前に出た, 裏に回った) に合わせてカメラを開け閉めする
 * - 映像を出す部品 [PreviewView] は Compose でなく昔の View の部品なので, [AndroidView] で Compose の中に置く
 * - 映像の 1 こまごとに ML Kit のバーコードの読み手に渡す ([MlKitAnalyzer] がその橋渡しをする)
 */
@Composable
fun QrScanner(
    onScanned: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // 描き直しで onScanned が変わっても, 映像の処理は作り直さずに新しい物を呼ぶ
    val currentOnScanned = rememberUpdatedState(onScanned)

    val controller = remember {
        LifecycleCameraController(context).apply {
            // 静止画を撮る機能は使わず, 映像の解析だけを使う
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        }
    }

    // DisposableEffect は, 部品が出たときに始め, 消えるときに onDispose で片付ける組
    DisposableEffect(lifecycleOwner) {
        // QR コードだけを探す (他の形のバーコードを探さない方が速い)
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build(),
        )
        // 結果を受け取る糸は画面の糸 (main). 読めた後も次のこまは流れてくるので, 1 度だけ渡す
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var done = false
        val analyzer = MlKitAnalyzer(
            listOf(scanner),
            // 映像の座標に読み替えない (読んだ位置は使わず, 中身の文字だけを使うため)
            ImageAnalysis.COORDINATE_SYSTEM_ORIGINAL,
            mainExecutor,
        ) { result ->
            val text = result.getValue(scanner)?.firstNotNullOfOrNull { it.rawValue }
            if (text != null && !done) {
                done = true
                currentOnScanned.value(text)
            }
        }
        controller.setImageAnalysisAnalyzer(mainExecutor, analyzer)
        controller.bindToLifecycle(lifecycleOwner)

        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            scanner.close()
        }
    }

    AndroidView(
        factory = { viewContext ->
            PreviewView(viewContext).apply { this.controller = controller }
        },
        modifier = modifier,
    )
}
