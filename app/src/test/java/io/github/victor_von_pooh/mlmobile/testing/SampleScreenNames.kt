package io.github.victor_von_pooh.mlmobile.testing

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import io.github.victor_von_pooh.mlmobile.ui.common.LocalScreenNames
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.data.ScreenNames

/**
 * ML-Studio の `GET /names` が返す名前の表の見本 (ML-Studio の名前の表と同じ名前).
 * アプリは名前の写しを持たないので, テストはこの表を渡して, 画面に出る名前を確認する.
 */
val SAMPLE_SCREEN_NAMES = ScreenNames(
    mapOf(
        ScreenNames.STAGES to mapOf(
            "problem" to "問題の設定",
            "data" to "データの分析",
            "model" to "モデルの作成・選定",
            "train" to "学習・評価",
            "infer" to "推論",
        ),
        ScreenNames.STATES to mapOf(
            "skip" to "不要",
            "blocked" to "前提が不足",
            "running" to "実行中",
            "stale" to "古い",
            "partial" to "途中",
            "done" to "済み",
            "none" to "未着手",
        ),
        ScreenNames.LEVELS to mapOf(
            "good" to "上回る",
            "unclear" to "差がはっきりしない",
            "bad" to "下回る",
            "unknown" to "判定できない",
        ),
        ScreenNames.LEVEL_BADGES to mapOf(
            "good" to "良い",
            "unclear" to "注意",
            "bad" to "失敗",
            "unknown" to "判定できない",
        ),
        // 判定のキーで引く前の表 (v1 の前からある表. 色で引く表を返さない古い ML-Studio はこれだけを返す)
        ScreenNames.VERDICTS to mapOf(
            "reliable" to "この結果: 良い",
            "unknown" to "この結果: 注意",
            "unreliable" to "この結果: 失敗",
        ),
        ScreenNames.VERDICT_HEADS to mapOf(
            "reliable" to "当てになる",
            "unreliable" to "当てにならない",
            "unknown" to "確認できない",
        ),
        ScreenNames.REASON_HEADINGS to mapOf(
            "reliable" to "当てにできる理由",
            "unknown" to "なぜ確認できないか",
            "unreliable" to "なぜ当てにできないか",
            "unclear" to "差がはっきりしない理由",
        ),
        // 判定の色で引く表
        ScreenNames.LEVEL_VERDICTS to mapOf(
            "good" to "この結果: 良い",
            "unclear" to "この結果: 注意",
            "bad" to "この結果: 失敗",
            "unknown" to "この結果: 判定できない",
        ),
        ScreenNames.LEVEL_VERDICT_HEADS to mapOf(
            "good" to "当てになる",
            "unclear" to "差がはっきりしない",
            "bad" to "当てにならない",
        ),
        ScreenNames.LEVEL_REASON_HEADINGS to mapOf(
            "good" to "当てにできる理由",
            "unclear" to "差がはっきりしない理由",
            "bad" to "なぜ当てにできないか",
            "unknown" to "なぜ判定できないか",
        ),
        ScreenNames.WARNINGS to mapOf(
            "loss_not_finite" to "loss が NaN か無限大になりました。",
            "loss_stalled" to "loss が下がっていません。",
        ),
        ScreenNames.SERIES to mapOf(
            "train" to "学習用の loss",
            "valid" to "検証用の loss",
        ),
    ),
)

/**
 * アプリのテーマ ([MLMobileTheme]) に, 名前の表の見本 ([SAMPLE_SCREEN_NAMES]) を渡したもの. 画面のテストが使う.
 * アプリでは名前の表を ML-Studio から受け取って画面の根元 (MLMobileNavHost) が渡すので, 画面を単独で描くテストはここで渡す.
 */
@Composable
fun NamedTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MLMobileTheme(darkTheme = darkTheme) {
        CompositionLocalProvider(LocalScreenNames provides SAMPLE_SCREEN_NAMES, content = content)
    }
}
