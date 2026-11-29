package io.github.victor_von_pooh.mlmobile.navigation

import kotlinx.serialization.Serializable

// 画面の行き先の一覧. Navigation Compose は行き先を型で表し, kotlinx.serialization で引数を受け渡す.
// 画面を足すときは, ここに行き先を足し, MLMobileNavHost に画面を結ぶ.

/** 殻とつなぐ画面. アプリを開いて最初に出る. */
@Serializable
data object ConnectRoute

/** アプリを開いて最初に出る行き先. */
val StartRoute: Any = ConnectRoute
