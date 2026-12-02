package io.github.victor_von_pooh.mlmobile.data

import kotlin.math.roundToInt

// 写真を送る前に縮小する決まりのうち, Android の部品 (Bitmap など) を使わない計算の部分.
// 計算だけを分けておくと JVM の単体テストで確認できる (Bitmap を使う部分は PhotoReader.kt).

/** 送る写真の上限の決まり. ML-Studio の決まり (docs/DESIGN.md の「写真」) と合わせる. */
object PhotoLimits {
    /**
     * 送る JPEG の大きさの上限 (バイト). ML-Studio は体の全体が 10 MiB (10,485,760 バイト) を超えると断る.
     * multipart の枠の分と余裕を見て, 10 MB (10,000,000 バイト) までにする.
     */
    const val MAX_BYTES = 10_000_000

    /** 画素数の上限. ML-Studio は 4000 万画素を超えると断る. 縮小した後はこれよりずっと小さい. */
    const val MAX_PIXELS = 40_000_000L
}

/**
 * 縮小を 1 回試すときの設定. 長い辺を [maxSide] 画素までにして, JPEG の画質 [quality] (0 から 100) で書く.
 *
 * @property maxSide 長い辺の上限 (画素)
 * @property quality JPEG の画質
 */
data class ShrinkAttempt(val maxSide: Int, val quality: Int)

/**
 * 縮小を試す設定の並び. 先に試すものほど細かい. 最初の試し (長い辺 2048 画素, 画質 90) で 10 MB に収まるのが普通で,
 * 収まらなければ画質を下げ, それでも収まらなければ長い辺を半分にして続ける.
 *
 * 長い辺の最大の 2048 画素は, 分類のモデルが入力を数百画素に縮小して読むため, これ以上の細かさが推論に効かないことと,
 * 画素数の上限 (4000 万) に余裕を持って収まること (2048 の 2 乗でも約 420 万) から決めた.
 */
val shrinkAttempts: List<ShrinkAttempt> =
    listOf(2048, 1024, 512).flatMap { side -> listOf(90, 70).map { ShrinkAttempt(side, it) } }

/** 画素の大きさ. */
data class PixelSize(val width: Int, val height: Int) {
    /** 画素数. 掛け算が Int の範囲を超えないように Long で返す. */
    val pixels: Long get() = width.toLong() * height
}

/**
 * 大きさ ([width], [height]) の画像を, 長い辺が [maxSide] 以下に収まるように縮小した大きさ. 縦横の比は保ち,
 * 小さい画像は大きくしない. 辺は 1 画素より小さくならない.
 */
fun fitSize(width: Int, height: Int, maxSide: Int): PixelSize {
    val longSide = maxOf(width, height)
    if (longSide <= maxSide) return PixelSize(width, height)
    val scale = maxSide.toDouble() / longSide
    return PixelSize(
        width = maxOf(1, (width * scale).roundToInt()),
        height = maxOf(1, (height * scale).roundToInt()),
    )
}

/**
 * 画像を読むときの縮小率 (`BitmapFactory.Options.inSampleSize`). 2 のべきで, 読んだ後の長い辺が [maxSide] 以上に
 * 残る最大の値. 大きな写真 (5000 万画素など) を全部の細かさで読むと記憶を食い潰すので, 読む時点で粗くする.
 * この後の細かい縮小は [fitSize] で行うので, ここでは目標より小さくしない (荒すぎて画質を落とさないため).
 */
fun sampleSizeFor(width: Int, height: Int, maxSide: Int): Int {
    val longSide = maxOf(width, height)
    var sample = 1
    while (longSide / (sample * 2) >= maxSide) sample *= 2
    return sample
}

/**
 * 写真の向きの直し方. 先に左右を反転し (する場合だけ), 次に時計回りに [rotation] 度回す.
 *
 * @property rotation 時計回りに回す角度 (0, 90, 180, 270)
 * @property flipHorizontal 先に左右を反転するか
 */
data class OrientationFix(val rotation: Int, val flipHorizontal: Boolean) {
    /** 直した後の大きさ. 90 度と 270 度は縦横が入れ替わる. */
    fun applyTo(size: PixelSize): PixelSize =
        if (rotation == 90 || rotation == 270) PixelSize(size.height, size.width) else size
}

/**
 * EXIF の向きの値 [orientation] から, 直し方を求める.
 *
 * カメラは写真の画素を端末の向きに関わらず同じ並びで書き, 向きを EXIF (写真の付属の情報) の値 1 から 8 に残す.
 * 向きを直さずに送ると, 縦に撮った写真が横倒しのまま推論に渡る. 1 と未知の値は直さない.
 */
fun orientationFix(orientation: Int): OrientationFix =
    when (orientation) {
        2 -> OrientationFix(0, true)
        3 -> OrientationFix(180, false)
        4 -> OrientationFix(180, true)
        5 -> OrientationFix(270, true)
        6 -> OrientationFix(90, false)
        7 -> OrientationFix(90, true)
        8 -> OrientationFix(270, false)
        else -> OrientationFix(0, false)
    }
