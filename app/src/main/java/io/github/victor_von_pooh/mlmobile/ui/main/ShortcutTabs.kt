package io.github.victor_von_pooh.mlmobile.ui.main

import io.github.victor_von_pooh.mlmobile.shortcut.ShortcutTarget

/** ショートカットの行き先に対応する下のタブ. */
internal fun ShortcutTarget.toTab(): MainTab = when (this) {
    ShortcutTarget.Training -> MainTab.Training
    ShortcutTarget.Photo -> MainTab.Photo
}
