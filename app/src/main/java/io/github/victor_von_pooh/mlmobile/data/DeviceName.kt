package io.github.victor_von_pooh.mlmobile.data

/**
 * 接続コードの交換 (`POST /pair`) で ML-Studio に伝える, このスマホの名前の整え方.
 *
 * ML-Studio は「つないでいるスマホ」の一覧にこの名前を表示する. 名前は任意なので,
 * 整えた結果が空なら送らない. Android から名前を読む所は ui の層 (`DeviceNameReader`) に置き,
 * ここには Android に頼らない整え方だけを置く (単体テストで確認できるようにするため).
 */
object DeviceName {
    /** 名前の長さの上限 (文字数). ML-Studio の一覧に収まる長さ. */
    const val MAX_LENGTH = 40

    /**
     * 端末の名前 [deviceName] があればそれを, 無ければ [manufacturer] と [model] を連結したものを選び, 整えて返す.
     *
     * 端末の名前が空や空白だけのときも, 無いものとして製造元と機種名を使う.
     * どれも使えなければ null (名前を送らない).
     */
    fun choose(deviceName: String?, manufacturer: String?, model: String?): String? {
        // 端末の名前があれば (整えて残れば) それを返し, 無ければ次の製造元と機種名へ進む
        tidy(deviceName)?.let { return it }
        return tidy(listOfNotNull(manufacturer, model).joinToString(" "))
    }

    /**
     * 名前を整える. 表示できない文字を外し, 前後の空白を取り, [MAX_LENGTH] 文字までに切る. 空になれば null.
     *
     * 外す文字は, ML-Studio の名前の整え方 (Python の `str.isprintable` が偽の文字) と同じ分類にそろえる:
     * 制御文字, 書式文字, 単独のサロゲート, 私用領域, 未割り当て, 行と段落の区切り, 半角空白以外の空白.
     * 同じ名前なら ML-Studio でもう一度整えても変わらないようにするため.
     *
     * 切るときは Unicode の 1 文字 (コードポイント) ごとに数える. Kotlin の文字列は UTF-16 なので,
     * 絵文字などは 2 つの `Char` を使う. `Char` で切ると 1 文字の途中で切れて文字化けするため.
     */
    fun tidy(raw: String?): String? {
        if (raw == null) return null
        // 1 文字 (コードポイント) ごとに調べ, 残すものだけを集める
        val kept = raw.codePoints().toArray().filter { isPrintable(it) }
        val cleaned = String(kept.toIntArray(), 0, kept.size).trim()
        val points = cleaned.codePoints().toArray()
        if (points.isEmpty()) return null
        val cut = if (points.size > MAX_LENGTH) {
            String(points, 0, MAX_LENGTH).trimEnd()
        } else {
            cleaned
        }
        return cut.ifEmpty { null }
    }

    /** 名前に残してよい文字か. 半角空白は残し, 他の空白の仲間 (全角空白など) は外す. */
    private fun isPrintable(codePoint: Int): Boolean {
        if (codePoint == ' '.code) return true
        return when (Character.getType(codePoint).toByte()) {
            Character.CONTROL,
            Character.FORMAT,
            Character.SURROGATE,
            Character.PRIVATE_USE,
            Character.UNASSIGNED,
            Character.LINE_SEPARATOR,
            Character.PARAGRAPH_SEPARATOR,
            Character.SPACE_SEPARATOR,
            -> false
            else -> true
        }
    }
}
