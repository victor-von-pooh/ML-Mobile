package io.github.victor_von_pooh.mlmobile.ui.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.victor_von_pooh.mlmobile.data.fitSize
import io.github.victor_von_pooh.mlmobile.data.sampleSizeFor
import java.io.ByteArrayOutputStream

/**
 * 履歴に残す小さな縮小画像を作る.
 *
 * 元は [PhotoReader] が縮小して向きを直した JPEG で, そこからさらに長い辺 [MAX_SIDE] 画素の JPEG にする.
 * `Bitmap.compress` は EXIF (撮った場所など) を書かないので, 縮小画像にも付属の情報は残らない.
 * `Bitmap` を使うので, 端末の上でだけ動く.
 */
object PhotoThumbnail {
    /** 縮小画像の長い辺の画素数. 一覧と詳細に表示するのに足りる小ささにする (端末に溜める量を抑えるため). */
    const val MAX_SIDE = 256

    private const val QUALITY = 80

    /** [jpeg] から縮小画像の JPEG の中身を作る. 画像として読めなければ null. */
    fun make(jpeg: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, MAX_SIDE)
        }
        val source = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: return null
        val target = fitSize(source.width, source.height, MAX_SIDE)
        val scaled = if (target.width == source.width && target.height == source.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, target.width, target.height, true)
        }
        try {
            val bytes = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, QUALITY, bytes)
            return bytes.toByteArray()
        } finally {
            if (scaled !== source) scaled.recycle()
            source.recycle()
        }
    }
}
