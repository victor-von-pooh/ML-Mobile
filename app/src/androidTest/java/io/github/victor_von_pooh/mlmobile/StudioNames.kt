package io.github.victor_von_pooh.mlmobile

// テストの見本のデータに入れる, ML-Studio が返す名前 (スマホ用の API の state_name と kind_name).
// アプリは名前の写しを持たないので, 見本のデータに ML-Studio と同じ名前を入れて, 画面に出る名前を確認する.

/** ジョブの状態の名前 (ML-Studio の JOB_STATE_NAMES と同じ). */
private val STATE_NAMES = mapOf(
    "running" to "実行中",
    "finishing" to "終了処理中",
    "completed" to "完了",
    "stopped" to "中断",
    "failed" to "失敗",
    "unknown" to "未完了",
)

/** 推論パッケージの種類の名前 (ML-Studio の kind_name が返す名前と同じ). */
private val KIND_NAMES = mapOf(
    "table" to "表",
    "image" to "画像",
    "ready" to "既製のモデル",
    "anomaly" to "異常の検知",
    "uplift" to "効果を見積もる (uplift)",
)

/** 状態 [state] に ML-Studio が付ける名前. 表に無い状態は「未完了」, 状態が無ければ null. */
fun stateNameOf(state: String?): String? = state?.let { STATE_NAMES[it] ?: "未完了" }

/** 種類 [kind] に ML-Studio が付ける名前. 種類が無いか表に無ければ「不明」. */
fun kindNameOf(kind: String?): String = kind?.let { KIND_NAMES[it] } ?: "不明"
