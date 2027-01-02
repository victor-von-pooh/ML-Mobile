package io.github.victor_von_pooh.mlmobile.ui.training

import io.github.victor_von_pooh.mlmobile.testing.SAMPLE_SCREEN_NAMES
import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EarlyStop
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.ItemCount
import io.github.victor_von_pooh.mlmobile.data.MonitorMode
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.apiProblemMessage
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

/** ジョブの値から画面の文への振り分けを確認する. */
class TrainingLabelsTest {
    @Test
    fun namesStateFromStudio() {
        // 名前は ML-Studio が返すものをそのまま出す
        assertEquals(
            Message(R.string.value_text, listOf("終了処理中")),
            jobStateName(TrainingJob("j", state = "finishing", stateName = "終了処理中")),
        )
        // 名前を返さない古い ML-Studio には状態の値をそのまま, 状態も無ければ「-」
        assertEquals(Message(R.string.value_text, listOf("finishing")), jobStateName(TrainingJob("j", state = "finishing")))
        assertEquals(Message(R.string.value_none), jobStateName(TrainingJob("j")))
    }

    @Test
    fun formatsEpoch() {
        assertEquals(Message(R.string.training_epoch_of, listOf(3, 20)), epochMessage(EpochProgress(3.0, 20.0)))
        assertEquals(Message(R.string.training_epoch_current, listOf(3)), epochMessage(EpochProgress(3.0, null)))
        // 全体が 0 以下, 有限でない, 今のエポックより小さいときは, 全体が分からないのと同じ
        listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, 2.0).forEach {
            assertEquals(Message(R.string.training_epoch_current, listOf(3)), epochMessage(EpochProgress(3.0, it)))
        }
        assertEquals(Message(R.string.value_none), epochMessage(EpochProgress(null, 20.0)))
        assertEquals(Message(R.string.value_none), epochMessage(null))
    }

    @Test
    fun formatsDuration() {
        assertEquals(Message(R.string.value_none), durationMessage(null))
        assertEquals(Message(R.string.duration_seconds, listOf(0L)), durationMessage(-5.0))
        assertEquals(Message(R.string.duration_seconds, listOf(59L)), durationMessage(59.4))
        assertEquals(Message(R.string.duration_minutes, listOf(2L, 5L)), durationMessage(125.0))
        assertEquals(Message(R.string.duration_hours, listOf(1L, 1L)), durationMessage(3700.0))
    }

    @Test
    fun formatsRemaining() {
        // 見積もりなので分まで (四捨五入). 1 分未満は「1 分ほど」
        val running = TrainingJob(job = "j", state = "running", remainingSec = 483.0)
        assertEquals(Message(R.string.remaining_minutes, listOf(8L)), remainingMessage(running))
        assertEquals(Message(R.string.remaining_under_minute), remainingMessage(running.copy(remainingSec = 41.0)))
        assertEquals(Message(R.string.remaining_hours_only, listOf(1L)), remainingMessage(running.copy(remainingSec = 3600.0)))
        assertEquals(Message(R.string.remaining_hours, listOf(1L, 5L)), remainingMessage(running.copy(remainingSec = 3900.0)))
        // 早期終了を使う学習は「長くて」を付ける
        val early = running.copy(mayStopEarlyJson = JsonPrimitive(true))
        assertEquals(Message(R.string.remaining_minutes_upper, listOf(8L)), remainingMessage(early))
        assertEquals(Message(R.string.remaining_under_minute_upper), remainingMessage(early.copy(remainingSec = 30.0)))
        assertEquals(Message(R.string.remaining_hours_only_upper, listOf(2L)), remainingMessage(early.copy(remainingSec = 7200.0)))
        assertEquals(Message(R.string.remaining_hours_upper, listOf(1L, 5L)), remainingMessage(early.copy(remainingSec = 3900.0)))
        // 1 秒より短ければ, PC と同じく「まもなく終わります」 (上限でも同じ)
        assertEquals(Message(R.string.remaining_soon), remainingMessage(running.copy(remainingSec = 0.4)))
        assertEquals(Message(R.string.remaining_soon), remainingMessage(early.copy(remainingSec = 0.4)))
        // 分の境界
        assertEquals(Message(R.string.remaining_under_minute), remainingMessage(running.copy(remainingSec = 59.9)))
        assertEquals(Message(R.string.remaining_minutes, listOf(1L)), remainingMessage(running.copy(remainingSec = 60.0)))
        assertEquals(Message(R.string.remaining_minutes, listOf(1L)), remainingMessage(running.copy(remainingSec = 89.0)))
        assertEquals(Message(R.string.remaining_minutes, listOf(2L)), remainingMessage(running.copy(remainingSec = 90.0)))
        assertEquals(Message(R.string.remaining_hours_only, listOf(1L)), remainingMessage(running.copy(remainingSec = 3599.0)))
        // 残りが無いときは, いつ出るかを書く. 有限でない値も無いのと同じ
        val first = running.copy(remainingSec = null, remainingAfterJson = JsonPrimitive("epoch"))
        assertEquals(Message(R.string.training_remaining_after_first_epoch), remainingMessage(first))
        assertEquals(
            Message(R.string.training_remaining_after_first_epoch),
            remainingMessage(first.copy(remainingSec = Double.NaN)),
        )
        assertEquals(
            Message(R.string.training_remaining_after_first_valid),
            remainingMessage(first.copy(remainingAfterJson = JsonPrimitive("valid"))),
        )
        // 終わるまで出ない学習 (1 エポックだけなど) は欄を出さない
        assertNull(remainingMessage(first.copy(remainingAfterJson = null)))
        // 状態が分からないジョブは最初のエポックの間とは限らないので「-」
        assertEquals(Message(R.string.value_none), remainingMessage(first.copy(state = "unknown")))
        // 終了処理中は欄を出さない
        assertNull(remainingMessage(running.copy(state = "finishing")))
    }

    @Test
    fun formatsAxisValues() {
        assertEquals("0", formatValue(0.0))
        assertEquals("120", formatValue(120.4))
        assertEquals("1.50", formatValue(1.5))
        assertEquals("0.312", formatValue(0.3123))
        assertEquals("1.50e-04", formatValue(0.00015))
        assertEquals("3", formatEpoch(3.0))
        assertEquals("2.5", formatEpoch(2.5))
    }

    @Test
    fun alignsTickDigitsToLargestValue() {
        // 一番大きい 1.0 に合わせ, 全て小数 2 桁にする (formatValue だけでは「0.300」「0.650」「1.00」になる)
        assertEquals(listOf("0.30", "0.65", "1.00"), formatTicks(listOf(0.3, 0.65, 1.0)))
        assertEquals(listOf("0.005", "0.028", "0.050"), formatTicks(listOf(0.005, 0.0275, 0.05)))
        assertEquals(listOf("80", "100", "120"), formatTicks(listOf(80.4, 100.0, 120.0)))
        assertEquals(listOf("1.00e-04", "1.50e-04", "2.00e-04"), formatTicks(listOf(0.0001, 0.00015, 0.0002)))
        // 0 に丸まる負の値に「-」を付けない
        assertEquals(listOf("0.000", "0.250", "0.500"), formatTicks(listOf(-0.0001, 0.25, 0.5)))
        assertEquals(listOf("-1.00", "0.00", "1.00"), formatTicks(listOf(-1.0, 0.0, 1.0)))
        assertEquals(listOf("0", "0", "0"), formatTicks(listOf(0.0, 0.0, 0.0)))
    }

    @Test
    fun describesSeries() {
        val series = CurveSeries("train/loss", listOf(listOf(3.0, 0.31), listOf(1.0, 0.9)))

        assertEquals(
            Message(R.string.curve_series_description, listOf("train/loss", "1", "3", "0.900", "0.310")),
            curveSeriesMessage(series),
        )
        // 学習全体のエポックが分かれば「エポック 3 / 20」の形で読む
        assertEquals(
            Message(R.string.curve_series_description_of, listOf("train/loss", "1", "3", "0.900", "0.310", "20")),
            curveSeriesMessage(series, totalEpochs = 20.0),
        )
        // 全体が 0 以下, 有限でない, 最後のエポックより小さいときは, 分からないときと同じ形
        val unknown = Message(R.string.curve_series_description, listOf("train/loss", "1", "3", "0.900", "0.310"))
        listOf(0.0, -5.0, Double.NaN, Double.POSITIVE_INFINITY, 2.0).forEach {
            assertEquals(unknown, curveSeriesMessage(series, totalEpochs = it))
        }
        // 最後のエポックと同じなら範囲の中
        assertEquals(
            Message(R.string.curve_series_description_of, listOf("train/loss", "1", "3", "0.900", "0.310", "3")),
            curveSeriesMessage(series, totalEpochs = 3.0),
        )
        assertNull(curveSeriesMessage(CurveSeries("valid/loss")))
        // 点が 1 つなら値を 1 度だけ読む
        assertEquals(
            Message(R.string.curve_series_single, listOf("train/loss", "1", "0.900")),
            curveSeriesMessage(CurveSeries("train/loss", listOf(listOf(1.0, 0.9)))),
        )
    }

    @Test
    fun widensCollapsedRange() {
        assertEquals(1.0 to 3.0, widen(1.0, 3.0))
        assertEquals(-1.0 to 1.0, widen(0.0, 0.0))
        val (low, high) = widen(2.0, 2.0)
        assertEquals(1.8, low, 1e-9)
        assertEquals(2.2, high, 1e-9)
    }

    @Test
    fun sortsStopProblems() {
        assertEquals(Message(R.string.training_stop_conflict), stopProblemMessage(ApiProblem.UnexpectedStatus(409)))
        assertEquals(Message(R.string.training_stop_not_found), stopProblemMessage(ApiProblem.NotFound))
        // 他は読む操作と同じ文
        assertEquals(apiProblemMessage(ApiProblem.Unreachable), stopProblemMessage(ApiProblem.Unreachable))
        assertEquals(apiProblemMessage(ApiProblem.UnexpectedStatus(302)), stopProblemMessage(ApiProblem.UnexpectedStatus(302)))
    }

    @Test
    fun mapsRerunProblemsToMessages() {
        assertEquals(Message(R.string.training_rerun_conflict), rerunProblemMessage(ApiProblem.UnexpectedStatus(409)))
        // 上限の文が付いた 409 はその文を出す
        val limit = "同時に動かせる学習は 2 本までです。動いている学習が終わるのを待つか、学習を止めてから始めてください。"
        assertEquals(
            Message(R.string.training_rerun_limit, listOf(limit)),
            rerunProblemMessage(ApiProblem.UnexpectedStatus(409, limit)),
        )
        assertEquals(Message(R.string.training_rerun_refused), rerunProblemMessage(ApiProblem.UnexpectedStatus(400)))
        assertEquals(Message(R.string.training_stop_not_found), rerunProblemMessage(ApiProblem.NotFound))
        // 届いた後の失敗は開始したか分からないことを伝える
        assertEquals(Message(R.string.training_rerun_no_answer), rerunProblemMessage(ApiProblem.ServerError(502)))
        assertEquals(Message(R.string.training_rerun_no_answer), rerunProblemMessage(ApiProblem.TimedOut))
        assertEquals(Message(R.string.training_rerun_no_answer), rerunProblemMessage(ApiProblem.UnreadableBody))
        assertEquals(Message(R.string.training_rerun_no_answer), rerunProblemMessage(ApiProblem.LostAfterSending))
        // 送る前の接続の失敗と, 他は読む操作と同じ文
        assertEquals(apiProblemMessage(ApiProblem.Unreachable), rerunProblemMessage(ApiProblem.Unreachable))
        assertEquals(apiProblemMessage(ApiProblem.Unauthorized), rerunProblemMessage(ApiProblem.Unauthorized))
        assertEquals(apiProblemMessage(ApiProblem.NoConnection), rerunProblemMessage(ApiProblem.NoConnection))
    }

    @Test
    fun advancesElapsedByTimeSinceLoad() {
        assertEquals(125.0, liveElapsedSec(125.0, 1_000L, 1_000L)!!, 0.0)
        assertEquals(185.0, liveElapsedSec(125.0, 1_000L, 61_000L)!!, 0.0)
        // 今が読んだ時刻より前 (時計の戻り) なら進めない
        assertEquals(125.0, liveElapsedSec(125.0, 5_000L, 1_000L)!!, 0.0)
        assertNull(liveElapsedSec(null, 0L, 10_000L))
        assertNull(liveElapsedSec(Double.NaN, 0L, 10_000L))
    }

    @Test
    fun formatsElapsedInMinutes() {
        assertEquals(Message(R.string.value_none), elapsedMessage(null))
        assertEquals(Message(R.string.duration_under_minute), elapsedMessage(0.0))
        assertEquals(Message(R.string.duration_under_minute), elapsedMessage(59.0))
        assertEquals(Message(R.string.duration_minutes_only, listOf(1L)), elapsedMessage(60.0))
        assertEquals(Message(R.string.duration_minutes_only, listOf(12L)), elapsedMessage(725.0))
        assertEquals(Message(R.string.duration_hours, listOf(1L, 5L)), elapsedMessage(3900.0))
        assertEquals(Message(R.string.duration_under_minute), elapsedMessage(-5.0))
    }

    @Test
    fun takenTimeUsesElapsedThenTimestamps() {
        val utc = ZoneOffset.UTC
        val withElapsed = TrainingJob(
            job = "j", state = "completed", startedAt = "2026-11-30T21:00:00+09:00",
            finishedAt = "2026-11-30T21:30:00+09:00", elapsedSec = 600.0,
        )
        assertEquals(600.0, takenSec(withElapsed, utc)!!, 0.0)
        val withoutElapsed = withElapsed.copy(elapsedSec = null)
        assertEquals(1800.0, takenSec(withoutElapsed, utc)!!, 0.0)
        // 時差の無い時刻どうしでも差を計算できる
        val local = withoutElapsed.copy(startedAt = "2026-11-30T21:00:00", finishedAt = "2026-11-30T21:01:30")
        assertEquals(90.0, takenSec(local, utc)!!, 0.0)
        // 終わりが始めより前なら表示しない
        assertNull(takenSec(withoutElapsed.copy(finishedAt = "2026-11-30T20:00:00+09:00"), utc))
        // 経過の秒が 0 以下なら無いのと同じ (時刻の差を使う)
        assertEquals(1800.0, takenSec(withElapsed.copy(elapsedSec = 0.0), utc)!!, 0.0)
        assertNull(takenSec(withElapsed.copy(elapsedSec = 0.0, finishedAt = null), utc))
        // 値が無い, 読めないときは null
        assertNull(takenSec(withoutElapsed.copy(finishedAt = null), utc))
        assertNull(takenSec(withoutElapsed.copy(startedAt = "きのう"), utc))
    }

    @Test
    fun decidesFinishedJobs() {
        assertEquals(true, TrainingJob("a", "completed").isFinished)
        assertEquals(true, TrainingJob("a", "stopped").isFinished)
        assertEquals(true, TrainingJob("a", "failed").isFinished)
        assertEquals(false, TrainingJob("a", "running").isFinished)
        assertEquals(false, TrainingJob("a", "finishing").isFinished)
        assertEquals(false, TrainingJob("a", null).isFinished)
        assertEquals(true, TrainingJob("a", "unknown", finishedAt = "2026-11-30T21:00:00").isFinished)
    }

    @Test
    fun computesEpochProgressBar() {
        assertEquals(0.6f, epochFraction(EpochProgress(12.0, 20.0))!!, 0.0001f)
        assertEquals(1f, epochFraction(EpochProgress(20.0, 20.0))!!, 0.0f)
        // 読み上げは割合だけ (数は数の行が読む)
        assertEquals(
            Message(R.string.training_epoch_progress_description, listOf(60)),
            progressBarMessage(epochFraction(EpochProgress(12.0, 20.0))),
        )
        // 全体が分からない, 今が分からないときは進捗バーを表示しない
        listOf(EpochProgress(3.0, null), EpochProgress(3.0, 0.0), EpochProgress(3.0, 2.0), EpochProgress(null, 20.0), null).forEach {
            assertNull(epochFraction(it))
            assertNull(progressBarMessage(epochFraction(it)))
        }
    }

    private val items = TrainingJob(
        job = "j", state = "running", epoch = EpochProgress(1.0, 1.0), progressUnit = "items", itemCount = ItemCount(300.0, 1200.0),
    )

    @Test
    fun formatsItemCount() {
        // 3 桁ごとに「,」で区切る (ML-Studio の画面と同じ)
        assertEquals(Message(R.string.training_items_of, listOf("300", "1,200")), itemsMessage(ItemCount(300.0, 1200.0)))
        assertEquals(Message(R.string.training_items_of, listOf("0", "1,200")), itemsMessage(ItemCount(0.0, 1200.0)))
        // 全体が分からないか使えない値なら, 終えた件数だけ
        listOf(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, 2.0).forEach {
            assertEquals(Message(R.string.training_items_current, listOf("300")), itemsMessage(ItemCount(300.0, it)))
        }
        listOf(null, ItemCount(null, 1200.0), ItemCount(Double.NaN, 1200.0)).forEach {
            assertEquals(Message(R.string.value_none), itemsMessage(it))
        }
    }

    @Test
    fun progressOfItemsNeverUsesEpoch() {
        assertEquals(ProgressRow(R.string.training_items, Message(R.string.training_items_of, listOf("300", "1,200"))), progressRow(items))
        assertEquals(0.25f, progressFraction(items)!!, 0.0001f)
        // 数え始める前は「-」. ML-Studio が返す 1 エポックの学習と同じ値 (1 / 1) は使わない
        val waiting = items.copy(itemCount = null)
        assertEquals(ProgressRow(R.string.training_items, Message(R.string.value_none)), progressRow(waiting))
        assertNull(progressFraction(waiting))
        // 終わった後と終了処理中は件数が残らないので, 欄を出さない
        listOf("finishing", "completed", "stopped", "failed").forEach {
            assertNull(it, progressRow(waiting.copy(state = it)))
            assertNull(it, progressFraction(waiting.copy(state = it)))
        }
    }

    @Test
    fun progressOfEpochsStaysTheSame() {
        // 単位を返さない古い ML-Studio と知らない単位も, エポックの欄になる
        listOf(null, "epochs", "steps").forEach { unit ->
            val job = TrainingJob(job = "j", state = "running", epoch = EpochProgress(3.0, 20.0), progressUnit = unit)
            assertEquals(ProgressRow(R.string.training_epoch, Message(R.string.training_epoch_of, listOf(3, 20))), progressRow(job))
            assertEquals(0.15f, progressFraction(job)!!, 0.0001f)
            assertEquals(ProgressRow(R.string.training_epoch, Message(R.string.value_none)), progressRow(job.copy(epoch = null, state = "completed")))
        }
    }

    @Test
    fun itemsHaveNoRemainingTime() {
        // 前に途中まで終えた分は一瞬で進み, 見積もりが大きく外れるので, 値があっても出さない
        assertNull(remainingMessage(items.copy(remainingSec = 700.0)))
        assertNull(remainingMessage(items.copy(remainingAfterJson = JsonPrimitive("epoch"))))
        assertNull(remainingMessage(items.copy(state = null)))
    }

    @Test
    fun findsNextMinuteBoundaryAcrossRunningJobs() {
        val a = TrainingJob("a", "running", elapsedSec = 100.0)
        val b = TrainingJob("b", "running", elapsedSec = 10.0)
        val done = TrainingJob("c", "completed", elapsedSec = 59.0)
        // a は 100 秒 = 1 分 40 秒. 次に 2 分 (119.5 秒) になる 19.5 秒後. b は 10 秒. 49.5 秒後. 近い方
        assertEquals(19_500L, millisUntilNextMinute(listOf(a, b, done), 0L, 0L))
        // 5 秒たてば, 14.5 秒後
        assertEquals(14_500L, millisUntilNextMinute(listOf(a, b), 0L, 5_000L))
        // 終わったジョブだけ, 経過の秒が無いジョブだけなら動かさない
        assertNull(millisUntilNextMinute(listOf(done), 0L, 0L))
        assertNull(millisUntilNextMinute(listOf(TrainingJob("d", "running")), 0L, 0L))
        // 境目の直前でも, 最低 1 秒は待つ
        assertEquals(1_000L, millisUntilNextMinute(listOf(a), 0L, 19_000L))
    }

    @Test
    fun seriesLabelKnowsOnlyTheTwoLossSeries() {
        assertEquals("学習用の loss", curveSeriesLabel(SAMPLE_SCREEN_NAMES, "train/loss"))
        assertEquals("検証用の loss", curveSeriesLabel(SAMPLE_SCREEN_NAMES, "valid/loss"))
        // 知らない名前は値のまま
        assertEquals("test/loss", curveSeriesLabel(SAMPLE_SCREEN_NAMES, "test/loss"))
        assertEquals("", curveSeriesLabel(SAMPLE_SCREEN_NAMES, ""))
        // 名前の表を返さない古い ML-Studio でも系列の値のまま
        assertEquals("train/loss", curveSeriesLabel(ScreenNames.EMPTY, "train/loss"))
    }

    @Test
    fun seriesMessageUsesGivenLabel() {
        val series = CurveSeries("train/loss", listOf(listOf(1.0, 0.9)))
        assertEquals(
            Message(R.string.curve_series_single, listOf("学習用の loss", "1", "0.900")),
            curveSeriesMessage(series, label = "学習用の loss"),
        )
    }

    @Test
    fun writesEarlyStopInThreeWays() {
        // 最良のエポックと指標があるとき
        assertEquals(
            Message(R.string.training_early_stop_best, listOf("検証用の loss", 15, 25)),
            earlyStopMessage(EarlyStop(epoch = 25, bestEpoch = 15, monitor = "valid/loss"), "検証用の loss"),
        )
        // 指標だけがあるとき
        assertEquals(
            Message(R.string.training_early_stop_monitor, listOf("acc", 25)),
            earlyStopMessage(EarlyStop(epoch = 25, monitor = "acc"), "acc"),
        )
        // 指標が無いとき. 最良のエポックがあっても, 何の最良かが言えないので使わない
        assertEquals(
            Message(R.string.training_early_stop_plain, listOf(25)),
            earlyStopMessage(EarlyStop(epoch = 25, bestEpoch = 15), null),
        )
    }

    @Test
    fun leavesModeOutOfSentence() {
        // 向きが分かっても添えない (「」と括弧が重なって読みにくいため)
        assertEquals(
            Message(R.string.training_early_stop_best, listOf("検証用の loss", 15, 25)),
            earlyStopMessage(EarlyStop(25, 15, "valid/loss", MonitorMode.Min), "検証用の loss"),
        )
        assertEquals(
            Message(R.string.training_early_stop_monitor, listOf("acc", 25)),
            earlyStopMessage(EarlyStop(25, null, "acc", MonitorMode.Max), "acc"),
        )
    }
}
