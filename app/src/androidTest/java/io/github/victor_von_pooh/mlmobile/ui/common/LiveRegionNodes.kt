package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/**
 * [SemanticsNode] とその子孫の全ての要素が読み上げる文. 空の文は除く.
 * contentDescription がある要素は, TalkBack が text でなくそちらを読み上げる. そのため text は集めない.
 */
internal fun SemanticsNode.spokenTexts(): List<String> {
    val description = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    val own = description.ifEmpty { config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
    return (own + children.flatMap { it.spokenTexts() }).filter { it.isNotBlank() }
}

/**
 * liveRegion が付いた要素ごとに, 変わったときに読み上げられる文を集める.
 * 文が空の要素は含めない. 「読み上げない」は, この一覧に文が含まれないことで確認する.
 */
internal fun ComposeContentTestRule.liveRegionAnnouncements(): List<String> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        .fetchSemanticsNodes()
        .map { it.spokenTexts().joinToString(" ") }
        .filter { it.isNotBlank() }

/** 自分または親のどれかに liveRegion が付いている. 変わったときに読み上げられる要素かを確認するための条件. */
internal val hasLiveRegionSelfOrAncestor: SemanticsMatcher =
    SemanticsMatcher("自分または親のどれかに liveRegion が付いている") { node ->
        generateSequence(node) { it.parent }.any { it.config.contains(SemanticsProperties.LiveRegion) }
    }
