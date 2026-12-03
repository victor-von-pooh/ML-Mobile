package io.github.victor_von_pooh.mlmobile.data

/**
 * 通知する学習の警告 1 件.
 *
 * @property job ジョブの ID. 通知の tag と, タップしたときに開く曲線に使う
 * @property problemId 問題の ID. 通知をタップしたときに選ぶ問題
 * @property problemName 問題の名前. 通知の本文に表示する
 * @property warning 警告. [TrainingWarning.None] は入らない
 * @property connection 通知を表示したときの接続先の情報. 通知をタップしたとき, 今の接続先と違えば開かないために載せる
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
 * @property alerts 今回通知する警告. 一覧の順 (新しい順)
 * @property notified 判定の後に保存する「通知した警告」. ジョブの ID から警告の値への対応
 */
data class WarningDecision(
    val alerts: List<WarningAlert>,
    val notified: Map<String, String>,
)

/**
 * 動いている学習の一覧 [running] と, 前に通知した警告 [notified] から, 今回通知する警告を決める.
 *
 * - 警告が `none` のジョブは通知せず, 保存もしない. 一覧から消えたジョブも保存から削除する.
 *   そのため, 警告が消えた後にまた出れば, もう一度通知する
 * - 前に通知した警告と同じ値なら通知しない. 値が変わったときは通知する
 * - 1 回に通知するのは [limit] 件まで. 超えた分は保存しないので, 次の確認で通知する
 * - [partial] が真 (一覧の一部しか読めなかった回) のときは, 一覧に無いジョブの保存を削除しない.
 *   読めなかった分に警告が出ていても, 次の回で同じ警告をもう一度通知しないため
 *
 * @param connection 通知に載せる接続先の情報
 * @param partial 一覧が 50 件で切られた回か, 一部の問題を読めなかった回か
 */
fun decideWarnings(
    running: List<RunningJob>,
    notified: Map<String, String>,
    connection: Int? = null,
    limit: Int = MAX_WARNING_NOTIFICATIONS,
    partial: Boolean = false,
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
        // 上限を超えた分は保存せず, 次の確認で通知する
    }
    if (partial) {
        val listed = running.mapTo(hashSetOf()) { it.job.job }
        for ((job, warning) in notified) if (job !in listed) next[job] = warning
    }
    return WarningDecision(alerts, next)
}

/** 1 回に通知する警告の件数の上限. 通知が画面を埋めないため. */
const val MAX_WARNING_NOTIFICATIONS = 10
