package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import io.github.victor_von_pooh.mlmobile.R

/**
 * 選択中のチップに表示するチェックアイコン. 背景色の差だけでは選択中かどうか分かりにくいので, アイコンでも示す.
 * 選択状態は `selected` として TalkBack が伝えるので, contentDescription は付けない.
 * 写真の履歴のチップでは先頭 (`leadingIcon`) に, 結果の判定のチップでは末尾 (`trailingIcon`) に置く.
 */
@Composable
internal fun SelectedChipIcon() {
    Icon(
        painter = painterResource(R.drawable.ic_check),
        contentDescription = null,
        modifier = Modifier.size(FilterChipDefaults.IconSize).testTag(SELECTED_CHIP_ICON_TAG),
    )
}

/** テストでアイコンを探すための testTag. */
internal const val SELECTED_CHIP_ICON_TAG = "selectedChipIcon"
