package io.github.victor_von_pooh.mlmobile.e2e

import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * `StudioE2ETest` と `StudioMultiE2ETest` が共通で使う, ML-Studio の制御サーバー (`scripts/studio-e2e-server.py`) との通信と名前解決.
 */

/** エミュレータから見た, 動かしている Mac (CI のランナー) の 127.0.0.1. */
internal const val EMULATOR_HOST_ADDRESS = "10.0.2.2"

/**
 * [hosts] を [EMULATOR_HOST_ADDRESS] に解決する名前解決. 他のホスト名は通常どおり解決する.
 * [unreachable] に入れた名前は解決に失敗させる (接続できない状態を作る. テストの途中で増減できる).
 * アプリの宛先の検査と network_security_config は変えないので, テストの中だけがこの名前解決で差し替える.
 */
internal class EmulatorDns(
    private val hosts: Collection<String>,
    private val unreachable: Collection<String> = emptyList(),
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        if (hostname in unreachable) {
            throw UnknownHostException(hostname)
        } else if (hostname in hosts) {
            listOf(InetAddress.getByName(EMULATOR_HOST_ADDRESS))
        } else {
            Dns.SYSTEM.lookup(hostname)
        }
}

/**
 * 制御サーバーに新しい接続コードを要求し (`GET /reissue`), 前のコードを無効にして, 新しいコードを返す.
 * 制御サーバーは ML-Studio と同じ Mac の 127.0.0.1 で動く. 平文の HTTP は ts.net のホスト名にだけ許可されているので,
 * ML-Studio と同じ [host] でアクセスする.
 */
internal fun fetchCode(dns: Dns, host: String, control: String): String {
    // ヘルパーは, 書き込めるようになるまでと, 新しい接続コードが表示されるまでを, それぞれ最大 15 秒待つ. 合わせて最大 30 秒かかるので, 読み取りのタイムアウトを 35 秒にする
    val client = OkHttpClient.Builder().dns(dns).readTimeout(35, TimeUnit.SECONDS).build()
    val request = Request.Builder().url("http://$host:$control/reissue").build()
    client.newCall(request).execute().use { response ->
        val body = response.body.string().trim()
        check(response.isSuccessful) { "新しい接続コードを取得できませんでした (${response.code}): $body" }
        return body
    }
}

/**
 * 制御サーバーに ML-Studio の操作 [action] (stop, start, pause, resume) を要求し, 終わるまで待つ. 応答の本文を返す
 * (start では新しい接続コード).
 */
internal fun controlStudio(dns: Dns, host: String, control: String, action: String): String {
    val client = OkHttpClient.Builder()
        .dns(dns)
        // 起動し直すと, 接続コードが表示されるまでに最大 3 分かかる
        .readTimeout(5, TimeUnit.MINUTES)
        .build()
    val request = Request.Builder()
        .url("http://$host:$control/$action")
        .post(ByteArray(0).toRequestBody())
        .build()
    client.newCall(request).execute().use { response ->
        val body = response.body.string()
        check(response.isSuccessful) { "ML-Studio の $action に失敗しました (${response.code}): $body" }
        return body.trim()
    }
}

/**
 * 制御サーバーに写真 [photo] を, 名前が [bundle] のパッケージで推論させ (`POST /predict`), 結果の JSON
 * (`top_classes` と `sentences`) を返す. ML-Studio の画面と同じ API (推論の段階) を使うので, スマホ用の API の結果と比べられる.
 */
internal fun predictViaStudio(dns: Dns, host: String, control: String, bundle: String, photo: ByteArray): String {
    val client = OkHttpClient.Builder().dns(dns).readTimeout(3, TimeUnit.MINUTES).build()
    val url = HttpUrl.Builder().scheme("http").host(host).port(control.toInt()).addPathSegment("predict")
        .addQueryParameter("bundle", bundle).build()
    val request = Request.Builder().url(url).post(photo.toRequestBody()).build()
    client.newCall(request).execute().use { response ->
        val body = response.body.string()
        check(response.isSuccessful) { "ML-Studio の API (推論の段階) での推論に失敗しました (${response.code}): $body" }
        return body
    }
}
