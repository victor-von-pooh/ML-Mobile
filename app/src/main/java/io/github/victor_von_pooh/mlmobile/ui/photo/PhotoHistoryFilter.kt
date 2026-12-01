package io.github.victor_von_pooh.mlmobile.ui.photo

import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry

/**
 * 写真の履歴の絞り込み. 一式と種類のそれぞれで, 選んだ物のどれかに当たる履歴だけを出す.
 * 一式と種類の両方を選んだときは, 両方に当たる履歴だけを出す. 何も選ばなければ全ての履歴を出す.
 * 結果のタブの絞り込み ([io.github.victor_von_pooh.mlmobile.ui.results.ResultsFilter]) と同じ決まり.
 *
 * @property bundleIds 選んだ一式の識別子
 * @property classNames 選んだ種類の名前. 履歴の最も確からしい種類 (先頭の種類) で比べる
 */
data class PhotoHistoryFilter(
    val bundleIds: Set<String> = emptySet(),
    val classNames: Set<String> = emptySet(),
) {
    /** 何か選んでいるか. */
    val isActive: Boolean get() = bundleIds.isNotEmpty() || classNames.isNotEmpty()

    /** 一式 [id] の選びを入れ替える (選んでいれば外し, 選んでいなければ足す). */
    fun toggleBundle(id: String): PhotoHistoryFilter =
        copy(bundleIds = if (id in bundleIds) bundleIds - id else bundleIds + id)

    /** 種類 [name] の選びを入れ替える. */
    fun toggleClass(name: String): PhotoHistoryFilter =
        copy(classNames = if (name in classNames) classNames - name else classNames + name)

    /** [entry] が絞り込みに当たるか. 種類を選んでいるとき, 種類の無い履歴は当たらない. */
    fun matches(entry: PhotoHistoryEntry): Boolean =
        (bundleIds.isEmpty() || entry.bundleId in bundleIds) &&
            (classNames.isEmpty() || entry.classes.firstOrNull()?.name in classNames)

    /** 選びのうち, [history] に無い一式と種類を外した絞り込み. 履歴を消した後に, 選んだだけで当たる物が無い状態を残さないため. */
    fun pruned(history: List<PhotoHistoryEntry>): PhotoHistoryFilter {
        val bundles = history.mapTo(mutableSetOf()) { it.bundleId }
        val classes = history.mapNotNullTo(mutableSetOf()) { it.classes.firstOrNull()?.name }
        val result = PhotoHistoryFilter(bundleIds.intersect(bundles), classNames.intersect(classes))
        return if (result == this) this else result
    }
}

/** [history] のうち [filter] に当たる履歴を, 並びを変えずに返す. */
fun filterHistory(history: List<PhotoHistoryEntry>, filter: PhotoHistoryFilter): List<PhotoHistoryEntry> =
    if (filter.isActive) history.filter(filter::matches) else history

/** 一式のチップの 1 つ. [name] は一式の名前で, 履歴に名前が無ければ null. */
data class HistoryBundleOption(val id: String, val name: String?)

/**
 * 一式のチップに出す一式. [history] に出てくる一式を, 新しい履歴に出る順に, 同じ識別子は 1 つにして並べる.
 * 名前は新しい履歴の物を使う.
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

/** 種類のチップに出す種類の名前. [history] で最も確からしい種類になった物を, 新しい履歴に出る順に, 重ねずに並べる. */
fun historyClassOptions(history: List<PhotoHistoryEntry>): List<String> =
    history.mapNotNull { it.classes.firstOrNull()?.name }.distinct()
