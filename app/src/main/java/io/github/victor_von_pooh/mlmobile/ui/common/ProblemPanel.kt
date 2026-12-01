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
 * ML-Studio を読めなかったときの札. つながった後の全ての画面が, 読めなかったときにこれを出す.
 *
 * 何が起きたかと何をするかの文に加えて, 次の手のボタンを 1 つ出す.
 * - つなぐ先を読み直すべき理由 (トークンが合わない 401 など) なら「ML-Studio との接続を開く」
 *   (同じつなぐ先で読み直しても同じ結果になるため)
 * - 他の理由 (つながらない, 429, 5xx など) なら「もう一度読む」 (少し待てば読めることがあるため)
 * - 読み直しても同じ結果になる理由で [onRetry] が null なら, ボタンを出さない
 *   (写真の推論で, 大きすぎるなど, 同じ写真を送り直しても通らない理由. 利用者は別の写真を選ぶ)
 *
 * @param problem 読めなかった理由
 * @param onRetry 「もう一度読む」を押したとき. null ならボタンを出さない
 * @param onOpenConnect 「ML-Studio との接続を開く」を押したとき
 * @param message 画面に出す文. 既定は理由 [problem] の共通の文. 経路ごとに言い方が違う理由
 *   (学習を止める操作の 409 など) は, 呼ぶ側が別の文を渡す
 * @param retryLabel 読み直すボタンの文の番号. 既定は「もう一度読む」. 写真を送り直す画面は「もう一度送る」を渡す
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
 * 失敗の文と, 次の手のボタン (あれば 1 つ) を出す札. [ProblemPanel] の見た目の本体で,
 * ML-Studio の答えでない失敗 (写真を縮められなかったなど) もこの見た目で出す.
 *
 * @param message 画面に出す文
 * @param buttonLabel ボタンの文の番号. null ならボタンを出さない
 * @param onButton ボタンを押したとき. [buttonLabel] が null なら使わない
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
                // 読めなかったことを読み上げで知らせる
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (buttonLabel != null) {
                Button(onClick = onButton, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(buttonLabel))
                }
            }
        }
    }
}

/** Android Studio で見た目を確かめるための下書き. アプリには出ない. */
@Preview(showBackground = true)
@Composable
private fun ProblemPanelPreview() {
    MLMobileTheme {
        ProblemPanel(problem = ApiProblem.Unreachable, onRetry = {}, onOpenConnect = {})
    }
}
