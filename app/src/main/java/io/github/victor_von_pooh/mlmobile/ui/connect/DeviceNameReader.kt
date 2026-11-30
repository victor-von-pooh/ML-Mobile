package io.github.victor_von_pooh.mlmobile.ui.connect

import android.content.ContentResolver
import android.os.Build
import android.provider.Settings
import io.github.victor_von_pooh.mlmobile.data.DeviceName

/**
 * このスマホの名前を Android から読む. 接続コードの交換で ML-Studio に伝える.
 *
 * `Settings.Global.DEVICE_NAME` は, 端末の設定で付けた名前 (「Hiroki の Pixel」など). 権限なしで読める.
 * 無い端末や読めない端末では, 製造元と機種名 (`Build.MANUFACTURER` と `Build.MODEL`) を使う.
 * 名前は任意なので, 読めなくても例外を出さず null を返し, 交換は続ける.
 *
 * 整え方は [DeviceName] に置いてあり, ここは Android に頼る読み出しだけを行う.
 */
class DeviceNameReader(private val resolver: ContentResolver) {
    /** 名前を読んで整えた物. 送れる名前が無ければ null. */
    fun read(): String? = try {
        DeviceName.choose(
            deviceName = Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME),
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
        )
    } catch (e: RuntimeException) {
        // 設定の読み出しが拒まれた端末でも, 名前なしで交換を続ける
        null
    }
}
