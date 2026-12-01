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
 * そこで, ウィジェットのために端末に覚えてある問題 [saved] を戻す. ただし覚えたときのつなぐ先が
 * 今のつなぐ先 [currentUrl] と同じときだけ戻す (別の ML-Studio の問題を, 今の物として出さないため).
 *
 * @return 戻す問題. 覚えが無い, つないでいない, つなぐ先が違うときは null
 */
fun restorableProblem(saved: WidgetProblem?, currentUrl: String?): SelectedProblem? {
    if (saved == null || currentUrl == null) return null
    if (saved.connection != connectionKeyOf(currentUrl)) return null
    return SelectedProblem(saved.id, saved.name)
}

/** 端末に覚えた問題 ([WidgetStore]) と今のつなぐ先 ([ConnectionStore]) から, ショートカットで戻す問題を読む. */
suspend fun rememberedProblemOf(store: WidgetStore, connections: ConnectionStore): SelectedProblem? =
    restorableProblem(store.problem(), connections.connection.first()?.url)
