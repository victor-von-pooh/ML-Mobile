package io.github.victor_von_pooh.mlmobile.shortcut

import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.ui.main.SelectedProblem
import io.github.victor_von_pooh.mlmobile.widget.WidgetProblem
import io.github.victor_von_pooh.mlmobile.widget.WidgetStore
import io.github.victor_von_pooh.mlmobile.widget.connectionKeyOf
import kotlinx.coroutines.flow.first

/**
 * ショートカットで開いたときに戻す問題を決める.
 *
 * ランチャーはショートカットを新しい作業の流れで開くので, 画面が毎回作り直されて選んでいる問題が空になる.
 * そこで, ウィジェットのために端末に保存してある問題 [saved] を戻す. ただし保存したときの接続先が
 * 今の接続先 [currentUrl] と同じときだけ戻す (別の ML-Studio の問題を, 今のものとして表示しないため).
 *
 * @return 戻す問題. 保存した問題が無い, 接続していない, 接続先が違うときは null
 */
fun restorableProblem(saved: WidgetProblem?, currentUrl: String?): SelectedProblem? {
    if (saved == null || currentUrl == null) return null
    if (saved.connection != connectionKeyOf(currentUrl)) return null
    return SelectedProblem(saved.id, saved.name)
}

/** 端末に保存した問題 ([WidgetStore]) と今の接続先 ([ConnectionStore]) から, ショートカットで戻す問題を読む. */
suspend fun rememberedProblemOf(store: WidgetStore, connections: ConnectionStore): SelectedProblem? =
    restorableProblem(store.problem(), connections.connection.first()?.url)
