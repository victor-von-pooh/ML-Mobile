package io.github.victor_von_pooh.mlmobile.notification

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 通知の Intent で MainActivity を開いたとき, 接続先のタグ (`EXTRA_CONNECTION`) を読む分岐を確認する.
 * ここで開く Activity は, 接続先が無いので接続の画面で止まり, 渡した要求がそのまま残る.
 */
@RunWith(AndroidJUnit4::class)
class OpenRequestIntentTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val requests get() = (context as MLMobileApplication).container.trainingOpenRequests

    @Before
    @After
    fun clearRequests() {
        requests.clear()
    }

    private fun launch(extras: Intent.() -> Unit) = ActivityScenario.launch<MainActivity>(
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra(TrainingNotifier.EXTRA_PROBLEM_ID, "a1b2c3d4e5f6")
            extras()
        },
    )

    @Test
    fun requestHasNoConnectionWithoutExtra() {
        launch { }.use {
            assertNotNull(requests.request.value)
            assertNull(requests.request.value?.connection)
        }
    }

    @Test
    fun requestIgnoresConnectionExtraThatIsNotInt() {
        launch { putExtra(TrainingNotifier.EXTRA_CONNECTION, "x") }.use {
            assertNotNull(requests.request.value)
            // Int でないタグは読まない (タグが無い要求と同じ)
            assertNull(requests.request.value?.connection)
        }
    }

    @Test
    fun requestKeepsIntConnectionExtra() {
        launch { putExtra(TrainingNotifier.EXTRA_CONNECTION, 111) }.use {
            assertEquals(111, requests.request.value?.connection)
        }
    }
}
