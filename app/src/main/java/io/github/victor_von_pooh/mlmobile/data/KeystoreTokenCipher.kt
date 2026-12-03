package io.github.victor_von_pooh.mlmobile.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.InvalidAlgorithmParameterException
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.IllegalBlockSizeException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore の鍵でトークンを暗号にする [TokenCipher].
 *
 * Android Keystore は, 鍵を端末の安全な領域 (機種によっては専用のチップ) に置き, アプリには鍵そのものを渡さず,
 * 「この鍵で暗号にして」と要求するインターフェースだけを渡す仕組み. 鍵は端末の外に出せないので,
 * DataStore のファイルだけを持ち出されても (バックアップや端末のストレージの読み出し) トークンは読めない.
 *
 * 方式は AES/GCM/NoPadding. GCM は暗号にすると同時に改ざんを検出するタグを付けるので,
 * 暗号文が書き換わっていると復号の時に失敗する. 鍵は [alias] の名前で 1 つだけ持つ.
 *
 * 暗号と復号は 1 つの lock (同時に 1 つのスレッドだけが入れる仕組み) の中で行う. 画面の読み込みとバックグラウンドの通知の確認が
 * 同時に動き, 鍵が無い状態で両方が鍵を作ってしまうと, 後から作った鍵が先の鍵を上書きして,
 * 先の鍵で暗号にしたものが読めなくなるため.
 *
 * @param alias Keystore の中での鍵の名前. 画面のテストでアプリの本物の鍵を壊さないよう, 差し替えられる形にしてある
 */
class KeystoreTokenCipher(private val alias: String = DEFAULT_ALIAS) : TokenCipher {

    override fun encrypt(plainText: String): SealedToken = synchronized(lock) {
        try {
            encryptWith(getOrCreateKey(), plainText)
        } catch (e: KeyPermanentlyInvalidatedException) {
            // 鍵が明らかに使えなくなっていた. 古い鍵で暗号にしたものはどのみち読めないので, 作り直して 1 度だけやり直す
            retryWithNewKey(plainText, e)
        } catch (e: UnrecoverableKeyException) {
            retryWithNewKey(plainText, e)
        } catch (e: GeneralSecurityException) {
            // 他の失敗は一時の不具合かもしれないので, 鍵には触れずに投げる
            throw TokenCipherException("暗号にできない", permanent = false, cause = e)
        } catch (e: ProviderException) {
            throw TokenCipherException("暗号にできない", permanent = false, cause = e)
        }
    }

    override fun decrypt(sealed: SealedToken): String = synchronized(lock) {
        // 鍵が無いときに新しく作らない (新しい鍵では, 前の鍵で暗号にしたものは決して読めないため)
        val key = try {
            loadKey()
        } catch (e: UnrecoverableKeyException) {
            throw TokenCipherException("鍵が使えない", permanent = true, cause = e)
        } catch (e: GeneralSecurityException) {
            throw TokenCipherException("鍵を読み出せない", permanent = false, cause = e)
        } catch (e: ProviderException) {
            throw TokenCipherException("鍵を読み出せない", permanent = false, cause = e)
        } ?: throw TokenCipherException("Keystore に鍵が見つからない", permanent = true)
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            // GCM は IV と, 認証タグの長さ (ビット) を渡して始める
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed.iv))
            String(cipher.doFinal(sealed.cipherText), Charsets.UTF_8)
        } catch (e: BadPaddingException) {
            // 認証タグが合わない (AEADBadTagException はこの仲間). もう一度読んでも同じ
            throw TokenCipherException("暗号文が合わない", permanent = true, cause = e)
        } catch (e: IllegalBlockSizeException) {
            // 鍵は読めたので, 保存した暗号文の長さが合わない (壊れている). もう一度読んでも同じ
            throw TokenCipherException("暗号文の長さが合わない", permanent = true, cause = e)
        } catch (e: InvalidAlgorithmParameterException) {
            // 鍵は読めたので, 保存した IV の長さが合わないなど (壊れている). もう一度読んでも同じ
            throw TokenCipherException("IV が合わない", permanent = true, cause = e)
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw TokenCipherException("鍵が使えなくなった", permanent = true, cause = e)
        } catch (e: GeneralSecurityException) {
            // 上のどれでもない失敗は一時の不具合かもしれないので, 消す理由にしない
            throw TokenCipherException("復号できない", permanent = false, cause = e)
        } catch (e: ProviderException) {
            // Keystore の中の不具合は GeneralSecurityException でなくこちらで届くことがある
            throw TokenCipherException("復号できない", permanent = false, cause = e)
        }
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
            encryptWith(createKey(), plainText)
        } catch (e: GeneralSecurityException) {
            throw TokenCipherException("暗号にできない", permanent = false, cause = e).also { it.addSuppressed(cause) }
        } catch (e: ProviderException) {
            throw TokenCipherException("暗号にできない", permanent = false, cause = e).also { it.addSuppressed(cause) }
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
                // 暗号にするたびに新しい IV を作らせる (既定でも真だが, 安全の決まりなので明示する)
                .setRandomizedEncryptionRequired(true)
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

        /** 暗号と復号と鍵の作成を囲む lock. 同じ名前の鍵を別の [KeystoreTokenCipher] が触っても競らないよう, 全体で 1 つ. */
        private val lock = Any()
    }
}
