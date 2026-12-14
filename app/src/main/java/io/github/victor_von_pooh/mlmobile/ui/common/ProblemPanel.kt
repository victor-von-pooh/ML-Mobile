package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.needsConnect
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/**
 * ML-Studio を読めなかったときのカード. 接続後の全ての画面が, 読めなかったときにこれを表示する.
 *
 * 何が起きたかと何をするかの文に加えて, 次の手のボタンを 1 つ表示する.
 * - QR コードをもう一度読み取るべき理由 (トークンが合わない 401 など) なら「ML-Studio との接続を開く」
 *   (同じ接続先で再読み込みしても同じ結果になるため)
 * - 他の理由 (接続できない, 429, 5xx など) なら「再読み込み」 (少し待てば読めることがあるため)
 * - 再読み込みしても同じ結果になる理由で [onRetry] が null なら, ボタンを表示しない
 *   (写真の推論で, 大きすぎるなど, 同じ写真を送り直しても成功しない理由. 利用者は別の写真を選ぶ)
 *
 * @param problem 読めなかった理由
 * @param onRetry 「再読み込み」をタップしたとき. null ならボタンを表示しない
 * @param onOpenConnect 「ML-Studio との接続を開く」をタップしたとき
 * @param message 画面に表示する文. 既定は理由 [problem] の共通の文. 経路ごとに言い方が違う理由
 *   (学習を止める操作の 409 など) は, 呼ぶ側が別の文を渡す
 * @param retryLabel 再読み込みするボタンの文の番号. 既定は「再読み込み」. 写真を送り直す画面は「もう一度送る」を渡す
 */
@Composable
fun ProblemPanel(
    problem: ApiProblem,
    onRetry: (() -> Unit)?,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    message: Message = apiProblemMessage(problem),
    @StringRes retryLabel: Int = R.string.common_retry,
) {
    when {
        problem.needsConnect ->
            MessagePanel(message, modifier, R.string.common_open_connect, onOpenConnect)
        onRetry != null -> MessagePanel(message, modifier, retryLabel, onRetry)
        else -> MessagePanel(message, modifier)
    }
}

/**
 * 失敗の文と, 次の手のボタン (あれば 1 つ) を表示するカード. [ProblemPanel] の見た目の本体で,
 * ML-Studio の応答でない失敗 (写真を縮小できなかったなど) もこの見た目で表示する.
 *
 * @param message 画面に表示する文
 * @param buttonLabel ボタンの文の番号. null ならボタンを表示しない
 * @param onButton ボタンをタップしたとき. [buttonLabel] が null なら使わない
 */
@Composable
fun MessagePanel(
    message: Message,
    modifier: Modifier = Modifier,
    @StringRes buttonLabel: Int? = null,
    onButton: () -> Unit = {},
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                // *message.args.toTypedArray() は, 並びを 1 つずつの引数に広げて渡す書き方
                text = stringResource(message.id, *message.args.toTypedArray()),
                // 読めなかったことを読み上げで伝える
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (buttonLabel != null) {
                // 青 (テーマの primary) の塗りにし, 緑の次に押すボタン (PrimaryButton) にしない.
                // このカードは写真の「撮る」や通知の案内の「許可する」と同じ画面に出ることがあり, 緑の塗りを 1 つの画面に 1 つに保つため
                Button(onClick = onButton, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(buttonLabel))
                }
            }
        }
    }
}

/** Android Studio で見た目を確認するためのプレビュー. アプリには表示されない. */
@Preview(showBackground = true)
@Composable
private fun ProblemPanelPreview() {
    MLMobileTheme {
        ProblemPanel(problem = ApiProblem.Unreachable, onRetry = {}, onOpenConnect = {})
    }
}
