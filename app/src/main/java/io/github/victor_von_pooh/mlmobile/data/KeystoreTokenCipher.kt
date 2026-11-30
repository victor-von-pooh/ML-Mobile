package io.github.victor_von_pooh.mlmobile.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore の鍵でトークンを暗号にする [TokenCipher].
 *
 * Android Keystore は, 鍵を端末の安全な領域 (機種によっては専用のチップ) に置き, アプリには鍵そのものを渡さず,
 * 「この鍵で暗号にして」と頼む口だけを渡す仕組み. 鍵は端末の外に出せないので,
 * DataStore のファイルだけを持ち出されても (控えや端末の置き場の読み出し) トークンは読めない.
 *
 * 方式は AES/GCM/NoPadding. GCM は暗号にすると同時に改ざんを見つける印を付けるので,
 * 暗号文が書き換わっていると復号の時に失敗する. 鍵は [alias] の名前で 1 つだけ持つ.
 *
 * @param alias Keystore の中での鍵の名前. 画面のテストでアプリの本物の鍵を壊さないよう, 差し替えられる形にしてある
 */
class KeystoreTokenCipher(private val alias: String = DEFAULT_ALIAS) : TokenCipher {

    override fun encrypt(plainText: String): SealedToken =
        try {
            encryptWith(getOrCreateKey(), plainText)
        } catch (e: GeneralSecurityException) {
            // 鍵が使えなくなっていた (画面ロックの設定を変えた後などに起きる). 古い鍵で暗号にした物は
            // どのみち読めないので, 鍵を作り直して 1 度だけやり直す
            retryWithNewKey(plainText, e)
        } catch (e: ProviderException) {
            retryWithNewKey(plainText, e)
        }

    override fun decrypt(sealed: SealedToken): String =
        try {
            // 鍵が無いときに新しく作らない (新しい鍵では, 前の鍵で暗号にした物は決して読めないため)
            val key = loadKey() ?: throw TokenCipherException("Keystore に鍵が見つからない")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            // GCM は IV と, 改ざんを見つける印の長さ (ビット) を渡して始める
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed.iv))
            String(cipher.doFinal(sealed.cipherText), Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            // 鍵が使えない, 暗号文が書き換わっている (改ざんの印が合わない), などをまとめる
            throw TokenCipherException("復号できない", e)
        } catch (e: ProviderException) {
            // Keystore の中の不具合は GeneralSecurityException でなくこちらで届くことがある
            throw TokenCipherException("復号できない", e)
        }

    private fun encryptWith(key: SecretKey, plainText: String): SealedToken {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // 暗号にする向きでは IV を渡さない. Keystore の鍵は「毎回新しい IV を作る」決まりで,
        // init の後に cipher.iv で取り出す (同じ IV を使い回すと GCM の安全が崩れるため, 呼ぶ側に決めさせない)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return SealedToken(cipher.iv, cipher.doFinal(plainText.toByteArray(Charsets.UTF_8)))
    }

    private fun retryWithNewKey(plainText: String, cause: Exception): SealedToken =
        try {
            keyStore().deleteEntry(alias)
            encryptWith(getOrCreateKey(), plainText)
        } catch (e: GeneralSecurityException) {
            throw TokenCipherException("暗号にできない", e).also { it.addSuppressed(cause) }
        } catch (e: ProviderException) {
            throw TokenCipherException("暗号にできない", e).also { it.addSuppressed(cause) }
        }

    private fun keyStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun loadKey(): SecretKey? = keyStore().getKey(alias, null) as? SecretKey

    private fun getOrCreateKey(): SecretKey = loadKey() ?: createKey()

    private fun createKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        /** Keystore の中での鍵の名前. アプリで 1 つだけ. */
        const val DEFAULT_ALIAS = "ml_mobile_connection_token"

        private const val PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_BITS = 256
        private const val TAG_BITS = 128
    }
}
