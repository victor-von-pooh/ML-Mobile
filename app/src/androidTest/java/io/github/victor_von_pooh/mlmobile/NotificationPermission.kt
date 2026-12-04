package io.github.victor_von_pooh.mlmobile

import android.Manifest
import android.os.Build
import androidx.test.rule.GrantPermissionRule
import org.junit.rules.RuleChain
import org.junit.rules.TestRule

/**
 * 通知を許可しておく rule. 通知が未許可だと学習のタブの先頭に権限の案内が出て, 確認したい表示が画面の外に押し出されることがある.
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
