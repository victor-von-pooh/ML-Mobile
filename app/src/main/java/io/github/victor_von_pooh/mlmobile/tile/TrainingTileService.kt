package io.github.victor_von_pooh.mlmobile.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.MainActivity
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.shortcut.ShortcutTarget
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.widget.WidgetSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * クイック設定の「学習の進み」のタイル. AndroidManifest.xml の service が指す.
 *
 * Android は, 利用者が通知の帯を下ろしてクイック設定を開いたときに [onStartListening] を, 閉じたときに
 * [onStopListening] を呼ぶ. タイルを描けるのはこの間だけ.
 * 様子はホーム画面のウィジェットと同じ物 ([io.github.victor_von_pooh.mlmobile.widget.WidgetStore]) を読む.
 * タイル専用の通信は持たない. 読み直すときも [io.github.victor_von_pooh.mlmobile.widget.TrainingWidgetUpdater] に頼む.
 */
class TrainingTileService : TileService() {
    /** タイルを描く処理の CoroutineScope. 描くのは主スレッドで行う決まりなので Main を使う. */
    private val scope = MainScope()

    /** 開いている間の読み込み. 閉じたら取り消す. */
    private var listening: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        val container = (application as MLMobileApplication).container
        listening?.cancel()
        listening = scope.launch {
            try {
                // まず覚えた様子をすぐ描く (開いた瞬間に古い文や空のタイルを見せないため)
                val remembered = container.widgetStore.snapshot()
                render(remembered)
                // 覚えた様子が無い, 5 分より古い, 未接続, 問題を選んでいない, のどれかのときだけ 1 回読み直す ([needsTileReload]).
                // 読み直しはアプリが動いている間続く処理として走るので, クイック設定を閉じても読んだ様子は覚える
                if (needsTileReload(remembered, System.currentTimeMillis())) {
                    render(container.widgetUpdater.reloadForTile().await())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 下の層は失敗を捨てる作りだが, 万一の例外でもアプリを落とさない. 次に開いたときに読み直す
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
     * Android 14 以降は PendingIntent を渡す. Intent を渡す版は, targetSdk が 34 以上のアプリでは例外になるため.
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

    /** 様子 [snapshot] をタイルに描く. */
    private fun render(snapshot: WidgetSnapshot?) {
        val tile = qsTile ?: return
        val text = tileTextOf(snapshot)
        val status = text.status.resolve(this)
        val statusSpoken = text.statusSpoken.resolve(this)
        val label = getString(R.string.tile_label)
        // 読み上げは状態に, 失敗の 1 文を続ける
        val spoken = listOfNotNull(statusSpoken, text.notice?.resolve(this)).joinToString(". ")

        tile.label = label
        // 前の様子を出しているときは, 見た目でも分かるよう「(古い)」を添える (ウィジェットの小さい表示と同じ)
        tile.subtitle = if (text.notice != null) getString(R.string.widget_compact_stale, status) else status
        tile.state = if (text.active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // 見出しと状態を分けて渡すと, 読み上げは「学習の進み」の後に状態を読む
            tile.contentDescription = label
            tile.stateDescription = spoken
        } else {
            // Android 10 は stateDescription が無いので, 1 つの文にまとめる
            tile.contentDescription = "$label. $spoken"
        }
        tile.updateTile()
    }
}

/**
 * タイルを押したときに開く Intent. アイコンのショートカットと同じく, action だけを載せる.
 *
 * [MainActivity] は action からショートカットの頼みを預け, 学習のタブへ移る. 選んでいた問題を戻す動きも, ショートカットと同じ.
 * 問題の名前などの extra は載せない. アプリが開いていれば, `singleTop` の [MainActivity] を作り直さず (FLAG_ACTIVITY_CLEAR_TOP), 選んでいる問題を残す.
 */
fun trainingTileIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java).apply {
        action = ShortcutTarget.Training.action
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

/** 引数に [Message] があれば, それも文にしてから差し込む (「(ほか N 件)」を添えた文のため). */
private fun Message.resolve(context: Context): String =
    context.getString(id, *args.map { if (it is Message) it.resolve(context) else it }.toTypedArray())
