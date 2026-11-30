package io.github.victor_von_pooh.mlmobile

import android.app.Application
import android.content.Context
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.StudioApi
import io.github.victor_von_pooh.mlmobile.data.connectionDataStore
import io.ktor.client.engine.okhttp.OkHttp

/**
 * アプリ全体で 1 つずつ使う物 (通信の層と保存) をまとめる箱.
 *
 * DI のライブラリの代わりに, この箱を手で作り, 画面には引数で渡す.
 * 箱は [MLMobileApplication] が持つので, 画面の回転で Activity が作り直されても作り直されない.
 */
class AppContainer(context: Context) {
    /**
     * 殻のスマホ用の API. 下の層は OkHttp.
     *
     * Ktor の側に加えて OkHttp の側でも移れ (3xx) に付いて行かないようにする
     * (トークンを付けたまま ts.net の外へ送らないため. 片方の設定が変わっても止まるように両方で切る).
     */
    val studioApi = StudioApi(
        OkHttp.create {
            config {
                followRedirects(false)
                followSslRedirects(false)
            }
        },
    )

    /** つなぐ先 (宛先とトークン) の保存. */
    val connectionStore = ConnectionStore(context.connectionDataStore)
}

/**
 * アプリの始まりに 1 度だけ作られる物. AndroidManifest.xml の `android:name` で指す.
 *
 * Activity は画面の回転などで作り直されるが, Application はアプリの間ずっと 1 つなので,
 * 使い回す物 ([AppContainer]) をここに持たせる.
 */
class MLMobileApplication : Application() {
    // by lazy は最初に使うときに 1 度だけ作る書き方
    val container: AppContainer by lazy { AppContainer(this) }
}
