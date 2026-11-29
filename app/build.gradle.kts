// アプリのモジュールの組み立ての設定.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    // コードの置き場 (R クラスの名前) とアプリの ID は同じにする
    namespace = "io.github.victor_von_pooh.mlmobile"
    // 今の安定版の Android 17 (API 37) で組み立てる. Compose の今の版は 37.1 以上を求めるので, 小さい版 (minor) まで書く
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "io.github.victor_von_pooh.mlmobile"
        // Android 10 (API 29) 以上で動かす
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // 配る版を作るときに縮める設定. 今は手元の debug の版だけを使う
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    lint {
        // 誤りが 1 つでもあれば組み立てを止める. 警告は報告に出すだけ
        abortOnError = true
        // ライブラリの新しい版の知らせは, 版を上げる作業でまとめて見る
        disable += "GradleDependency"
        disable += "NewerVersionAvailable"
        disable += "AndroidGradlePluginVersion"
    }
}

dependencies {
    // Android と Compose の土台
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    // 画面の下書き (Preview) を Android Studio で見るための道具. debug の版だけに入れる
    debugImplementation(libs.androidx.compose.ui.tooling)

    // 非同期 (コルーチンと Flow) と JSON
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // 殻のスマホ用の API との通信 (Ktor の client. 下の層は OkHttp). 殻とつなぐ PR で使い始める
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)

    // つないだ殻の宛先などを端末に覚える. 殻とつなぐ PR で使い始める
    implementation(libs.androidx.datastore.preferences)

    // 単体テスト (端末なしで JVM の上で動く)
    testImplementation(libs.junit)

    // 画面のテスト (端末かエミュレータの上で動く)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    // 画面のテストが空の Activity を立てるための manifest. debug の版だけに入れる
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
