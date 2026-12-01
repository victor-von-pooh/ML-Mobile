package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequest
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.CurveViewModel
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingViewModel
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 通知をタップして曲線を開いたまま画面を回しても、曲線が開いたままで別のジョブに移らないことを確認する. */
@RunWith(AndroidJUnit4::class)
class NotificationRotationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)
    private val requests = TrainingOpenRequests()
    private val curveLoadedFor = CopyOnWriteArrayList<String>()
    private val curve = Curve(series = listOf(CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6)))))

    private fun show(activity: ComponentActivity) {
        activity.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    openRequests = requests,
                    trainingViewModelFactory = {
                        viewModelFactory {
                            initializer {
                                TrainingViewModel(
                                    clock = { 0L },
                                    loadJobs = {
                                        ApiResult.Ok(
                                            listOf(
                                                TrainingJob("job-a", "completed", epoch = EpochProgress(20.0, 20.0)),
                                                TrainingJob("job-b", "completed", epoch = EpochProgress(20.0, 20.0)),
                                            ),
                                        )
                                    },
                                    stopJob = { error("止めない") },
                                )
                            }
                        }
                    },
                    curveViewModelFactory = { job ->
                        viewModelFactory {
                            initializer {
                                CurveViewModel {
                                    curveLoadedFor += job
                                    ApiResult.Ok(curve)
                                }
                            }
                        }
                    },
                )
            }
        }
    }

    @Test
    fun curveStaysOpenAfterRecreateWithoutOpeningAnotherJob() {
        composeRule.activityRule.scenario.onActivity(::show)
        composeRule.runOnIdle { requests.post(TrainingOpenRequest("p1", "解約の引き止め", "job-b")) }
        composeRule.waitUntil(5_000) { "job-b" in curveLoadedFor }
        composeRule.waitUntilCount(hasText("損失の曲線"))

        // 画面の回転と同じように Activity を作り直す
        composeRule.activityRule.scenario.recreate()
        composeRule.activityRule.scenario.onActivity(::show)

        composeRule.waitUntilCount(hasText("損失の曲線"))
        // 開いたままで、別のジョブの曲線は読み込んでいない
        assertEquals(setOf("job-b"), curveLoadedFor.toSet())
        assertEquals(null, requests.request.value)
    }
}
