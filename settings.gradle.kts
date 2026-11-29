// プロジェクト全体の設定. 道具 (プラグイン) とライブラリを取りに行く先と, 含めるモジュールを決める.

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // 取りに行く先はここだけに書き, モジュールごとには書かせない
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ML-Mobile"
include(":app")
