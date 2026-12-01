package io.github.victor_von_pooh.mlmobile.testing

import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.SnapshotSlot

/**
 * 保存場所を使わない偽の控えの出し入れ口. 控えた物を 1 つだけ覚える.
 *
 * @param saved 最初から入っている控え. 無ければ null
 */
class FakeSnapshotSlot<T>(var saved: Snapshot<T>? = null) : SnapshotSlot<T> {
    /** 控えを読まれた回数. */
    var restores = 0

    override suspend fun save(value: T) {
        saved = Snapshot(value, "2026-12-01T10:00:00+09:00")
    }

    override suspend fun restore(): Snapshot<T>? {
        restores++
        return saved
    }
}
