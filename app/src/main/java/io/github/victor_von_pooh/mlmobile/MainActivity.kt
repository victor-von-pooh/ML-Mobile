package io.github.victor_von_pooh.mlmobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.victor_von_pooh.mlmobile.navigation.MLMobileNavHost
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/**
 * アプリの唯一の Activity.
 *
 * 画面の移り変わりは Compose の中 (MLMobileNavHost) で行うので, Activity は 1 つだけ置く.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 画面の端 (上の時刻の帯と下の操作の帯の裏) まで描く. 中身は Scaffold が帯を避けて置く
        enableEdgeToEdge()
        // アプリ全体で 1 つずつ使う物 (MLMobileApplication が持つ)
        val container = (application as MLMobileApplication).container
        setContent {
            MLMobileTheme {
                MLMobileNavHost(container = container)
            }
        }
    }
}
