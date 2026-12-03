package io.github.victor_von_pooh.mlmobile.ui.photo

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/**
 * 写真を撮るカメラのアプリに渡す, 書き込み先のディレクトリの決まり.
 *
 * Android ではカメラのアプリが別のアプリなので, 撮った写真の書き込み先は, こちらが決めた 1 ファイルを
 * `FileProvider` (他のアプリに 1 ファイルだけ一時的な権限で渡す仕組み) の Uri にして渡す.
 * ディレクトリはアプリの cache の下の `photos/` (res/xml/file_paths.xml の設定と同じ). cache は端末の容量が足りなくなると
 * Android が消してよい場所で, 他のアプリからは読めない.
 */
object PhotoCapture {
    private const val DIRECTORY = "photos"

    /** 他のアプリに渡す FileProvider の名前. AndroidManifest.xml の `${applicationId}.photos` と同じ. */
    fun authority(context: Context): String = "${context.packageName}.photos"

    /**
     * 撮る写真の書き込み先の名前を新しく決める. 前に撮って残った写真 (縮小する前に画面が終わったときなど) は消す
     * (撮った写真を端末の cache に溜めないため).
     */
    fun newName(context: Context): String {
        clear(context)
        return "capture-${UUID.randomUUID()}.jpg"
    }

    /** ディレクトリの残りを全て消す. アプリの起動時に呼ぶ (縮小する前にアプリが終わって残った写真を溜めないため). */
    fun clear(context: Context) {
        directory(context).listFiles()?.forEach { it.delete() }
    }

    /** 名前 [name] の書き込み先のファイル. */
    fun file(context: Context, name: String): File = File(directory(context), name)

    /** 名前 [name] の書き込み先を, カメラのアプリに渡せる Uri にする. */
    fun uri(context: Context, name: String): Uri =
        FileProvider.getUriForFile(context, authority(context), file(context, name))

    private fun directory(context: Context): File =
        File(context.cacheDir, DIRECTORY).apply { mkdirs() }
}
