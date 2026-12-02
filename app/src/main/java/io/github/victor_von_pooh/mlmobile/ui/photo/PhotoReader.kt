package io.github.victor_von_pooh.mlmobile.ui.photo

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import io.github.victor_von_pooh.mlmobile.data.OrientationFix
import io.github.victor_von_pooh.mlmobile.data.PhotoLimits
import io.github.victor_von_pooh.mlmobile.data.PixelSize
import io.github.victor_von_pooh.mlmobile.data.ShrinkAttempt
import io.github.victor_von_pooh.mlmobile.data.fitSize
import io.github.victor_von_pooh.mlmobile.data.orientationFix
import io.github.victor_von_pooh.mlmobile.data.sampleSizeFor
import io.github.victor_von_pooh.mlmobile.data.shrinkAttempts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** 写真を送れる形にできなかった理由. */
enum class PrepareFailure {
    /** 開けないか, 画像として読めない. */
    Unreadable,

    /** 一番小さく縮小しても [PhotoLimits.MAX_BYTES] に収まらない. */
    TooLarge,

    /** 写真を撮るカメラのアプリが端末に無い. */
    NoCamera,
}

/** 写真を送れる形にした結果. できたら JPEG の中身を持つ [Ready], できなければ理由付きの [Failed]. */
sealed interface PrepareResult {
    /** [jpeg] は縮小して向きを直した JPEG の中身. */
    class Ready(val jpeg: ByteArray) : PrepareResult

    data class Failed(val failure: PrepareFailure) : PrepareResult
}

/**
 * 端末の写真 (カメラで撮ったものやギャラリーで選んだもの) を, ML-Studio に送れる形にする.
 *
 * - 向き (EXIF) を直す. カメラの写真は画素が横向きのまま向きのタグだけが付くことが多い
 * - 長い辺を縮小し ([shrinkAttempts]), 画素数の上限と 10 MB に収まる JPEG にする
 * - 位置などの付属の情報 (EXIF) は出力しない (撮った場所を ML-Studio に渡さないため)
 *
 * 画像の縮小は Android に付いている `Bitmap` と `BitmapFactory` で足りるので, 画像のライブラリは追加しない.
 * 計算の部分は PhotoPlan.kt にあり, 単体テストで確認する. ここは `Bitmap` を使うので, 端末の上でだけ動く.
 */
object PhotoReader {
    /**
     * [uri] の写真を読み, 縮小した JPEG にする. 重い処理なので, 呼んだ側のスレッドを止めないよう
     * `withContext(Dispatchers.IO)` で入出力用のスレッドに移して動かす.
     *
     * @param resolver 画面の外の写真 (`content://` や `file://`) を開く Android の API
     */
    suspend fun prepare(resolver: ContentResolver, uri: Uri): PrepareResult =
        withContext(Dispatchers.IO) {
            try {
                prepareBlocking(resolver, uri)
            } catch (_: IOException) {
                PrepareResult.Failed(PrepareFailure.Unreadable)
            } catch (_: SecurityException) {
                // 写真を読む権限が切れた
                PrepareResult.Failed(PrepareFailure.Unreadable)
            } catch (_: OutOfMemoryError) {
                // 想定外に大きな写真でメモリが足りない. アプリをクラッシュさせず別の写真を選んでもらう
                PrepareResult.Failed(PrepareFailure.Unreadable)
            }
        }

    private fun prepareBlocking(resolver: ContentResolver, uri: Uri): PrepareResult {
        // 1. 大きさだけを読む (画素は読まない). inJustDecodeBounds は「大きさだけ」を求めるフラグ
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(resolver, uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return PrepareResult.Failed(PrepareFailure.Unreadable)

        // 2. 向きのタグを読む
        val fix = open(resolver, uri).use(::readOrientation)

        // 3. 目標より大きすぎない粗さで画素を読む
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, shrinkAttempts.first().maxSide)
        }
        val source = open(resolver, uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: return PrepareResult.Failed(PrepareFailure.Unreadable)

        // 4. 大きさに収まるまで, 細かい試しから順に出力する
        try {
            for (attempt in shrinkAttempts) {
                val jpeg = encode(source, fix, attempt)
                if (jpeg.size <= PhotoLimits.MAX_BYTES) return PrepareResult.Ready(jpeg)
            }
            return PrepareResult.Failed(PrepareFailure.TooLarge)
        } finally {
            // Bitmap の画素は Java のヒープの外に置かれることがあるので, 使い終わったら早めに手放す
            source.recycle()
        }
    }

    /** 写真を開く. 開けなければ [IOException]. */
    private fun open(resolver: ContentResolver, uri: Uri): InputStream =
        resolver.openInputStream(uri) ?: throw IOException("写真を開けません")

    /** 写真の中の EXIF の向きを読む. 読めなければ直さない. */
    private fun readOrientation(stream: InputStream): OrientationFix =
        try {
            val value = ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
            orientationFix(value)
        } catch (_: IOException) {
            orientationFix(ExifInterface.ORIENTATION_NORMAL)
        }

    /**
     * [source] を, 向きを直し, 長い辺を [attempt] の上限に収めて, JPEG にする.
     *
     * 向きの直しと縮小を 1 つの [Matrix] (画像の移し方を表す 3 x 3 の行列) にまとめ, 白い下地の上に 1 度で描く.
     * 下地を白にするのは, 透明な部分のある PNG を JPEG (透明を持てない) にしたときに黒くならないため.
     */
    private fun encode(source: Bitmap, fix: OrientationFix, attempt: ShrinkAttempt): ByteArray {
        val oriented = fix.applyTo(PixelSize(source.width, source.height))
        val target = fitSize(oriented.width, oriented.height, attempt.maxSide)
        val scale = target.width.toFloat() / oriented.width

        val matrix = Matrix()
        if (fix.flipHorizontal) matrix.postScale(-1f, 1f)
        matrix.postRotate(fix.rotation.toFloat())
        matrix.postScale(scale, scale)
        // 反転と回転で絵が原点の外にはみ出すので, 移した後の四角の左上を原点に寄せる
        val moved = RectF(0f, 0f, source.width.toFloat(), source.height.toFloat())
        matrix.mapRect(moved)
        matrix.postTranslate(-moved.left, -moved.top)

        val output = createBitmap(target.width, target.height)
        try {
            Canvas(output).apply {
                drawColor(Color.WHITE)
                drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            val bytes = ByteArrayOutputStream()
            output.compress(Bitmap.CompressFormat.JPEG, attempt.quality, bytes)
            return bytes.toByteArray()
        } finally {
            output.recycle()
        }
    }
}
