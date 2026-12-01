package io.github.victor_von_pooh.mlmobile.shortcut

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.MainActivity
import io.github.victor_von_pooh.mlmobile.notification.TrainingNotifier
import org.junit.Assert.assertEquals
import kotlinx.coroutines.runBlocking
import io.github.victor_von_pooh.mlmobile.data.Connection
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ショートカットの Intent で MainActivity を開いたときの預け方と, 宣言したショートカットの中身を確かめる.
 * タブが開くところまでは MainScreenTest が見る (ここで開く Activity は, つなぐ先が無いので接続の画面で止まる).
 */
@RunWith(AndroidJUnit4::class)
class ShortcutIntentTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val container get() = (context as MLMobileApplication).container

    private fun launch(target: ShortcutTarget?, extras: Intent.() -> Unit = {}) =
        ActivityScenario.launch<MainActivity>(
            Intent(context, MainActivity::class.java).apply {
                // ランチャーは新しい作業の流れで開く. 同じ形にする
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                if (target != null) action = target.action
                extras()
            },
        )

    @Test
    fun postsTargetForEachShortcut() {
        for (target in ShortcutTarget.entries) {
            container.shortcutRequests.consume(target)
            launch(target).use {
                assertEquals(target, container.shortcutRequests.request.value)
            }
            container.shortcutRequests.consume(target)
        }
    }

    @Test
    fun ignoresPlainLaunch() {
        launch(null).use {
            assertNull(container.shortcutRequests.request.value)
        }
    }

    @Test
    fun shortcutDoesNotCarryProblemFromExtras() {
        // 外から問題の識別子を載せられても, ショートカットは読まない (問題は今選んでいる物のまま)
        container.shortcutRequests.consume(ShortcutTarget.Photo)
        launch(ShortcutTarget.Photo) {
            putExtra(TrainingNotifier.EXTRA_PROBLEM_ID, "a1b2c3d4e5f6")
        }.use {
            assertEquals(ShortcutTarget.Photo, container.shortcutRequests.request.value)
        }
        container.shortcutRequests.consume(ShortcutTarget.Photo)
    }

    @Test
    fun shortcutWhileAppIsOpenPostsNewTarget() {
        container.shortcutRequests.clear()
        try {
            launch(ShortcutTarget.Photo).use { scenario ->
                container.shortcutRequests.consume(ShortcutTarget.Photo)
                // アプリを開いたまま, もう一度ショートカットを押すと, 開いている MainActivity の onNewIntent に Intent が届く.
                // onNewIntent は protected なので, 反射で呼ぶ (別の Activity を重ねると, テストの後始末が止まるため)
                val intent = Intent(context, MainActivity::class.java).apply { action = ShortcutTarget.Training.action }
                var startIntent: Intent? = null
                scenario.onActivity { activity ->
                    startIntent = activity.intent
                    MainActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java)
                        .apply { isAccessible = true }
                        .invoke(activity, intent)
                }
                assertEquals(ShortcutTarget.Training, container.shortcutRequests.request.value)
                // onNewIntent は今の Intent を差し替える. ActivityScenario が後始末できるよう, 開いたときの Intent に戻す
                scenario.onActivity { it.intent = startIntent }
            }
        } finally {
            container.shortcutRequests.clear()
        }
    }

    @Test
    fun forgettingConnectionDropsHeldShortcutRequest() {
        // つなぐ先を消す (接続を削除する) と, 預けた頼みは捨てる. つなぎ直した後に前の頼みで開かない
        runBlocking {
            container.connectionStore.save(Connection("http://mac.example.ts.net:8765", "token-for-test"))
            try {
                container.shortcutRequests.post(ShortcutTarget.Training)
                container.connectionStore.clear()
                assertNull(container.shortcutRequests.request.value)
            } finally {
                container.connectionStore.clear()
            }
        }
    }

    @Test
    fun switchingStudioDropsHeldShortcutRequest() {
        runBlocking {
            val home = Connection("http://mac.example.ts.net:8765", "token-home")
            val lab = Connection("http://lab.example.ts.net:8765", "token-lab")
            container.connectionStore.clear()
            container.connectionStore.save(home)
            container.connectionStore.save(lab)
            try {
                container.shortcutRequests.post(ShortcutTarget.Photo)
                container.connectionStore.switchTo(home.url)
                assertNull(container.shortcutRequests.request.value)
            } finally {
                container.connectionStore.clear()
            }
        }
    }

    @Test
    fun manifestDeclaresShortcutForEachTarget() {
        val manager = context.getSystemService(ShortcutManager::class.java)
        val shortcuts = manager.manifestShortcuts.associateBy { it.id }

        assertEquals(setOf("open_training", "open_photo"), shortcuts.keys)
        val training = shortcuts.getValue("open_training")
        val photo = shortcuts.getValue("open_photo")
        assertEquals("学習", training.shortLabel)
        assertEquals("学習の様子を見る", training.longLabel)
        assertEquals("写真", photo.shortLabel)
        assertEquals("写真で推論する", photo.longLabel)
        // ショートカットの action が, アプリが受ける行き先と一致する. extra は載せない
        assertEquals(ShortcutTarget.Training, shortcutTargetOf(training.intent?.action))
        assertEquals(ShortcutTarget.Photo, shortcutTargetOf(photo.intent?.action))
        assertEquals(MainActivity::class.java.name, photo.intent?.component?.className)
        assertNull(photo.intent?.extras)
    }
}
