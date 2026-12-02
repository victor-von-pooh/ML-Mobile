package io.github.victor_von_pooh.mlmobile.tile

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.service.quicksettings.TileService
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.MainActivity
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.notification.TrainingNotifier
import io.github.victor_von_pooh.mlmobile.shortcut.ShortcutTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * クイック設定のタイルが開く Intent と, タイルの宣言を確認する.
 * タイルの文は TileDisplayTest と TileTextTest が見る. 並べる操作, ロック画面でタップしたときの解除, 暗い表示は, 実機で確認する (docs/DEVICE_CHECK.md).
 */
@RunWith(AndroidJUnit4::class)
class TrainingTileIntentTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val container get() = (context as MLMobileApplication).container

    @Test
    fun intentPostsSameRequestAsShortcut() {
        val intent = trainingTileIntent(context)
        assertEquals(ComponentName(context, MainActivity::class.java), intent.component)
        // 問題名などの extra は載せない
        assertFalse(intent.hasExtra(TrainingNotifier.EXTRA_PROBLEM_ID))

        container.shortcutRequests.consume(ShortcutTarget.Training)
        ActivityScenario.launch<MainActivity>(intent).use {
            assertEquals(ShortcutTarget.Training, container.shortcutRequests.request.value)
        }
        container.shortcutRequests.consume(ShortcutTarget.Training)
    }

    @Test
    fun intentOpensTrainingWithoutBreakingOpenApp() {
        val intent = trainingTileIntent(context)
        assertEquals(ShortcutTarget.Training.action, intent.action)
        // 中身は action だけ. 問題名もトークンも載せない
        assertNull(intent.extras)
        // アプリが開いていれば作り直さず (CLEAR_TOP), 選んでいる問題を残す. 終了後は新しい作業の流れで開く
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
        assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }

    @Test
    fun mainActivityIsSingleTopSoOpenAppReceivesNewIntent() {
        // singleTop でないと, アプリを開いたままタイルをタップしたとき, 画面が作り直されて選んでいる問題が消える
        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
    }

    @Test
    fun manifestDeclaresTile() {
        val services = context.packageManager.queryIntentServices(
            Intent(TileService.ACTION_QS_TILE).setPackage(context.packageName),
            PackageManager.GET_META_DATA,
        )
        val tile = services.map { it.serviceInfo }.singleOrNull { it.name == TrainingTileService::class.java.name }
        assertNotNull(tile)
        tile!!
        // System UI だけがバインドできる
        assertEquals(Manifest.permission.BIND_QUICK_SETTINGS_TILE, tile.permission)
        assertEquals(context.getString(R.string.tile_label), tile.loadLabel(context.packageManager).toString())
        assertFalse(tile.metaData.getBoolean("android.service.quicksettings.TOGGLEABLE_TILE", true))
    }
}
