package io.github.victor_von_pooh.mlmobile.ui.share

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R

/** 文 [text] を他のアプリへ渡す操作. 画面のテストでは差し替えて, 渡された文を確認する. */
fun interface TextSharer {
    /** 文 [text] を共有する. */
    fun share(text: String)
}

/**
 * 共有の操作を差し替えるための CompositionLocal. 値が無ければ Android の共有シートを開く ([rememberTextSharer]).
 * 画面のテストが `CompositionLocalProvider` で差し替える (実機の共有シートを開かずに, 渡す文だけを確認するため).
 */
val LocalTextSharer = compositionLocalOf<TextSharer?> { null }

/**
 * 文 [text] を他のアプリへ渡す Intent. `ACTION_SEND` の `text/plain` で, 文は `EXTRA_TEXT` に入れる.
 * 写真や URL (`EXTRA_STREAM`) は付けない.
 */
fun shareIntent(text: String): Intent =
    Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }

/** [context] から Android の共有シート (アプリを選ぶ画面) を開く [TextSharer]. [title] はその画面のタイトル. */
private class ChooserSharer(private val context: Context, private val title: String) : TextSharer {
    private fun notifyFailure() {
        Toast.makeText(context, R.string.share_failed, Toast.LENGTH_LONG).show()
    }

    override fun share(text: String) {
        val chooser = Intent.createChooser(shareIntent(limitShareText(text)), title)
        // Activity 以外の Context から開くときは新しいタスクが必要 (Compose の画面では通常 Activity)
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // 共有を受けるアプリが 1 つも無い端末や, 受け渡しの上限を超えたとき (TransactionTooLargeException は
        // RuntimeException に包まれて投げられる) でもクラッシュさせず, 短いメッセージを表示する
        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            notifyFailure()
        } catch (_: RuntimeException) {
            notifyFailure()
        }
    }
}

/** 今使う [TextSharer]. 差し込まれていればそれ, 無ければ Android の共有シートを開く TextSharer. */
@Composable
fun rememberTextSharer(): TextSharer {
    val injected = LocalTextSharer.current
    val context = LocalContext.current
    val title = stringResource(R.string.share_chooser_title)
    return injected ?: remember(context, title) { ChooserSharer(context, title) }
}

/** 引数の関数 [Words] を `Context` から作る. */
fun Context.words(): Words = { id, args -> getString(id, *args.toTypedArray()) }

/**
 * 共有のボタン. タップすると [textProvider] の文を共有する.
 * タップできる大きさは 48dp 以上にし, 読み上げは「<パッケージの名前> の結果を共有する」とする (名前が無ければ「推論の結果を共有する」).
 * 色はテーマの色に任せるので暗い表示でも見える.
 *
 * @param bundleName 読み上げに添えるパッケージの名前. 無ければ null
 * @param textProvider 共有する文を作る関数. タップしたときにだけ呼ぶ (描画のたびに文を作らないため)
 */
@Composable
fun ShareButton(bundleName: String?, textProvider: () -> String, modifier: Modifier = Modifier) {
    val sharer = rememberTextSharer()
    val name = bundleName?.takeUnless { it.isBlank() }
    val spoken = if (name != null) {
        stringResource(R.string.share_button_spoken, name)
    } else {
        stringResource(R.string.share_button_spoken_plain)
    }
    TextButton(
        onClick = { sharer.share(textProvider()) },
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .semantics { contentDescription = spoken },
    ) {
        // アイコンは読み上げない (ボタンの読み上げで足りるため)
        Icon(painter = painterResource(R.drawable.ic_share), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(text = stringResource(R.string.share_button), modifier = Modifier.padding(start = 8.dp))
    }
}
