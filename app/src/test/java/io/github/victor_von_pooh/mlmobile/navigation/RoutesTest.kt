package io.github.victor_von_pooh.mlmobile.navigation

import io.github.victor_von_pooh.mlmobile.ui.main.MainTab
import kotlinx.serialization.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 単体テストのテンプレート. 端末なしで JVM の上で動く (`./gradlew testDebugUnitTest`).
 *
 * 画面に頼らない決まり (行き先, ML-Studio の API の応答の読み方など) はここで確認する.
 */
class RoutesTest {
    @Test
    fun connectRouteHasSerializer() {
        // Navigation Compose は行き先の型の serializer から経路の名前を作る.
        // @Serializable を付け忘れると取得できずに落ちるので, 取得できて名前が型の名前になることを確認する
        val descriptor = serializer<ConnectRoute>().descriptor
        assertEquals(
            "io.github.victor_von_pooh.mlmobile.navigation.ConnectRoute",
            descriptor.serialName,
        )
    }

    @Test
    fun tabsHaveDistinctRoutes() {
        // 下のタブは 4 つで, 行き先は 1 つずつ違い, 経路の名前 (serializer の名前) も違う
        // (Navigation Compose は名前で行き先を見分けるため. NavHost に結んであるかは画面のテストで確認する)
        val routes = MainTab.entries.map { it.route }
        assertEquals(listOf(ProblemsRoute, TrainingRoute, ResultsRoute, PhotoRoute), routes)
        val names = routes.map { serializer(it::class.java).descriptor.serialName }
        assertEquals(routes.size, names.toSet().size)
    }

    @Test
    fun connectRouteOpensMainByDefault() {
        // アプリを開いたときの行き先 (引数を書かない) は, 接続できたらそのまま進む
        assertTrue(ConnectRoute().autoOpen)
        assertFalse(ConnectRoute(autoOpen = false).autoOpen)
    }
}
