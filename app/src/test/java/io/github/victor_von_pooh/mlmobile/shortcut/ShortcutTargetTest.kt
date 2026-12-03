package io.github.victor_von_pooh.mlmobile.shortcut

import io.github.victor_von_pooh.mlmobile.ui.main.MainTab
import io.github.victor_von_pooh.mlmobile.ui.main.SelectedProblem
import io.github.victor_von_pooh.mlmobile.ui.main.toTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import io.github.victor_von_pooh.mlmobile.widget.WidgetProblem
import io.github.victor_von_pooh.mlmobile.widget.connectionKeyOf
import org.junit.Test

/** ショートカットの Intent から開くタブを決める処理と, 要求の置き場を確認する. */
class ShortcutTargetTest {
    @Test
    fun targetIsDecidedByAction() {
        assertEquals(ShortcutTarget.Training, shortcutTargetOf("io.github.victor_von_pooh.mlmobile.action.OPEN_TRAINING"))
        assertEquals(ShortcutTarget.Photo, shortcutTargetOf("io.github.victor_von_pooh.mlmobile.action.OPEN_PHOTO"))
    }

    @Test
    fun unknownActionsOpenNothing() {
        // 起動の Intent (MAIN) や, 他のアプリが作った action では何も開かない
        for (action in listOf(null, "", "android.intent.action.MAIN", "OPEN_PHOTO", "io.github.victor_von_pooh.mlmobile.action.OPEN_RESULTS")) {
            assertNull(action, shortcutTargetOf(action))
        }
    }

    @Test
    fun everyTargetHasOwnAction() {
        assertEquals(ShortcutTarget.entries.size, ShortcutTarget.entries.map { it.action }.toSet().size)
        for (target in ShortcutTarget.entries) assertEquals(target, shortcutTargetOf(target.action))
    }

    @Test
    fun targetsMapToTabs() {
        assertEquals(MainTab.Training, ShortcutTarget.Training.toTab())
        assertEquals(MainTab.Photo, ShortcutTarget.Photo.toTab())
    }

    @Test
    fun consumeClearsOnlyTheSameRequest() {
        val requests = ShortcutRequests()
        requests.post(ShortcutTarget.Training)
        // 受けている間に別の要求が来たら, 受け終えても残す
        requests.post(ShortcutTarget.Photo)
        requests.consume(ShortcutTarget.Training)
        assertEquals(ShortcutTarget.Photo, requests.request.value)

        requests.consume(ShortcutTarget.Photo)
        assertNull(requests.request.value)
    }

    @Test
    fun restoresRememberedProblemOfSameConnection() {
        val url = "http://mac.example.ts.net:8765"
        val saved = WidgetProblem("a1b2c3d4e5f6", "解約の引き止め", connectionKeyOf(url))
        assertEquals(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め"), restorableProblem(saved, url))
    }

    @Test
    fun doesNotRestoreProblemOfOtherConnectionOrWithoutConnection() {
        val saved = WidgetProblem("a1b2c3d4e5f6", "解約の引き止め", connectionKeyOf("http://mac.example.ts.net:8765"))
        // 別の ML-Studio の問題は戻さない
        assertNull(restorableProblem(saved, "http://other.example.ts.net:8765"))
        // 接続していないときと, 保存した値が無いときも戻さない
        assertNull(restorableProblem(saved, null))
        assertNull(restorableProblem(null, "http://mac.example.ts.net:8765"))
    }

    @Test
    fun clearEmptiesHeldRequest() {
        val requests = ShortcutRequests()
        requests.post(ShortcutTarget.Training)
        requests.clear()
        assertNull(requests.request.value)
    }
}
