package io.github.victor_von_pooh.mlmobile.tile

import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.MainActivity
import io.github.victor_von_pooh.mlmobile.shortcut.ShortcutTarget
import io.github.victor_von_pooh.mlmobile.widget.WidgetSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * クイック設定の「学習の進捗」のタイル. AndroidManifest.xml の service が指す.
 *
 * Android は, 利用者が通知の帯を下ろしてクイック設定を開いたときに [onStartListening] を, 閉じたときに
 * [onStopListening] を呼ぶ. タイルを描けるのはこの間だけ.
 * 状態はホーム画面のウィジェットと同じもの ([io.github.victor_von_pooh.mlmobile.widget.WidgetStore]) を読む.
 * タイル専用の通信は持たない. 再読み込みするときも [io.github.victor_von_pooh.mlmobile.widget.TrainingWidgetUpdater] に任せる.
 */
class TrainingTileService : TileService() {
    /** タイルを描く処理の CoroutineScope. 描くのは主スレッドで行う決まりなので Main を使う. */
    private val scope = MainScope()

    /** 開いている間の読み込み. 閉じたら取り消す. */
    private var listening: Job? = null

    /** ML-Studio から受け取った名前の表. 「実行中 3 / 10」の「実行中」に使う. 開くたびに読む. */
    private var names: ScreenNames = ScreenNames.EMPTY

    override fun onStartListening() {
        super.onStartListening()
        val container = (application as MLMobileApplication).container
        listening?.cancel()
        listening = scope.launch {
            try {
                // 名前の表は通信せずに端末から読む (タイルは専用の通信を持たないため)
                names = container.screenNames.cached()
                // 再読み込みはアプリが動いている間続く処理として走るので, クイック設定を閉じても読んだ状態は保存する
                refreshTile(
                    readRemembered = { container.widgetStore.snapshot() },
                    reload = { container.widgetUpdater.reloadForTile() },
                    nowMillis = System::currentTimeMillis,
                    render = ::render,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 下の層は失敗を捨てる作りだが, 万一の例外でもアプリを落とさない. 次に開いたときに再読み込みする
            }
        }
    }

    override fun onStopListening() {
        // 閉じた後は qsTile を描けないので, 描く前に止める
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        // ロックされているときは, 先にロックを解いてもらう (ロックの上にアプリを開かないため)
        if (isLocked) unlockAndRun { openTraining() } else openTraining()
    }

    /**
     * 学習のタブを開き, クイック設定を閉じる.
     * Android 14 以降は PendingIntent を渡す. Intent を渡すオーバーロードは, targetSdk が 34 以上のアプリでは例外になるため.
     */
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openTraining() {
        val intent = trainingTileIntent(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                0,
                intent,
                // 中身を他のアプリに書き換えさせない
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    /** 状態 [snapshot] をタイルに描く. */
    private fun render(snapshot: WidgetSnapshot?) {
        val tile = qsTile ?: return
        val display = tileDisplayOf(this, snapshot, names)

        tile.label = display.label
        tile.subtitle = display.subtitle
        tile.state = if (display.active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // 見出しと状態を分けて渡すと, 読み上げは「学習の進捗」の後に状態を読む
            tile.contentDescription = display.label
            tile.stateDescription = display.spoken
        } else {
            tile.contentDescription = display.combinedDescription
        }
        tile.updateTile()
    }
}

/**
 * タイルをタップしたときに開く Intent. アイコンのショートカットと同じく, action だけを載せる.
 *
 * [MainActivity] は action からショートカットの要求を渡し, 学習のタブへ移る. 選んでいた問題を戻す動きも, ショートカットと同じ.
 * 問題の名前などの extra は載せない. アプリが開いていれば, `singleTop` の [MainActivity] を作り直さず (FLAG_ACTIVITY_CLEAR_TOP), 選んでいる問題を残す.
 */
fun trainingTileIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java).apply {
        action = ShortcutTarget.Training.action
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

