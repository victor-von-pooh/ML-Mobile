// 根の組み立ての設定. プラグインの版をここで一度だけ決め, 使うのは app モジュールに任せる (apply false).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.roborazzi) apply false
}
