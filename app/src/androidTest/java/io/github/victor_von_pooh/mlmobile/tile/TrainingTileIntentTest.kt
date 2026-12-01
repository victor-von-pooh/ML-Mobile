package io.github.victor_von_pooh.mlmobile.tile

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
import org.junit.Test
import org.junit.runner.RunWith

/**
 * クイック設定のタイルが開く Intent と, タイルの宣言を確かめる.
 * クイック設定に置いたときの見え方と押したときの動きは, 手元の端末で確かめる (docs/DEVICE_CHECK.md).
 */
@RunWith(AndroidJUnit4::class)
class TrainingTileIntentTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val container get() = (context as MLMobileApplication).container

    @Test
    fun intentPostsSameRequestAsShortcut() {
        val intent = trainingTileIntent(context)
        assertEquals(ComponentName(context, MainActivity::class.java), intent.component)
        // 問題の名前などの extra は載せない
        assertFalse(intent.hasExtra(TrainingNotifier.EXTRA_PROBLEM_ID))

        container.shortcutRequests.consume(ShortcutTarget.Training)
        ActivityScenario.launch<MainActivity>(intent).use {
            assertEquals(ShortcutTarget.Training, container.shortcutRequests.request.value)
        }
        container.shortcutRequests.consume(ShortcutTarget.Training)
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
        // System UI だけがつなげる
        assertEquals(Manifest.permission.BIND_QUICK_SETTINGS_TILE, tile.permission)
        assertEquals(context.getString(R.string.tile_label), tile.loadLabel(context.packageManager).toString())
        assertFalse(tile.metaData.getBoolean("android.service.quicksettings.TOGGLEABLE_TILE", true))
    }
}
