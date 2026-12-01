package io.github.victor_von_pooh.mlmobile.navigation

import kotlinx.serialization.Serializable

// 画面の行き先の一覧. Navigation Compose は行き先を型で表し, kotlinx.serialization で引数を受け渡す.
// 画面を足すときは, ここに行き先を足し, MLMobileNavHost (つながった後のタブなら MainScreen) に画面を結ぶ.
//
// 行き先は 2 段に分ける.
// - 外の行き先: ML-Studio との接続 (ConnectRoute), つながった後の画面 (MainRoute), 設定 (SettingsRoute) の 3 つ
// - 中の行き先: つながった後の画面の下のタブ (ProblemsRoute など 4 つ)

/**
 * ML-Studio との接続の画面. アプリを開いて最初に出る.
 *
 * `data class` の行き先は引数を持てる. 引数は行き先の型の項目として受け渡すので, 名前と型を
 * コンパイラが確かめる (文字の経路に `?autoOpen=true` と手で書くと, 書き違いに気付けないため).
 *
 * @property autoOpen 覚えたつなぐ先で ML-Studio につながったら, そのままつながった後の画面へ進むか.
 *   アプリを開いたときは真. つながった後の画面から戻ってきたときは偽 (つなぐ先を見直しに来たので, すぐ戻さない)
 * @property scan 開いてすぐ QR コードを読み始めるか. 設定の「新しい ML-Studio を足す」から来たときは真
 */
@Serializable
data class ConnectRoute(val autoOpen: Boolean = true, val scan: Boolean = false)

/** つながった後の画面 (下のタブを持つ). */
@Serializable
data object MainRoute

/** 設定の画面. つながった後の画面の上の帯の歯車から開く. */
@Serializable
data object SettingsRoute

/**
 * 下のタブの行き先の仲間. タブの決まり (ui/main/MainScreen.kt の MainTab) は行き先をこの型で持つ
 * (タブに外の行き先や別の型を書き違えたら, コンパイラが止めるようにするため).
 */
sealed interface TabRoute

/** 下のタブ「問題」: 問題の一覧と進み. */
@Serializable
data object ProblemsRoute : TabRoute

/** 下のタブ「学習」: 学習の進み具合 (「学習」は ML-Studio の段階「学習・評価」の短い名前). */
@Serializable
data object TrainingRoute : TabRoute

/** 下のタブ「結果」: 結果の要約. */
@Serializable
data object ResultsRoute : TabRoute

/** 下のタブ「写真」: 写真で推論. */
@Serializable
data object PhotoRoute : TabRoute

/**
 * 結果 1 件の詳細の画面. 結果のタブの上に重ねて出し, 「戻る」で一覧に戻る (一覧の位置を保つため, 一覧を捨てずに履歴に残す).
 * 下のタブの一つではないので [TabRoute] ではない. 下の帯では「結果」のタブの内として扱う.
 *
 * @property id 結果の識別子
 * @property problemId 結果の問題の識別子. 開いた後に問題が替わっていたら (タブの様子を戻したときなど), 古い問題の詳細を出さず一覧へ戻す
 */
@Serializable
data class ResultDetailRoute(val id: String, val problemId: String)
