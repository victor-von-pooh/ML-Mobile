package io.github.victor_von_pooh.mlmobile.ui.photo

import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry

/**
 * 写真の履歴の絞り込み. パッケージと種類のそれぞれで, 選んだ項目のどれかに合う履歴だけを表示する.
 * パッケージと種類の両方を選んだときは, 両方に合う履歴だけを表示する. 何も選ばなければ全ての履歴を表示する.
 * 結果のタブの絞り込み ([io.github.victor_von_pooh.mlmobile.ui.results.ResultsFilter]) と同じ決まり.
 *
 * @property bundleIds 選んだパッケージの識別子
 * @property classNames 選んだ種類の名前. 履歴の最も確からしい種類 (先頭の種類) で比べる
 */
data class PhotoHistoryFilter(
    val bundleIds: Set<String> = emptySet(),
    val classNames: Set<String> = emptySet(),
) {
    /** 何か選んでいるか. */
    val isActive: Boolean get() = bundleIds.isNotEmpty() || classNames.isNotEmpty()

    /** パッケージ [id] を選んだ状態を入れ替える (選んでいれば外し, 選んでいなければ追加する). */
    fun toggleBundle(id: String): PhotoHistoryFilter =
        copy(bundleIds = if (id in bundleIds) bundleIds - id else bundleIds + id)

    /** 種類 [name] を選んだ状態を入れ替える. */
    fun toggleClass(name: String): PhotoHistoryFilter =
        copy(classNames = if (name in classNames) classNames - name else classNames + name)

    /** [entry] が絞り込みの条件に合うか. 種類を選んでいるとき, 種類の無い履歴は合わない. */
    fun matches(entry: PhotoHistoryEntry): Boolean =
        (bundleIds.isEmpty() || entry.bundleId in bundleIds) &&
            (classNames.isEmpty() || entry.classes.firstOrNull()?.name in classNames)

    /** 選んだパッケージや種類のうち, [history] に無い項目を外した絞り込み. 履歴を消した後に, 選んだ項目が履歴に無い状態を残さないため. */
    fun pruned(history: List<PhotoHistoryEntry>): PhotoHistoryFilter {
        val bundles = history.mapTo(mutableSetOf()) { it.bundleId }
        val classes = history.mapNotNullTo(mutableSetOf()) { it.classes.firstOrNull()?.name }
        val result = PhotoHistoryFilter(bundleIds.intersect(bundles), classNames.intersect(classes))
        return if (result == this) this else result
    }
}

/** [history] のうち [filter] の条件に合う履歴を, 並びを変えずに返す. */
fun filterHistory(history: List<PhotoHistoryEntry>, filter: PhotoHistoryFilter): List<PhotoHistoryEntry> =
    if (filter.isActive) history.filter(filter::matches) else history

/**
 * 履歴の絞り込みの値と, 替えるときの呼び出しの組. 画面へは必ず 1 組で渡す (片方だけ渡して食い違わないため).
 *
 * @property filter 今の絞り込み
 * @property onChange 絞り込みを替えるとき
 */
data class PhotoHistoryFilterState(
    val filter: PhotoHistoryFilter = PhotoHistoryFilter(),
    val onChange: (PhotoHistoryFilter) -> Unit = {},
)

/** 画面の回転でも残る保存の形. 画面の中で絞り込みを持つときに使う. */
val PhotoHistoryFilterSaver: androidx.compose.runtime.saveable.Saver<PhotoHistoryFilter, Any> =
    androidx.compose.runtime.saveable.listSaver(
        save = { listOf(it.bundleIds.toList(), it.classNames.toList()) },
        restore = { PhotoHistoryFilter(it[0].toSet(), it[1].toSet()) },
    )

/** パッケージのチップの 1 つ. [name] はパッケージの名前で, 履歴に名前が無ければ null. */
data class HistoryBundleOption(val id: String, val name: String?)

/**
 * パッケージのチップに表示するパッケージ. [history] に含まれるパッケージを, 新しい履歴に現れる順に, 同じ識別子は 1 つにして並べる.
 * 名前は新しい履歴のものを使う.
 */
fun historyBundleOptions(history: List<PhotoHistoryEntry>): List<HistoryBundleOption> {
    val options = LinkedHashMap<String, HistoryBundleOption>()
    for (entry in history) {
        val name = entry.bundleName?.takeUnless { it.isBlank() }
        val known = options[entry.bundleId]
        if (known == null || (known.name == null && name != null)) {
            options[entry.bundleId] = HistoryBundleOption(entry.bundleId, name)
        }
    }
    return options.values.toList()
}

/** 種類のチップに表示する種類の名前. [history] で最も確からしい種類になったものを, 新しい履歴に現れる順に, 重ねずに並べる. */
fun historyClassOptions(history: List<PhotoHistoryEntry>): List<String> =
    history.mapNotNull { it.classes.firstOrNull()?.name }.distinct()
