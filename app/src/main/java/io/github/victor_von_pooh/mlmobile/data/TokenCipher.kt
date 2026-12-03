package io.github.victor_von_pooh.mlmobile.data

import java.util.Base64

/**
 * 暗号にしたトークン. [iv] は暗号にするたびに新しく作る使い捨ての値 (初期化ベクトル),
 * [cipherText] は暗号にした中身 (AES/GCM では改ざんを検出するタグも末尾に付く).
 *
 * IV は秘密でなくてよいが, 復号に同じ値が必要なので暗号文と一緒に保存する.
 * `class` でなく `data class` にしないのは, 中身が ByteArray (比べると中身でなく参照を比べる型) のため.
 */
class SealedToken(val iv: ByteArray, val cipherText: ByteArray) {
    /** DataStore に文字として書く形 `<IV>:<暗号文>` (どちらも Base64). `:` は Base64 の文字に含まれない. */
    fun encode(): String {
        val base64 = Base64.getEncoder()
        return base64.encodeToString(iv) + SEPARATOR + base64.encodeToString(cipherText)
    }

    companion object {
        private const val SEPARATOR = ":"

        /** [encode] の逆. 形が崩れていれば null (書き換わった値を読み違えないため). */
        fun decode(text: String): SealedToken? {
            val parts = text.split(SEPARATOR)
            if (parts.size != 2 || parts.any { it.isEmpty() }) return null
            return try {
                val base64 = Base64.getDecoder()
                SealedToken(base64.decode(parts[0]), base64.decode(parts[1]))
            } catch (_: IllegalArgumentException) {
                // Base64 の文字でない値を渡すと, この例外が投げられる
                null
            }
        }
    }
}

/**
 * 暗号にできなかった, または復号できなかった.
 *
 * @property permanent もう一度読んでも同じ結果になる失敗か. 鍵が無い, 鍵が使えなくなった, 暗号文が書き換わっている,
 *   は真 (保存したものを消して QR コードをもう一度読み取ってもらう). Keystore の一時の不具合などは偽
 *   (消さずに今回だけ読めなかったことにして, 次に読むときにやり直す)
 */
class TokenCipherException(
    message: String,
    val permanent: Boolean,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * トークンの暗号と復号.
 *
 * 本物 ([KeystoreTokenCipher]) は Android の機能に頼るので JVM の単体テストでは動かない.
 * そこで小さな interface にして, [ConnectionStore] はこれだけを知る形にする
 * (テストでは Android に頼らない偽物に差し替えられる).
 */
interface TokenCipher {
    /** [plainText] を暗号にする. IV は呼ぶたびに新しく作る. 暗号にできなければ [TokenCipherException]. */
    fun encrypt(plainText: String): SealedToken

    /** [sealed] を元の文字に戻す. 鍵が無いか, 戻せなければ [TokenCipherException] (恒久の失敗か一時の失敗かは `permanent`). */
    fun decrypt(sealed: SealedToken): String
}
