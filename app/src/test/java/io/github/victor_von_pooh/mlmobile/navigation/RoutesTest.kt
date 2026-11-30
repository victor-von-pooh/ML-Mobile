package io.github.victor_von_pooh.mlmobile.navigation

import kotlinx.serialization.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 単体テストの雛形. 端末なしで JVM の上で動く (`./gradlew testDebugUnitTest`).
 *
 * 画面に頼らない決まり (行き先, 殻の API の答えの読み方など) はここで確かめる.
 */
class RoutesTest {
    @Test
    fun connectRouteHasSerializer() {
        // Navigation Compose は行き先の型の serializer から経路の名前を作る.
        // @Serializable を付け忘れると引けずに落ちるので, 引けて名前が型の名前になることを確かめる
        val descriptor = serializer<ConnectRoute>().descriptor
        assertEquals(
            "io.github.victor_von_pooh.mlmobile.navigation.ConnectRoute",
            descriptor.serialName,
        )
    }

    @Test
    fun allRoutesHaveSerializers() {
        // 外の行き先と, 下のタブの行き先. 型の名前は 1 つずつ違う (Navigation Compose は名前で行き先を見分けるため)
        val names = listOf(
            serializer<ConnectRoute>(),
            serializer<MainRoute>(),
            serializer<ProblemsRoute>(),
            serializer<TrainingRoute>(),
            serializer<ResultsRoute>(),
            serializer<PhotoRoute>(),
        ).map { it.descriptor.serialName }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun connectRouteOpensMainByDefault() {
        // アプリを開いたときの行き先 (引数を書かない) は, つながったらそのまま進む
        assertTrue(ConnectRoute().autoOpen)
        assertFalse(ConnectRoute(autoOpen = false).autoOpen)
    }
}
