// アプリのモジュールの組み立ての設定.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

android {
    // コードの置き場 (R クラスの名前) とアプリの ID は同じにしている
    namespace = "io.github.victor_von_pooh.mlmobile"
    // 今の安定版の Android 17 (API 37) で組み立てる. Compose の今のバージョンは 37.1 以上を求めるので, 小さいバージョン (minor) まで書く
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
        // 手元の組み立ては下の既定の値. Release の workflow はタグから決めた値を -PversionName と -PversionCode で渡す
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // 署名の鍵は環境変数で受け取る (鍵と合言葉をリポジトリに入れないため). 4 つとも無い手元と CI では署名せず,
    // assembleDebug と assembleRelease は今まで通り動く (release は署名の無い APK になる)
    val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
    val releaseSigning = if (!keystorePath.isNullOrEmpty()) {
        // パスだけあって他が無いと署名の途中で分かりにくく落ちるので, 先に分かる文で止める
        val missing = listOf("ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD")
            .filter { System.getenv(it).isNullOrEmpty() }
        check(missing.isEmpty()) { "署名の環境変数が足りません: ${missing.joinToString()}" }
        signingConfigs.create("release") {
            storeFile = file(keystorePath)
            storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ANDROID_KEY_ALIAS")
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        }
    } else {
        null
    }

    buildTypes {
        release {
            signingConfig = releaseSigning
            // 配布するビルド (Release の workflow が組み立てるビルド) を縮める設定. 今は縮めない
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

    testOptions {
        unitTests {
            // Robolectric が strings.xml や theme などのリソースを読めるようにする
            isIncludeAndroidResources = true
        }
    }

    buildFeatures {
        compose = true
    }

    lint {
        // 誤りが 1 つでもあれば組み立てを止める. 警告は報告に表示するだけ
        abortOnError = true
        // ライブラリの新しいバージョンの通知は, バージョンを上げる作業でまとめて見る
        disable += "GradleDependency"
        disable += "NewerVersionAvailable"
        disable += "AndroidGradlePluginVersion"
    }
}

// lint が持ち込む古い依存には脆弱性がある. APK には入らないが, バージョンの下限を指定して脆弱性を避ける (AGP への指定はルートの build.gradle.kts に書いた)
dependencies {
    constraints {
        libs.bundles.lint.tool.constraints.get().forEach {
            add("androidLintTool", it) { because("ビルドツールが持ち込む古い依存の脆弱性を避けるため") }
        }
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
    // 画面の幅の区分 (縦の電話は Compact, 小さなタブレットは Medium, 横向きの電話と大きなタブレットは Expanded) で並べ方を切り替える
    implementation(libs.androidx.compose.material3.adaptive)
    // 画面の下書き (Preview) を Android Studio で見るための道具. debug ビルドだけに入れる
    debugImplementation(libs.androidx.compose.ui.tooling)

    // 非同期 (コルーチンと Flow) と JSON
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // ML-Studio との通信 (Ktor の client. 下の層は OkHttp)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)

    // 端末に保存する値 (ML-Studio の宛先とトークン)
    implementation(libs.androidx.datastore.preferences)

    // 学習の終わりを決まった間隔で確認する仕事 (WorkManager)
    implementation(libs.androidx.work.runtime)

    // ホーム画面のウィジェット (Jetpack Glance)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    // カメラの映像と QR コードを読む道具
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.mlkit.vision)
    implementation(libs.mlkit.barcode.scanning)

    // CameraX (camera-video) と media3 が持ち込む古い Guava には脆弱性があるため, バージョンの下限だけを指定する (ほかの依存がより新しいバージョンを求めるときは, そちらが使われる)
    constraints {
        implementation(libs.guava) {
            because("33.7.1 以前の Guava にある脆弱性を避けるため")
        }
    }

    // 写真の向きの情報 (EXIF) を読む道具. 画像を縮める部分は Android に付いている Bitmap で足りるので足さない
    implementation(libs.androidx.exifinterface)

    // 単体テスト (端末なしで JVM の上で動く)
    testImplementation(libs.junit)
    // suspend の関数をテストの中で呼ぶ道具 (runTest) と, ネットワークの代わりに答えを返す Ktor の道具
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)

    // スクリーンショットのテスト (Robolectric の上で Compose の画面を撮影し, 保存した画像と比較する. 端末は不要)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)

    // 画面のテスト (端末かエミュレータの上で動く)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    // 通知のテストで, ML-Studio の代わりに答えを返す
    androidTestImplementation(libs.ktor.client.mock)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    // ウィジェットの中身 (文, ボタン, タップしたときの動き) を確認する
    androidTestImplementation(libs.androidx.glance.appwidget.testing)
    // 行き先の履歴を確認する navController (TestNavHostController)
    androidTestImplementation(libs.androidx.navigation.testing)
    // 画面のテストが空の Activity を立てるための manifest. debug ビルドだけに入れる
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// 保存したスクリーンショットを単体テストの入力にする
// (画像だけを書き換えたときも, 前の結果を使い回さず比較し直すため)
tasks.withType<Test>().configureEach {
    inputs.dir("src/test/screenshots")
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
}
