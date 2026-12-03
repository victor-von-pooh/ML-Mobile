package io.github.victor_von_pooh.mlmobile.ui.connect

import android.content.ContentResolver
import android.os.Build
import android.provider.Settings
import io.github.victor_von_pooh.mlmobile.data.DeviceName

/**
 * このスマホの名前を読む. 接続コードの交換で ML-Studio に伝える.
 *
 * 端末の設定で付けた名前 (「Taro の Pixel」など) があればそれを, 無い端末や読めない端末では,
 * 製造元と機種名 (`Build.MANUFACTURER` と `Build.MODEL`) を使う.
 * 名前は任意なので, 読めなくても例外を投げず null を返し, 交換は続ける.
 *
 * Android に頼る読み出しは引数で受け取る (単体テストで読めない場合を作れるようにするため).
 * 実際の読み出しは [create] が作る. 整え方は [DeviceName] に置いてある.
 *
 * @param readSetting 端末の設定の名前を読む関数. 読めなければ例外を投げてよい
 */
class DeviceNameReader(
    private val readSetting: () -> String?,
    private val manufacturer: String?,
    private val model: String?,
) {
    /** 名前を読んで整えた値. 送れる名前が無ければ null. */
    fun read(): String? = try {
        DeviceName.choose(readSetting(), manufacturer, model)
    } catch (e: RuntimeException) {
        // 設定の読み出しが拒まれた端末でも, 名前なしで交換を続ける
        null
    }

    companion object {
        /**
         * Android の実際の設定から読む [DeviceNameReader].
         *
         * `Settings.Global.DEVICE_NAME` の値には本人の名前が入りうる. 読めないときは [read] が null を返す.
         */
        fun create(resolver: ContentResolver): DeviceNameReader = DeviceNameReader(
            readSetting = { Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME) },
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
        )
    }
}
