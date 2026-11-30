package io.github.victor_von_pooh.mlmobile.data

/**
 * 接続コードの交換 (`POST /pair`) で ML-Studio に伝える, このスマホの名前の整え方.
 *
 * ML-Studio は「つないでいるスマホ」の一覧にこの名前を出す. 名前は任意なので,
 * 整えた結果が空なら送らない. Android から名前を読む所は ui の層 (`DeviceNameReader`) に置き,
 * ここには Android に頼らない整え方だけを置く (単体テストで確かめられるようにするため).
 */
object DeviceName {
    /** 名前の長さの上限 (文字数). ML-Studio の一覧に収まる長さ. */
    const val MAX_LENGTH = 40

    /**
     * 端末の名前 [deviceName] があればそれを, 無ければ [manufacturer] と [model] をつないだ物を選び, 整えて返す.
     *
     * 端末の名前が空や空白だけのときも, 無いものとして製造元と機種名を使う.
     * どれも使えなければ null (名前を送らない).
     */
    fun choose(deviceName: String?, manufacturer: String?, model: String?): String? {
        tidy(deviceName)?.let { return it }
        return tidy(listOfNotNull(manufacturer, model).joinToString(" "))
    }

    /**
     * 名前を整える. 制御文字を外し, 前後の空白を取り, [MAX_LENGTH] 文字までに切る. 空になれば null.
     *
     * 切るときは Unicode の 1 文字 (コードポイント) ごとに数える. Kotlin の文字列は UTF-16 なので,
     * 絵文字などは 2 つの `Char` を使う. `Char` で切ると 1 文字の途中で切れて文字化けするため.
     */
    fun tidy(raw: String?): String? {
        if (raw == null) return null
        val cleaned = raw.filterNot { Character.isISOControl(it) }.trim()
        val points = cleaned.codePoints().toArray()
        if (points.isEmpty()) return null
        val cut = if (points.size > MAX_LENGTH) {
            String(points, 0, MAX_LENGTH).trimEnd()
        } else {
            cleaned
        }
        return cut.ifEmpty { null }
    }
}
