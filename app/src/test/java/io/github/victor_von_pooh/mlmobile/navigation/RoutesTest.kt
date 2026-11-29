package io.github.victor_von_pooh.mlmobile.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 単体テストの雛形. 端末なしで JVM の上で動く (`./gradlew testDebugUnitTest`).
 *
 * 画面に頼らない決まり (行き先, 殻の API の答えの読み方など) はここで確かめる.
 */
class RoutesTest {
    @Test
    fun startRouteIsConnect() {
        // アプリを開いて最初に出るのは殻とつなぐ画面
        assertEquals(ConnectRoute, StartRoute)
    }
}
