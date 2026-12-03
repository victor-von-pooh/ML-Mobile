// AGP が classpath に持ち込む古い依存のうち, Dependabot が脆弱性のアラートを発行したものに, バージョンの下限を指定する.
// buildscript の中では libs が使えないので, version catalog を VersionCatalogsExtension から取得する (バージョンは libs.versions.toml にだけ書く)
buildscript {
    val catalog = project.extensions.getByType<VersionCatalogsExtension>().named("libs")
    dependencies {
        constraints {
            catalog.findBundle("build-tool-constraints").get().get().forEach {
                add("classpath", it) { because("ビルドツールが持ち込む古い依存の脆弱性を避けるため") }
            }
        }
    }
}

// 根の組み立ての設定. プラグインのバージョンをここで一度だけ決め, 使うのは app モジュールに任せる (apply false).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.roborazzi) apply false
}
