package io.github.victor_von_pooh.mlmobile.testing

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences

/**
 * 書き込みの前後に処理を差し込める DataStore. 書き込みの直後に呼び元を取り消す, 書き込みを失敗させる,
 * といった場面を単体テストで作るために使う.
 */
class HookedDataStore(private val inner: DataStore<Preferences> = MemoryDataStore()) : DataStore<Preferences> {
    /** 書き込みが済んだ直後に呼ぶ. */
    var afterUpdate: () -> Unit = {}

    /** 空でなければ, 書き込みの代わりにこの失敗を投げる. */
    var failure: Throwable? = null

    override val data = inner.data

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        failure?.let { throw it }
        val result = inner.updateData(transform)
        afterUpdate()
        return result
    }
}
