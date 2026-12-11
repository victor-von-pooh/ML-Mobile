package io.github.victor_von_pooh.mlmobile

import android.Manifest
import android.os.Build
import androidx.test.rule.GrantPermissionRule
import org.junit.rules.RuleChain
import org.junit.rules.TestRule

/**
 * 通知を許可しておく rule. 通知そのものを表示して確認するテスト (学習の終わりと警告の通知, 本物の ML-Studio との確認) で使う.
 * 画面の表示だけを確認するテストでは使わない (未許可でも, 案内は動いている学習の下に出るだけで, 画面の上を押し下げないため).
 *
 * POST_NOTIFICATIONS が実行時の権限なのは API 33 以降だけなので, その時だけ許可する
 * (それより前の API で GrantPermissionRule.grant に渡すと, システムが知らない権限として例外になりテストが失敗する可能性がある.
 * 実装を読んだ推測で, API 32 以下の端末では確認していない).
 * compose の rule と組み合わせるテストでは, compose の rule より先に動かすため `@get:Rule(order = 0)` で使い, compose の rule を order = 1 にする.
 */
fun notificationPermissionRule(): TestRule =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        RuleChain.emptyRuleChain()
    }
