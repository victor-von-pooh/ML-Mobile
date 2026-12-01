package io.github.victor_von_pooh.mlmobile.data

/**
 * 知らせる学習の警告 1 件.
 *
 * @property job ジョブの識別子. 通知の印と, 押したときに開く曲線に使う
 * @property problemId 問題の識別子. 通知を押したときに選ぶ問題
 * @property problemName 問題の名前. 通知の本文に出す
 * @property warning 警告. [TrainingWarning.None] は入らない
 * @property connection 知らせたときのつなぐ先の印. 通知を押したとき, 今のつなぐ先と違えば開かないために載せる
 */
data class WarningAlert(
    val job: String,
    val problemId: String,
    val problemName: String,
    val warning: TrainingWarning,
    val connection: Int? = null,
)

/**
 * 警告の判定の結果.
 *
 * @property alerts 今回知らせる警告. 一覧の順 (新しい順)
 * @property notified 判定の後に覚える「知らせた警告」. ジョブの識別子から警告の値への対応
 */
data class WarningDecision(
    val alerts: List<WarningAlert>,
    val notified: Map<String, String>,
)

/**
 * 動いている学習の一覧 [running] と, 前に知らせた警告 [notified] から, 今回知らせる警告を決める.
 *
 * - 警告が `none` のジョブは知らせず, 覚えもしない. 一覧から消えたジョブも忘れる.
 *   そのため, 警告が消えた後にまた出れば, もう一度知らせる
 * - 前に知らせた警告と同じ値なら知らせない. 値が変わったときは知らせる
 * - 1 回に知らせるのは [limit] 件まで. 超えた分は覚えないので, 次の確認で知らせる
 *
 * @param connection 通知に載せるつなぐ先の印
 */
fun decideWarnings(
    running: List<RunningJob>,
    notified: Map<String, String>,
    connection: Int? = null,
    limit: Int = MAX_WARNING_NOTIFICATIONS,
): WarningDecision {
    val alerts = mutableListOf<WarningAlert>()
    val next = linkedMapOf<String, String>()
    for (item in running) {
        val warning = item.job.trainingWarning
        if (warning == TrainingWarning.None || item.job.job in next) continue
        val already = notified[item.job.job] == warning.value
        if (already) {
            next[item.job.job] = warning.value
        } else if (alerts.size < limit) {
            alerts += WarningAlert(item.job.job, item.problem, item.problemName, warning, connection)
            next[item.job.job] = warning.value
        }
        // 上限を超えた分は覚えず, 次の確認で知らせる
    }
    return WarningDecision(alerts, next)
}

/** 1 回に知らせる警告の件数の上限. 通知が画面を埋めないため. */
const val MAX_WARNING_NOTIFICATIONS = 10
