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
 * (それより前の API で GrantPermissionRule.grant に渡すと, システムが知らない権限として落ちる可能性がある).
 * compose の rule より先に動かすため, `@get:Rule(order = 0)` で使う.
 */
fun notificationPermissionRule(): TestRule =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        RuleChain.emptyRuleChain()
    }
